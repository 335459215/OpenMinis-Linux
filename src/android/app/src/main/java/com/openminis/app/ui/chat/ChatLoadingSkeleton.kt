package com.openminis.app.ui.chat

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * [T-android-coldopen-skeleton] First-paint placeholder for session entry.
 *
 * Before this, opening a session after a cold start showed an entirely blank
 * pane from `ChatScreen`'s first frame until `loadSession()` finished (DB open
 * + tail-window parse), which reads as "the app hung". The list still owns the
 * data; this only fills the empty viewport while nothing is painted yet.
 *
 * Deliberately silent: no spinner, no text, no progress claim — a pulsing
 * stack of message-shaped rows says "content is coming" without promising a
 * duration or an exact state.
 */
@Composable
internal fun ChatLoadingSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "chat-skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.26f,
        targetValue = 0.58f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "chat-skeleton-alpha",
    )
    // Real bubbles carry text at body weight; the bar counts below mirror a
    // one-line, three-line, two-line and one-line message so the shape of the
    // incoming conversation is legible before its bytes arrive.
    val rows: List<Pair<Boolean, List<Float>>> = listOf(
        true to listOf(0.72f, 0.44f),
        false to listOf(0.86f, 0.94f, 0.58f),
        false to listOf(0.65f),
        true to listOf(0.80f, 0.38f),
    )
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        for ((isAssistant, lines) in rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (isAssistant) Arrangement.Start else Arrangement.End,
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (fraction in lines) {
                        SkeletonBar(
                            fraction = fraction,
                            alpha = alpha,
                            shape = if (isAssistant) {
                                RoundedCornerShape(4.dp)
                            } else {
                                RoundedCornerShape(
                                    topStart = 16.dp,
                                    topEnd = 16.dp,
                                    bottomStart = 6.dp,
                                    bottomEnd = 16.dp,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SkeletonBar(
    fraction: Float,
    alpha: Float,
    shape: Shape,
    height: Dp = 13.dp,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth(fraction)
            .height(height)
            .clip(shape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)),
    )
}

/**
 * [T-android-coldopen-skeleton] When the session-entry skeleton may be shown.
 *
 * Pure so it is unit-testable and so the three exclusions stay in one place:
 *  - [sessionLoaded]: the restore finished — nothing to wait for, even if the
 *    session is genuinely empty (that empty state is the composer's job).
 *  - [paintedRows] > 0: real content exists; never cover it.
 *  - [isDraft]: a "+" draft never loads anything, so a skeleton would flash
 *    for one frame and then vanish.
 *  - [compacting]: the compaction indicator already explains the pause.
 */
internal fun showEntrySkeleton(
    sessionLoaded: Boolean,
    paintedRows: Int,
    isDraft: Boolean,
    compacting: Boolean,
): Boolean = !sessionLoaded && paintedRows == 0 && !isDraft && !compacting

