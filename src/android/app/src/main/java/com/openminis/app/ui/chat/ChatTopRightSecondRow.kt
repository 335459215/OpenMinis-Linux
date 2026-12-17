package com.openminis.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openminis.app.R
import com.openminis.app.service.SubAgentActivityTracker
import com.openminis.app.tools.AgentPlanStore
import com.openminis.app.ui.glass.GlassRole
import com.openminis.app.ui.glass.glassMaterial
import com.openminis.app.ui.theme.m3Icon

/**
 * 顶栏右侧的「这一轮在做什么」抽屉：任务清单 + 任务团队。
 *
 * [T-topright-one-drawer] 这三个版本一路收下来的：
 * 1. 最早是一排带文字的胶囊（「清单 1/3」「子代理 2」），被塞进 ChatScreen 的
 *    Column 里竖着排，把顶栏撑成半屏高；
 * 2. 改成两个固定图标后横向排开了，但顶栏变成「返回 + 权限 + 清单 + 团队 + 更多」
 *    五个按钮 = 240dp，360dp 宽的屏上标题被挤到零宽（实测只剩「Mi...」）；
 * 3. 现在是**一个**图标，点开是一个抽屉，里面分两段（任务清单 / 任务团队）。
 *
 * 合并的理由不是省地方，是这两个东西回答的是同一个问题、而且几乎总是一起看：
 * 清单在本轮跑到第几步、团队有哪几个子代理在跑，用户点开是想知道「现在什么情况」。
 * 分成两个图标只是把一次点击拆成两次，还得先猜哪个是哪个。收成一个之后顶栏
 * 和效果图 d2-07 一致：返回 / 权限 / 任务 / 更多，四个，标题有地方站了。
 *
 * 抽屉用 [Popup] 而不是就地展开：顶栏是 SubcomposeLayout，就地长高会让整条
 * 顶栏跳动，并把下面的消息列表推下去。Popup 挂在图标下方、右边缘对齐，顶栏
 * 高度不变。
 */
@Composable
internal fun ChatTopRightSecondRow(viewModel: ChatViewModel) {
    val context = LocalContext.current
    val sid = viewModel.activeSessionId
    val planVersion by AgentPlanStore.version.collectAsStateWithLifecycle()
    val plans = remember(planVersion, sid) {
        runCatching { AgentPlanStore.list(sid, context) }.getOrDefault(emptyList())
    }
    val members by SubAgentActivityTracker.members.collectAsStateWithLifecycle()
    val mine = remember(members, sid) { members.filter { it.parentSessionId == sid } }

    var open by rememberSaveable(sid) { mutableStateOf(false) }

    val idleTint = MaterialTheme.colorScheme.onSurfaceVariant
    val liveTint = MaterialTheme.colorScheme.primary
    // 空的时候不隐藏，只是压暗 —— 按钮消失比按钮变灰更让人困惑
    // （[T-topright-two-icons] 当初就是因为空的时候 return 掉，新会话找不到入口）。
    val tint = if (plans.isEmpty() && mine.isEmpty()) idleTint.copy(alpha = 0.55f) else liveTint

    Box {
        IconButton(onClick = { open = !open }) {
            Icon(
                m3Icon(Icons.Outlined.FactCheck),
                contentDescription = stringResource(R.string.chat_topbar_plan_list),
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
        if (open) {
            Popup(
                onDismissRequest = { open = false },
                alignment = Alignment.TopEnd,
                properties = PopupProperties(focusable = true, usePlatformDefaultWidth = false),
            ) {
                Column(
                    modifier = Modifier
                        .padding(top = 4.dp, end = 8.dp)
                        .widthIn(max = 248.dp)
                        .glassMaterial(GlassRole.Strong, RoundedCornerShape(12.dp), overlay = true)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // 第一段：任务清单
                    DrawerSectionHeader(stringResource(R.string.chat_topbar_plan_list))
                    if (plans.isEmpty()) {
                        DrawerEmptyLine(stringResource(R.string.chat_topbar_plan_empty))
                    } else {
                        plans.forEach { p ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(vertical = 2.dp),
                            ) {
                                Text(
                                    statusMark(p.status),
                                    fontSize = 11.sp,
                                    modifier = Modifier.width(16.dp),
                                )
                                Text(
                                    p.title,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 6.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                    // 第二段：任务团队
                    DrawerSectionHeader(stringResource(R.string.chat_topbar_team))
                    if (mine.isEmpty()) {
                        DrawerEmptyLine(stringResource(R.string.chat_topbar_team_empty))
                    } else {
                        mine.forEach { m ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(vertical = 2.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(phaseColor(m.phase)),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    m.title.ifBlank { m.role ?: "子代理" },
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 140.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    m.phase.ifBlank { "思考中" } +
                                        if (m.currentTool.isNotBlank()) " · ${m.currentTool}" else "",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 90.dp),
                                )
                                IconButton(
                                    onClick = { SubAgentActivityTracker.stop(m.id) },
                                    modifier = Modifier.size(26.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Stop,
                                        contentDescription = stringResource(R.string.chat_topbar_team_stop),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 抽屉里的分段标题（任务清单 / 任务团队）。 */
@Composable
private fun DrawerSectionHeader(text: String) {
    Text(
        text,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
        modifier = Modifier.padding(vertical = 2.dp),
    )
}

/** 分段的空态：一行灰字，不占整行高度。 */
@Composable
private fun DrawerEmptyLine(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}

private fun statusMark(status: String): String = when (status) {
    "done" -> "✓"
    "active" -> "●"
    "failed" -> "!"
    else -> "○"
}

private fun phaseColor(phase: String): Color = when (phase) {
    "调用工具" -> Color(0xFFFF9500)
    "回复中" -> Color(0xFF34C759)
    "执行中" -> Color(0xFF5856D6)
    else -> Color(0xFF007AFF)
}
