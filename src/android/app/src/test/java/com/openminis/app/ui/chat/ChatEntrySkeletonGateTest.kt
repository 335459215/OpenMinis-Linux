package com.openminis.app.ui.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [T-android-coldopen-skeleton] The skeleton may only occupy the viewport while
 * nothing else does. Each case below is a way the old blank pane was correct and
 * a naive "show while loading" would have been wrong.
 */
class ChatEntrySkeletonGateTest {

    @Test
    fun `cold entry before the first paint shows the skeleton`() {
        assertTrue(
            showEntrySkeleton(
                sessionLoaded = false,
                paintedRows = 0,
                isDraft = false,
                compacting = false,
            ),
        )
    }

    @Test
    fun `first painted row wins over the not-yet-finished restore`() {
        // The paint publish now precedes the digest walk, so the list is real
        // while sessionLoaded is still false — the skeleton must yield.
        assertFalse(
            showEntrySkeleton(
                sessionLoaded = false,
                paintedRows = 12,
                isDraft = false,
                compacting = false,
            ),
        )
    }

    @Test
    fun `finished restore on a genuinely empty session keeps its own empty state`() {
        assertFalse(
            showEntrySkeleton(
                sessionLoaded = true,
                paintedRows = 0,
                isDraft = false,
                compacting = false,
            ),
        )
    }

    @Test
    fun `draft never flashes a skeleton`() {
        assertFalse(
            showEntrySkeleton(
                sessionLoaded = false,
                paintedRows = 0,
                isDraft = true,
                compacting = false,
            ),
        )
    }

    @Test
    fun `compaction indicator owns the explanation while it runs`() {
        assertFalse(
            showEntrySkeleton(
                sessionLoaded = false,
                paintedRows = 0,
                isDraft = false,
                compacting = true,
            ),
        )
    }
}
