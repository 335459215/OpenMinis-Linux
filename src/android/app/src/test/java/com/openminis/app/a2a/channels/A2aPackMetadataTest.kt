package com.openminis.app.a2a.channels

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class A2aPackMetadataTest {
    @get:Rule val temp = TemporaryFolder()
    private fun installed(hookPath: String = "native-login.json"): Pair<File, File> {
        val plugins = temp.newFolder("plugins")
        File(plugins, "plugins.json").writeText("""{"packs":[{"id":"pack","version":"2.0.0"}]}""")
        val version = File(plugins, "pack/2.0.0").apply { mkdirs() }
        File(version, "pack.json").writeText(JSONObject().put("id", "pack").put("version", "2.0.0")
            .put("hostHooks", JSONObject().put("android", hookPath)).toString())
        return plugins to version
    }

    @Test fun `installed version owns its own declared host hook schema`() {
        val (plugins, directory) = installed("android/host-hooks.json")
        File(directory, "android").mkdirs()
        File(directory, "android/host-hooks.json").writeText("""{"sourceCommit":"${"b".repeat(40)}","channels":{"channel":{"sourcePath":"module/login.rs","official":{"allowedHosts":["official.example"]}}}}""")
        val metadata = readInstalledPackMetadata(plugins).getValue("pack")
        assertEquals("2.0.0", metadata.version)
        assertEquals(setOf("channel"), metadata.adapters.keys)
        assertTrue(metadata.hooksDeclared)
    }

    @Test fun `hook cannot escape its version directory to another module`() {
        val (plugins, _) = installed("../other/native-login.json")
        val metadata = readInstalledPackMetadata(plugins).getValue("pack")
        assertTrue(metadata.hooksDeclared)
        assertTrue(metadata.adapters.isEmpty())
        listOf("../outside", "/absolute", "C:/outside", "x\\outside", "x/./y").forEach {
            assertTrue(runCatching { resolvePackFile(plugins, it) }.isFailure)
        }
    }

    @Test fun `oversized or malformed host hooks disable only that packs login adapter`() {
        val (plugins, directory) = installed()
        File(directory, "native-login.json").writeText(" ".repeat(256 * 1024 + 1))
        assertTrue(readInstalledPackMetadata(plugins).getValue("pack").adapters.isEmpty())
        File(directory, "native-login.json").writeText("{broken")
        assertTrue(readInstalledPackMetadata(plugins).getValue("pack").adapters.isEmpty())
    }
}
