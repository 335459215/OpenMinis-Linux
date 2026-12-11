package com.openminis.app.a2a.channels

import java.io.ByteArrayOutputStream
import java.io.File
import org.json.JSONObject

internal data class A2aPackMetadata(
    val id: String,
    val version: String,
    val manifest: JSONObject,
    val adapters: Map<String, A2aLoginAdapter>,
    val hooksDeclared: Boolean,
)

/** Reads only the registered version. Pack installation/signature verification remains in the runtime. */
internal fun readInstalledPackMetadata(pluginsDir: File): Map<String, A2aPackMetadata> {
    val registry = runCatching { JSONObject(readPackText(resolvePackFile(pluginsDir, "plugins.json"), 512 * 1024)) }.getOrNull()
        ?: return emptyMap()
    return registry.objects("packs").take(128).mapNotNull { entry ->
        runCatching {
            val id = entry.getString("id")
            val version = entry.getString("version")
            require(id.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")))
            require(version.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,127}")))
            val directory = resolvePackFile(pluginsDir, "$id/$version")
            val manifest = JSONObject(readPackText(resolvePackFile(directory, "pack.json"), 256 * 1024))
            require(manifest.getString("id") == id && manifest.getString("version") == version)
            val hookPath = manifest.optJSONObject("hostHooks")?.optString("android")?.takeIf { it.isNotBlank() }
            val adapters = if (hookPath == null) emptyMap() else runCatching {
                parseLoginAdapters(JSONObject(readPackText(resolvePackFile(directory, hookPath), 256 * 1024)))
            }.getOrDefault(emptyMap())
            A2aPackMetadata(id, version, manifest, adapters, hookPath != null)
        }.getOrNull()
    }.associateBy { it.id }
}

/** Both lexical and canonical containment apply, including symlinks and Windows drive paths. */
internal fun resolvePackFile(root: File, relative: String): File {
    require(relative.isNotBlank() && !relative.contains('\\') && !relative.contains(':') && !relative.startsWith('/'))
    require(relative.split('/').none { it.isBlank() || it == "." || it == ".." })
    val canonicalRoot = root.canonicalFile
    val candidate = File(canonicalRoot, relative).canonicalFile
    require(candidate.path.startsWith(canonicalRoot.path + File.separator)) { "Module metadata path escaped its pack" }
    return candidate
}

private fun readPackText(file: File, maxBytes: Int): String {
    require(file.isFile && file.length() <= maxBytes) { "Module metadata is missing or too large" }
    return file.inputStream().use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= maxBytes) { "Module metadata grew beyond its limit" }
            output.write(buffer, 0, count)
        }
        output.toString("UTF-8")
    }
}
