package com.openminis.app.routing

import com.openminis.app.provider.LLMProvider

/** Stream formatting is read by session, never inferred from the public facade's implementation class. */
interface RoutedStreamSemantics {
    fun textIsMonolithic(sessionId: String): Boolean
}

fun LLMProvider.textIsMonolithicFor(sessionId: String): Boolean =
    (this as? RoutedStreamSemantics)?.textIsMonolithic(sessionId) ?: streamTextIsMonolithic
