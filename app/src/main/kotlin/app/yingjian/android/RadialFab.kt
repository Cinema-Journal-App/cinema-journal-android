package app.yingjian.android

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlin.math.*

private val fanRadius = 108.dp
private const val holdMillis = 250L

internal enum class Shortcut(val angle: Float, val label: String, val tag: String, val action: TicketAction?) {
    Album(172f, "从相册识票", "quickAlbum", TicketAction.Pick),
    Camera(135f, "扫描纸质票", "quickCamera", TicketAction.Capture),
    Manual(98f, "手动录入", "quickManual", null);

    private val radians = Math.toRadians(angle.toDouble())
    val direction = Offset(cos(radians).toFloat(), -sin(radians).toFloat())
}

internal fun radialHit(delta: Offset, radius: Float): Shortcut? {
    if (delta.getDistance() < radius * .45f) return null
    val angle = Math.toDegrees(atan2(-delta.y, delta.x).toDouble()).toFloat()
    fun distance(node: Shortcut): Float {
        val difference = abs(angle - node.angle)
        return min(difference, 360f - difference)
    }
    return Shortcut.entries.minBy(::distance).takeIf { distance(it) <= 22f }
}

@Composable
internal fun BoxScope.RadialFab(end: Dp, bottom: Dp, edit: (TicketAction?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Shortcut?>(null) }
    val haptic = LocalHapticFeedback.current
    val reduced = LocalReducedMotion.current
    val currentEdit by rememberUpdatedState(edit)
    fun dismiss() {
        expanded = false
        selected = null
    }
    fun open() {
        expanded = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    fun choose(node: Shortcut?) {
        dismiss()
        currentEdit(node?.action)
    }
    fun tap() {
        if (expanded) dismiss() else {
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            choose(null)
        }
    }
    BackHandler(expanded) { dismiss() }
    if (expanded) {
        Spacer(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
    }
    Box(Modifier.matchParentSize().padding(end = end, bottom = bottom), contentAlignment = Alignment.BottomEnd) {
        if (expanded) {
            FanLight(reduced)
            Shortcut.entries.forEach { node ->
                FanNode(node, selected == node, reduced) { choose(node) }
            }
        }
        Box(Modifier.size(56.dp).testTag("add").semantics {
            role = Role.Button
            contentDescription = "新增记录"
            onClick { tap(); true }
            onLongClick("识票快捷菜单") { open(); true }
        }.pointerInput(haptic) {
            val radius = fanRadius.toPx()
            val threshold = 18.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                pressed = true
                val center = size.toSize().center
                val wasOpen = expanded
                var dragged = false
                try {
                    while (true) {
                        val event = if (expanded) awaitPointerEvent() else {
                            val elapsed = currentEvent.changes.first().uptimeMillis - down.uptimeMillis
                            withTimeoutOrNull((holdMillis - elapsed).coerceAtLeast(1L)) { awaitPointerEvent() }
                        }
                        if (event == null) {
                            open()
                            continue
                        }
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || change.isConsumed) {
                            dismiss()
                            break
                        }
                        change.consume()
                        if ((change.position - down.position).getDistance() > threshold) dragged = true
                        if (!expanded && (dragged || change.uptimeMillis - down.uptimeMillis >= holdMillis)) open()
                        if (expanded) {
                            val hit = radialHit(change.position - center, radius)
                            if (hit != selected) {
                                selected = hit
                                if (hit != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                        if (!change.pressed) {
                            when {
                                selected != null -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                    choose(selected)
                                }
                                wasOpen -> dismiss()
                                !expanded -> tap()
                                dragged -> dismiss()
                            }
                            break
                        }
                    }
                } finally {
                    pressed = false
                    selected = null
                }
            }
        }) {
            Spacer(Modifier.fillMaxSize().amberButton(pressed && !expanded))
        }
    }
}

@Composable
private fun FanLight(reduced: Boolean) {
    val dark = colors.dark
    val progress = remember(reduced) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(progress) { if (!reduced) progress.animateTo(1f, tween(160)) }
    Spacer(Modifier.size(220.dp).graphicsLayer {
        transformOrigin = TransformOrigin(1f - 28f / 220, 1f - 28f / 220)
        alpha = progress.value
        scaleX = progress.value
        scaleY = scaleX
    }.drawWithCache {
        val origin = Offset(size.width - 28.dp.toPx(), size.height - 28.dp.toPx())
        val radius = fanRadius.toPx()
        val reach = radius * 1.68f
        val veil = if (dark) Color(0xff141519) else Color(0xfffffbf1)
        val gradient = Brush.radialGradient(List(17) {
            val t = it / 16f
            veil.copy(alpha = .92f * (1f - t * t * (3f - 2f * t)))
        }, origin, reach)
        onDrawBehind {
            drawArc(gradient, 180f, 90f, true, origin - Offset(reach, reach), Size(reach * 2, reach * 2))
            drawArc(if (dark) Color(0x66ffffff) else Color(0x55000000), 180f, 90f, false,
                origin - Offset(radius, radius), Size(radius * 2, radius * 2), style = Stroke(1.dp.toPx()))
        }
    })
}

@Composable
private fun FanNode(node: Shortcut, selected: Boolean, reduced: Boolean, choose: () -> Unit) {
    val travel = remember(reduced) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(travel) {
        if (!reduced) {
            delay(node.ordinal * 28L)
            travel.animateTo(1f, spring(dampingRatio = .68f, stiffness = 460f))
        }
    }
    val scale by animateFloatAsState(if (selected && !reduced) 1.1f else 1f, if (reduced) snap() else tween(150))
    Row(Modifier.offset {
        val d = node.direction * (fanRadius.toPx() * travel.value)
        IntOffset((d.x - 3.dp.toPx()).roundToInt(), (d.y - 3.dp.toPx()).roundToInt())
    }.graphicsLayer {
        transformOrigin = TransformOrigin(1f - 25.dp.toPx() / size.width, .5f)
        alpha = travel.value.coerceIn(0f, 1f)
        scaleX = travel.value
        scaleY = scaleX
    }, verticalAlignment = Alignment.CenterVertically) {
        // 最上方的标签抬高，给斜下方扫描按钮的放大动画留空。
        val lift = if (node == Shortcut.Manual) (-18).dp else 0.dp
        Text(node.label, Modifier.offset(y = lift).padding(end = 10.dp).graphicsLayer {
            transformOrigin = TransformOrigin(1f, .5f)
            scaleX = scale
            scaleY = scale
        }.background(if (selected) Color(0xffce4a09) else Color(0xed33363c), CircleShape)
            .padding(horizontal = 8.dp, vertical = 4.dp).clearAndSetSemantics { },
            fontSize = 12.sp, color = Color.White, maxLines = 1)
        RigoDiscButton(node.label, choose, Modifier.testTag(node.tag), radial = true, selected = selected) { tint ->
            when (node) {
                Shortcut.Album -> JournalImage("action_album", "", Modifier.size(24.dp), tint)
                Shortcut.Camera -> JournalImage("action_camera", "", Modifier.size(24.dp), tint)
                Shortcut.Manual -> Icon(Icons.Default.Edit, null, Modifier.size(24.dp), tint)
            }
        }
    }
}
