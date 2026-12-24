package app.yingjian.android

import android.app.DatePickerDialog
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.RequiresApi
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpOffset
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventTransitionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

internal val LocalReducedMotion = staticCompositionLocalOf { false }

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
    detail: Boolean, reduced: Boolean, returning: Boolean = false, edge: Int? = null
): ContentTransform {
    if (reduced) return EnterTransition.None togetherWith ExitTransition.None
    val direction = if (edge == NavigationEvent.EDGE_RIGHT) -1 else 1
    val duration = when {
        detail && returning -> posterReturnMillis
        detail -> 420
        else -> 300
    }
    val easing = if (edge == null) FastOutSlowInEasing else LinearEasing
    // 详情下的列表保持原位，海报的目标坐标不随页面移动。
    val underlay = if (detail) 0 else -direction
    return if (returning) {
        slideInHorizontally(tween(duration, easing = easing)) { underlay * it / 5 } togetherWith
            slideOutHorizontally(tween(duration, easing = easing)) { direction * it }
    } else {
        slideInHorizontally(tween(duration, easing = easing)) { it } togetherWith
            slideOutHorizontally(tween(duration, easing = easing)) { underlay * it / 5 }
    }
}

// 点击时导航只维护场景的存活时间，详情从同一个 Transition 读取进退进度。
internal fun detailClickEnterTransition(): ContentTransform =
    slideInHorizontally(tween(detailEntryMillis, easing = LinearEasing)) { 0 } togetherWith ExitTransition.None

internal fun detailClickPopTransition(): ContentTransform =
    EnterTransition.None togetherWith slideOutHorizontally(tween(detailExitMillis, easing = LinearEasing)) { 0 }

// 详情手势返回：路由包装层不水平滑出也不淡入淡出，只提供时长让 NavDisplay 连续 seek 与收尾；
// 位移、缩放、圆角和裁切统一由详情根容器的 detailWholePageLayer 承担。
internal fun detailBackTransition(): ContentTransform {
    val slide = slideOutHorizontally(tween(detailGestureMillis, easing = LinearEasing)) { 0 }
    return ContentTransform(targetContentEnter = EnterTransition.None, initialContentExit = slide)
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
    AlertDialog(onDismissRequest = onDismissRequest, title = title, text = text,
        confirmButton = confirmButton, dismissButton = dismissButton,
        modifier = Modifier.composed { dismissOnBack(backProgress(onBack = onDismissRequest)) })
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

@Composable
internal fun JournalMenu(
    expanded: Boolean, dismiss: () -> Unit, modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val predictive = Build.VERSION.SDK_INT >= 34
    val shape = RoundedCornerShape(23.dp)
    DropdownMenu(expanded, dismiss,
        modifier.widthIn(min = 178.dp).frostedSurface(FrostKind.Menu, shape).padding(horizontal = 6.dp),
        shape = shape, containerColor = Color.Transparent, tonalElevation = 0.dp,
        shadowElevation = 10.dp, offset = DpOffset(0.dp, 6.dp), properties = PopupProperties(
        focusable = true, dismissOnClickOutside = !predictive
    )) {
        if (Build.VERSION.SDK_INT >= 34) {
            val view = LocalView.current
            val close by rememberUpdatedState(dismiss)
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
        content()
    }
}
