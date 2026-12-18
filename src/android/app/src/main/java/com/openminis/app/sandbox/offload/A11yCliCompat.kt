package com.openminis.app.sandbox.offload

import android.content.Context

/**
 * [T-a11y-cli-legacy-argv] Maps the short-form commands that older prompt
 * copies, recorded skills and MCP/typed-tool builders still emit onto the
 * grammar the handler actually dispatches:
 *
 *   read-screen              -> ui dump --compact
 *   tap x y                  -> tap xy x y
 *   long-press x y           -> tap xy x y --long
 *   type <text>              -> input text <text>
 *   swipe x1 y1 x2 y2        -> gesture swipe x1 y1 x2 y2
 *   scroll down|up|left|right -> scroll xy <cx> <cy> --direction <dir>
 *   back                     -> input key BACK
 *
 * Anything already in the canonical grammar is returned untouched, so this is
 * a pure argv rewrite in front of the handler's own validation.
 */
internal object A11yCliCompat {
    private val SCROLL_DIRECTIONS = setOf("up", "down", "left", "right")

    fun normalize(argv: List<String>, context: Context?): List<String> {
        val sub = argv.firstOrNull() ?: return argv
        val rest = argv.drop(1)
        return when (sub) {
            "read-screen" -> listOf("ui", "dump", "--compact") + rest
            "tap" -> if (rest.firstOrNull()?.toIntOrNull() != null && rest.size >= 2 && rest[1].toIntOrNull() != null) {
                listOf("tap", "xy") + rest
            } else argv
            "long-press" -> if (rest.size >= 2 && rest[0].toIntOrNull() != null && rest[1].toIntOrNull() != null) {
                listOf("tap", "xy", rest[0], rest[1], "--long") + rest.drop(2)
            } else argv
            "type" -> if (rest.isNotEmpty()) listOf("input", "text") + rest else argv
            "swipe" -> if (rest.size >= 4 && rest.take(4).all { it.toIntOrNull() != null }) {
                listOf("gesture", "swipe") + rest
            } else argv
            "back" -> listOf("input", "key", "BACK")
            "scroll" -> {
                val dir = rest.firstOrNull()?.lowercase()
                if (dir != null && dir in SCROLL_DIRECTIONS) {
                    val (w, h) = screenSize(context)
                    listOf(
                        "scroll", "xy", (w / 2).toString(), (h / 2).toString(),
                        "--direction", dir,
                    ) + rest.drop(1)
                } else argv
            }
            else -> argv
        }
    }

    private fun screenSize(context: Context?): Pair<Int, Int> {
        val dm = context?.resources?.displayMetrics
        val w = dm?.widthPixels ?: 1080
        val h = dm?.heightPixels ?: 2400
        return w to h
    }
}
