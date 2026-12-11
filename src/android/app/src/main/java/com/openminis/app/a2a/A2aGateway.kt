package com.openminis.app.a2a

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local Agent2API gateway lifecycle for the in-app A2A panel.
 *
 * 数据目录**不能**放在 `files/builtin-plugins/a2a` 下面：Minis 每次启动都会执行
 * `ProviderConfigStore.purgeRetiredBuiltInLaneFiles()`，把那个目录整个
 * `deleteRecursively()`（连同 agent2api.db、account.key、插件包）。
 * 所以这里换到 `files/a2a-gateway/`，那是我们自己独占、不会被上游清理的路径。
 */
object A2aGateway {
    const val PORT = 18901
    private const val HOST = "127.0.0.1"
    private const val ROOT = "a2a-gateway"

    @Volatile
    private var process: Process? = null

    @Volatile
    var isStarting: Boolean = false
        private set

    /** 正在启动中（进程已起但 health 未就绪），供面板判断是否应踢保活服务。 */
    fun isStartingNow(): Boolean = isStarting

    /**
     * [T-a2a-respawn-gate] 进程真的死了、且没有在重启中 —— watchdog 唯一该重拉的时机。
     *
     * 之前 watchdog 用的是 `!isStartingNow()`，而 isStartingNow 把
     * `process != null` 也算成“在启动”。protocol 一旦成功起过一次，句柄就
     * 永远不为空，于是这个门禁**永不成立**：网关挂了之后 watchdog 只会一路
     * 报 `probe failed xN`，从不重启。设备日志里连续 5 次 probe failed 却
     * 没有一行 respawning，就是这个原因。
     */
    fun canRespawn(): Boolean {
        if (isStarting) return false
        val handle = process ?: return true     // 句柄为空：遗留进程，交给探活判断
        return !handle.isAlive                   // 句柄在但进程已死 → 该重拉
    }

    /**
     * [T-a2a-dead-handle] 把已死的句柄清掉，让下一次 ensureStarted 能重新建进程。
     * 不清的话 isRunningFast() 会一直读这个死句柄，悬浮球与面板都判死。
     */
    fun dropDeadHandle(): Boolean = synchronized(lock) {
        val handle = process ?: return false
        if (handle.isAlive) return false
        process = null
        probeOk = false
        true
    }

    private val lock = Any()
    // Only competing starts wait here. Main-thread stop never acquires this lock.
    private val startupLock = ReentrantLock()
    private val lifecycleScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var generation = 0L // guarded by lock
    private var shutdown = CompletableFuture.completedFuture(Unit) // guarded by lock
    private val mutableState = MutableStateFlow(A2aGatewayState())
    val state: StateFlow<A2aGatewayState> = mutableState.asStateFlow()

    private fun current(token: Long): Boolean = synchronized(lock) {
        generation == token && !stopRequested
    }

    private fun publish(token: Long, phase: A2aGatewayPhase, error: String? = null) = synchronized(lock) {
        if (generation == token) mutableState.value = A2aGatewayState(phase, token, error)
    }

    /** 网关根目录；服务与日志也用它。 */
    fun rootDir(context: Context): File = File(context.filesDir, ROOT)
    fun dataDir(context: Context): File = File(rootDir(context), "data")

    /**
     * 旧路径（`builtin-plugins/a2a`）如果还在，把数据搬过来。
     * 只在目标不存在时搬，避免覆盖用户当前数据。
     */
    private fun migrateLegacyData(context: Context) {
        val legacy = File(context.filesDir, "builtin-plugins/a2a/data")
        val target = dataDir(context)
        if (!legacy.isDirectory || target.isDirectory) return
        runCatching {
            target.parentFile?.mkdirs()
            legacy.copyRecursively(target, overwrite = false)
        }
    }

    /**
     * 最近一次真实探活的结果。**只由后台线程写，主线程只读**。
     *
     * 存在的理由：`isRunning()` 会发起同步 HTTP，而 Android 对 targetSdk ≥ 11
     * 的应用在主线程联网一律抛 `NetworkOnMainThreadException`。悬浮球门禁、
     * 面板 onResume 的保活判断、服务的 onStartCommand 全在主线程，一旦直接
     * 调 `isRunning()`，异常被 `catch (_: Throwable)` 吞成 false —— 网关明明
     * 活着也判成没活：悬浮球永远不出现、前台服务永远拉不起来，而且因为
     * 异常发生在写日志之前，连一行诊断都不会留下。
     */
    @Volatile
    private var probeOk: Boolean = false
    @Volatile private var probeAtNanos: Long = 0
    private const val PROBE_MAX_AGE_NANOS = 45_000_000_000L

    /** 同步探活。会联网，**只能在后台线程调用**。 */
    fun isRunning(): Boolean {
        val token = synchronized(lock) { generation }
        val ok = A2aHealthProbe.check("http://$HOST:$PORT/health")
        return synchronized(lock) {
            if (generation != token || stopRequested) return@synchronized false
            probeOk = ok
            probeAtNanos = System.nanoTime()
            if (!isStarting) publish(token, if (ok) A2aGatewayPhase.READY else A2aGatewayPhase.DEGRADED)
            ok
        }
    }

    /**
     * 主线程安全的存活判断：只看进程句柄与探活缓存，**绝不联网**。
     *
     * A live handle is necessary for an owned process, but is not HTTP readiness.
     * An inherited process has no handle; either way the probe must still be fresh.
     */
    fun isRunningFast(): Boolean {
        if (stopRequested) return false
        val handle = process
        if (handle != null && !handle.isAlive) return false
        return probeOk && System.nanoTime() - probeAtNanos in 0..PROBE_MAX_AGE_NANOS
    }

    /** 是否正在后台探活（防止主线程连发时开一堆线程）。 */
    private val probeInFlight = AtomicBoolean(false)

    /**
     * 踢一次后台探活，刷新 [probeOk]。
     *
     * 句柄为空时（网关是上个 App 进程遗留的）主线程无从得知真实状态，只能
     * 先信缓存。调一次这个，下一次生命周期回调就能拿到准确值。
     */
    fun refreshProbeAsync() {
        if (stopRequested || !probeInFlight.compareAndSet(false, true)) return
        lifecycleScope.launch {
            try {
                isRunning()
            } finally {
                probeInFlight.set(false)
            }
        }
    }

    /** Explicit user action; automatic recovery must never reset stop intent. */
    fun start(context: Context): Result<Unit> {
        A2aPrefs.setGatewayWanted(context, true)
        synchronized(lock) {
            if (stopRequested) generation++
            stopRequested = false
        }
        return ensureStarted(context)
    }

    fun ensureStarted(context: Context): Result<Unit> = ensureStarted(context, ::isRunning)

    internal fun ensureStarted(context: Context, healthCheck: () -> Boolean): Result<Unit> = startupLock.withLock {
        if (stopRequested || !A2aPrefs.gatewayWanted(context)) {
            return Result.failure(IllegalStateException("stopRequested"))
        }
        val (token, pendingStop) = synchronized(lock) { generation to shutdown }
        try {
            pendingStop.get(3, TimeUnit.SECONDS)
        } catch (error: Exception) {
            publish(token, A2aGatewayPhase.FAILED, "ShutdownIncomplete")
            return Result.failure(IllegalStateException("previous gateway shutdown is incomplete", error))
        }
        if (!current(token)) return Result.failure(IllegalStateException("stopRequested"))
        val healthy = healthCheck()
        if (!current(token) || !A2aPrefs.gatewayWanted(context)) return Result.failure(IllegalStateException("stopRequested"))
        if (healthy) {
            synchronized(lock) {
                if (!current(token)) return Result.failure(IllegalStateException("stopRequested"))
                probeOk = true
                probeAtNanos = System.nanoTime()
                publish(token, A2aGatewayPhase.READY)
            }
            return Result.success(Unit)
        }
        // A slow /health is not proof of process death. Do not touch its database,
        // replace its handle, or spawn a second process against the same port.
        if (process?.isAlive == true) {
            publish(token, A2aGatewayPhase.DEGRADED, "HealthUnavailable")
            return Result.failure(IllegalStateException("gateway process is alive but health is unavailable"))
        }
        process = null
        isStarting = true
        publish(token, A2aGatewayPhase.STARTING)
        try {
            if (!current(token) || !A2aPrefs.gatewayWanted(context)) {
                return Result.failure(IllegalStateException("stopRequested"))
            }
            migrateLegacyData(context)
            val dataDir = dataDir(context)
            dataDir.mkdirs()
            File(dataDir, "tmp").mkdirs()

            // Native pages own the UI. Do not unzip/redeploy a second management frontend.
            val nativeOnlyUi = File(rootDir(context), "native-only").apply { mkdirs() }
            runCatching { installBundledPlugins(context, dataDir) }
                .onFailure { return Result.failure(it) }
            // The embedded server owns its authentication/operation database.
            // A restart must preserve panel sessions and failure diagnostics.

            // [T-a2a-dns-probe] 双栈探针：只在解析不到 IPv4 时留痕，不阻塞启动。
            // Android 的 DNS 走 netd（bionic），KSU 那套改 resolv.conf 的路径在这里
            // 不存在；能做的等价兜底就是把「只有 IPv6」这件事记进网关日志。
            runCatching {
                Thread {
                    runCatching {
                        val addrs = java.net.InetAddress.getAllByName("api.github.com")
                        val hasV4 = addrs.any { it is java.net.Inet4Address }
                        if (!hasV4) {
                            File(dataDir, "gateway.log").appendText(
                                "[dns] ipv4 probe failed: " +
                                    addrs.joinToString { it.hostAddress ?: "?" } + "\n",
                            )
                        }
                    }
                }.apply { isDaemon = true }.start()
            }

            val binary = File(context.applicationInfo.nativeLibraryDir, "liba2a_server.so")
            if (!binary.isFile) {
                return Result.failure(IllegalStateException("liba2a_server.so missing"))
            }

            val builder = ProcessBuilder(binary.absolutePath)
            builder.redirectErrorStream(true)
            builder.redirectOutput(File(dataDir, "gateway.log"))
            val panelPassword = A2aPrefs.panelAdminPassword(context)
            builder.environment().apply {
                put("AGENT2API_HOST", HOST)
                put("AGENT2API_PROXY_PORT", PORT.toString())
                put("AGENT2API_PROXY_HOME", dataDir.absolutePath)
                put("AGENT2API_UI_DIR", nativeOnlyUi.absolutePath)
                put("AGENT2API_MINIS_BRIDGE_TOKEN", A2aPrefs.routingBridgeToken(context))
                // Native channel management authenticates its private localhost session.
                // Preserve this administrator and persisted account state across restarts.
                put("AGENT2API_ADMIN_USER", A2aPrefs.PANEL_ADMIN_USER)
                put("AGENT2API_ADMIN_PASSWORD", panelPassword)
                put("AGENT2API_SELF_UPDATE", "0")
                put("AGENT2API_CAPTCHA_ENABLED", "0")
                put("HOME", dataDir.absolutePath)
                put("TMPDIR", File(dataDir, "tmp").absolutePath)
            }

            if (!current(token)) return Result.failure(IllegalStateException("stopRequested"))
            val started = try {
                builder.start()
            } catch (error: Throwable) {
                return Result.failure(error)
            }
            val accepted = synchronized(lock) {
                if (current(token)) { process = started; true } else false
            }
            if (!accepted) {
                retireProcess(started)
                return Result.failure(IllegalStateException("stopRequested"))
            }

            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
            while (System.nanoTime() < deadline) {
                if (!current(token) || !A2aPrefs.gatewayWanted(context)) {
                    retireProcess(started)
                    return Result.failure(IllegalStateException("stopRequested"))
                }
                if (isRunning()) {
                    if (!current(token)) return Result.failure(IllegalStateException("stopRequested"))
                    publish(token, A2aGatewayPhase.READY)
                    // Independent module sources observe READY through the shared state flow.
                    // Do not register an opaque "Agent2API" API provider.
                    return Result.success(Unit)
                }
                if (!started.isAlive) break
                Thread.sleep(250)
            }
            retireProcess(started)
            Result.failure(IllegalStateException("health timeout; see ${logFile(context)}"))
        } finally {
            isStarting = false
            synchronized(lock) {
                if (current(token) && mutableState.value.phase == A2aGatewayPhase.STARTING) {
                    publish(token, A2aGatewayPhase.FAILED, "StartupFailed")
                }
            }
        }
    }

    /** Always confirm exit before releasing startup serialization or forgetting a child. */
    private fun retireProcess(handle: Process): Boolean {
        return try {
            handle.destroy()
            if (!handle.waitFor(750, TimeUnit.MILLISECONDS)) {
                handle.destroyForcibly()
                check(handle.waitFor(750, TimeUnit.MILLISECONDS)) { "gateway process did not exit" }
            }
            synchronized(lock) { if (process === handle) process = null }
            true
        } catch (error: Exception) {
            // Retain ownership: a later start must not deploy/spawn over a live child.
            synchronized(lock) { if (process == null) process = handle }
            false
        }
    }

    /** Blocking restart is called by the IO action runner, never by Main. */
    fun restart(context: Context): Result<Unit> {
        stop()
        return start(context)
    }

    /** Submit stop intent immediately; slow process teardown never blocks Main. */
    fun stop() {
        com.openminis.app.data.repository.CatalogRuntimeRevision.invalidate(A2aProviderBridge.INSTANCE_ID)
        val token: Long
        val handle: Process?
        val completion: CompletableFuture<Unit>
        synchronized(lock) {
            stopRequested = true
            probeOk = false
            probeAtNanos = 0
            token = ++generation
            handle = process
            if (handle == null && !shutdown.isDone) {
                // Keep the existing completion barrier for a start waiting on shutdown.
                mutableState.value = A2aGatewayState(A2aGatewayPhase.STOPPING, token)
                shutdown.whenComplete { _, error ->
                    publish(token, if (error == null) A2aGatewayPhase.STOPPED else A2aGatewayPhase.FAILED,
                        if (error == null) null else "ShutdownIncomplete")
                }
                return
            }
            completion = CompletableFuture()
            shutdown = completion
            mutableState.value = A2aGatewayState(A2aGatewayPhase.STOPPING, token)
        }
        // A plain-JVM lifecycle test has no Android main looper.
        runCatching {
            android.os.Handler(android.os.Looper.getMainLooper()).post { A2aBubble.hide() }
        }
        if (handle == null) {
            publish(token, A2aGatewayPhase.STOPPED)
            completion.complete(Unit)
            return
        }
        lifecycleScope.launch {
            try {
                check(retireProcess(handle)) { "gateway process did not exit" }
                publish(token, A2aGatewayPhase.STOPPED)
                completion.complete(Unit)
            } catch (error: Exception) {
                publish(token, A2aGatewayPhase.FAILED, "ShutdownIncomplete")
                completion.completeExceptionally(error)
            }
        }
    }

    /** 用户主动停止网关后，面板离场时不得再把悬浮花加回来。 */
    @Volatile
    var stopRequested: Boolean = false

    /**
     * 悬浮球是否允许显示：只有网关进程真实活着且用户没有点停止时才允许。
     *
     * 仅靠各处调用 `hide()` 不够：设置页的开关、面板的 onStop、保活服务的
     * 广播都会在各自时机调 A2aBubble.show()。只要有一条路在网关已停时
     * 绕过 hide()，悬浮花朵就会在点停止后重新冒出来。所以把这条判断
     * 收敛在这里——所有入口都查到同一个运行状态，而不是每个调用方
     * 自己拼一次弱守卫。
     */
    fun bubbleAllowed(): Boolean = !stopRequested && isRunningFast()

    fun logFile(context: Context): File = File(dataDir(context), "gateway.log")

    /**
     * 新版 Agent2API 把 provider 拆成插件，启动时只认 plugins.json 注册表，
     * 不会扫描目录。APK 里带着官方 pack 的清单/UI/图标和 bionic 入口二进制，
     * 这里把它们铺到配置目录并写入注册表。
     *
     * 注意：官方 pack 里的 ed25519 签名是签「官方原版内容」的，我们换了 bionic
     * 入口二进制后内容已变，签名必然验不过。网关的验签是三态：
     * Unsigned（允许安装，标黄） / Invalid（拒绝）。所以这里直接去掉签名，
     * 让它以 Unsigned 身份存在，而不是伪造一份验不过的签名。
     */
    private fun installBundledPlugins(context: Context, dataDir: File) {
        installPack(context, dataDir, "agent2api-providers", "3.4.2", "liba2a_providers.so")
        installPack(context, dataDir, "agent2api-web-providers", "3.4.3", "liba2a_web_providers.so")
    }

    private fun installPack(
        context: Context,
        dataDir: File,
        id: String,
        version: String,
        nativeName: String,
    ) {
        val source = File(context.applicationInfo.nativeLibraryDir, nativeName)
        check(source.isFile) { "bundled channel executable is missing: $nativeName" }
        val target = File(dataDir, "plugins/$id/$version")
        if (!File(target, "pack.json").isFile) {
            copyAssetTree(context, "a2a/packs/$id", target)
        }
        val binary = File(File(target, "bin"), id)
        if (runCatching { java.nio.file.Files.isSameFile(binary.toPath(), source.toPath()) }.getOrDefault(false)) {
            registerPack(dataDir, id, version)
            return
        }

        /*
         * Android 10+ 的 app 私有目录是 noexec 的：把 bionic 二进制 copy 到
         * files/plugins/.../bin/ 后再 execve 会被 SELinux 拒（Permission denied）。
         * 官方集成能跑起来，是因为它执行的是 nativeLibraryDir 里的 liba2a*.so
         * —— apk 的 lib 目录是 exec 允许的。这里照做：pack 里的 bin/<id> 指向
         * nativeLibraryDir 的符号链接，execve 解析到 apk lib 目录的真实文件。
         */
        if (binary.exists() || runCatching {
                java.nio.file.Files.isSymbolicLink(binary.toPath())
            }.getOrDefault(false)
        ) {
            binary.delete()
        }
        binary.parentFile?.mkdirs()
        val linked = runCatching {
            java.nio.file.Files.createSymbolicLink(
                binary.toPath(),
                source.toPath(),
            )
            true
        }.getOrElse { false }
        if (!linked) {
            // 退路：不支持 symlink 的文件系统才复制（某些设备上仍可能 noexec）。
            source.copyTo(binary, overwrite = true)
            check(binary.setExecutable(true, false)) { "bundled channel executable is not executable" }
        }
        registerPack(dataDir, id, version)
    }

    /** 把包写进 `plugins.json`，字段对齐网关的 InstalledPack。 */
    private fun registerPack(dataDir: File, id: String, version: String) {
        val registryFile = File(dataDir, "plugins/plugins.json")
        val root = if (registryFile.isFile) {
            JSONObject(registryFile.readText())
        } else {
            JSONObject()
        }
        val packJson = File(dataDir, "plugins/$id/$version/pack.json")
        val manifest = runCatching { JSONObject(packJson.readText()) }.getOrElse { JSONObject() }
        // manifest_providers 是「这个包提供哪些 provider」的缓存，隐藏账号的
        // 判定（account_store::hidden_accounts）就靠它 —— 少了这个字段，账号
        // 会一直显示为 not_installed，即使插件已经装好。
        val manifestProviders = manifest.optJSONArray("providers") ?: JSONArray()

        val old = root.optJSONArray("packs") ?: JSONArray()
        val packs = JSONArray()
        var found = false
        for (i in 0 until old.length()) {
            val pack = old.optJSONObject(i) ?: continue
            val packId = pack.optString("id")
            if (packId == id) {
                if (pack.optString("version") == version) {
                    pack.put("enabled", true)
                    pack.put("entry", "bin/$id")
                    pack.put("manifest_providers", manifestProviders)
                    found = true
                } else {
                    continue // 丢掉旧版本条目
                }
            }
            packs.put(pack)
        }
        if (!found) {
            packs.put(
                JSONObject()
                    .put("id", id)
                    .put("version", version)
                    .put("enabled", true)
                    .put("providers", JSONObject())
                    .put("entry", "bin/$id")
                    .put("sha256", "")
                    .put("signed", false)
                    .put("installed_at", System.currentTimeMillis())
                    .put("manifest_providers", manifestProviders),
            )
        }
        root.put("packs", packs)
        registryFile.parentFile?.mkdirs()
        val atomic = android.util.AtomicFile(registryFile)
        val stream = atomic.startWrite()
        try {
            stream.write(root.toString().toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
        } catch (error: Exception) {
            atomic.failWrite(stream)
            throw error
        }
    }

    private fun copyAssetTree(context: Context, assetPath: String, target: File) {
        val children = context.assets.list(assetPath)
        if (children == null || children.isEmpty()) {
            target.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            return
        }
        target.mkdirs()
        children.forEach { child ->
            copyAssetTree(context, "$assetPath/$child", File(target, child))
        }
    }
}
