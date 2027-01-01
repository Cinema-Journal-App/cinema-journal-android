package app.yingjian.android

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp as lerpOffset
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlin.math.pow

const val detailGestureMillis = 420
const val detailEntryMillis = 420
const val detailExitMillis = 360
val detailPullThreshold = 112.dp
val detailPullResistance = 205.dp
internal const val pullRange = .65f
internal val landingCurve = CubicBezierEasing(.30f, .12f, .32f, 1f)

data class SourcePoster(
    val rect: Rect, val cornerPx: Float, val token: Any, val endCornerPx: Float = cornerPx,
    val ticket: Boolean = endCornerPx == 0f
)

class DetailExitRegistry {
    val sources = mutableStateMapOf<String, SourcePoster>()
    var hiddenSourceKey by mutableStateOf<String?>(null)
}

val LocalDetailExit = staticCompositionLocalOf<DetailExitRegistry?> { null }

private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

// 深侧滑可以在松手前预览落点，下拉及短侧滑从松手位置开始收束。
internal fun gestureTurn(edge: Float, release: Float) = if (edge == 0f) release else minOf(release, .5f)

// 双栏布局的海报靠近侧边，拖动峰值不超过海报在该侧的留白。
internal fun detailSwipeX(width: Float, poster: Rect?, edge: Float, progress: Float): Float {
    val room = when {
        poster == null -> width
        edge < 0f -> poster.left
        else -> width - poster.right
    }
    val peak = minOf(width * .16f, room.coerceAtLeast(0f))
    return edge * peak * 4f * progress * (1f - progress)
}

data class DetailFrame(
    val scale: Float,
    val translationX: Float,
    val translationY: Float,
    val pivotX: Float,
    val pivotY: Float,
    val clipLeft: Float,
    val clipTop: Float,
    val clipRight: Float,
    val clipBottom: Float,
    val cornerPx: Float,
    val elevation: Float,
    val alpha: Float = 1f,
    val landing: Float = 0f,
    val ticketBounds: Rect? = null
) {
    companion object {
        val Identity = DetailFrame(1f, 0f, 0f, .5f, .5f, 0f, 0f, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, 0f, 0f)
    }
}

/**
 * 详情侧滑与顶部下拉共用的整页画面变换。
 * 有可见落点时按海报中心和宽度做整页等比对齐，裁切从整页收至海报边缘；
 * 票根按松手时的画面和目标四边插值，避免等比缩小后再突然改变裁切。
 * 无可见落点时整页跟手退出。
 */
fun detailPageFrame(
    progress: Float,
    edgeSign: Float,
    followOffset: Offset,
    pageSize: IntSize,
    pageOriginInWindow: Offset,
    posterLocal: Rect,
    posterVisible: Boolean,
    target: SourcePoster?,
    cornerStartPx: Float,
    minTargetPx: Float,
    shadowPx: Float,
    releaseProgress: Float = 1f
): DetailFrame {
    val p = progress.coerceIn(0f, 1f)
    val w = pageSize.width.toFloat()
    val h = pageSize.height.toFloat()
    if (p <= 0.0001f || w <= 0f || h <= 0f) return DetailFrame.Identity
    val targetRect = target?.rect
    val hasTarget = posterVisible && targetRect != null && targetRect.width >= minTargetPx && targetRect.height >= minTargetPx
    val shadow = shadowPx * (4f * p * (1f - p))
    val pulling = edgeSign == 0f
    val turn = gestureTurn(edgeSign, releaseProgress)
    val drag = minOf(p, turn)
    val follow = if (pulling) followOffset else
        Offset(detailSwipeX(w, posterLocal.takeIf { posterVisible }, edgeSign, drag), 0f)
    val dragScale = 1f - .24f * drag
    val landing = if (p > turn) landingCurve.transform(p.segment(turn, gestureLanding)) else 0f
    if (hasTarget) {
        val a = landing
        val s = lerpF(dragScale, (targetRect.width / posterLocal.width).coerceIn(.08f, 1f), a)
        val dCenterLocal = posterLocal.center
        val followCenterWin = pageOriginInWindow + dCenterLocal + follow
        val landCenterWin = targetRect.center
        val cWin = lerpOffset(followCenterWin, landCenterWin, a)
        val tx = cWin.x - (pageOriginInWindow.x + dCenterLocal.x)
        val ty = cWin.y - (pageOriginInWindow.y + dCenterLocal.y)
        val intro = (p * 5f).coerceIn(0f, 1f)
        val localCorner = lerpF(cornerStartPx * intro, target.cornerPx / s, a)
        val ticket = if (target.ticket && a > 0f) {
            val half = Offset(posterLocal.width, posterLocal.height) * (dragScale / 2f)
            val start = dCenterLocal + follow
            androidx.compose.ui.geometry.lerp(Rect(start - half, start + half), targetRect.translate(-pageOriginInWindow), a)
        } else null
        return DetailFrame(
            scale = s, translationX = tx, translationY = ty,
            pivotX = (dCenterLocal.x / w).coerceIn(0f, 1f), pivotY = (dCenterLocal.y / h).coerceIn(0f, 1f),
            clipLeft = lerpF(0f, posterLocal.left, a),
            clipTop = lerpF(0f, posterLocal.top, a),
            clipRight = lerpF(w, posterLocal.right, a),
            clipBottom = lerpF(h, posterLocal.bottom, a),
            cornerPx = localCorner, elevation = shadow, landing = a, ticketBounds = ticket
        )
    }
    // 找不到可见落点：整页跟手退出，不飞向其他场次或强制滚回顶部。
    val intro = (p * 5f).coerceIn(0f, 1f)
    val dirX = edgeSign
    // pivot 在中心时缩放本身不移心；垂直下拉（dirX=0）保持零横向位移。
    val exitX = if (dirX != 0f) dirX * w * landing else 0f
    val exitY = if (pulling) h * landing else 0f
    return DetailFrame(
        scale = dragScale,
        translationX = follow.x + exitX,
        translationY = follow.y + exitY,
        pivotX = .5f, pivotY = .5f,
        clipLeft = 0f, clipTop = 0f, clipRight = w, clipBottom = h,
        cornerPx = cornerStartPx * intro, elevation = shadow
    )
}

/**
 * 点击进场的纸面不透明展开：外框从来源海报矩形扩至全屏，圆角同步收至 0。
 * 纸面 alpha 始终为 1、缩放为 1、位移为 0，覆盖层海报与纸面共用导航进度。
 */
fun detailEntryPaperFrame(
    progress: Float,
    sourceLocal: Rect,
    sourceCornerPx: Float,
    pageSize: IntSize
): DetailFrame {
    val p = progress.coerceIn(0f, 1f)
    val w = pageSize.width.toFloat()
    val h = pageSize.height.toFloat()
    if (p >= 0.999f || w <= 0f || h <= 0f) return DetailFrame(1f, 0f, 0f, .5f, .5f, 0f, 0f, w, h, 0f, 0f)
    val e = 1f - (1f - p).pow(2)
    return DetailFrame(
        scale = 1f,
        translationX = 0f,
        translationY = 0f,
        pivotX = .5f,
        pivotY = .5f,
        clipLeft = lerpF(sourceLocal.left, 0f, p),
        clipTop = lerpF(sourceLocal.top, 0f, p),
        clipRight = lerpF(sourceLocal.right, w, p),
        clipBottom = lerpF(sourceLocal.bottom, h, p),
        cornerPx = lerpF(sourceCornerPx, 0f, e).coerceAtLeast(0f),
        elevation = 0f
    )
}

private class PageClipShape(
    val left: Float, val top: Float, val right: Float, val bottom: Float, val radius: Float
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(left, top, right, bottom, CornerRadius(radius)))
}

/** 只读写图层属性，不触发重组。 */
fun Modifier.detailWholePageLayer(frame: androidx.compose.ui.graphics.GraphicsLayerScope.() -> DetailFrame): Modifier = graphicsLayer {
    val f = frame()
    alpha = f.alpha.coerceIn(0f, 1f)
    scaleX = f.scale
    scaleY = f.scale
    translationX = f.translationX
    translationY = f.translationY
    transformOrigin = TransformOrigin(f.pivotX, f.pivotY)
    val canClip = f.clipLeft.isFinite() && f.clipTop.isFinite() &&
        f.clipRight.isFinite() && f.clipBottom.isFinite() &&
        f.clipRight > f.clipLeft && f.clipBottom > f.clipTop
    clip = canClip
    if (canClip) {
        shape = PageClipShape(f.clipLeft, f.clipTop, f.clipRight, f.clipBottom, f.cornerPx)
        shadowElevation = f.elevation
    } else {
        shadowElevation = 0f
    }
}

fun sourcePosterWindowKey(page: Page, id: String, featuredHero: Boolean): String =
    "${page.name}-$id-$featuredHero"

/** 来源列表缩略图的位置登记与接合前隐藏；只隐藏海报本身，文字与列表位置保持不动。 */
fun Modifier.sourcePosterSlot(key: String, cornerPx: Float, endCornerPx: Float, ticket: Boolean = endCornerPx == 0f): Modifier = composed {
    val registry = LocalDetailExit.current ?: return@composed Modifier
    val token = remember { Any() }
    DisposableEffect(key, registry) {
        onDispose { if (registry.sources[key]?.token === token) registry.sources.remove(key) }
    }
    this
        .onGloballyPositioned { coords ->
            // 复用列表行后，单取原点可能漏掉行间距。取完整边界，屏幕边缘的半张封面也保留原尺寸。
            if (coords.isAttached) registry.sources[key] = SourcePoster(coords.boundsInWindow(clipBounds = false), cornerPx, token, endCornerPx, ticket)
        }
        .graphicsLayer { alpha = if (registry.hiddenSourceKey == key) 0f else 1f }
}

fun sourceTargetUsable(r: Rect, pageSize: IntSize, topSafePx: Float, bottomSafePx: Float): Boolean {
    if (r.width <= 0f || r.height <= 0f) return false
    val top = maxOf(r.top, topSafePx)
    val bottom = minOf(r.bottom, pageSize.height.toFloat() - bottomSafePx)
    return bottom - top >= minOf(r.height * .3f, 32f)
}

fun posterWindowVisible(r: Rect, pageSize: IntSize, topSafePx: Float, bottomSafePx: Float): Boolean {
    val width = minOf(r.right, pageSize.width.toFloat()) - maxOf(r.left, 0f)
    if (width < minOf(r.width * .25f, 40f)) return false
    val top = maxOf(r.top, topSafePx)
    val bottom = minOf(r.bottom, pageSize.height.toFloat() - bottomSafePx)
    return bottom - top >= minOf(r.height * .25f, 40f)
}
