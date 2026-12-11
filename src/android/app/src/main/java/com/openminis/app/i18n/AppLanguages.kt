package com.openminis.app.i18n

/**
 * [T-two-locales-only] The app ships English (`res/values/`) and Simplified
 * Chinese (`res/values-zh/`) and nothing else.
 *
 * [normalizeAppLanguage] exists because the preference outlives the picker.
 * A device that once stored `ja` or `zh-Hant` still has that string in
 * SharedPreferences; without this guard the app would ask the framework for a
 * locale whose resources no longer exist, land on English by fallback, and
 * leave the language list with nothing selected — a state the user cannot
 * explain and cannot get out of by picking the language they are already
 * reading.
 *
 * Collapsing to the bare primary subtag is deliberate: `en-US` and `zh-Hant`
 * both resolve inside the two remaining directories, so keeping the region or
 * script would only make the stored value disagree with what is on screen.
 */
private val SUPPORTED_PRIMARY_TAGS = setOf("en", "zh")

/** "" means "follow the system"; anything unsupported collapses to "". */
fun normalizeAppLanguage(code: String?): String {
    val primary = code
        ?.trim()
        ?.substringBefore('-')
        ?.substringBefore('_')
        ?.lowercase()
        .orEmpty()
    return if (primary in SUPPORTED_PRIMARY_TAGS) primary else ""
}
