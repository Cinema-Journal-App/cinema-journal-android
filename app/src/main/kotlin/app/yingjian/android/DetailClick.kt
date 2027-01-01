package app.yingjian.android

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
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
internal const val entryTextStart = .24f
internal const val clickPaperEnd = .74f
internal const val clickLanding = .88f
internal const val gestureTextEnd = .57f
internal const val gesturePaperFade = .84f
internal const val gestureLanding = .94f

internal fun Float.segment(start: Float, end: Float): Float =
    ((this - start) / (end - start)).coerceIn(0f, 1f)

private fun entryPosterFraction(time: Float, ticket: Boolean) =
    landingCurve.transform(time.segment(if (ticket) ticketLift else 0f, 1f))

// 同比例的海报只做图层缩放。票根封面按实际宽高裁图和排字。
@Composable
internal fun TransitionPoster(
    film: Film, detail: Rect, source: SourcePoster, tile: () -> Rect,
    exiting: Boolean, interruptedAt: Float? = null,
    gesture: ((Float) -> DetailFrame)? = null, progress: () -> Float
) {
    val ticket = source.ticket
    val cinema = colors.isCinema
    val dark = colors.dark
    val density = LocalDensity.current
    val width = with(density) { detail.width.toDp() }
    val height = with(density) { detail.height.toDp() }
    val wide = width > 260.dp
    fun fraction(): Float {
        val t = progress()
        if (gesture != null) return 1f - gesture(t).landing
        if (exiting) return 1f - landingCurve.transform(t.segment(0f, clickLanding))
        // 进场被打断后，海报和手指位移按同一剩余比例归零，避免票根先落位再被拖走。
        if (interruptedAt != null && interruptedAt > 0f) {
            return entryPosterFraction(interruptedAt, ticket) * (t / interruptedAt)
        }
        return entryPosterFraction(t, ticket)
    }
    val radius = if (cinema) 0.dp else if (wide) 15.dp else 13.dp
    val detailShadow = if (wide) 23.dp else 24.dp
    val overlay = Modifier.testTag(if (gesture == null) "clickPoster" else "gesturePoster").clearAndSetSemantics { }
    if (ticket) {
        fun depth(): Float {
            val frame = gesture?.invoke(progress())
            val p = if (frame != null) 1f - frame.landing else fraction()
            return (p * (frame?.scale ?: 1f)).coerceIn(0f, 1f)
        }
        // 只重新测量飞行中的封面。外层始终占满画布，列表和详情不随封面尺寸重排。
        val cover = Modifier.layout { measurable, constraints ->
            val target = tile()
            val frame = gesture?.invoke(progress())
            val p = if (frame != null) 1f - frame.landing else fraction()
            val rect = frame?.ticketBounds ?: androidx.compose.ui.geometry.lerp(target, detail, p)
            val child = measurable.measure(Constraints.fixed(rect.width.roundToInt(), rect.height.roundToInt()))
            val d = p * (frame?.scale ?: 1f)
            val right = radius.toPx() * d
            val left = source.cornerPx * (1f - p) + right
            layout(constraints.maxWidth, constraints.maxHeight) {
                child.placeWithLayer(rect.left.roundToInt(), rect.top.roundToInt()) {
                    // 列表可以在本帧测量之后继续滚动。只补上落点位移在当前插值中的份额。
                    val delta = (tile().topLeft - target.topLeft) * (1f - p)
                    translationX = delta.x
                    translationY = delta.y
                    if (!cinema) {
                        shape = RoundedCornerShape(left, right, right, left)
                        clip = true
                        shadowElevation = detailShadow.toPx() * d
                    }
                }
            }
        }
        Box(cover.then(overlay)) {
            if (cinema) {
                Spacer(Modifier.matchParentSize().graphicsLayer { alpha = depth() }
                    .cinemaPosterShadow(detailShadow, dark))
            }
            TicketCover(film, Modifier.matchParentSize(), Modifier.graphicsLayer {
                alpha = 1f - fraction().segment(0f, .15f)
            })
            if (cinema) {
                Spacer(Modifier.matchParentSize().graphicsLayer { alpha = depth() }
                    .border(.5.dp, if (dark) Color.White.copy(.14f) else Color.Black.copy(.13f), RectangleShape))
            }
        }
        return
    }
    Poster(film, Modifier.requiredSize(width, height).graphicsLayer {
        val p = fraction()
        val target = tile()
        transformOrigin = TransformOrigin(0f, 0f)
        translationX = target.left + (detail.left - target.left) * p
        translationY = target.top + (detail.top - target.top) * p
        scaleX = 1f + (target.width / detail.width - 1f) * (1f - p)
        scaleY = 1f + (target.height / detail.height - 1f) * (1f - p)
        if (!cinema) {
            val corner = radius.toPx()
            val left = source.cornerPx * (1f - p) / scaleX + corner * p
            val right = source.endCornerPx * (1f - p) / scaleX + corner * p
            shape = RoundedCornerShape(left, right, right, left)
            clip = true
            shadowElevation = 6.dp.toPx() * (1f - p) + detailShadow.toPx() * p
        }
    }.then(overlay), radius = 0.dp, shadow = if (cinema) detailShadow else 0.dp, size = 500)
}
