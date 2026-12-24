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
    val base = when {
        dragging -> palette.amber
        darkGlass -> Color(0xff121110)
        palette.dark -> Color(0xff221f1c)
        else -> palette.surface
    }
    val blur = source != null && !forceTintOnly && HazeBlurDefaults.isBlurEnabledByDefault()
    val opacity = when {
        dragging -> .94f
        // 顶栏始终使用同一层纸色，取样只保留轻微的明暗变化。
        kind == FrostKind.Toolbar -> if (palette.dark) .96f else .94f
        kind == FrostKind.DeepPageNumber -> .74f
        !blur -> .97f
        kind == FrostKind.Menu -> if (palette.dark) .65f else .72f
        darkGlass -> .53f
        palette.dark -> .40f
        else -> .55f
    }
    val glass = if (blur) {
        val style = remember(kind, palette) {
            HazeBlurStyle {
                backgroundColor(palette.paper)
                blurRadius(if (kind == FrostKind.Menu) 24.dp else 13.dp)
                noiseFactor(.025f)
            }
        }
        Modifier.hazeBlur(HazeInput.Sources(source), style)
    } else Modifier
    val dark = darkGlass || palette.dark
    val rim = Brush.verticalGradient(listOf(
        Color.White.copy(if (dark) .32f else .85f),
        Color.White.copy(if (dark) .09f else .25f),
        if (dark) Color.White.copy(.16f) else Color.Black.copy(.10f)
    ))
    Modifier.clip(shape).then(glass)
        .background(base.copy(opacity))
        .background(Brush.verticalGradient(listOf(Color.White.copy(if (dark) .065f else .18f), Color.Transparent)))
        .border(.8.dp, rim, shape)
}
