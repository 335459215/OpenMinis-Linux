package com.openminis.app.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [T-client-disguise-app-level] App 级伪装配置的契约测试。
 *
 * 内存契约通过 [ClientDisguisePrefs.setCacheForTest] 驱动真实读取路径；启动迁移
 * 和写入边界使用 Robolectric 的真实 SharedPreferences，并在重启预热后再断言。
 *
 * 重点覆盖三条用户可见的规则：
 *   1. 总开关关掉时，任何渠道都不伪装（哪怕绑定还在）。
 *   2. 一个渠道只能绑一个客户端（互斥），改绑即覆盖。
 *   3. 解绑后该渠道恢复不伪装。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ClientDisguisePrefsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs
        get() = context.getSharedPreferences("minis_client_disguise_prefs", Context.MODE_PRIVATE)

    @Before
    fun reset() {
        prefs.edit().clear().commit()
        ClientDisguisePrefs.prime(context)
    }

    @After
    fun cleanup() = reset()

    @Test
    fun `master switch off disables every channel even when bound`() {
        ClientDisguisePrefs.setCacheForTest(
            enabled = false,
            clients = setOf("codex-cli"),
            bindings = mapOf("ch-1" to "codex-cli"),
        )
        // 请求层的唯一入口必须返回 null
        assertNull(ClientDisguisePrefs.clientForChannel("ch-1"))
        // 但原始绑定要保留，UI 才能在重新打开总开关后恢复勾选状态
        assertEquals("codex-cli", ClientDisguisePrefs.rawBindingForChannel("ch-1"))
    }

    @Test
    fun `master switch on exposes the binding`() {
        ClientDisguisePrefs.setCacheForTest(
            enabled = true,
            clients = setOf("codex-cli"),
            bindings = mapOf("ch-1" to "codex-cli"),
        )
        assertEquals("codex-cli", ClientDisguisePrefs.clientForChannel("ch-1"))
        // 没绑的渠道保持 null
        assertNull(ClientDisguisePrefs.clientForChannel("ch-2"))
    }

    @Test
    fun `one channel binds to exactly one client`() {
        ClientDisguisePrefs.setCacheForTest(
            enabled = true,
            clients = setOf("codex-cli"),
            bindings = mapOf("ch-1" to "codex-cli"),
        )
        // map 的 key 是 channelId，互斥在数据结构层就成立
        val bindings = ClientDisguisePrefs.bindings()
        assertEquals(1, bindings.values.count { it == "codex-cli" })
        // 同一渠道不可能同时出现在两个客户端名下；旧的 codex-desktop 归并到 codex-cli
        assertEquals(listOf("ch-1"), ClientDisguisePrefs.channelsForClient("codex-cli"))
        assertEquals(listOf("ch-1"), ClientDisguisePrefs.channelsForClient("codex-desktop"))
    }

    @Test
    fun `one client can own multiple channels`() {
        ClientDisguisePrefs.setCacheForTest(
            enabled = true,
            clients = setOf("codex-cli"),
            bindings = mapOf("ch-1" to "codex-cli", "ch-2" to "codex-cli", "ch-3" to "codex-desktop"),
        )
        // codex-desktop 归并到 codex-cli 后，三个渠道都在 codex-cli 名下
        assertEquals(setOf("ch-1", "ch-2", "ch-3"), ClientDisguisePrefs.channelsForClient("codex-cli").toSet())
        assertEquals(setOf("ch-1", "ch-2", "ch-3"), ClientDisguisePrefs.channelsForClient("codex-desktop").toSet())
    }

    @Test
    fun `enabled clients is a set that survives read-back`() {
        ClientDisguisePrefs.setCacheForTest(
            enabled = true,
            clients = setOf("codex-cli", "claude-code"),
        )
        assertEquals(setOf("codex-cli", "claude-code"), ClientDisguisePrefs.enabledClients())
    }

    @Test
    fun `unknown channel has no binding`() {
        ClientDisguisePrefs.setCacheForTest(enabled = true)
        assertNull(ClientDisguisePrefs.clientForChannel("nope"))
        assertNull(ClientDisguisePrefs.rawBindingForChannel("nope"))
        assertTrue(ClientDisguisePrefs.bindings().isEmpty())
    }

    @Test
    fun `prime merges legacy CLI and removes retired identities without losing valid bindings`() {
        prefs.edit()
            .putBoolean("disguiseEnabled", true)
            .putStringSet(
                "enabledClients",
                setOf("codex-cli", "codex-cli-rs", "codex-desktop", "claude-code", "opencode", "unknown"),
            )
            .putString(
                "channelBindings",
                "legacy=codex-cli-rs\ncli=codex-cli\ndesktop=codex-desktop\nclaude=claude-code\n" +
                    "retired=opencode\nunknown=unknown\nmalformed\n=codex-cli\nempty=",
            )
            .putString("unrelated", "keep-me")
            .commit()

        ClientDisguisePrefs.prime(context)

        val expected = mapOf(
            "legacy" to "codex-cli",
            "cli" to "codex-cli",
            "desktop" to "codex-cli",
            "claude" to "claude-code",
        )
        assertEquals(setOf("codex-cli", "claude-code"), ClientDisguisePrefs.enabledClients())
        assertEquals(expected, ClientDisguisePrefs.bindings())
        assertEquals("codex-cli", ClientDisguisePrefs.clientForChannel("legacy"))
        assertEquals(setOf("legacy", "cli", "desktop"), ClientDisguisePrefs.channelsForClient("codex-cli").toSet())
        assertNull(ClientDisguisePrefs.clientForChannel("retired"))
        assertNull(ClientDisguisePrefs.rawBindingForChannel("retired"))
        assertTrue(ClientDisguisePrefs.channelsForClient("opencode").isEmpty())
        assertNull(ClientDisguisePrefs.clientForChannel("unknown"))
        assertEquals(ClientDisguisePrefs.enabledClients(), prefs.getStringSet("enabledClients", emptySet()))
        val migratedBindings = prefs.getString("channelBindings", null)
        assertEquals("legacy=codex-cli\ncli=codex-cli\ndesktop=codex-cli\nclaude=claude-code", migratedBindings)
        assertEquals("keep-me", prefs.getString("unrelated", null))
        assertTrue(prefs.getBoolean("disguiseEnabled", false))

        // 再次启动不得让移除的身份复活，也不得重复改变已经归并的配置。
        ClientDisguisePrefs.setCacheForTest(enabled = false)
        ClientDisguisePrefs.prime(context)
        assertEquals(expected, ClientDisguisePrefs.bindings())
        assertEquals(migratedBindings, prefs.getString("channelBindings", null))
        assertEquals("codex-cli", ClientDisguisePrefs.clientForChannel("legacy"))
    }

    @Test
    fun `prime migrates while master is off and preserves unselected valid channel bindings`() {
        prefs.edit()
            .putBoolean("disguiseEnabled", false)
            .putStringSet("enabledClients", setOf("codex-cli-rs", "opencode"))
            .putString("channelBindings", "legacy=codex-cli-rs\nretired=opencode\nclaude=claude-code")
            .commit()

        ClientDisguisePrefs.prime(context)

        assertFalse(ClientDisguisePrefs.isEnabled())
        assertEquals(setOf("codex-cli"), ClientDisguisePrefs.enabledClients())
        assertEquals(mapOf("legacy" to "codex-cli", "claude" to "claude-code"), ClientDisguisePrefs.bindings())
        assertNull(ClientDisguisePrefs.clientForChannel("legacy"))
        assertNull(ClientDisguisePrefs.rawBindingForChannel("retired"))
        assertEquals("legacy=codex-cli\nclaude=claude-code", prefs.getString("channelBindings", null))
        ClientDisguisePrefs.setEnabled(context, true)
        assertEquals("codex-cli", ClientDisguisePrefs.clientForChannel("legacy"))
        assertEquals("claude-code", ClientDisguisePrefs.clientForChannel("claude"))
    }

    @Test
    fun `public writes canonicalize legacy CLI and cannot restore removed identities`() {
        ClientDisguisePrefs.setEnabled(context, true)
        ClientDisguisePrefs.setEnabledClients(context, setOf("codex-cli-rs", "claude-code", "opencode", "unknown"))
        assertEquals(setOf("codex-cli", "claude-code"), ClientDisguisePrefs.enabledClients())
        ClientDisguisePrefs.toggleClient(context, "codex-cli-rs", false)
        assertEquals(setOf("claude-code"), ClientDisguisePrefs.enabledClients())
        ClientDisguisePrefs.toggleClient(context, "codex-cli-rs", true)
        ClientDisguisePrefs.toggleClient(context, "opencode", true)
        ClientDisguisePrefs.toggleClient(context, "unknown", true)
        assertEquals(setOf("codex-cli", "claude-code"), ClientDisguisePrefs.enabledClients())

        ClientDisguisePrefs.bindChannel(context, "legacy", "codex-cli-rs")
        ClientDisguisePrefs.bindChannel(context, "desktop", "codex-desktop")
        ClientDisguisePrefs.bindChannel(context, "claude", "claude-code")
        ClientDisguisePrefs.bindChannel(context, "retired", "opencode")
        ClientDisguisePrefs.toggleChannelBinding(context, "unknown", "unknown")
        // 非法客户端不能覆盖或删除其他有效客户端已有的渠道绑定。
        ClientDisguisePrefs.bindChannel(context, "desktop", "opencode")
        ClientDisguisePrefs.toggleChannelBinding(context, "claude", "opencode")
        val expected = mapOf("legacy" to "codex-cli", "desktop" to "codex-cli", "claude" to "claude-code")
        assertEquals(expected, ClientDisguisePrefs.bindings())
        assertNull(ClientDisguisePrefs.rawBindingForChannel("retired"))
        assertNull(ClientDisguisePrefs.rawBindingForChannel("unknown"))

        ClientDisguisePrefs.prime(context)
        assertEquals(setOf("codex-cli", "claude-code"), ClientDisguisePrefs.enabledClients())
        assertEquals(expected, ClientDisguisePrefs.bindings())
        assertEquals("codex-cli", ClientDisguisePrefs.clientForChannel("legacy"))
        ClientDisguisePrefs.toggleChannelBinding(context, "legacy", "codex-cli-rs")
        assertNull(ClientDisguisePrefs.rawBindingForChannel("legacy"))
        ClientDisguisePrefs.toggleChannelBinding(context, "legacy", "codex-cli-rs")
        assertEquals("codex-cli", ClientDisguisePrefs.rawBindingForChannel("legacy"))
    }

    @Test
    fun `pruning canonicalizes legacy live client ids without discarding surviving channels`() {
        ClientDisguisePrefs.bindChannel(context, "legacy", "codex-cli-rs")
        ClientDisguisePrefs.bindChannel(context, "desktop", "codex-desktop")
        ClientDisguisePrefs.bindChannel(context, "claude", "claude-code")
        ClientDisguisePrefs.bindChannel(context, "deleted-channel", "codex-cli")
        ClientDisguisePrefs.prune(
            context,
            liveChannelIds = setOf("legacy", "desktop", "claude"),
            liveClientIds = setOf("codex-cli-rs", "codex-desktop", "claude-code", "opencode"),
        )
        val expected = mapOf("legacy" to "codex-cli", "desktop" to "codex-cli", "claude" to "claude-code")
        assertEquals(expected, ClientDisguisePrefs.bindings())
        ClientDisguisePrefs.prime(context)
        assertEquals(expected, ClientDisguisePrefs.bindings())
    }
}
