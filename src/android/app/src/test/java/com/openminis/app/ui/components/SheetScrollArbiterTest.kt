package com.openminis.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [T-model-picker-scroll-ownership] JVM tests for the picker sheet's
 * nested-scroll arbitration + the Compose connection that feeds it.
 *
 * Regression: Material3 1.3.2's sheet connection unconditionally forwards
 * onPostScroll leftovers to the sheet and flings onPostFling to Hidden, which
 * caused ↓ drag stuck / ↑ scroll dismissing the model picker.
 */
class SheetScrollArbiterTest {

    // ------------------------------------------------------------------
    // SheetScrollArbiter (pure)
    // ------------------------------------------------------------------

    @Test
    fun `upward delta is always consumed`() {
        assertEquals(-12f, SheetScrollArbiter.consume(-12f, canScrollBackward = false), 0f)
        assertEquals(-8f, SheetScrollArbiter.consume(-8f, canScrollBackward = true), 0f)
    }

    @Test
    fun `downward delta is consumed while the list can still scroll back`() {
        assertEquals(30f, SheetScrollArbiter.consume(30f, canScrollBackward = true), 0f)
    }

    @Test
    fun `downward delta at the top is released to the sheet`() {
        assertEquals(0f, SheetScrollArbiter.consume(30f, canScrollBackward = false), 0f)
    }

    @Test
    fun `zero delta is a no-op`() {
        assertEquals(0f, SheetScrollArbiter.consume(0f, canScrollBackward = true), 0f)
        assertEquals(0f, SheetScrollArbiter.consume(0f, canScrollBackward = false), 0f)
    }

    @Test
    fun `post scroll and post fling entries share the same rule`() {
        assertEquals(-5f, SheetScrollArbiter.postScrollConsumed(-5f, true), 0f)
        assertEquals(5f, SheetScrollArbiter.postScrollConsumed(5f, true), 0f)
        assertEquals(0f, SheetScrollArbiter.postScrollConsumed(5f, false), 0f)
        assertEquals(-220f, SheetScrollArbiter.postFlingConsumed(-220f, true), 0f)
        assertEquals(180f, SheetScrollArbiter.postFlingConsumed(180f, true), 0f)
        assertEquals(0f, SheetScrollArbiter.postFlingConsumed(180f, false), 0f)
    }

    // ------------------------------------------------------------------
    // The Compose connection wired onto PickerSheetShell's content Column
    // ------------------------------------------------------------------

    private fun connection(canScrollBackward: () -> Boolean): NestedScrollConnection =
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset = Offset(
                0f,
                SheetScrollArbiter.postScrollConsumed(available.y, canScrollBackward()),
            )
        }

    @Test
    fun `connection swallows upward leftovers and only releases downward when at top`() {
        var atTop = false
        val c = connection { !atTop }

        // list mid-list, scrolling toward the end: the sheet must not see it
        assertEquals(
            Offset(0f, -90f),
            c.onPostScroll(Offset.Zero, Offset.Zero.copy(y = -90f), NestedScrollSource.UserInput),
        )
        // list mid-list, dragging back toward the start: still the list's
        assertEquals(
            Offset(0f, 40f),
            c.onPostScroll(Offset.Zero, Offset(0f, 40f), NestedScrollSource.UserInput),
        )
        // at top: dragging further down may drag the sheet (release = zero consumed)
        atTop = true
        assertEquals(
            Offset(0f, 0f),
            c.onPostScroll(Offset.Zero, Offset(0f, 40f), NestedScrollSource.UserInput),
        )
        // at top: fling back up still consumed so the sheet doesn't hide
        assertEquals(
            Offset(0f, -70f),
            c.onPostScroll(Offset.Zero, Offset(0f, -70f), NestedScrollSource.UserInput),
        )
    }
}