package app.yingjian.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurDefaults
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur

internal val LocalContentBackdrop = staticCompositionLocalOf<HazeState?> { null }

enum class FrostKind { ThinPaper, PaperTint, Toolbar, DarkStage, DeepPageNumber, Menu }

fun Modifier.frostedSurface(
    kind: FrostKind,
    shape: Shape,
    forceTintOnly: Boolean = false,
    dragging: Boolean = false,
): Modifier = composed {
    val source = LocalContentBackdrop.current
    val palette = colors
    val darkGlass = kind == FrostKind.DarkStage || kind == FrostKind.DeepPageNumber
    val paper = if (darkGlass) Color(0xff0d0c0b) else palette.paper
    val base = when {
        dragging -> palette.amber
        darkGlass -> Color(0xff1a1816)
        else -> palette.surface
    }
    val blur = source != null && !forceTintOnly && HazeBlurDefaults.isBlurEnabledByDefault()
    val glass = if (blur) {
        val style = remember(paper) {
            HazeBlurStyle {
                backgroundColor(paper)
                blurRadius(13.dp)
                noiseFactor(.025f)
            }
        }
        Modifier.hazeBlur(HazeInput.Sources(source), style)
    } else Modifier
    // 两套主题共用一层着色和高光。无法取样时以当前纸面代替背景。
    val tint = base.copy(alpha = .50f)
    val fill = if (blur) tint else tint.compositeOver(paper)
    val highlight = lerp(base, Color.White, .35f)
    val ink = if (darkGlass) Color.White else palette.ink
    val rim = remember(highlight, ink) {
        Brush.verticalGradient(listOf(highlight.copy(.85f), highlight.copy(.25f), ink.copy(.10f)))
    }
    val sheen = remember(highlight) {
        Brush.verticalGradient(listOf(highlight.copy(.18f), highlight.copy(0f)))
    }
    Modifier.clip(shape).then(glass)
        .background(fill).background(sheen)
        .border(.8.dp, rim, shape)
}
