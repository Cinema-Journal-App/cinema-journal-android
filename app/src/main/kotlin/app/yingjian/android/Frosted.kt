package app.yingjian.android

import androidx.compose.animation.core.EaseInOut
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurDefaults
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur

internal val LocalContentBackdrop = staticCompositionLocalOf<HazeState?> { null }

enum class FrostKind { ThinPaper, PaperTint, Toolbar, HeaderControl, DarkStage, DeepPageNumber, Menu }

// 顶栏中线以上保持虚化，向下逐渐露出清晰的列表和地图。
@Composable
internal fun Modifier.frostedHeader(source: HazeState): Modifier {
    if (colors.isCinema) return cinemaChromeBar()
    val paper = colors.paper
    val top = topInset
    val center = with(LocalDensity.current) { (top + barHeight / 2).toPx() }
    val blur = HazeBlurDefaults.isBlurEnabledByDefault()
    val glass = if (blur) {
        val style = remember(paper, center) {
            HazeBlurStyle {
                backgroundColor(paper)
                blurRadius(20.dp)
                noiseFactor(0f)
                progressive(HazeProgressive.verticalGradient(easing = EaseInOut, startY = center,
                    startIntensity = 1f, endIntensity = 0f))
                mask(Brush.verticalGradient(.48f to Color.Black, .72f to Color.Black.copy(.75f),
                    .92f to Color.Black.copy(.12f), 1f to Color.Transparent,
                    startY = center))
            }
        }
        hazeBlur(HazeInput.Sources(source), style)
    } else this
    val shade = remember(paper, blur) {
        Brush.verticalGradient(
            0f to paper.copy(if (blur) .88f else 1f), .48f to paper.copy(if (blur) .68f else .98f),
            .62f to paper.copy(if (blur) .57f else .90f), .75f to paper.copy(if (blur) .32f else .52f),
            .90f to paper.copy(.07f), 1f to paper.copy(0f)
        )
    }
    return glass.background(shade)
}

fun Modifier.frostedSurface(
    kind: FrostKind,
    shape: Shape,
    forceTintOnly: Boolean = false,
    dragging: Boolean = false, pressed: Boolean = false,
): Modifier = composed {
    val source = LocalContentBackdrop.current
    val palette = colors
    val darkGlass = kind == FrostKind.DarkStage || kind == FrostKind.DeepPageNumber
    if (palette.isCinema) {
        val c = palette.cinema
        val spec = when {
            dragging -> c.accentControl
            darkGlass -> c.stage
            kind == FrostKind.Menu -> c.surface
            else -> c.control
        }
        return@composed Modifier.tactileSurface(spec, shape, pressed, if (kind == FrostKind.Menu) 0.dp else 3.dp)
    }
    val paper = if (darkGlass) Color(0xff0d0c0b) else palette.paper
    val base = when {
        dragging -> palette.amber
        darkGlass -> Color(0xff1a1816)
        else -> palette.surface
    }
    // 整条顶栏已虚化时，按钮只在其上叠加着色和高光。
    val onGlass = kind == FrostKind.HeaderControl
    val blur = !onGlass && source != null && !forceTintOnly && HazeBlurDefaults.isBlurEnabledByDefault()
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
    val tint = base.copy(alpha = if (onGlass) .63f else .50f)
    val fill = if (blur || onGlass) tint else tint.compositeOver(paper)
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
