package app.yingjian.android

import androidx.compose.animation.core.EaseInCubic
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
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
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurDefaults
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur

internal val LocalContentBackdrop = staticCompositionLocalOf<HazeState?> { null }

enum class FrostKind { ThinPaper, PaperTint, Toolbar, DarkStage, DeepPageNumber, Menu }

// 列表在字标下方保持虚化，向下逐渐露出清晰的票根和海报。
@Composable
internal fun Modifier.frostedHeader(source: HazeState): Modifier {
    val paper = colors.paper
    val blur = HazeBlurDefaults.isBlurEnabledByDefault()
    val glass = if (blur) {
        val style = remember(paper) {
            HazeBlurStyle {
                backgroundColor(paper)
                blurRadius(18.dp)
                noiseFactor(0f)
                progressive(HazeProgressive.verticalGradient(easing = EaseInCubic, startIntensity = 1f, endIntensity = 0f))
                // 下沿逐渐切回原图，避免降采样的纹理和清晰海报之间出现横线。
                mask(Brush.verticalGradient(.84f to Color.Black, 1f to Color.Transparent))
            }
        }
        hazeBlur(HazeInput.Sources(source), style, performanceMode = HazePerformanceMode.Performance,
            expandLayerBounds = false)
    } else this
    val shade = remember(paper, blur) {
        Brush.verticalGradient(
            0f to paper, .50f to paper.copy(if (blur) .87f else .98f),
            .70f to paper.copy(if (blur) .80f else .92f),
            .80f to paper.copy(.65f), .92f to paper.copy(.25f), 1f to paper.copy(0f)
        )
    }
    return glass.background(shade)
}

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
