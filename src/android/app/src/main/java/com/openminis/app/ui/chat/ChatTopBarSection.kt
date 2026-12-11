package com.openminis.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openminis.app.R
import com.openminis.app.agent.SoulStore
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.ui.theme.ChatColors
import com.openminis.app.ui.theme.m3Icon

/**
 * 会话页顶栏标题：只有一行会话名。
 *
 * [T-composer-model-row] 这里原来是 iOS 式的三行居中块（标题 / 分组 / provider·模型）。
 * 单看它能自洽，但放到 360dp 宽的屏上就有个绕不过去的账：顶栏左边一个返回箭头、
 * 右边三个动作图标，中间留给标题的宽度只有一百多 dp，三行里最长的那行必然被
 * 截成「Kilo (Free) · …」。实测顶栏只剩「Mi...」和「Kilo (Free) · …」，标题和
 * 模型名这两个最该看清的东西一个都没看清。
 *
 * 模型名搬到了输入框顶行（[ChatComposerModelRow]）—— 效果图 d2-07 的 `.c-top`
 * 就是那个位置：它答的是「这句话写给谁」，和「发什么」在一起才顺。搬走之后顶栏
 * 只剩标题一行，16sp 的单行在 108dp 里放得下，也不用再压字号换宽度。
 */
@Composable
internal fun ChatTopBarTitle(
    viewModel: ChatViewModel,
    showChatTitlePill: Boolean,
    onEditTitle: () -> Unit,
) {
    val sessionTitle by viewModel.sessionTitle.collectAsStateWithLifecycle()
    val noFontPad = TextStyle(
        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
    )

    // Fallback pulse animation (iOS: 3× red pulse on model switch). 模型切换的
    // 反馈留在标题上：模型名搬去输入框之后，用户按的仍是顶栏附近，视线在这里。
    val fallbackTrigger by viewModel.fallbackTrigger.collectAsStateWithLifecycle()
    val fallbackPulseAlpha = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(fallbackTrigger) {
        if (fallbackTrigger == 0) return@LaunchedEffect
        repeat(3) {
            fallbackPulseAlpha.animateTo(1f, androidx.compose.animation.core.tween(350))
            fallbackPulseAlpha.animateTo(0f, androidx.compose.animation.core.tween(350))
        }
    }

    // Nav title: current session title when one exists and the toggle is on,
    // else fall back to the Soul name (matches the input placeholder
    // "Message <SoulName>"), then to app_name ("Minis Ultra") as the terminal
    // fallback. Tap opens the same SessionEditSheet used from the session list —
    // drafts return null from loadSessionEntity so the sheet stays closed.
    // SoulStore.cachedMetadata is the same source the input placeholder uses,
    // so soul renames in Soul Settings reflect here live.
    val topBarSoul by SoulStore.cachedMetadata.collectAsStateWithLifecycle()
    val displayTitle = when {
        showChatTitlePill
            && sessionTitle.isNotBlank()
            && sessionTitle != "New Chat" -> sessionTitle
        topBarSoul.name.isNotBlank() -> topBarSoul.name
        else -> stringResource(R.string.app_name)
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = displayTitle,
            fontSize = 16.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = ChatColors.primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = noFontPad,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Red.copy(alpha = 0.35f * fallbackPulseAlpha.value))
                .clickable { onEditTitle() }
                .padding(horizontal = 4.dp, vertical = 2.dp),
        )
    }
}

/**
 * 输入框顶行：品牌图标 + 模型名 + 折叠箭头，右侧接 provider / 分组。
 *
 * [T-composer-model-row] 位置对齐效果图 d2-07 的 `.c-top`（12.5sp 主行 + 11sp 次行，
 * 26px 高）。点它打开模型选择器，作用与原来顶栏那行完全一样，只是挪了个地方：
 * 顶栏的宽度要留给标题，而模型属于「这一次对话怎么写」的上下文，本来就该贴着
 * 输入框。
 */
@Composable
internal fun ChatComposerModelRow(
    viewModel: ChatViewModel,
    providerRepository: ProviderRepository,
    modelPickerInteraction: MutableInteractionSource,
    onShowModelPicker: () -> Unit,
    onShowThinkingLevelSheet: () -> Unit,
) {
    val modelName by viewModel.modelName.collectAsStateWithLifecycle()
    val providerName by viewModel.providerName.collectAsStateWithLifecycle()
    val selectedGroupName by viewModel.selectedGroupName.collectAsStateWithLifecycle()
    val selectedGroupId by viewModel.selectedGroupId.collectAsStateWithLifecycle()
    val availableGroups by viewModel.availableGroups.collectAsStateWithLifecycle()
    val thinkingLevelBadgeState by viewModel.thinkingLevel.collectAsStateWithLifecycle()
    val fastBadgeEligible by viewModel.showFastModeToggle.collectAsStateWithLifecycle()
    val fastBadgeOn by viewModel.fastModeEnabled.collectAsStateWithLifecycle()
    val brandSlug = remember(modelName) { ModelBrandResolver.resolve(modelName) }

    // [T-android-topbar-group-name-fallback] groupNameDisplay 的推导链一字未改：
    // collected VM value → active/default group name from the live config →
    // terminal badge string；只有在真的绑定了组（selectedGroupId != null）时
    // 才走回退，避免把「解析失败」显示成默认组的名字
    // （[T-android-group-resolve-skip-uncredentialed]）。
    val groupNameDisplay = selectedGroupName.ifEmpty {
        if (selectedGroupId == null) {
            ""
        } else {
            val defaultGroupId = providerRepository.defaultPrimaryGroupId
            availableGroups.firstOrNull { it.id == defaultGroupId }?.name
                ?: stringResource(R.string.model_picker_default_badge)
        }
    }

    if (modelName.isEmpty() && providerName.isEmpty() && groupNameDisplay.isEmpty()) return

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 6.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            // [T-android-modelpicker-stuck-ripple] Own the interaction source so
            // the press can be released explicitly. Opening the picker sheet
            // puts a modal window over this row, so the pointer's UP never
            // reaches the clickable: Compose emits PressInteraction.Press with
            // no matching Release and the ripple stays lit behind the sheet.
            .clickable(
                interactionSource = modelPickerInteraction,
                indication = ripple(),
            ) { onShowModelPicker() },
    ) {
        ModelBrandIcon(slug = brandSlug, sizeDp = 14.dp)
        Text(
            text = modelName.ifEmpty { groupNameDisplay },
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            color = ChatColors.primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            m3Icon(Icons.Default.KeyboardArrowDown),
            contentDescription = null,
            tint = ChatColors.tertiaryText,
            modifier = Modifier.size(13.dp),
        )
        if (fastBadgeEligible && fastBadgeOn) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(10.dp)
                    .background(Color(0xFFFF9500), androidx.compose.foundation.shape.CircleShape),
            ) {
                Icon(
                    Icons.Default.Bolt,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(8.dp),
                )
            }
        }
        // provider · 分组：用户想知道「这是哪家的、走的哪条线」，但这两件事在
        // 一句话里只占末尾，所以合并成一串灰字，宽度不够时整串省略。
        val trailing = listOf(providerName, groupNameDisplay)
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
        if (trailing.isNotEmpty()) {
            Text(
                text = trailing,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = ChatColors.tertiaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        if (viewModel.availableThinkingLevels.collectAsStateWithLifecycle().value.isNotEmpty() &&
            (thinkingLevelBadgeState.isEnabled || viewModel.currentModelSupportsReasoning)
        ) {
            ThinkingLevelBadge(
                level = thinkingLevelBadgeState,
                onClick = { onShowThinkingLevelSheet() },
            )
        }
    }
}
