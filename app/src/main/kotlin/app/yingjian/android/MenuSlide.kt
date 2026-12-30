package app.yingjian.android

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

@Composable
internal fun JournalMenu(
    modifier: Modifier = Modifier, enabled: Boolean = true, onOpen: () -> Unit = {},
    anchor: @Composable (open: () -> Unit) -> Unit,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val slide = remember { MenuSlide() }
    val open = { onOpen(); expanded = true }
    val close = { expanded = false }
    Box(if (enabled) Modifier.menuPress(slide, close) { open(); true } else Modifier) {
        anchor(open)
        JournalMenuPopup(expanded, close, slide, modifier) { content(close) }
    }
}

internal class MenuOption(val opensSubmenu: Boolean, val select: () -> Unit) {
    var bounds by mutableStateOf(Rect.Zero)
}

// 手势留在按下时的窗口，菜单另有窗口。统一换到弹窗根节点的坐标再命中可见部分。
internal class MenuSlide {
    var source: LayoutCoordinates? = null
    var panel by mutableStateOf<LayoutCoordinates?>(null)
    val options = mutableStateListOf<MenuOption>()
    var pointer by mutableStateOf(Offset.Unspecified)
    val position by derivedStateOf {
        val menu = panel
        if (pointer.isSpecified && menu != null && menu.isAttached) {
            pointer - menu.positionOnScreen() + menu.positionInRoot()
        } else Offset.Unspecified
    }
    val highlighted by derivedStateOf {
        val point = position
        if (point.isSpecified) options.firstOrNull { point in it.bounds } else null
    }
}

@Composable
internal fun Modifier.menuPress(slide: MenuSlide, dismiss: () -> Unit, open: (Offset) -> Boolean): Modifier =
    onGloballyPositioned { slide.source = it }.menuGesture(slide, dismiss) { point ->
        if (open(point)) slide.source else null
    }

// 切到子菜单后原来的行会消失，让整个面板接着跟踪同一根手指。
@Composable
internal fun Modifier.menuPanel(slide: MenuSlide, dismiss: () -> Unit): Modifier =
    onGloballyPositioned { slide.panel = it }.menuGesture(slide, dismiss) { point ->
        val panel = slide.panel ?: return@menuGesture null
        val start = panel.localToRoot(point)
        val item = slide.options.firstOrNull { it.opensSubmenu && start in it.bounds } ?: return@menuGesture null
        item.select()
        panel
    }

@Composable
private fun Modifier.menuGesture(
    slide: MenuSlide, dismiss: () -> Unit, begin: (Offset) -> LayoutCoordinates?
): Modifier {
    val show by rememberUpdatedState(begin)
    val close by rememberUpdatedState(dismiss)
    return pointerInput(slide) {
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            val slop = viewConfiguration.touchSlop
            // 长按成立前，轻点、滚动、地图缩放都由原控件处理。
            val moved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                do {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                } while (change.pressed && !change.isConsumed && (change.position - down.position).getDistance() <= slop)
            }
            if (moved != null) return@awaitEachGesture
            val origin = show(down.position) ?: return@awaitEachGesture
            var released = false
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                    if (change.isConsumed) break
                    val up = change.changedToUp()
                    change.consume()
                    if (slide.pointer.isSpecified || (change.position - down.position).getDistance() > slop) {
                        slide.pointer = origin.localToScreen(change.position)
                    }
                    if (up) {
                        released = true
                        if (slide.pointer.isSpecified) (slide.highlighted?.select ?: close)()
                        break
                    }
                }
            } finally {
                slide.pointer = Offset.Unspecified
                if (!released) close()
            }
        }
    }
}

internal val LocalMenuSlide = staticCompositionLocalOf<MenuSlide> { error("JournalMenu") }

@Composable
internal fun Modifier.menuOption(onClick: () -> Unit, opensSubmenu: Boolean = false): Modifier {
    val slide = LocalMenuSlide.current
    val click by rememberUpdatedState(onClick)
    val option = remember(opensSubmenu) { MenuOption(opensSubmenu) { click() } }
    DisposableEffect(slide, option) {
        slide.options.add(option)
        onDispose { slide.options.remove(option) }
    }
    val tint = colors.ink.copy(alpha = .1f)
    return onGloballyPositioned { option.bounds = it.boundsInRoot() }
        .drawBehind { if (slide.highlighted === option) drawRect(tint) }
}

@Composable
internal fun MenuSlide.FollowPointer(scroll: ScrollState) {
    val edge = with(LocalDensity.current) { 24.dp.toPx() }
    val speed by remember(this, edge, scroll) {
        derivedStateOf {
            val point = position
            val bounds = panel?.takeIf { it.isAttached }?.boundsInRoot()
            when {
                !point.isSpecified || bounds == null || point !in bounds -> 0f
                point.y < bounds.top + edge && scroll.canScrollBackward -> point.y - bounds.top - edge
                point.y > bounds.bottom - edge && scroll.canScrollForward -> point.y - bounds.bottom + edge
                else -> 0f
            } * 16f
        }
    }
    if (speed == 0f) return
    LaunchedEffect(scroll) {
        scroll.scroll {
            var previous = withFrameNanos { it }
            while (speed != 0f) {
                val now = withFrameNanos { it }
                val dt = (now - previous) / 1_000_000_000f
                previous = now
                if (scrollBy(speed * dt) == 0f) break
            }
        }
    }
}
