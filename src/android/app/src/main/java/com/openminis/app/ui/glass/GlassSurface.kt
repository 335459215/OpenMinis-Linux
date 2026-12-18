package com.openminis.app.ui.glass

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

enum class GlassRole { Clear, Frosted, Strong }

/**
 * Background-only effect. Haze samples a retained source before drawing this
 * node's children, so labels, icons, input and media are never blurred.
 * Use once per grouped section/chrome/sheet, never as each LazyColumn row.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    role: GlassRole = GlassRole.Frosted,
    shape: Shape = MaterialTheme.shapes.medium,
    backdrop: GlassBackdrop? = null,
    overlay: Boolean = false,
    border: BorderStroke? = null,
    tintColor: Color? = null,
    // [T-nav-no-haze-seam] 底部导航胶囊的 Haze 模糊在 y≈1346 处画出一条
    // 横贯整条导航栏的 1px 亮线（+4/255 白叠，被选中 pill 盖住；关闭
    // 「降低透明度」→ blurEnabled=false 时消失，实锤是 Haze 模糊层伪影，
    // 不是描边）。导航栏不需要模糊，关掉走纯半透明叠色即可。
    blur: Boolean = true,
    content: @Composable () -> Unit,
) {
    Box(modifier.glassMaterial(role, shape, backdrop, overlay, border, tintColor, blur)) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { content() }
    }
}

@Composable
fun Modifier.glassMaterial(
    role: GlassRole = GlassRole.Frosted,
    shape: Shape = MaterialTheme.shapes.medium,
    backdrop: GlassBackdrop? = null,
    overlay: Boolean = false,
    border: BorderStroke? = null,
    tintColor: Color? = null,
    blur: Boolean = true,
): Modifier {
    val environment = LocalGlassEnvironment.current
    val scheme = MaterialTheme.colorScheme
    val dark = environment?.dark ?: false
    val source = backdrop ?: (if (overlay) LocalGlassContentBackdrop.current else null)
        ?: LocalGlassBackdrop.current
        ?: environment?.ambient
    // [T-glass-actually-transparent] 原来的 0.48 / 0.66 / 0.84 白叠加把
    // 底下的一切都盖住了：屏幕上看是一块浅灰实心板，没有任何「内容从
    // 后面穿过去」的迹象，用户的原话是「完全没有做到他们那种轻巧、灵动」。
    // 效果图（d2-07）里的玻璃是 blur(20px) saturate(1.08)，白色叠加极少，
    // 消息正文的字还能透过顶栏看出轮廓。三档降到 0.26 / 0.50 / 0.72：
    // Clear 真的透（导航条），Frosted 半透（浮层），Strong 接近实心但仍
    // 有一层雾（抽屉，需要压住背后的正文）。暗色比亮色再低一点，因为
    // 深色底上的白叠加会显成灰雾。
    val tintAlpha = when (role) {
        GlassRole.Clear -> if (dark) 0.18f else 0.26f
        GlassRole.Frosted -> if (dark) 0.44f else 0.50f
        GlassRole.Strong -> if (dark) 0.66f else 0.72f
    }
    // [T-glass-white-tint] 原来的叠色基色是 `scheme.surfaceContainerLow`，那是
    // 一块 (235,237,245) 的浅灰紫 —— 和页面底色几乎同一个值。结果玻璃层
    // 叠在正文上时像素差只有 1~2，实测：底栏 y=1980 的 239 对正文 y=400 的
    // 238。玻璃「存在但看不见」，用户的原话是「完全没有做到轻巧、灵动」。
    // 效果图（tokens.css --glass-clear-bg）给的是 rgba(255,255,255,.42)：
    // 纯白叠在浅底上，亮差才够。暗色反过来要用比底色更亮的中灰
    // （tokens.css --glass-clear-bg dark: rgba(38,43,51,.46)），不是更暗的。
    val base = tintColor ?: if (dark) scheme.surfaceContainerHigh else Color.White
    val fallback = (tintColor ?: scheme.surfaceContainerLow).copy(alpha = 0.97f)
    // [T-glass-transparent-base] `backgroundColor` 是 Haze 先铺在模糊层下面的
    // 实心底色。原来给的是 `scheme.background`（不透明），于是玻璃的样子是
    // 「模糊内容 → 压上一层实心浅灰 → 再叠白」——无论 tintAlpha 怎么调，
    // 结果都是一块浅灰实心板，用户说「完全没有做到那种轻巧、灵动」就是这个。
    // 效果图（tokens.css 的 --glass-clear-bg: rgba(255,255,255,.42)）是让页面
    // 底色和滚动内容都透上来，只叠一层薄白。底色改成透明，叠色交给 tint。
    val style = remember(base, scheme.background, tintAlpha, role, tintColor) {
        HazeStyle(
            backgroundColor = Color.Transparent,
            tint = HazeTint(base.copy(alpha = tintAlpha)),
            blurRadius = when (role) {
                GlassRole.Clear -> 16.dp
                GlassRole.Frosted -> 22.dp
                GlassRole.Strong -> 28.dp
            },
            noiseFactor = 0f,
            fallbackTint = HazeTint(fallback),
        )
    }
    val outline = border ?: BorderStroke(
        0.5.dp,
        if (dark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.72f),
    )
    // [T-glass-floats] Haze 只做模糊，不做投影 —— 于是三档玻璃在屏幕上都是
    // 「贴在底下的平纸板」，用户的原话是「完全没有做到他们那种轻巧、灵动」。
    // 效果图（tokens.css --glass-clear-shadow / base.css .chrome）每一层玻璃
    // 都带两层阴影：贴地的 1px 硬边，加一层 8~24px 的大扩散。有这两层，同样
    // 的模糊和透明度就会「浮」起来；没有它，调多少透明度都还是一块色块。
    // 亮色用中性灰、暗色用纯黑，且暗色的第二层更深 —— 深底上的灰影看不出来。
    val shadowColor = if (dark) Color.Black else Color(0xFF16181C)
    val elevation = when (role) {
        GlassRole.Clear -> 6.dp
        GlassRole.Frosted -> 10.dp
        GlassRole.Strong -> 16.dp
    }
    // [T-glass-two-layer-shadow] 效果图是两层：贴地硬边 + 大扩散
    // （`0 1px 2px rgba(22,24,28,.05), 0 8px 24px rgba(22,24,28,.06)`）。
    // 单层 .shadow 只会给它一档均匀的灰边，看起来像描边而不是投影。
    // 第一层 1~2dp 极浅、第二层才是刚才那档 elevation。
    val contact = 1.5.dp
    // [T-dialog-glass-cross-window] Dialog 和 bottom sheet 都是独立窗口，
    // Haze 的 hazeEffect 采不到窗口外的内容层 —— 它退化成把宿主的内容层
    // 整块重绘进这个窗口，坐标还按宿主算。实机表现：SSH「添加主机」对话框
    // 里凭空多出一行「还没有 SSH 主机。添加一个即可通过 SSH/SFTP 执行命令」，
    // 正好压在「密码 / 私钥」那一行上；而且它没有被模糊，是清晰的正文。
    // 独立窗口里没有可采样的 backdrop，所以这里不走 haze，直接给一层接近
    // 实心的叠色 —— 对话框本来就该压住背景，不需要透视。
    val material = when {
        overlay -> Modifier.background(
            tintColor ?: if (dark) scheme.surfaceContainerHigh else Color.White,
        )
        // [T-nav-no-haze-seam] 不走模糊时用接近实心的半透明叠色（0.76/0.78），
        // 只比 Clear 模糊版略实一点：仍透出页面底色/滚动内容轮廓，但不会被
        // Haze 模糊层那条横贯亮线污染。
        !blur -> Modifier.background(
            (tintColor ?: base).copy(alpha = if (tintColor != null) tintColor.alpha else if (dark) 0.78f else 0.76f),
        )
        source != null -> Modifier.hazeEffect(state = source.state, style = style)
        else -> Modifier.background(fallback)
    }
    // [T-glass-saturate] 设计稿（d2-07：blur(20px) saturate(1.08)）要求玻璃材质
    // 带饱和度提升；Haze 1.6.10 的 HazeStyle/HazeTint 没有任何 colorMatrix
    // 入口（javap 全量核对：HazeTint 只有 color/noiseFactor/blendMode/Brush），
    // 所以在材质链 clip 之后、material 之前叠 Compose 原生 graphicsLayer。
    // 顺序语义：链上更靠后的 modifier 更「内层」，graphicsLayer 建立的 layer
    // 捕获其内侧全部绘制——haze 采样模糊层 + tint + 边框 + 内容都会被
    // colorFilter 过滤。边框虽在作用域内，但 saturate 矩阵对 R=G=B 的
    // 灰/白/黑像素是恒等变换，白描边与灰白 tint 数学上不变色；只有彩色
    // 像素（彩色图标、彩色媒体缩略图）会跟随 +6% 饱和。注意与 CSS
    // backdrop-filter 的语义差：那是「采样级」saturate（只提采样背景），
    // 这里是「节点级」（背景与内容一起提），1.06 的幅度下两者视觉差异
    // 可忽略；要做到采样级需把 haze 层与内容拆成两个节点，属于重构，
    // 不在最小改动范围。
    val saturationBoost = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.06f) })
    }
    // [T-glass-keeps-receiver] `Modifier.glassMaterial()` used to return a
    // FRESH chain (Modifier.shadow…), silently dropping every modifier the
    // caller had already chained to its left — `.widthIn(max = 248.dp)` on
    // the task drawer, `.widthIn(...).width(IntrinsicSize.Max)` on MinisMenu,
    // `.padding(...)` on sheets. The menu/drawer then filled the Popup's
    // max constraint, i.e. the full screen width: the "弹出层跟页面一样长"
    // report. Start from `this` so the caller's chain survives.
    return this
        .shadow(
            elevation = contact,
            shape = shape,
            clip = false,
            ambientColor = shadowColor.copy(alpha = if (dark) 0.40f else 0.05f),
            spotColor = shadowColor.copy(alpha = if (dark) 0.45f else 0.06f),
        )
        .shadow(
            elevation = elevation,
            shape = shape,
            clip = false,
            ambientColor = shadowColor.copy(alpha = if (dark) 0.55f else 0.10f),
            spotColor = shadowColor.copy(alpha = if (dark) 0.60f else 0.14f),
        )
        .clip(shape)
        .graphicsLayer { colorFilter = saturationBoost }
        .then(material)
        .border(outline, shape)
}
