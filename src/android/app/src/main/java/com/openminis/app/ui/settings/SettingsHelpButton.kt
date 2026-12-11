package com.openminis.app.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HelpOutline
import com.openminis.app.ui.components.MinisMenu as DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.openminis.app.R
import com.openminis.app.ui.components.SectionDesign
import com.openminis.app.ui.components.SectionHeader

/**
 * [T-section-header-with-help] A card title that carries a ? instead of a
 * paragraph underneath it. Used where the caption is long enough to push the
 * next section off the screen but still worth keeping — the reader who wants
 * it knows to look at the header.
 */
@Composable
internal fun SectionHeaderWithHelp(text: String, helpText: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionHeader(text = text, modifier = Modifier.weight(1f, fill = false))
        SettingsHelpButton(title = text, helpText = helpText)
    }
}

/**
 * Small contextual help with a full touch target; never triggers its parent row.
 *
 * [T-help-does-not-inflate-header] The 48dp touch target is required, but its
 * *layout* height is not: a section header is one line of labelSmall (~16dp),
 * and an IconButton that measures 48dp made the whole header row 48dp tall —
 * so every header carried 16dp of dead air above and below its one word, and
 * a screen with three sections lost ~100dp to nothing. `requiredSize` lets the
 * button draw and hit-test at 48dp while the [Box] around it reports only the
 * text's height, which is what the header row measures.
 */
@Composable
internal fun SettingsHelpButton(title: String, helpText: String) {
    var expanded by remember(title, helpText) { mutableStateOf(false) }
    Box(modifier = Modifier.height(SectionDesign.HelpIconSize + 4.dp)) {
        IconButton(
            onClick = { expanded = !expanded },
            modifier = Modifier
                .requiredSize(SectionDesign.HelpTouchTargetSize)
                .align(Alignment.Center),
        ) {
            Icon(
                imageVector = Icons.Outlined.HelpOutline,
                contentDescription = stringResource(R.string.settings_help_for, title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(SectionDesign.HelpIconSize),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 192.dp, max = 288.dp).heightIn(max = 320.dp),
            properties = PopupProperties(
                focusable = true,
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
            ),
        ) {
            Text(
                text = helpText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}
