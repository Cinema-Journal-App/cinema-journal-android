package app.yingjian.android

import android.os.Build
import android.view.Window
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlinx.coroutines.flow.drop

@Composable
internal fun JournalSystemBars(window: Window, dark: Boolean, projecting: Boolean = false) {
    val bars = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    if (projecting) {
        // 系统在侧滑时可能拉出系统栏。手势取消或只翻回海报时仍在放映，恢复全屏。
        val events = checkNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher.transitionState
        LaunchedEffect(window, events) {
            events.drop(1).collect { state ->
                if (state == NavigationEventTransitionState.Idle) bars.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    LifecycleResumeEffect(window, dark, projecting) {
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        bars.isAppearanceLightStatusBars = !dark
        bars.isAppearanceLightNavigationBars = !dark
        val previous = bars.systemBarsBehavior
        if (projecting) {
            // 手势模式下要保留两侧的系统返回区，否则第一下侧滑会被放映画廊接收。
            val edges = ViewCompat.getRootWindowInsets(window.decorView)?.getInsets(WindowInsetsCompat.Type.systemGestures())
            bars.systemBarsBehavior = if (edges != null && (edges.left > 0 || edges.right > 0))
                WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            else WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        }
        onPauseOrDispose {
            if (projecting) {
                bars.show(WindowInsetsCompat.Type.systemBars())
                bars.systemBarsBehavior = previous
            }
        }
    }
}

@Composable
internal fun DialogSystemBars(dark: Boolean = true) {
    val dialog = LocalView.current.parent as? DialogWindowProvider ?: return
    // 系统栏下面是居中表单的暗色遮罩、相机或原图黑底。
    val reduced = LocalReducedMotion.current
    LaunchedEffect(dialog.window, reduced) {
        dialog.window.setWindowAnimations(if (reduced) 0 else R.style.JournalPanelMotion)
    }
    JournalSystemBars(dialog.window, dark)
}

internal val topInset: Dp
    @Composable get() = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()

// 键盘由页面统一避让。滚动列表只把剩余的导航区留在内容末尾。
internal val bottomInset: Dp
    @Composable get() {
        val nav = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
        return (nav - WindowInsets.ime.asPaddingValues().calculateBottomPadding()).coerceAtLeast(0.dp)
    }

@Composable
internal fun BoxScope.NavigationShade() {
    val paper = colors.paper
    val clear = paper.copy(alpha = 0f)
    val height = bottomInset
    val buttons = WindowInsets.tappableElement.asPaddingValues()
    if (height > 0.dp) {
        val keys = buttons.calculateBottomPadding() > 0.dp
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(height + 18.dp)
            .background(Brush.verticalGradient(0f to clear,
                .66f to paper.copy(if (keys) .88f else .30f), 1f to paper.copy(if (keys) .96f else .64f))))
    }
    // 横屏三键在屏幕一侧，挖孔所在的另一侧仍显示完整背景。
    val direction = LocalLayoutDirection.current
    val left = buttons.calculateLeftPadding(direction)
    val right = buttons.calculateRightPadding(direction)
    if (left > 0.dp || right > 0.dp) {
        val edge = paper.copy(.88f)
        Box(Modifier.align(if (left > 0.dp) AbsoluteAlignment.CenterLeft
            else AbsoluteAlignment.CenterRight).fillMaxHeight().width(maxOf(left, right) + 18.dp)
            .background(if (left > 0.dp) Brush.horizontalGradient(0f to edge, .5f to edge, 1f to clear)
                else Brush.horizontalGradient(0f to clear, .5f to edge, 1f to edge)))
    }
}
