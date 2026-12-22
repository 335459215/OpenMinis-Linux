package com.openminis.app.data.repository

import android.util.Log
import com.openminis.app.tools.AtomicFileWrite
import java.io.File
import java.io.IOException

/**
 * Atomic write: `.tmp` sibling plus rename, with a copy fallback.
 *
 * Memory files are read on every system-prompt build, including while a
 * memory_write or a Settings save is in flight. A plain writeText leaves a
 * window in which a concurrent reader sees a truncated or empty file — and
 * the readers here treat empty as "nothing to inject", so one unlucky turn
 * silently dropped the user's global rules or diary entry. Rename is atomic
 * on every filesystem this app writes to.
 *
 * Delegates to [AtomicFileWrite] (per-path lock, short-write detection, post-write re-read verify);
 * its copy-over covers the old rename-failed writeText fallback, null surfaces as the same IOException.
 *
 * Top-level rather than a member so the companion-object seeding path and the
 * instance save paths share one implementation.
 */
internal fun writeTextAtomic(file: File, content: String) {
    if (AtomicFileWrite.write(file, content, temp = File(file.parentFile, "${file.name}.tmp")) == null) {
        throw IOException("atomic write failed for ${file.name}")
    }
}

/**
 * Read with one retry, warning when both attempts fail.
 *
 * A single failed read used to collapse to "" and then to "no fragment", i.e.
 * the source vanished from the system prompt with no trace in any log — the
 * intermittent "persona / global rules stopped applying" report. The retry
 * absorbs transient IO failures; the warning makes a persistent one visible
 * instead of invisible.
 */
internal fun readTextResilient(file: File, what: String): String? {
    var last: Exception? = null
    for (attempt in 0..1) {
        try {
            return file.readText()
        } catch (e: Exception) {
            last = e
            if (attempt == 0) Thread.sleep(20)
        }
    }
    Log.w("MemoryRepository", "$what: read failed twice for ${file.name}: ${last?.message}")
    return null
}
