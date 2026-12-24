package app.yingjian.android

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.BackEventCompat
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import kotlin.math.abs

@Composable
fun Detail(ui: JournalState, model: JournalModel, reduce: Boolean, confirmDelete: (Film) -> Unit) {
    var last by remember { mutableStateOf(ui.detail) }
    SideEffect { if (ui.detail != null) last = ui.detail }
    val scope = ui.detail ?: last ?: return
    val library = ui.shelf?.library ?: return
    val ids by rememberUpdatedState(remember(scope.ids, library) {
        scope.ids.filter { library.byId.containsKey(it) }
    })
    if (ids.isEmpty()) return
    val pager = rememberPagerState(initialPage = ids.indexOf(scope.current).coerceAtLeast(0)) { ids.size }
    LaunchedEffect(pager, ids, ui.detail != null) {
        if (ui.detail == null) {
            pager.stopScroll()
            return@LaunchedEffect
        }
        // 退场途中打开另一张时，导航仍可能复用同一个 Pager。
        val target = ids.indexOf(scope.current)
        if (target >= 0 && target != pager.currentPage) pager.scrollToPage(target)
        // 翻页尚未吸附时点返回，列表落点也要和屏幕上的页码一致。
        snapshotFlow { pager.currentPage }.collect { page -> ids.getOrNull(page)?.let(model::view) }
    }
    val page = pager.currentPage.coerceIn(ids.indices)
    val selected = library.byId.getValue(ids[page])
    val registry = LocalDetailExit.current
    val view = LocalView.current
    val onBackDispatcher = remember(view) { view.findViewTreeOnBackPressedDispatcherOwner()?.onBackPressedDispatcher }
    val density = LocalDensity.current
    val navTransition = LocalNavAnimatedContentScope.current.transition
    val sideProgress by navTransition.animateFloat(
        transitionSpec = { if (registry?.gestureExit == true) tween(detailGestureMillis, easing = LinearEasing) else snap() },
        label = "详情整页返回"
    ) { if (it == EnterExitState.PostExit) 1f else 0f }
    val pullThresholdPx = with(density) { detailPullThreshold.toPx() }
    val pullResistancePx = with(density) { detailPullResistance.toPx() }
    val pullSlopPx = with(density) { 8.dp.toPx() }
    val cornerStartPx = with(density) { 28.dp.toPx() }
    val minTargetPx = with(density) { 24.dp.toPx() }
    val shadowPx = with(density) { 20.dp.toPx() }
    val topSafePx = WindowInsets.safeDrawing.getTop(density).toFloat()
    val bottomSafePx = WindowInsets.safeDrawing.getBottom(density).toFloat()
    val pull = remember { DetailPullState() }
    pull.bind(pullThresholdPx, pullResistancePx, pullSlopPx, reduce, onBackDispatcher)

    val leaving = ui.detail == null
    var returning by remember { mutableStateOf(false) }
    val reopening = returning && !leaving
    val firstFilm = ids[page] == scope.initialId
    val reversingEntry = remember(leaving) {
        leaving && firstFilm && navTransition.currentState == EnterExitState.PreEnter
    }
    val isClickExit = leaving && !reversingEntry && !pull.interrupted
    val posterRects = remember { mutableStateMapOf<String, Rect>() }
    var pageOriginRest by remember { mutableStateOf(Offset.Zero) }
    var pageSize by remember { mutableStateOf(IntSize.Zero) }
    val currentId = ids[page]
    val targetKey = sourcePosterWindowKey(scope.origin, currentId, scope.featured == currentId)
    val entrySource = remember(targetKey) { registry?.sources?.get(targetKey) }
    val entering = firstFilm && navTransition.currentState == EnterExitState.PreEnter && entrySource != null
    val click = pull.interrupted ||
        (!reduce && !pull.session && registry?.gestureExit != true && (leaving || reopening || entering))
    val clickClock by navTransition.animateFloat(
        transitionSpec = {
            if (!click) snap() else tween(if (isClickExit) detailExitMillis else detailEntryMillis, easing = LinearEasing)
        }, label = "详情点击转场"
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    // 大列表首次布局可能跨过多个刷新周期。起步时限制单帧跳幅，将余下路程
    // 按导航剩余时间分配，保持海报、纸面和工具栏同时落定。
    var elapsed by remember(click, isClickExit) { mutableFloatStateOf(0f) }
    pull.entryTime = if (click && !leaving) ({ elapsed }) else null
    LaunchedEffect(click, isClickExit, reversingEntry, reopening, pull.interrupted, pull.held, leaving) {
        if (!click) return@LaunchedEffect
        val start = pull.interruptedAt
        if (start != null) {
            // 手指按住时冻结同一个进场画面，导航进入 Visible 也不替换飞行海报。
            elapsed = start
            if (pull.held) return@LaunchedEffect
            val offset = pull.entryDrag
            if (leaving) {
                val clock = clickClock.coerceAtLeast(.001f)
                snapshotFlow { clickClock }.collect {
                    val remaining = 1f - (1f - it / clock).segment(0f, clickLanding)
                    elapsed = start * remaining
                    pull.entryDrag = offset * remaining
                }
            } else {
                animate(0f, 1f, animationSpec = tween(240, easing = landingCurve)) { t, _ ->
                    elapsed = start + (1f - start) * t
                    pull.entryDrag = offset * (1f - t)
                }
                pull.interruptedAt = null
            }
            return@LaunchedEffect
        }
        if (reopening) {
            // 同一详情路由还在栈中，导航不会重新播放进场。
            animate(0f, 1f, animationSpec = tween(detailEntryMillis, easing = LinearEasing)) { value, _ -> elapsed = value }
            returning = false
            return@LaunchedEffect
        }
        if (leaving) returning = true
        if (reversingEntry) {
            // 从已经画到的位置倒放，避免突然补齐尚未展开的纸面。
            val start = elapsed
            val clock = clickClock.coerceAtLeast(.001f)
            snapshotFlow { clickClock }.collect { elapsed = start * (it / clock).coerceIn(0f, 1f) }
            return@LaunchedEffect
        }
        var previous = 0f
        snapshotFlow { if (isClickExit) 1f - clickClock else clickClock }.collect { now ->
            if (now > previous) {
                val step = (1f - elapsed) * (now - previous) / (1f - previous)
                elapsed += if (now < .7f) minOf(step, .065f) else step
                previous = now
            }
        }
    }
    val gesture = !pull.interrupted && registry?.gestureExit == true
    val source = if (isClickExit || gesture) registry?.sources?.get(targetKey) else entrySource
    val poster = posterRects[currentId]
    val canLand = source != null && poster != null && poster.width > 0 && poster.height > 0 &&
        sourceTargetUsable(source.rect, pageSize, topSafePx, bottomSafePx) &&
        posterWindowVisible(poster, pageSize, topSafePx, bottomSafePx)
    val fly = click && canLand
    val ticketGesture = gesture && canLand && source.endCornerPx == 0f
    // 进场被拖离原位时也要隐藏列表封面，落位后再交还给列表。
    val hideSource by remember(fly, isClickExit) {
        derivedStateOf { fly && (if (isClickExit) elapsed < clickLanding else pull.entryDrag > 0f) }
    }
    DisposableEffect(registry, targetKey, hideSource) {
        if (hideSource) registry?.clickSourceKey = targetKey
        onDispose { if (registry?.clickSourceKey == targetKey) registry.clickSourceKey = null }
    }

    fun currentP(): Float =
        if (reduce || pull.interrupted || registry?.gestureExit != true) 0f
        else sideProgress.coerceIn(0f, 1f)

    // 手指位移只更新图层，不触发详情重组；来源缩略图的隐藏/恢复由快照流维护。
    LaunchedEffect(registry, targetKey) {
        if (registry == null) return@LaunchedEffect
        snapshotFlow {
            val p = currentP()
            val source = registry.sources[targetKey]
            val usable = source != null && pageSize.width > 0 &&
                sourceTargetUsable(source.rect, pageSize, topSafePx, bottomSafePx)
            Pair(p, usable)
        }.collect { (p, usable) ->
            val key = if (p > 0.004f && p < gestureLanding && usable) targetKey else null
            if (registry.hiddenSourceKey != key) registry.hiddenSourceKey = key
        }
    }
    LaunchedEffect(navTransition, pull, registry) {
        // 取消时复位；提交后 PostExit 仍可能绘制一帧，保持落位直到销毁。
        snapshotFlow {
            navTransition.currentState == EnterExitState.Visible && navTransition.targetState == EnterExitState.Visible
        }.collect { visible ->
            if (visible && !pull.held) {
                pull.resetAfterSettle()
                registry?.gestureExit = false
                registry?.hiddenSourceKey = null
            }
        }
    }
    DisposableEffect(registry) {
        onDispose {
            registry?.hiddenSourceKey = null
            registry?.gestureExit = false
            pull.resetAfterSettle()
        }
    }

    val edgeRelease = remember(leaving) { if (leaving) sideProgress else 1f }
    fun gestureFrame(p: Float, pageSz: IntSize): DetailFrame {
        val w = pageSz.width.toFloat()
        val h = pageSz.height.toFloat()
        val edgeSign = registry?.edgeSign ?: 1f
        val isPull = pull.session
        val frameEdge = if (isPull) 0f else edgeSign
        val drag = minOf(p, pull.releaseProgress)
        val follow = if (isPull) Offset(0f, pullResistancePx * drag / pullRange) else Offset.Zero
        val prWin = posterRects[currentId]
        val prLocal = if (prWin != null) prWin.translate(-pageOriginRest) else Rect(w * .3f, h * .2f, w * .7f, h * .2f + w * .6f)
        val pVisible = prWin != null && posterWindowVisible(prWin, pageSz, topSafePx, bottomSafePx)
        return detailPageFrame(
            progress = p,
            edgeSign = frameEdge, followOffset = follow, releaseProgress = if (isPull) pull.releaseProgress else edgeRelease,
            pageSize = pageSz, pageOriginInWindow = pageOriginRest,
            posterLocal = prLocal, posterVisible = pVisible,
            target = registry?.sources?.get(targetKey)?.takeIf { sourceTargetUsable(it.rect, pageSz, topSafePx, bottomSafePx) },
            cornerStartPx = cornerStartPx, minTargetPx = minTargetPx, shadowPx = shadowPx
        )
    }

    val backdrop = rememberHazeState()
    // 只有飞行海报接过画面后才撤下正文。无可见落点时，整页一起离开。
    val contentGone by remember(fly, isClickExit) {
        derivedStateOf { fly && isClickExit && 1f - clickClock >= .18f }
    }
    fun reveal(start: Float, end: Float) = when {
        !click -> 1f
        isClickExit && !fly -> 1f
        isClickExit -> 1f - landingCurve.transform((1f - clickClock).segment(0f, .18f))
        else -> landingCurve.transform(elapsed.segment(start, end))
    }
    // 在共同父层上变换，海报、纸面和顶栏始终同步。
    Box(Modifier.fillMaxSize().graphicsLayer {
        val drag = pull.entryDrag
        if (drag > 0f && poster != null) {
            val center = poster.center - pageOriginRest
            transformOrigin = TransformOrigin(center.x / size.width, center.y / size.height)
        }
        scaleX = 1f - .24f * drag
        scaleY = scaleX
        translationY = pullResistancePx * drag / pullRange
    }) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    pageSize = coords.size
                    if (!pull.session && pull.entryDrag == 0f && currentP() <= 0.0005f) pageOriginRest = coords.positionInWindow()
                }
                .then(if (ui.screens.last() == Page.Detail) pull.releaseModifier() else Modifier)
                .detailWholePageLayer {
                    val t = elapsed
                    val w = size.width
                    val h = size.height
                    if (w <= 0f || h <= 0f || reduce) DetailFrame.Identity
                    else {
                        val pageSz = IntSize(w.toInt(), h.toInt())
                        val p = currentP()
                        when {
                            click && isClickExit && !fly -> detailPageFrame(
                                progress = t.segment(.12f, 1f), edgeSign = 0f, followOffset = Offset.Zero,
                                pageSize = pageSz, pageOriginInWindow = pageOriginRest, posterLocal = Rect.Zero,
                                posterVisible = false, target = null, cornerStartPx = cornerStartPx,
                                minTargetPx = minTargetPx, shadowPx = shadowPx, releaseProgress = 0f
                            )
                            click && isClickExit -> {
                                // 先收正文，再露出列表，避免两页文字透叠。
                                val paper = 1f - landingCurve.transform(t.segment(.18f, .74f))
                                DetailFrame(1f, 0f, 0f, .5f, .5f, 0f, 0f, w, h, 0f, 0f, paper)
                            }
                            p > 0.0001f -> {
                                val frame = gestureFrame(p, pageSz)
                                if (ticketGesture) frame.copy(alpha = 1f - p.segment(.84f, gestureLanding)) else frame
                            }
                            else -> DetailFrame(1f, 0f, 0f, .5f, .5f, 0f, 0f, w, h, 0f, 0f)
                        }
                    }
                }
                .then(if (contentGone) Modifier else Modifier.pageInput(Page.Detail, model))
                .testTag("detailRoot")
        ) {
            CompositionLocalProvider(LocalContentBackdrop provides backdrop) {
                // 纸面裁切不限制顶栏的触摸区域。正文退场后让列表直接接收下一次点击。
                Box(Modifier.fillMaxSize().detailWholePageLayer {
                    if (!click || isClickExit || source == null) DetailFrame.Identity
                    else {
                        val start = if (source.endCornerPx == 0f) ticketLift else 0f
                        if (elapsed < start) DetailFrame.Identity.copy(alpha = 0f)
                        else detailEntryPaperFrame(
                            landingCurve.transform(elapsed.segment(start, .85f)), source.rect.translate(-pageOriginRest),
                            source.cornerPx, IntSize(size.width.toInt(), size.height.toInt())
                        )
                    }
                }.background(colors.paper)) {
                    if (!contentGone) {
                        Box(Modifier.fillMaxSize().hazeSource(backdrop).graphicsLayer {
                            alpha = reveal(.12f, .92f)
                        }) {
                            val scrolls = remember(pager, ids) { mutableStateMapOf<Int, ScrollState>() }
                            val threshold = with(density) { 96.dp.toPx() }
                            val paper = colors.paper
                            // 整个窗口共用一层纸色。横滑时按两侧页面已滚动的距离混合，避免接缝。
                            fun shade(range: Float): Float {
                                fun at(index: Int) = ((scrolls[index]?.value ?: 0) / range).coerceIn(0f, 1f)
                                val index = pager.currentPage
                                val offset = pager.currentPageOffsetFraction
                                val start = at(index)
                                val end = at(if (offset > 0) index + 1 else index - 1)
                                return start + (end - start) * abs(offset)
                            }
                            DetailBackdrop(page, ids, library, reduce)
                            Box(Modifier.fillMaxWidth().height(560.dp)
                                .graphicsLayer { alpha = .75f * shade(threshold * 2) }.background(paper))
                            HorizontalPager(pager, key = { ids[it] }, modifier = Modifier.fillMaxSize().testTag("details")) { i ->
                                val film = library.byId.getValue(ids[i])
                                val scroll = rememberScrollState()
                                DisposableEffect(scrolls, i, scroll) {
                                    scrolls[i] = scroll
                                    onDispose { scrolls.remove(i) }
                                }
                                DetailPage(film, fly && film.id == currentId, model, ui.photoRevision, confirmDelete, pull, scroll,
                                    onPosterBounds = { rect ->
                                        if (!pull.session && pull.entryDrag == 0f && !leaving && registry?.gestureExit != true) {
                                            posterRects[film.id] = rect
                                        }
                                    })
                            }
                            Box(Modifier.fillMaxWidth().height(topInset + 74.dp)
                                .graphicsLayer { alpha = shade(threshold) }
                                .background(Brush.verticalGradient(0f to paper, .52f to paper.copy(.95f), 1f to paper.copy(0f))))
                        }
                    }
                }
                if (contentGone) return@CompositionLocalProvider
                DetailActions(position = page + 1, total = ids.size, modifier = Modifier.windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                    onBack = model::back,
                    onScreen = { model.play(start = selected.id) },
                    onShare = { model.share(ShareTarget(record = selected.id)) },
                    onEdit = { model.edit(selected) })
            }
        }
        if (fly) {
            TransitionPoster(selected, poster.translate(-pageOriginRest), source.rect.translate(-pageOriginRest),
                source, isClickExit) { elapsed }
        } else if (ticketGesture) {
            TransitionPoster(selected, poster.translate(-pageOriginRest), source.rect.translate(-pageOriginRest),
                source, exiting = true, gesture = { gestureFrame(it, pageSize) }) { currentP() }
        }
    }
}

private class DetailPullState {
    var px by mutableFloatStateOf(0f)
    var session by mutableStateOf(false)
    var releaseProgress by mutableFloatStateOf(1f)
        private set
    var entryTime: (() -> Float)? = null
    var interruptedAt by mutableStateOf<Float?>(null)
    val interrupted get() = interruptedAt != null
    var held by mutableStateOf(false)
    var entryDrag by mutableFloatStateOf(0f)
    private val progress get() = pullRange * px / (px + resistancePx)
    private var thresholdPx = 0f
    private var resistancePx = 1f
    private var slopPx = 20f
    private var reduce = false
    private var dispatcher: OnBackPressedDispatcher? = null
    private var tracking = false
    private var touchX = 0f
    private var touchY = 0f

    fun bind(
        threshold: Float, resistance: Float, slop: Float, isReduce: Boolean, d: OnBackPressedDispatcher?
    ) {
        thresholdPx = threshold
        resistancePx = resistance
        slopPx = slop
        reduce = isReduce
        dispatcher = d
    }

    fun resetAfterSettle() {
        session = false
        releaseProgress = 1f
        px = 0f
    }

    private fun progressEvent(progress: Float) = BackEventCompat(touchX, touchY, progress, BackEventCompat.EDGE_LEFT)

    @Composable
    fun connection(scroll: ScrollState): NestedScrollConnection {
        return remember(scroll, thresholdPx, resistancePx, slopPx, reduce) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (!tracking || source != NestedScrollSource.UserInput || reduce || scroll.canScrollBackward) return Offset.Zero
                    if (!session && px <= 0f && available.y <= 0f) return Offset.Zero
                    val next = (px + available.y).coerceAtLeast(0f)
                    val change = next - px
                    px = next
                    if (!held && next > slopPx) {
                        held = true
                        interruptedAt = entryTime?.invoke()
                        session = true
                        dispatcher?.dispatchOnBackStarted(progressEvent(0f))
                    }
                    if (held) dispatcher?.dispatchOnBackProgressed(progressEvent(progress))
                    if (interrupted) entryDrag = progress
                    return Offset(0f, change)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    // 下拉会话期间吞掉纵向 fling，提交或回弹交由系统预测返回动画收尾。
                    return if (session) Velocity(0f, available.y) else Velocity.Zero
                }
            }
        }
    }

    // 只有持有本次按下事件的监听器才能发起预览。退场时正文仍可能收到嵌套滚动。
    fun releaseModifier(): Modifier = Modifier.pointerInput(this) {
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            touchX = down.position.x
            touchY = down.position.y
            var velocityY = 0f
            var released = false
            tracking = true
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.first()
                    val dt = change.uptimeMillis - change.previousUptimeMillis
                    if (dt > 0 && change.positionChanged()) {
                        velocityY = (change.position.y - change.previousPosition.y) * 1000f / dt
                    }
                    touchX = change.position.x
                    touchY = change.position.y
                    if (event.changes.none { it.pressed }) {
                        // Compose 将系统取消映射为已经消费的抬起事件。
                        released = !change.isConsumed
                        break
                    }
                }
            } finally {
                tracking = false
                if (held) {
                    held = false
                    if (released && (px > thresholdPx || (px > slopPx && velocityY > 2500f))) {
                        releaseProgress = progress
                        dispatcher?.onBackPressed()
                    } else dispatcher?.dispatchOnBackCancelled()
                }
                if (!session) px = 0f
            }
        }
    }
}

// 整数是单片背景，小数是相邻两片的混合比例。快速连翻、折返都从当前色彩接续。
@Composable
private fun DetailBackdrop(page: Int, ids: List<String>, library: Library, reduced: Boolean) {
    val position = remember(ids) { Animatable(page.toFloat()) }
    LaunchedEffect(position, page, reduced) {
        val target = page.toFloat()
        if (reduced || abs(target - position.targetValue) > 1f) position.snapTo(target)
        else if (position.value != target) position.animateTo(target, tween(450, easing = EaseInOut))
    }
    val layers by remember(position) {
        derivedStateOf { position.value.toInt()..kotlin.math.ceil(position.value).toInt() }
    }
    val paper = colors.paper
    val shade = if (colors.dark) .7f else .5f
    Box(Modifier.fillMaxWidth().height(560.dp).clipToBounds().background(paper).testTag("detailBackdrop")) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = shade }) {
            for (index in layers) key(ids[index]) {
                val item = library.byId.getValue(ids[index])
                Box(Modifier.fillMaxSize().graphicsLayer {
                    alpha = (1f + (position.value - index)).coerceIn(0f, 1f)
                }.background(Brush.verticalGradient(listOf(hex(item.topColor), hex(item.bottomColor))))) {
                    CoverImage(item.poster?.poster, 500, Modifier.matchParentSize().scale(1.2f).blur(60.dp), backdrop = true)
                }
            }
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to paper.copy(alpha = 0f), .55f to paper.copy(alpha = .3f), 1f to paper)))
    }
}

@Composable
private fun DetailPage(
    film: Film, flying: Boolean, model: JournalModel, revision: Int, remove: (Film) -> Unit,
    pull: DetailPullState, scroll: ScrollState, onPosterBounds: (Rect) -> Unit
) {
    val posterAction = Modifier.testTag("detailPoster").clickable(onClickLabel = "更换海报") {
        model.pickPoster(film.record.title)
    }
    BoxWithConstraints(Modifier.fillMaxSize().nestedScroll(pull.connection(scroll))) {
        val wide = maxWidth >= 768.dp
        Column(Modifier.fillMaxSize()
            .verticalScroll(scroll).safeDrawingPadding().padding(horizontal = if (wide) 32.dp else 20.dp)
            .padding(top = 72.dp, bottom = 38.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (wide) {
                Row(Modifier.widthIn(max = 1000.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(48.dp,Alignment.CenterHorizontally)) {
                    Poster(film,posterAction.width(320.dp).aspectRatio(2f/3)
                        .onGloballyPositioned { if (it.isAttached) onPosterBounds(Rect(it.positionInWindow(), it.size.toSize())) }
                        .graphicsLayer { alpha = if (flying) 0f else 1f }, radius = 15.dp, shadow = 23.dp, size = 500)
                    Column(Modifier.widthIn(max = 520.dp).weight(1f,fill = false),horizontalAlignment = Alignment.Start) {
                        TicketInfo(film, model, revision, remove, wide = true)
                    }
                }
            } else {
                Poster(film,posterAction.width(210.dp).aspectRatio(2f/3)
                    .onGloballyPositioned { if (it.isAttached) onPosterBounds(Rect(it.positionInWindow(), it.size.toSize())) }
                    .graphicsLayer { alpha = if (flying) 0f else 1f }, radius = 13.dp, shadow = 24.dp, size = 500)
                Spacer(Modifier.height(26.dp))
                Column(Modifier.widthIn(max = 520.dp),horizontalAlignment = Alignment.CenterHorizontally) { TicketInfo(film,model,revision,remove) }
            }
        }
    }
}

@Composable
private fun TicketInfo(film: Film, model: JournalModel, revision: Int, remove: (Film) -> Unit, wide: Boolean = false) {
    val align = if (wide) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.Center
    Text(film.record.title, color = colors.ink, fontSize = if (wide) 34.sp else 26.sp,
        lineHeight = if (wide) 41.sp else 33.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp,
        style = androidx.compose.ui.text.TextStyle(lineBreak = androidx.compose.ui.text.style.LineBreak.Heading),
        textAlign = align, modifier = Modifier.testTag("detailTitle").semantics { heading() })
    if (film.posterCaption.isNotEmpty()) Text(film.posterCaption, Modifier.padding(top = 7.dp),
        color = colors.muted, fontSize = 13.sp, lineHeight = 18.sp, textAlign = align)
    Spacer(Modifier.height(26.dp))
    TicketStub(film)
    ArchivedTicketRow(model.photos, film.id, revision)
    Spacer(Modifier.height(18.dp))
    FilmSection(film, model)
    Spacer(Modifier.height(24.dp))
    TextButton({ remove(film) }, Modifier.testTag("delete")) {
        Icon(Icons.Default.Delete, null, Modifier.size(18.dp), MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(6.dp))
        Text("删除这条记录",color = MaterialTheme.colorScheme.error)
    }
}
