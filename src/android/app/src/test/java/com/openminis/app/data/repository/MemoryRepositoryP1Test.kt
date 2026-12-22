package com.openminis.app.data.repository

import com.openminis.app.util.IsoTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * JVM-only P1 regression locks for [MemoryRepository]. No Android framework,
 * no Robolectric: every fixture is a throwaway temp dir removed in `finally`.
 *
 * Covered behaviours:
 *  - [T-memory-write-dedupe] identical entry bodies are skipped (whole-body
 *    equality, trim-compared) while mere containment still writes.
 *  - [T-memory-edit-cap] `replaceEntryBody` enforces the same 8 KB UTF-8
 *    per-entry ceiling as `writeMemory`.
 *  - [T-prompt-cache-fastpath] `fileFingerprint` stat memo is stable for an
 *    untouched file, invalidates after a rewrite, and never trusts a stat
 *    captured inside the 2 s grace window (see MemoryFingerprintTest for the
 *    forced-same-mtime guard this must not conflict with).
 */
class MemoryRepositoryP1Test {

    // -- helpers ------------------------------------------------------------

    private fun withTempDir(prefix: String, block: (File) -> Unit) {
        val dir = Files.createTempDirectory(prefix).toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun todayFile(dir: File): File = File(dir, "${IsoTime.formatLocalDate()}.md")

    /** Pull the `YYYY-MM-DD:hash16` token out of a writeMemory reply. */
    private fun captureRevision(reply: String): String =
        Regex("revision (\\d{4}-\\d{2}-\\d{2}:[0-9a-f]{16})").find(reply)
            ?.groupValues?.get(1)
            ?: error("no revision token in writeMemory reply: $reply")

    /** Count canonical entry markers (`<!-- YYYY-MM-DD HH:mm:ss -->` at line start). */
    private fun entryMarkerCount(text: String): Int =
        Regex("(?m)^<!-- \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2} -->\\s*$").findAll(text).count()

    // -- [T-memory-write-dedupe] --------------------------------------------

    @Test
    fun `repeated identical entry is skipped with a duplicate message and file untouched`() {
        // [T-memory-write-dedupe] A re-issued memory_write of the same body used
        // to append a second copy, burning a 30-slot daily budget and doubling
        // recall noise. Second write must short-circuit BEFORE touching disk.
        withTempDir("mem-p1-dedupe-identical") { dir ->
            val repo = MemoryRepository(dir)
            val day = IsoTime.formatLocalDate()
            val body = "identical body must not be appended twice"

            val first = repo.writeMemory(body, MemoryRevision.emptyLogToken(day))
            assertTrue("first write must land, got: $first", first.startsWith("Memory saved to $day.md"))
            val token = captureRevision(first)

            val file = todayFile(dir)
            val before = file.readText()

            val second = repo.writeMemory(body, token)
            assertTrue(
                "duplicate reply must start with 'Memory saved already', got: $second",
                second.startsWith("Memory saved already"),
            )
            assertTrue("names the skip, got: $second", second.contains("duplicate skipped"))
            assertTrue("carries a revision token, got: $second", second.contains("revision "))
            assertEquals(
                "duplicate reply reports the existing file's revision",
                token,
                captureRevision(second),
            )

            assertEquals("file content must be byte-identical after a skip", before, file.readText())
            assertEquals("exactly one entry on disk", 1, entryMarkerCount(file.readText()))
        }
    }

    @Test
    fun `duplicate detection compares trimmed bodies`() {
        // [T-memory-write-dedupe] Bodies are compared after trim(), so a padded
        // re-write of the same text is still a duplicate.
        withTempDir("mem-p1-dedupe-trim") { dir ->
            val repo = MemoryRepository(dir)
            val day = IsoTime.formatLocalDate()

            val first = repo.writeMemory("  padded body  ", MemoryRevision.emptyLogToken(day))
            assertTrue("first write must land, got: $first", first.startsWith("Memory saved"))
            val token = captureRevision(first)

            val before = todayFile(dir).readText()
            val second = repo.writeMemory("padded body", token)
            assertTrue(
                "trim-equal body must be treated as duplicate, got: $second",
                second.startsWith("Memory saved already") && second.contains("duplicate skipped"),
            )
            assertEquals("no second entry written", before, todayFile(dir).readText())
        }
    }

    @Test
    fun `containment is not duplicate - superset and substring bodies both write`() {
        // [T-memory-write-dedupe] Whole-body equality, not a substring probe:
        //  - new body = existing body + extra tail  -> must write
        //  - new body = proper substring of an existing body -> must write
        // A naive `existing.contains(new)` / `new.contains(existing)` check
        // would wrongly swallow both writes.
        withTempDir("mem-p1-dedupe-containment") { dir ->
            val repo = MemoryRepository(dir)
            val day = IsoTime.formatLocalDate()
            val file = todayFile(dir)

            val first = repo.writeMemory("alpha body", MemoryRevision.emptyLogToken(day))
            assertTrue("first write must land, got: $first", first.startsWith("Memory saved"))
            val token1 = captureRevision(first)

            val superset = repo.writeMemory("alpha body plus more", token1)
            assertTrue(
                "superset of an existing body is NOT a duplicate, got: $superset",
                superset.startsWith("Memory saved to $day.md"),
            )
            val token2 = captureRevision(superset)

            val substring = repo.writeMemory("alpha", token2)
            assertTrue(
                "proper substring of existing bodies is NOT a duplicate, got: $substring",
                substring.startsWith("Memory saved to $day.md"),
            )

            val after = file.readText()
            assertEquals("all three distinct entries were written", 3, entryMarkerCount(after))
            assertTrue(after.contains("alpha body plus more"))
            assertTrue("substring entry landed as its own entry", after.contains("alpha\n\n"))
        }
    }

    // -- [T-memory-edit-cap] ------------------------------------------------

    @Test
    fun `replaceEntryBody over 8 KB is rejected with IOError and leaves the file unchanged`() {
        // [T-memory-edit-cap] An edit could otherwise grow an entry past the
        // same MAX_ENTRY_BYTES (8 KB UTF-8) ceiling that writeMemory enforces.
        withTempDir("mem-p1-edit-cap") { dir ->
            val repo = MemoryRepository(dir)
            val day = IsoTime.formatLocalDate()
            val oldBody = "ordinary entry to edit"

            val written = repo.writeMemory(oldBody, MemoryRevision.emptyLogToken(day))
            assertTrue("seed write must land, got: $written", written.startsWith("Memory saved"))

            val file = todayFile(dir)
            val before = file.readText()

            // 8193 ASCII bytes > 8192 ceiling.
            val oversized = "x".repeat(8193)
            assertEquals(8193, oversized.toByteArray(Charsets.UTF_8).size)
            val result = repo.replaceEntryBody(oldBody, oversized)
            assertTrue(
                "expected IOError for an oversized edit, got: $result",
                result is MemoryRepository.EntryMutationResult.IOError,
            )
            val message = (result as MemoryRepository.EntryMutationResult.IOError).message
            assertTrue("message names the ceiling, got: $message", message.contains("上限"))
            assertTrue("message names over-length, got: $message", message.contains("过长"))

            assertEquals("rejected edit must not touch the file", before, file.readText())
            assertEquals(1, entryMarkerCount(file.readText()))
        }
    }

    @Test
    fun `replaceEntryBody caps by UTF-8 BYTES not characters`() {
        // [T-memory-edit-cap] 2731 CJK chars = 8193 UTF-8 bytes but only 2731
        // chars: a char-count cap would let this through. Byte cap must reject.
        withTempDir("mem-p1-edit-cap-utf8") { dir ->
            val repo = MemoryRepository(dir)
            val day = IsoTime.formatLocalDate()
            val oldBody = "cjk ceiling probe"

            val written = repo.writeMemory(oldBody, MemoryRevision.emptyLogToken(day))
            assertTrue("seed write must land, got: $written", written.startsWith("Memory saved"))

            val before = todayFile(dir).readText()
            val multibyte = "记".repeat(2731)
            assertEquals(2731, multibyte.length)
            assertEquals(8193, multibyte.toByteArray(Charsets.UTF_8).size)

            val result = repo.replaceEntryBody(oldBody, multibyte)
            assertTrue(
                "8193 UTF-8 bytes must exceed the cap even though chars = 2731, got: $result",
                result is MemoryRepository.EntryMutationResult.IOError,
            )
            assertEquals("file must stay untouched", before, todayFile(dir).readText())
        }
    }

    @Test
    fun `replaceEntryBody at exactly 8192 bytes succeeds`() {
        // [T-memory-edit-cap] Positive boundary: the guard is `> MAX_ENTRY_BYTES`,
        // so exactly 8192 UTF-8 bytes must still be allowed and applied.
        withTempDir("mem-p1-edit-cap-boundary") { dir ->
            val repo = MemoryRepository(dir)
            val day = IsoTime.formatLocalDate()
            val oldBody = "entry that will be replaced"

            val written = repo.writeMemory(oldBody, MemoryRevision.emptyLogToken(day))
            assertTrue("seed write must land, got: $written", written.startsWith("Memory saved"))

            val atCap = "y".repeat(8192)
            assertEquals(8192, atCap.toByteArray(Charsets.UTF_8).size)

            val result = repo.replaceEntryBody(oldBody, atCap)
            assertTrue(
                "8192 bytes is at the ceiling and must succeed, got: $result",
                result is MemoryRepository.EntryMutationResult.Success,
            )
            assertEquals(
                "success reports today's date file",
                day,
                (result as MemoryRepository.EntryMutationResult.Success).dateStr,
            )

            val after = todayFile(dir).readText()
            assertTrue("new body is on disk", after.contains(atCap))
            assertTrue("old body was replaced", !after.contains(oldBody))
            assertEquals("still one entry", 1, entryMarkerCount(after))
        }
    }

    // -- [T-prompt-cache-fastpath] ------------------------------------------

    @Test
    fun `fileFingerprint is stable across repeated calls and changes after a rewrite`() {
        // [T-prompt-cache-fastpath] The memoised stat fast path must return the
        // same fingerprint for an unchanged file (two consecutive calls on one
        // repo instance), and a rewrite (length or mtime change) must yield a
        // different fingerprint so the prompt-fragment cache invalidates.
        withTempDir("mem-p1-fp-stable") { dir ->
            val repo = MemoryRepository(dir)
            val file = File(dir, MemoryRepository.GLOBAL_FILE)
            file.writeText("first content")

            val fp1 = repo.fileFingerprint(file)
            assertNotNull("existing file must have a fingerprint", fp1)
            val fp2 = repo.fileFingerprint(file)
            assertEquals("unchanged file keeps the same fingerprint", fp1, fp2)

            file.writeText("second content with a different length")
            val fp3 = repo.fileFingerprint(file)
            assertNotNull("rewritten file must still have a fingerprint", fp3)
            assertNotEquals("a rewrite must change the fingerprint", fp1, fp3)
            assertEquals("the new fingerprint is stable too", fp3, repo.fileFingerprint(file))
        }
    }

    @Test
    fun `fileFingerprint rehashes a just-written file despite identical stat`() {
        // [T-prompt-cache-fastpath] The fast path trusts a memoised digest only
        // when `mtime + STAT_TRUST_GRACE_MS <= capturedAt` (2 s). A file written
        // and immediately rewritten with the same length (and, best-effort, the
        // same mtime via setLastModified) must still be re-hashed — the grace
        // window is what protects the same-stat rewrite guard. MemoryFingerprintTest
        // covers the forced-same-mtime case as well; this only asserts the two
        // behaviours do not conflict.
        withTempDir("mem-p1-fp-grace") { dir ->
            val repo = MemoryRepository(dir)
            val file = File(dir, MemoryRepository.GLOBAL_FILE)
            file.writeText("aaa")
            val fp1 = repo.fileFingerprint(file)
            assertNotNull(fp1)

            val stamp = file.lastModified()
            file.writeText("bbb")
            // Best-effort same mtime; if the FS refuses, the stat changes and
            // the fingerprint still must differ — both paths are valid.
            file.setLastModified(stamp)

            val fp2 = repo.fileFingerprint(file)
            assertNotEquals(
                "a rewrite inside the stat-trust grace window must invalidate",
                fp1,
                fp2,
            )
        }
    }
}
