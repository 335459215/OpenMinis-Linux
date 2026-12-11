package com.openminis.app.data.db

import androidx.room.Dao
import androidx.room.Query

/**
 * [T-compact-anchor-dao] Compaction-anchor queries, extracted from [ChatDao]
 * when that file crossed the 800-line new-file cap after the major-round
 * compaction work landed. Declared as a parent interface the same way
 * [MessageHeadDao] and [ChatTruncationDao] are: Room processes inherited
 * abstract methods, so `ChatDao : …, CompactAnchorDao` keeps every method on
 * one generated implementation while the source stays under the budget.
 *
 * Both queries answer the same question — "how many assistant rows sit past
 * the newest fold?" — and both live here so the anchor subquery has exactly
 * one definition to keep in sync.
 */
@Dao
interface CompactAnchorDao {
    /**
     * Assistant rows newer than the newest compact marker's anchor.
     *
     * The anchor subquery is evaluated ONCE through [compactAnchorSortOrder]
     * and returns NULL when the marker is missing OR its anchor row was
     * deleted. The old form joined the anchor and fell back to
     * `COALESCE(..., -1)`, so a dangling anchor silently counted the WHOLE
     * session — a 200-row chat then seeded 200 spent rounds, tripped the hard
     * line on its first iteration and killed the turn instead of compacting.
     * NULL means "nothing was folded yet", which is the honest reading: 0,
     * not "all of it".
     */
    @Query("SELECT anchor.sort_order FROM compact_markers marker JOIN messages anchor ON anchor.id = marker.last_compacted_message_id AND anchor.session_id = :sessionId WHERE marker.session_id = :sessionId ORDER BY marker.created_at DESC, marker.id DESC LIMIT 1")
    suspend fun compactAnchorSortOrder(sessionId: String): Int?

    @Query("SELECT COUNT(*) FROM messages WHERE session_id = :sessionId AND role = 'assistant' AND (:anchorSort IS NULL OR sort_order > :anchorSort)")
    suspend fun countAssistantRowsAfterSort(sessionId: String, anchorSort: Int?): Int
}
