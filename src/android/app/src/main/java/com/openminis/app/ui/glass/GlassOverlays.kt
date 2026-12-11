package com.openminis.app.ui.glass

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/** Source-compatible shared shell: a single backdrop effect per sheet. */
@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = Color.Transparent,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    tonalElevation: Dp = 0.dp,
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.windowInsets },
    properties: ModalBottomSheetProperties = ModalBottomSheetProperties(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val backdrop = LocalGlassContentBackdrop.current
        ?: LocalGlassBackdrop.current ?: LocalGlassEnvironment.current?.ambient
    val sheetBackdrop = rememberGlassBackdrop()
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        sheetMaxWidth = sheetMaxWidth,
        shape = shape,
        containerColor = Color.Transparent,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        scrimColor = scrimColor,
        dragHandle = null,
        contentWindowInsets = contentWindowInsets,
        properties = properties,
    ) {
        GlassSurface(
            // Record the visible sheet, including its material, for child popup windows.
            // This surface still samples the parent backdrop, never its own recording.
            modifier = Modifier.fillMaxWidth().glassSource(sheetBackdrop),
            role = GlassRole.Strong,
            shape = shape,
            backdrop = backdrop,
            // [T-sheet-glass-cross-window] Material3 的 ModalBottomSheet 是独立窗口，
            // hazeEffect 采不到宿主的内容层 —— 它退化成把宿主内容整块重绘进这个
            // 窗口，坐标还按宿主算，于是「浏览器设置」面板里能看到底下浏览器的
            // 「新标签页」「请在下方输入网址开始浏览」叠在正文上，而且没被模糊。
            // 和 [T-dialog-glass-cross-window] 同一个根因，独立窗口一律走不透明叠色。
            overlay = true,
        ) {
            CompositionLocalProvider(LocalGlassContentBackdrop provides sheetBackdrop) {
                Column(Modifier.fillMaxWidth()) {
                    if (dragHandle != null) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { dragHandle() }
                    }
                    content()
                }
            }
        }
    }
}

/** All standard confirmation dialogs share the same readable strong material. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = Color.Transparent,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    properties: DialogProperties = DialogProperties(),
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier.glassMaterial(GlassRole.Strong, shape, overlay = true),
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        shape = shape,
        containerColor = Color.Transparent,
        iconContentColor = iconContentColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
        tonalElevation = 0.dp,
        properties = properties,
    )
}
