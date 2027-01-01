package app.yingjian.android

import android.app.DatePickerDialog
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.WindowMetrics
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.RequiresApi
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.DropdownMenuPopupPositionProvider
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.PopupProperties
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventTransitionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

internal val LocalReducedMotion = staticCompositionLocalOf { false }

private val xiaomiBrands = setOf("xiaomi", "redmi", "poco")

internal fun isXiaomiDevice(manufacturer: String = Build.MANUFACTURER, brand: String = Build.BRAND) =
    manufacturer.lowercase() in xiaomiBrands || brand.lowercase() in xiaomiBrands

// HyperOS 短滑就可能报满进度。以手势起点为准，只限制超前的预览，保留系统的取消回弹。
@RequiresApi(34)
internal fun BackEvent.limitToTouch(startX: Float, window: WindowMetrics?): BackEvent {
    val width = window?.bounds?.width() ?: return this
    if (width <= 0 || !startX.isFinite() || !touchX.isFinite()) return this
    val distance = when (swipeEdge) {
        BackEvent.EDGE_LEFT -> touchX - startX
        BackEvent.EDGE_RIGHT -> startX - touchX
        else -> return this
    }.coerceIn(0f, width.toFloat())
    // 沿用 Android BackTouchTracker 的宽屏曲线。前 412 dp 线性跟手，之后逐渐放缓。
    val linearEnd = minOf(width.toFloat(), 412f * window.density)
    val base = maxOf(linearEnd, distance)
    val limit = distance / (base + (width - base) * .2f)
    if (progress <= limit) return this
    return if (Build.VERSION.SDK_INT >= 36) BackEvent(touchX, touchY, limit, swipeEdge, frameTimeMillis)
        else BackEvent(touchX, touchY, limit, swipeEdge)
}

@RequiresApi(34)
internal class XiaomiBackDispatcher(
    private val system: OnBackInvokedDispatcher, private val activity: JournalActivity
) : OnBackInvokedDispatcher by system {
    private val callbacks = mutableMapOf<OnBackInvokedCallback, OnBackAnimationCallback>()

    override fun registerOnBackInvokedCallback(priority: Int, callback: OnBackInvokedCallback) {
        val target = if (callback !is OnBackAnimationCallback) callback else callbacks.getOrPut(callback) {
            object : OnBackAnimationCallback {
                private var window: WindowMetrics? = null
                private var startX = Float.NaN

                override fun onBackStarted(backEvent: BackEvent) {
                    window = if (activity.onFlipCover()) null else activity.windowManager.currentWindowMetrics
                    startX = backEvent.touchX
                    callback.onBackStarted(backEvent)
                }

                override fun onBackProgressed(backEvent: BackEvent) {
                    callback.onBackProgressed(backEvent.limitToTouch(startX, window))
                }

                override fun onBackCancelled() = callback.onBackCancelled()
                override fun onBackInvoked() = callback.onBackInvoked()
            }
        }
        system.registerOnBackInvokedCallback(priority, target)
    }

    override fun unregisterOnBackInvokedCallback(callback: OnBackInvokedCallback) {
        system.unregisterOnBackInvokedCallback(callbacks.remove(callback) ?: callback)
    }
}

// 两个页面同时在屏幕上时，以当前栈顶决定触摸归属。按下与抬起之间也可能切换页面。
internal fun Modifier.pageInput(page: Page, model: JournalModel) = pointerInput(page, model) {
    awaitPointerEventScope {
        var blocked = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.any { it.pressed != it.previousPressed }) {
                blocked = blocked || model.state.value.screens.last() != page
            }
            if (blocked) event.changes.forEach { it.consume() }
            if (event.changes.none { it.pressed }) blocked = false
        }
    }
}

internal fun pageTransition(
    reduced: Boolean, returning: Boolean = false, edge: Int? = null, fixedDetail: Boolean = false
): ContentTransform {
    if (reduced) return EnterTransition.None togetherWith ExitTransition.None
    val direction = if (edge == NavigationEvent.EDGE_RIGHT) -1 else 1
    val duration = 300
    val easing = if (edge == null) FastOutSlowInEasing else LinearEasing
    // 编辑、分享等页面只滑走上层，下面的影片保留在原位。
    return if (returning) {
        val underlay = if (fixedDetail) EnterTransition.None
            else slideInHorizontally(tween(duration, easing = easing)) { -direction * it / 5 }
        underlay togetherWith slideOutHorizontally(tween(duration, easing = easing)) { direction * it }
    } else {
        val underlay = if (fixedDetail) ExitTransition.None
            else slideOutHorizontally(tween(duration, easing = easing)) { -direction * it / 5 }
        slideInHorizontally(tween(duration, easing = easing)) { it } togetherWith underlay
    }
}

// 阴影贴着整页的实际边缘，进场、侧滑、取消和松手收尾共用同一位置。
@Composable
internal fun Modifier.pageShadow(): Modifier {
    val pageX = remember { mutableFloatStateOf(0f) }
    val dark = colors.dark
    return onGloballyPositioned { pageX.floatValue = it.positionInRoot().x }.drawWithCache {
        val shade = Brush.horizontalGradient(
            0f to Color.Black.copy(if (dark) .48f else .23f),
            .32f to Color.Black.copy(if (dark) .21f else .105f),
            1f to Color.Black.copy(if (dark) .11f else .05f),
            endX = 26.dp.toPx()
        )
        onDrawBehind {
            val x = pageX.floatValue
            val exposed = abs(x)
            if (exposed > 0f && exposed < size.width) {
                val progress = exposed / size.width
                withTransform({
                    if (x > 0f) scale(-1f, 1f, Offset.Zero) else translate(left = size.width)
                }) {
                    drawRect(shade, size = Size(exposed, size.height), alpha = 1f - progress * progress)
                }
            }
        }
    }
}

// 手指离开后，过渡还会完成或回弹。在整个过渡期间保持返回方向，避免改用进场动画。
@Composable
internal fun isBackPreview(gestures: State<NavigationEventTransitionState>): Boolean {
    val t = LocalNavAnimatedContentScope.current.transition
    if (t.currentState == t.targetState) return false
    return remember(t.currentState, t.targetState) { gestures.value is NavigationEventTransitionState.InProgress }
}

internal fun GraphicsLayerScope.backEdge(progress: Float) {
    val amount = (abs(progress) * 4f).coerceAtMost(1f)
    clip = amount > 0f
    if (clip) shape = RoundedCornerShape(26.dp * amount)
    shadowElevation = 16.dp.toPx() * amount
}

// 页内返回使用带方向的进度，左边缘为正、右边缘为负。普通返回没有进度事件。
@Composable
internal fun backProgress(enabled: Boolean = true, onBack: () -> Unit): State<Float> {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    val commit by rememberUpdatedState(onBack)
    PredictiveBackHandler(enabled) { events ->
        try {
            events.collect { event ->
                if (!reduced) progress.snapTo(
                    if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -event.progress else event.progress
                )
            }
            val p = progress.value
            if (p != 0f) progress.animateTo(sign(p), tween((160 * (1f - abs(p))).toInt(), easing = LinearOutSlowInEasing))
            commit()
            progress.snapTo(0f)
        } catch (cancelled: CancellationException) {
            scope.launch { progress.animateTo(0f, tween(155, easing = LinearOutSlowInEasing)) }
            throw cancelled
        }
    }
    return progress.asState()
}

internal fun Modifier.dismissOnBack(progress: State<Float>): Modifier = graphicsLayer {
    val p = abs(progress.value)
    scaleX = 1f - .12f * p
    scaleY = scaleX
    translationX = progress.value * 26.dp.toPx()
    translationY = p * 16.dp.toPx()
    alpha = 1f - p * p * p
}

@Composable
internal fun Modifier.slideDownOnBack(progress: State<Float>): Modifier {
    val height = LocalWindowInfo.current.containerSize.height
    return graphicsLayer { translationY = abs(progress.value) * height }
}

@Composable
internal fun JournalAlert(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null
) {
    // 在对话框自己的窗口注册，返回只走取消操作。
    val cinema = colors.isCinema
    val shape = if (cinema) RoundedCornerShape(colors.card) else AlertDialogDefaults.shape
    AlertDialog(onDismissRequest = onDismissRequest, title = title, shape = shape,
        containerColor = if (cinema) Color.Transparent else AlertDialogDefaults.containerColor,
        text = if (cinema) ({
            Column {
                Column(Modifier.weight(1f, fill = false)) { text() }
                EmbossedDivider(Modifier.padding(top = 14.dp))
            }
        }) else text,
        confirmButton = confirmButton, dismissButton = dismissButton,
        modifier = Modifier.composed { dismissOnBack(backProgress(onBack = onDismissRequest)) }
            .tactileSurface(colors.cinema.surface, shape, elevation = 3.5.dp))
}

// 日历和菜单各有独立的焦点窗口，Activity 的返回分发器收不到它们的手势。
@RequiresApi(34)
private fun View.popupBack(reduced: Boolean, close: () -> Unit): () -> Unit {
    val dispatcher = findOnBackInvokedDispatcher()
    val callback = object : OnBackAnimationCallback {
        override fun onBackStarted(backEvent: BackEvent) { animate().cancel() }
        override fun onBackProgressed(backEvent: BackEvent) {
            if (reduced) return
            scaleX = 1f - .16f * backEvent.progress
            scaleY = scaleX
            alpha = 1f - .68f * backEvent.progress * backEvent.progress
        }
        override fun onBackCancelled() {
            animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(155).start()
        }
        override fun onBackInvoked() = close()
    }
    dispatcher?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
    return { dispatcher?.unregisterOnBackInvokedCallback(callback) }
}

internal fun DatePickerDialog.showWithBackPreview(reduced: Boolean) {
    show()
    if (Build.VERSION.SDK_INT >= 34) {
        val remove = window?.decorView?.popupBack(reduced, ::cancel) ?: return
        setOnDismissListener { remove() }
    }
}

// 先试下方，放不下就翻到上方。两边都短时，列表在较大的一侧滚动。
private class MenuPosition(val above: Int, val below: Int, val inset: Int) : DropdownMenuPopupPositionProvider {
    override var transformOrigin by mutableStateOf(TransformOrigin.Center)
        private set

    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize
    ): IntOffset {
        val width = popupContentSize.width
        val left = anchorBounds.left - inset
        val right = anchorBounds.right + inset - width
        val alignRight = if (layoutDirection == LayoutDirection.Rtl) right >= 0 else left + width > windowSize.width
        val x = (if (alignRight) right else left).coerceIn(0, (windowSize.width - width).coerceAtLeast(0))
        val down = popupContentSize.height <= below || below >= above
        val y = if (down) anchorBounds.bottom else anchorBounds.top - popupContentSize.height
        val pivot = ((anchorBounds.center.x - x).toFloat() / width).coerceIn(0f, 1f)
        transformOrigin = TransformOrigin(pivot, if (down) 0f else 1f)
        return IntOffset(x, y)
    }
}

@Composable
internal fun JournalMenuPopup(
    expanded: Boolean, dismiss: () -> Unit, slide: MenuSlide, modifier: Modifier = Modifier,
    anchor: Rect? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val predictive = Build.VERSION.SDK_INT >= 34
    val shape = colors.cardShape(23.dp)
    val close by rememberUpdatedState(dismiss)
    val scroll = rememberScrollState()
    // 让投影在弹窗边界内收完，玻璃和滚动内容只裁到内层圆角。
    val inset = 12.dp
    val density = LocalDensity.current
    val safe = WindowInsets.safeDrawing
    val source = slide.source
    val bounds = if (source != null && source.isAttached) {
        (anchor ?: Rect(Offset.Zero, source.size.toSize())).translate(source.positionInWindow())
    } else Rect.Zero
    val above = bounds.top.toInt() - safe.getTop(density)
    val below = LocalWindowInfo.current.containerSize.height - safe.getBottom(density) - bounds.bottom.toInt()
    val position = remember(above, below, density) { MenuPosition(above, below, with(density) { inset.roundToPx() }) }
    val height = with(density) { (maxOf(above, below).toDp() - inset * 2).coerceAtLeast(64.dp) }
    val panel = Modifier.pointerInput(inset) {
        val edge = inset.toPx()
        awaitEachGesture {
            val p = awaitFirstDown().position
            val outside = p.x < edge || p.y < edge || p.x >= size.width - edge || p.y >= size.height - edge
            if (outside && waitForUpOrCancellation() != null) close()
        }
    }.padding(inset).heightIn(max = height).then(modifier).widthIn(min = 178.dp)
        .menuPanel(slide, dismiss)
        .then(if (colors.isCinema) Modifier.dropShadow(shape, Shadow(2.5.dp, colors.cinema.surface.shadow, offset = DpOffset(0.dp, 1.dp)))
            else Modifier.dropShadow(shape, Shadow(6.dp, Color.Black.copy(.18f), offset = DpOffset(0.dp, 2.dp)))
                .dropShadow(shape, Shadow(2.dp, Color.Black.copy(.08f), offset = DpOffset(0.dp, 1.dp))))
        .frostedSurface(FrostKind.Menu, shape).padding(horizontal = 6.dp)
    DropdownMenuPopup(expanded, dismiss, popupPositionProvider = position,
        properties = PopupProperties(focusable = true, dismissOnClickOutside = !predictive)) {
        if (Build.VERSION.SDK_INT >= 34) {
            val view = LocalView.current
            val reduced = LocalReducedMotion.current
            DisposableEffect(view, reduced) {
                val remove = view.popupBack(reduced) { close() }
                // 默认菜单在边缘按下时就关闭。等到抬手，系统接手滑动时会先送来 CANCEL。
                val popup = view.rootView
                var outside = false
                popup.setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> outside = event.x < 0 || event.y < 0 ||
                            event.x >= v.width || event.y >= v.height
                        MotionEvent.ACTION_CANCEL -> outside = false
                        MotionEvent.ACTION_UP -> if (outside) {
                            outside = false
                            v.performClick()
                            close()
                            return@setOnTouchListener true
                        }
                    }
                    outside
                }
                onDispose {
                    popup.setOnTouchListener(null)
                    remove()
                }
            }
        }
        DisposableEffect(slide) { onDispose { slide.panel = null } }
        slide.FollowPointer(scroll)
        Column(panel.verticalScroll(scroll).padding(vertical = 8.dp)) {
            CompositionLocalProvider(LocalMenuSlide provides slide) { content() }
        }
    }
}
