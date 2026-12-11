package com.openminis.app.ui.settings

import android.content.res.Configuration
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import java.util.Locale

/** A term can match a category, feature name or its hidden explanation. */
internal fun matchesSettingsSearch(query: String, vararg fields: String): Boolean {
    val terms = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return terms.all { term -> fields.any { it.contains(term, ignoreCase = true) } }
}

/**
 * [T-search-cross-language] The box has to answer the word the reader types, and
 * this app ships two locales whose vocabulary has nothing in common: the page
 * 网络 is stored as `Network`, 代理 as `Proxy`, 翻译 as `Translate`. Matching the
 * visible string alone made the box one-way — in the Chinese UI, `proxy` and
 * `network` both came back empty while 代理 and 网络 worked, because the visible
 * title is a single string and its other spelling lives in another resource file.
 *
 * So every row is also searchable by its title and explanation in the other
 * shipped locale. The aliases are the same resource ids resolved through a
 * Configuration pinned to that locale, which is why no word can be invented: a
 * build without that res directory throws NameNotFoundException, the entry is
 * skipped, and search degrades to the on-screen strings alone.
 *
 * Resolved once per composition and keyed by resource id, so one pass serves
 * every row instead of re-resolving per row per keystroke.
 */
@Composable
private fun searchAliases(): Map<Int, List<String>> {
    val context = LocalContext.current
    return remember(context) {
        val ids = buildList {
            SettingsDestination.entries.forEach { destination ->
                add(destination.titleRes)
                destination.helpRes?.let { add(it) }
                addAll(destination.searchRes)
            }
            SettingsCategory.entries.forEach { add(it.titleRes) }
            add(R.string.settings_section_appearance)
            add(R.string.settings_appearance_subtitle)
        }
        val aliases = linkedMapOf<Int, MutableList<String>>()
        fun record(localized: android.content.Context) {
            ids.forEach { id ->
                val text = runCatching { localized.getString(id) }.getOrNull().orEmpty()
                if (text.isBlank()) return@forEach
                val bucket = aliases.getOrPut(id) { mutableListOf() }
                if (text !in bucket) bucket += text
            }
        }
        record(context)
        OTHER_SEARCH_LOCALES.forEach { tag ->
            runCatching {
                val config = Configuration(context.resources.configuration)
                config.setLocale(Locale.forLanguageTag(tag))
                context.createConfigurationContext(config)
            }.getOrNull()?.let(::record)
        }
        aliases
    }
}

/**
 * The locales the aliases are read from, whichever one is on screen. Only the
 * locales this build ships have res directories; the rest throw and are skipped.
 */
private val OTHER_SEARCH_LOCALES: List<String> = listOf("en", "zh")

@Composable
internal fun SettingsSearchResults(
    query: String,
    onActivate: (SettingsDestination) -> Unit,
    onAppearanceClick: () -> Unit,
) {
    val context = LocalContext.current
    val aliases = searchAliases()
    var resultCount = 0

    /** Every spelling a destination can be found by, in both shipped locales. */
    fun spellingsOf(destination: SettingsDestination): Array<String> = buildList {
        addAll(aliases[destination.titleRes].orEmpty())
        destination.helpRes?.let { addAll(aliases[it].orEmpty()) }
        destination.searchRes.forEach { addAll(aliases[it].orEmpty()) }
        // The on-screen string is always included, so a missing or empty
        // alternative-locale entry can never make a visible row unsearchable.
        add(context.getString(destination.titleRes))
    }.distinct().toTypedArray()

    val appearanceTitle = stringResource(R.string.settings_section_appearance)
    val appearanceHelp = stringResource(R.string.settings_appearance_subtitle)
    if (matchesSettingsSearch(query, appearanceTitle, appearanceHelp)) {
        resultCount++
        SettingsSection {
            SettingsRow(
                title = appearanceTitle,
                icon = Icons.Outlined.Palette,
                onClick = onAppearanceClick,
                showDivider = false,
            )
        }
    }
    SettingsCategory.entries.forEach { category ->
        val categoryTitle = stringResource(category.titleRes)
        val matches = category.groups.flatten().filter { destination ->
            matchesSettingsSearch(query, categoryTitle, *spellingsOf(destination))
        }
        resultCount += matches.size
        if (matches.isNotEmpty()) {
            SettingsSection(header = categoryTitle) {
                matches.forEachIndexed { index, destination ->
                    SettingsRow(
                        title = stringResource(destination.titleRes),
                        icon = destination.icon,
                        onClick = { onActivate(destination) },
                        showDivider = index < matches.lastIndex,
                    )
                }
            }
        }
    }
    // [T-network-row-lives-on-index] NETWORK is printed on the index but
    // belongs to no category, so the loop above cannot see it. Search walks the
    // index-only set too — searching 网络 has to find the page 网络, whether or
    // not a category still lists it.
    INDEX_ONLY_DESTINATIONS
        .filter { destination -> matchesSettingsSearch(query, *spellingsOf(destination)) }
        .forEach { destination ->
            resultCount++
            SettingsSection {
                SettingsRow(
                    title = stringResource(destination.titleRes),
                    icon = destination.icon,
                    onClick = { onActivate(destination) },
                    showDivider = false,
                )
            }
        }
    if (resultCount == 0) {
        Text(
            text = stringResource(R.string.search_no_results, query),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp),
        )
    }
}
