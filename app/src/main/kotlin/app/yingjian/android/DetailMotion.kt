package app.yingjian.android

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.*
import androidx.compose.runtime.*

// 一次浏览只有一个进度来源。手指按住时冻结展开进度，松手后从实际画面继续。
internal class DetailMotion(initial: Browsing, reduced: Boolean) {
    var last = initial
    val entry = mutableFloatStateOf(if (reduced) 1f else 0f)
    val exit = mutableFloatStateOf(0f)
    var opening by mutableStateOf(!reduced)
    var gesture by mutableStateOf<DetailGesture?>(null)

    // 快速松手会提前开始收束。按海报飞行的进度恢复渐变，半张封面进入状态栏时也在渐变下方。
    fun controlsReveal(): Float {
        if (opening) return 1f - entry.floatValue.segment(.42f, .62f)
        val back = gesture
        val flight = if (back == null) exit.floatValue.segment(0f, clickLanding)
            else back.progress.segment(gestureTurn(back.edge, back.release), gestureLanding)
        return flight.segment(.19f, .34f)
    }

    fun follow(edge: Float, progress: Float) {
        val current = gesture
        if (current == null || current.edge != edge || current.cancelled) {
            gesture = DetailGesture(edge, progress)
        } else current.progress = progress
    }
}

internal class DetailGesture(val edge: Float, start: Float) {
    var progress by mutableFloatStateOf(start)
    var release by mutableFloatStateOf(1f)
    var cancelled by mutableStateOf(false)
}

// 从列表重新打开时，旧的收尾和回弹随本次组合一起撤销。翻页、编辑、分享保留原来的浏览。
@Composable
internal fun rememberDetailMotion(detail: Browsing?, reduced: Boolean, model: JournalModel): DetailMotion? {
    var outgoing by remember { mutableStateOf<DetailMotion?>(null) }
    val active = remember(detail != null) { detail?.let { DetailMotion(it, reduced) } }
    if (active != null && detail != null) SideEffect {
        active.last = detail
        outgoing = active
    }
    val motion = active ?: outgoing ?: return null
    val gesture = motion.gesture
    val changedFilm = detail != null && detail.current != detail.initialId
    LaunchedEffect(motion, detail == null, gesture, gesture?.cancelled, reduced, changedFilm) {
        if (detail == null) {
            when {
                reduced -> Unit
                motion.opening -> {
                    val start = motion.entry.floatValue
                    val offset = gesture?.progress ?: 0f
                    // 即使纸面才刚展开，手指也可能已经拖出了很长一段。
                    val duration = (maxOf(start, offset) * detailExitMillis).toInt()
                    animate(1f, 0f, animationSpec = tween(duration, easing = FastOutSlowInEasing)) { left, _ ->
                        motion.entry.floatValue = start * left
                        gesture?.progress = offset * left
                    }
                }
                gesture != null -> {
                    gesture.release = gesture.progress
                    val duration = ((1f - gesture.release) * detailGestureMillis).toInt()
                    animate(gesture.release, 1f, animationSpec = tween(duration, easing = LinearEasing)) { p, _ ->
                        gesture.progress = p
                    }
                }
                else -> animate(0f, 1f, animationSpec = tween(detailExitMillis, easing = LinearEasing)) { t, _ ->
                    motion.exit.floatValue = t
                }
            }
            outgoing = null
            return@LaunchedEffect
        }
        if (reduced || changedFilm) {
            motion.entry.floatValue = 1f
            motion.opening = false
        }
        if (gesture != null) {
            if (!gesture.cancelled) return@LaunchedEffect
            val start = motion.entry.floatValue
            val offset = gesture.progress
            animate(0f, 1f, animationSpec = tween(if (motion.opening) 240 else 175, easing = landingCurve)) { t, _ ->
                motion.entry.floatValue = start + (1f - start) * t
                gesture.progress = offset * (1f - t)
            }
            motion.gesture = null
        } else if (motion.opening) {
            animate(0f, 1f, animationSpec = tween(detailEntryMillis, easing = LinearEasing)) { t, _ ->
                if (model.state.value.detail != null && motion.gesture == null) motion.entry.floatValue = t
            }
        }
        if (motion.entry.floatValue == 1f) motion.opening = false
    }
    return motion
}

@Composable
internal fun DetailBackHandler(motion: DetailMotion, reduced: Boolean, model: JournalModel) {
    val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
    DisposableEffect(dispatcher, motion, reduced) {
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                if (reduced || (backEvent.progress == 0f && motion.gesture == null)) return
                val edge = if (backEvent.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                motion.follow(edge, backEvent.progress)
            }

            override fun handleOnBackCancelled() { motion.gesture?.cancelled = true }

            override fun handleOnBackPressed() {
                if (model.state.value.screens.last() == Page.Detail) model.back()
            }
        }
        dispatcher.addCallback(callback)
        onDispose { callback.remove() }
    }
}
