# Runtime and Glass Rebuild Implementation Plan

> **For agentic workers:** Use `superpowers:subagent-driven-development` for the independent task groups below. Track each deliverable and review before integration.

**Goal:** 修复请求/工具/A2A 的执行契约，并将全部原生页面接入真实磨砂与透明玻璃系统。

**Architecture:** 执行状态通过不可变请求归属与原子租约传递。A2A 生命周期、MCP 传输、共享玻璃宿主分组并发，网络与文件 IO 不进入全局临界区。根协调者审阅公共边界、整合和验证。

**Tech Stack:** Kotlin 2.1、Compose BOM 2025.09.00、Coroutines 1.9、Room、现有 MCP STDIO/HTTP、Android API 26+。

**Spec:** `docs/superpowers/specs/2026-11-20-runtime-glass-rebuild.md`

## Global Constraints

- 保持现有模型中继的服务商、URL、模型、凭据；不发起官方账号登录，不读取或输出凭据。
- `main` 继续作为上游同步分支；本工作在开发支路完成。
- 最低 Android API 26；真实背景模糊至少 API 31，旧系统及降低透明度模式用可读的半透明材质回退。
- 同一功能只保留一个主实现；新增依赖先核实已有能力和版本兼容性。
- 不通过清空用户库、重置管理员或替换服务商 ID 完成迁移。
- 文案与图标紧凑但触摸目标不少于 48dp；说明统一放在问号气泡，外部点击和返回关闭。

## 执行与审阅记录

- [x] 只读三路审查：运行时/数据、路由/凭据、全页面视觉。
- [x] 编写架构规格与任务边界。
- [x] 三位审查者核对本计划，无阻断；补入 HTTP/McpJsonRpc、正确源码路径、无环 backdrop 和幂等租约说明后施工。
- [ ] 每组行为测试与编译通过后，由另一组审查改动。
- [ ] 根整合全量回归、设备验证与性能证据。

### Task 1: 请求归属与网关执行（路由组）

**Files:** `gateway/router/Router.kt`、新建租约类型；`gateway/GatewayProvider.kt`；`data/GroupRoutingState.kt`；`data/repository/ProviderConfigStore.kt`；`ui/chat/ChatViewModelSendExt.kt`、`ChatViewModelAgentLoopExt.kt`；对应 Router/Gateway/Group/Provider 测试。路径根为 `src/android/app/src/main/java/com/openminis/app/`。

**Interfaces:** 排序可以保留供展示，但实际执行使用一个原子领取接口，结果携带完整 candidate 与请求 stickyKey。所有成功/失败/释放操作接收租约或显式归属，不依赖 last-pick。对旧公开接口保留明确兼容层，禁止生产路径继续用全局书签。

```kotlin
// exact naming may follow existing domain types; these invariants are mandatory
val lease = router.tryAcquire(sessionKey, candidates, tried) ?: throw noRoute()
try {
    execute(lease.candidate)
    router.markSuccess(lease)
} catch (cancelled: CancellationException) {
    throw cancelled
} finally {
    router.release(lease)
}
```

- [ ] 先新增可重复的反例：两个会话交错 plan/完成；多线程抢 maxConcurrent=1；取消不罚账号；首输出前可切换、输出后不切换；首选 key 缺失；重排 key 后失败仍记原凭据；B 实际执行不能冷却用户选中的 A；配额只跨窗补一次。
- [ ] 将旧“partial-a + full-b”测试改成只保留 partial-a 且异常显式结束；Started/Usage 与文本/推理/ToolUse 分别覆盖。
- [ ] 实现原子租约、一次性归还、显式完成归属、窗口推进与并发保护；锁内仅做内存状态。
- [ ] 消费渠道头并验证大小写合并策略；不允许 caller 头误用另一个账号的 Authorization。
- [ ] 运行 RouterTest/GatewayProviderTest/GroupRoutingStateFixTest 与新增凭据归属测试；检查旧接口所有生产调用点。
- [ ] 单独记录结果并提交路由组改动，不混入 UI。

### Task 2: MCP 取消、截止时间与并发（运行时组）

**Files:** `tools/McpNativeTool.kt`、`mcp/client/McpNativeBridge.kt`、`McpStdioClient.kt`、`McpRequestBook.kt`、`McpStdioCap.kt`、`McpJsonRpc.kt`、`McpHttpClient.kt`，以及对应 `src/test/.../mcp/client/` 测试；工具依赖调度另审 `tools/ToolCallLanes.kt` 与调用点。

**Interfaces:** 保留现有 blocking call 供兼容，新增可挂接 coroutine cancellation 的 suspend 边界；请求拥有 abort handle、进度事件与绝对截止时间。进程许可在 spawn 生效并在退出/初始化失败/close 归还。

```kotlin
suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { abortHandle.abort() }
    // complete only if active; timeout/close must not wait for the writer monitor
}
```

- [ ] 写行为测试：取消挂起工具能通知服务器并释放 lane；无进度/持续进度都受绝对上限；OutputStream 永久背压时 timeout 与 close 均在边界内完成；多服务器同时首次初始化不超 cap。
- [ ] 接通产品路径的取消/进度；修复生命周期锁和写锁耦合，出站队列设容量与可观察拒绝，不使用无限线程回避阻塞。
- [ ] 按真实 spawn 管理许可，所有失败与退出路径归还；保留已有 framing/初始化握手测试。
- [ ] 审查只读/写 barrier 调度：先前读必须在写前完成，写后的读等待写；保留有界只读并发与取消传播。
- [ ] 执行 MCP、ToolCallLanes、ToolCallPreflight 与 ToolExecutionLedger 的行为回归，记录取消延迟实测。

### Task 3: Agent2API 生命周期与目录一致性（根协调者）

**Files:** `a2a/A2aGateway.kt`、`A2aKeepAliveService.kt`、`A2aProviderBridge.kt`、A2A Activity 的命令调用；`gateway/store/GatewayDao.kt`、`GatewayRepository.kt`；`MinisApp.kt`。UI 组改 Activity 外观时不得覆盖生命周期改动。

**Interfaces:** start/stop 的用户意图、进程存活与 HTTP Ready 分离。`stop()` 不等待启动锁；慢停止走 IO。健康带新鲜度。目录变更合并通知；渠道聚合删除通过 Room 事务提交后清理对应加密 key，数据库不存明文 key。

```text
stop intent → invalidate start generation → return to Main
             → IO destroys owned process → Stopped
Ready generation → single-flight model sync → publish only current generation
```

- [ ] 先覆盖启动中停止、迟到启动不能复活、活进程健康失败不重复 spawn、重启保持 panelAdmin、固定 provider ID/连接不变、并发同步合并。
- [ ] 去除启动时删管理员/隐藏错误记录；锁只用于状态切换，部署/探活/进程 IO 在外；对部署错误显式返回状态。
- [ ] 让 bridge 保留最后可用模型，合并重复自动同步，手动刷新可等待真实结果；不把只存活的进程当 Ready。
- [ ] 新增 DAO 事务聚合读取和删除，捕获删除账号集合；账号/密钥写入也触发目录代次；应用层 debounce/single-flight 刷新。
- [ ] 测试实际 Room 删除与 fake key-store 行为，保证其他渠道的数据不受影响；验证停止命令不阻塞主线程。

### Task 4: 真实玻璃宿主与全部页面迁移（视觉组）

**Files:** 新建 `ui/glass/` 语义材质/宿主/Surface；修改 `ui/theme/Theme.kt`、`ChatColors.kt`、`ui/components/MinisSurface.kt`、`MinisCenterTopBar.kt`、`MinisMenu.kt`、`PickerSheetShell.kt`、`ui/navigation/HomeNavigationScaffold.kt`、`ui/settings/SettingsComponents.kt`、`ui/chat/StandardChatSheet.kt`。登记并迁移所有绕过 Scaffold 页面、Dialog/Sheet 与 `a2a/*Activity.kt` 外壳。

**Interfaces:** `GlassHost` 发布唯一 backdrop；`GlassSurface(role, shape, content)` 捕获背景并独立绘制前景；页面不直接调用 renderEffect/blur。若新增 Haze，只选与现有编译链兼容的一个版本。不得通过修改文字 alpha 冒充材质。

```kotlin
GlassHost {
    GlassSurface(role = GlassRole.Frosted) { /* sharp foreground */ }
    GlassSurface(role = GlassRole.Clear) { /* floating controls */ }
}
```

- [ ] 核实依赖兼容性与一处真实渲染样例，再迁移公共宿主；API26–30/降低透明度走同一语义令牌的回退。
- [ ] 建立全路由/Activity/弹层 CSV 清单：source、host、material、migration、rendered-check；未知和未测不能记 pass。
- [ ] 统一背景、卡片、顶栏、底部浮动导航、菜单、问号气泡和 Sheet；禁止各行独立实时模糊。
- [ ] 迁移聊天/会话/设置/模型Gateway/任务/文件终端/浏览器/A2A；清除不必要的静态说明，保留必要状态与危险提示。
- [ ] 验证浅深色、字体放大、键盘/返回/外部关闭、TalkBack、分屏；记录真实 API35 截图与 API26 回退，不将 UI-only APK 视作本机服务验证。
- [ ] 对比流式聊天滚动帧耗时与内存，明确 blur 层数量及降低透明度行为。

### Task 5: 交叉审阅、整合与验证（全组）

- [ ] 路由组审 MCP/A2A，运行时组审路由，根审玻璃覆盖与设备结果；每组修复可复现问题后复核。
- [ ] 先运行廉价静态门禁，再集中执行一次 Gradle 编译与相关 JVM 行为测试；新失败才重复对应检查。
- [ ] 检查真实工具输入输出、取消和副作用不确定性；日志只含请求/尝试/工具 ID 与脱敏错误分类。
- [ ] 执行 UI instrumentation、真实 APK 构建和设备适用的 A2A 集成；无法实测的项目逐项留明边界。
- [ ] 写 `docs/verification/runtime-glass-2026-11-20.md`，列出执行命令、计数、截图/性能数据与未验收项，更新本计划状态。

## 计划自查

规格中的性能、稳定性、工具准确性、A2A、智能路由、全页面材质均有任务映射。Task 1 不改数据库写入，Task 2 不改 UI，Task 3 不覆盖 Activity 视觉构建，Task 4 不改业务语义；共享文件由根协调合并。验收依靠行为反例与设备证据，不以源码字符串测试或“编译成功”代替完成。

## 实施裁定

- 2026-11-20：继续用户指定的现有 `dev` 工作副本，保持 `main` 同步用途；复用缓存与既有模拟器，不重建检出。
- 2026-11-20：Activity/Compose sheet 是展示入口。架构检查明确列出 A2A 三个 Activity 与 WebApp 两个展示文件，仍禁止其 Gateway/Bridge/Service/Repository 同包兄弟依赖 UI；不提高文件或导入债务上限。
- 2026-11-20：渠道 key 删除以仅含 account ID 的加密偏好清理日志恢复，避免 Room 与加密存储无法跨库事务时留下永久孤儿；不修改数据库 schema。
- 2026-11-20：spawn 仅合并相邻分发调用，不能把后面的分发提前到中间写操作之前；独立读取保持有限并发。
