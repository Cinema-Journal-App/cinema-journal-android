package app.yingjian.android

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal const val ticketLift = .09f
internal const val clickLanding = .88f
internal const val gestureLanding = .94f

internal fun Float.segment(start: Float, end: Float): Float =
    ((this - start) / (end - start)).coerceIn(0f, 1f)

// 同比例的海报只做图层缩放。票根封面按实际宽高裁图和排字。
@Composable
internal fun TransitionPoster(
    film: Film, detail: Rect, tile: Rect, source: SourcePoster,
    exiting: Boolean, gesture: ((Float) -> DetailFrame)? = null, progress: () -> Float
) {
    val ticket = source.endCornerPx == 0f
    val density = LocalDensity.current
    val width = with(density) { detail.width.toDp() }
    val height = with(density) { detail.height.toDp() }
    val wide = width > 260.dp
    fun fraction(): Float {
        val t = progress()
        if (gesture != null) return 1f - t.segment(.70f, gestureLanding)
        return if (exiting) 1f - landingCurve.transform(t.segment(0f, clickLanding))
            else landingCurve.transform(t.segment(if (ticket) ticketLift else 0f, 1f))
    }
    val radius = if (wide) 15.dp else 13.dp
    val elevation = if (wide) 23.dp else 24.dp
    val overlay = Modifier.testTag(if (gesture == null) "clickPoster" else "gesturePoster").clearAndSetSemantics { }
    if (ticket) {
        // 只重新测量飞行中的封面。外层始终占满画布，列表和详情不随封面尺寸重排。
        val cover = Modifier.layout { measurable, constraints ->
            val p = fraction()
            val t = progress()
            if (gesture != null && t <= .70f) return@layout layout(constraints.maxWidth, constraints.maxHeight) {}
            val rect = when {
                gesture == null -> androidx.compose.ui.geometry.lerp(tile, detail, p)
                t >= gestureLanding -> tile
                else -> {
                    // 复用整页变换的中心与宽度，最后一段把详情比例过渡到票根的实际裁切。
                    val f = gesture(t)
                    val cx = detail.center.x + f.translationX
                    val cy = detail.center.y + f.translationY
                    val dx = detail.width * f.scale / 2
                    val dy = (detail.height * f.scale * p + tile.height * (1f - p)) / 2
                    Rect(cx - dx, cy - dy, cx + dx, cy + dy)
                }
            }
            val child = measurable.measure(Constraints.fixed(rect.width.roundToInt(), rect.height.roundToInt()))
            val left = source.cornerPx * (1f - p) + radius.toPx() * p
            val right = radius.toPx() * p
            layout(constraints.maxWidth, constraints.maxHeight) {
                child.placeWithLayer(rect.left.roundToInt(), rect.top.roundToInt()) {
                    shape = RoundedCornerShape(left, right, right, left)
                    alpha = if (gesture == null) 1f else t.segment(.70f, .84f)
                    clip = true
                    shadowElevation = if (gesture == null) elevation.toPx() * p else 0f
                }
            }
        }
        TicketCover(film, cover.then(overlay), Modifier.graphicsLayer {
            alpha = 1f - fraction().segment(0f, .15f)
        })
        return
    }
    Poster(film, Modifier.requiredSize(width, height).graphicsLayer {
        val p = fraction()
        transformOrigin = TransformOrigin(0f, 0f)
        translationX = tile.left + (detail.left - tile.left) * p
        translationY = tile.top + (detail.top - tile.top) * p
        scaleX = 1f + (tile.width / detail.width - 1f) * (1f - p)
        scaleY = 1f + (tile.height / detail.height - 1f) * (1f - p)
        val corner = radius.toPx()
        val left = source.cornerPx * (1f - p) / scaleX + corner * p
        val right = source.endCornerPx * (1f - p) / scaleX + corner * p
        shape = RoundedCornerShape(left, right, right, left)
        clip = true
        shadowElevation = 6.dp.toPx() * (1f - p) + elevation.toPx() * p
    }.then(overlay), radius = 0.dp, shadow = 0.dp, size = 500)
}
