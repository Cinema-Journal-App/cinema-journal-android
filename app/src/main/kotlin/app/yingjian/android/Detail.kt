package app.yingjian.android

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
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.abs

@Composable
internal fun Detail(ui: JournalState, model: JournalModel, reduce: Boolean, motion: DetailMotion, confirmDelete: (Film) -> Unit) {
    val scope = ui.detail ?: motion.last
    val library = ui.shelf?.library ?: return
    val ids by rememberUpdatedState(remember(scope.ids, library) {
        scope.ids.filter { library.byId.containsKey(it) }
    })
    if (ids.isEmpty()) return
    val pager = rememberPagerState(initialPage = ids.indexOf(scope.current).coerceAtLeast(0)) { ids.size }
    LaunchedEffect(pager, ids, ui.detail != null, scope.current) {
        if (ui.detail == null) {
            pager.stopScroll()
            return@LaunchedEffect
        }
        val target = ids.indexOf(scope.current)
        if (target >= 0 && target != pager.currentPage && !pager.isScrollInProgress) pager.scrollToPage(target)
        // 翻页尚未吸附时点返回，列表落点也要和屏幕上的页码一致。
        snapshotFlow { pager.currentPage }.collect { page -> ids.getOrNull(page)?.let(model::view) }
    }
    val page = pager.currentPage.coerceIn(ids.indices)
    val selected = library.byId.getValue(ids[page])
    val registry = LocalDetailExit.current
    val density = LocalDensity.current
    val pullThresholdPx = with(density) { detailPullThreshold.toPx() }
    val pullResistancePx = with(density) { detailPullResistance.toPx() }
    val pullSlopPx = with(density) { 8.dp.toPx() }
    val cornerStartPx = with(density) { 28.dp.toPx() }
    val minTargetPx = with(density) { 24.dp.toPx() }
    val shadowPx = with(density) { 20.dp.toPx() }
    val topSafePx = WindowInsets.safeDrawing.getTop(density).toFloat()
    val bottomSafePx = WindowInsets.safeDrawing.getBottom(density).toFloat()
    val pull = remember(density) { DetailPullState(motion, model, pullThresholdPx, pullResistancePx, pullSlopPx) }
    val leaving = ui.detail == null
    val drag = motion.gesture
    val opening = motion.opening && ids[page] == scope.initialId
    val gesture = !opening && drag != null
    val isClickExit = leaving && !opening && !gesture
    val elapsed by if (isClickExit) motion.exit else motion.entry
    val posterRects = remember { mutableStateMapOf<String, Rect>() }
    var pageOriginRest by remember { mutableStateOf(Offset.Zero) }
    var pageSize by remember { mutableStateOf(IntSize.Zero) }
    val currentId = ids[page]
    val targetKey = sourcePosterWindowKey(scope.origin, currentId, scope.featured == currentId)
    val entrySource = remember(targetKey) { registry?.sources?.get(targetKey) }
    val click = !reduce && (isClickExit || opening && entrySource != null)
    val source = if (opening && !leaving) entrySource else registry?.sources?.get(targetKey)
    val poster = posterRects[currentId]
    val canLand = source != null && poster != null && poster.width > 0 && poster.height > 0 &&
        sourceTargetUsable(source.rect, pageSize, topSafePx, bottomSafePx) &&
        posterWindowVisible(poster, pageSize, topSafePx, bottomSafePx)
    // 返回已交给列表。用户把落点滑出屏幕后，不能重新启用整页退场。
    if (leaving) {
        val returningToCover = remember(targetKey) { canLand }
        if (returningToCover && !canLand) return
    }
    // 布局和图层使用同一个落点。列表滑动时更新坐标，不在两次重组间切换退场方式。
    fun currentSource(initial: SourcePoster) =
        if (leaving) registry?.sources?.get(targetKey) ?: initial else initial
    val fly = click && canLand
    val interruptedAt = remember(leaving) {
        if (leaving && opening) motion.entry.floatValue else null
    }
    fun entryDrag(): Float = if (opening) drag?.progress ?: 0f else 0f
    fun currentP(): Float = if (motion.opening || reduce) 0f else motion.gesture?.progress ?: 0f

    val hideSource by remember(fly, gesture, canLand, isClickExit, drag, leaving) {
        derivedStateOf {
            when {
                gesture && canLand -> currentP() > .004f && currentP() < gestureLanding
                fly && isClickExit -> elapsed < clickLanding
                fly -> entryDrag() > 0f || leaving && elapsed > ticketLift
                else -> false
            }
        }
    }
    DisposableEffect(registry, targetKey, hideSource) {
        if (hideSource) registry?.hiddenSourceKey = targetKey
        onDispose {
            if (registry?.hiddenSourceKey == targetKey) registry.hiddenSourceKey = null
        }
    }

    fun gestureFrame(p: Float, pageSz: IntSize): DetailFrame {
        val w = pageSz.width.toFloat()
        val h = pageSz.height.toFloat()
        val edge = drag?.edge ?: 0f
        val release = drag?.release ?: 1f
        val follow = if (edge == 0f) Offset(0f, pullResistancePx * minOf(p, release) / pullRange) else Offset.Zero
        val prWin = poster
        val prLocal = if (prWin != null) prWin.translate(-pageOriginRest) else Rect(w * .3f, h * .2f, w * .7f, h * .2f + w * .6f)
        val pVisible = prWin != null && posterWindowVisible(prWin, pageSz, topSafePx, bottomSafePx)
        return detailPageFrame(
            progress = p,
            edgeSign = edge, followOffset = follow, releaseProgress = release,
            pageSize = pageSz, pageOriginInWindow = pageOriginRest,
            posterLocal = prLocal, posterVisible = pVisible,
            target = if (canLand) currentSource(source) else null,
            cornerStartPx = cornerStartPx, minTargetPx = minTargetPx, shadowPx = shadowPx
        )
    }

    val landing by remember(drag) {
        derivedStateOf { drag != null && drag.progress > gestureTurn(drag.edge, drag.release) }
    }
    val ticketGesture = gesture && canLand && source.ticket && landing
    // 翻页容器可能晚一帧重组。详情海报在图层中直接读取本帧由过渡层绘制的场次。
    val flyingId = rememberUpdatedState(if (fly || ticketGesture) currentId else null)
    val backdrop = rememberHazeState()
    // 只有飞行海报接过画面后才撤下正文。无可见落点时，整页一起离开。
    val textExitEnd = .28f
    val contentGone by remember(fly, leaving, isClickExit, gesture, drag, canLand) {
        derivedStateOf {
            leaving && when {
                gesture -> canLand && currentP() >= gestureLanding
                fly -> if (isClickExit) elapsed >= textExitEnd else elapsed <= entryTextStart
                else -> false
            }
        }
    }
    if (gesture && contentGone && !ticketGesture) return
    fun backdropAlpha() = when {
        !click || isClickExit && !fly -> 1f
        isClickExit -> 1f - landingCurve.transform(elapsed.segment(0f, textExitEnd))
        else -> landingCurve.transform(elapsed.segment(.12f, .92f))
    }
    // 文字使用和海报相同的进度，反向拖动时逐帧恢复。正文淡出后才露出列表。
    fun infoAlpha(): Float {
        if (reduce) return 1f
        val visibility = when {
            !click -> 1f
            isClickExit -> 1f - EaseInOut.transform(elapsed.segment(0f, if (fly) textExitEnd else .6f))
            else -> EaseInOut.transform(elapsed.segment(entryTextStart, .85f))
        }
        val progress = if (opening) entryDrag() else currentP()
        return visibility * (1f - EaseInOut.transform(progress.segment(.045f, gestureTextEnd)))
    }
    // 在共同父层上变换，海报、纸面和顶栏始终同步。
    Box(Modifier.fillMaxSize().graphicsLayer {
        val amount = entryDrag()
        val localPoster = if (amount > 0f) poster?.translate(-pageOriginRest) else null
        if (localPoster != null) {
            val center = localPoster.center
            transformOrigin = TransformOrigin(center.x / size.width, center.y / size.height)
        }
        scaleX = 1f - .24f * amount
        scaleY = scaleX
        val edge = drag?.edge ?: 0f
        translationX = detailSwipeX(size.width, localPoster, edge, amount)
        translationY = if (edge == 0f) pullResistancePx * amount / pullRange else 0f
    }) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    pageSize = coords.size
                    if (motion.gesture == null) pageOriginRest = coords.boundsInWindow(clipBounds = false).topLeft
                }
                .then(if (!reduce && ui.screens.last() == Page.Detail && !ui.busy) pull.releaseModifier else Modifier)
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
                                val paper = 1f - landingCurve.transform(t.segment(textExitEnd, clickPaperEnd))
                                DetailFrame(1f, 0f, 0f, .5f, .5f, 0f, 0f, w, h, 0f, 0f, paper)
                            }
                            p > 0.0001f -> {
                                val frame = gestureFrame(p, pageSz)
                                if (ticketGesture) frame.copy(alpha = 1f - p.segment(gesturePaperFade, gestureLanding)) else frame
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
                        val start = if (source.ticket) ticketLift else 0f
                        // 首帧详情海报尚未完成测量，过渡海报还未挂载；纸面等到过渡海报就位且进度开始推进后再显现。
                        if (poster == null || elapsed <= start) DetailFrame.Identity.copy(alpha = 0f)
                        else detailEntryPaperFrame(
                            landingCurve.transform(elapsed.segment(start, .85f)), source.rect.translate(-pageOriginRest),
                            source.cornerPx, IntSize(size.width.toInt(), size.height.toInt())
                        )
                    }
                }.cinemaCanvas()) {
                    if (!contentGone) {
                        Box(Modifier.fillMaxSize().hazeSource(backdrop)) {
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
                            val cinema = colors.isCinema
                            val sheet = if (cinema && !reduce) rememberGraphicsLayer() else null
                            if (cinema && !leaving) {
                                val haptic = LocalHapticFeedback.current
                                LaunchedEffect(pager, ids) {
                                    snapshotFlow { pager.settledPage }.drop(1).collect {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }
                            val background = if (sheet == null) Modifier else Modifier.drawWithContent {
                                sheet.record { this@drawWithContent.drawContent() }
                                drawLayer(sheet)
                            }
                            DetailBackdrop(page, ids, library, reduce, background.graphicsLayer {
                                alpha = backdropAlpha() * if (cinema) 1f - .75f * shade(threshold * 2) else 1f
                            })
                            if (!cinema) Box(Modifier.fillMaxWidth().height(560.dp)
                                .graphicsLayer { alpha = .75f * shade(threshold * 2) }.background(paper))
                            HorizontalPager(pager, key = { ids[it] }, modifier = Modifier.fillMaxSize().testTag("details")) { i ->
                                val film = library.byId.getValue(ids[i])
                                val scroll = rememberScrollState()
                                DisposableEffect(scrolls, i, scroll) {
                                    scrolls[i] = scroll
                                    onDispose { scrolls.remove(i) }
                                }
                                DetailPage(film, flyingId, model, ui.photoRevision, confirmDelete, pull, scroll,
                                    modifier = if (sheet == null) Modifier else Modifier.binderFlip(pager, i, sheet, paper),
                                    infoAlpha = { infoAlpha() },
                                    onPosterBounds = { rect ->
                                        if (motion.gesture == null && !leaving) {
                                            posterRects[film.id] = rect
                                        }
                                    })
                            }
                            Box(Modifier.fillMaxWidth().height(topInset + 74.dp)
                                .graphicsLayer { alpha = shade(threshold) }
                                .background(Brush.verticalGradient(0f to paper, .52f to paper.copy(if (cinema) .86f else .95f), 1f to paper.copy(0f))))
                        }
                    }
                }
                if (contentGone) return@CompositionLocalProvider
                val play = { model.play(start = selected.id) }
                val share = { model.share(ShareTarget(record = selected.id)) }
                val edit = { model.edit(selected) }
                DetailActions(position = page + 1, total = ids.size, infoAlpha = ::infoAlpha, modifier = Modifier.windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                    onBack = model::back, onScreen = play, onShare = share, onEdit = edit)
                if (colors.isCinema) {
                    Row(Modifier.align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                        .padding(bottom = 16.dp).graphicsLayer {
                            alpha = infoAlpha()
                            translationY = (1f - alpha) * 12.dp.toPx()
                        }, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        RigoDiscButton("从当前场次放映", play, Modifier.testTag("playCurrent")) { BarSymbol.Play.Draw(tint = it, relief = false) }
                        RigoDiscButton("分享票根", share, Modifier.testTag("share")) { BarSymbol.Share.Draw(tint = it, relief = false) }
                        RigoDiscButton("编辑记录", edit, Modifier.testTag("edit")) { BarSymbol.Edit.Draw(tint = it, relief = false) }
                    }
                }
            }
        }
        if (fly || ticketGesture) {
            TransitionPoster(selected, poster.translate(-pageOriginRest), source,
                tile = { currentSource(source).rect.translate(-pageOriginRest) },
                exiting = isClickExit || ticketGesture, interruptedAt = interruptedAt,
                gesture = if (ticketGesture) ({ gestureFrame(it, pageSize) }) else null
            ) { if (ticketGesture) currentP() else elapsed }
        }
    }
}

private class DetailPullState(
    private val motion: DetailMotion, private val model: JournalModel, private val thresholdPx: Float,
    private val resistancePx: Float, private val slopPx: Float
) {
    private var px = 0f
    private var tracking = false
    private var held = false

    private fun dragBy(delta: Float): Float {
        val previous = px
        px = (px + delta).coerceAtLeast(0f)
        if (px > slopPx) held = true
        if (held) motion.follow(0f, pullRange * px / (px + resistancePx))
        return px - previous
    }

    @Composable
    fun connection(scroll: ScrollState): NestedScrollConnection {
        return remember(this, scroll) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (!tracking || source != NestedScrollSource.UserInput || scroll.canScrollBackward) return Offset.Zero
                    if (!held && px <= 0f && available.y <= 0f) return Offset.Zero
                    return Offset(0f, dragBy(available.y))
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    return if (held) Velocity(0f, available.y) else Velocity.Zero
                }
            }
        }
    }

    val releaseModifier: Modifier = Modifier.pointerInput(this) {
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            var velocityY = 0f
            var released = false
            tracking = true
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.first()
                    // 抬起时仍可能移动。先区分正常松手和系统取消，再消费最后一段位移。
                    val ended = event.changes.none { it.pressed }
                    if (ended) released = !change.isConsumed
                    val dt = change.uptimeMillis - change.previousUptimeMillis
                    if (change.positionChanged()) {
                        val dy = change.position.y - change.previousPosition.y
                        if (dt > 0) velocityY = dy * 1000f / dt
                        // 进场时纸面还没有铺满窗口，落在纸面外的下拉也由整页处理。
                        val travel = change.position - down.position
                        if (motion.opening && (held || travel.y > maxOf(slopPx, abs(travel.x)))) {
                            dragBy(if (held) dy else travel.y)
                            change.consume()
                        }
                    }
                    if (ended) break
                }
            } finally {
                tracking = false
                if (held) {
                    if (released && (px > thresholdPx || (px > slopPx && velocityY > 2500f))) model.back()
                    else motion.gesture?.cancelled = true
                }
                held = false
                px = 0f
            }
        }
    }
}

// 整数是单片背景，小数是相邻两片的混合比例。快速连翻、折返都从当前色彩接续。
@Composable
private fun DetailBackdrop(page: Int, ids: List<String>, library: Library, reduced: Boolean, modifier: Modifier) {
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
    val cinema = colors.isCinema
    val field = if (cinema) Modifier.fillMaxHeight().graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
    }.drawWithCache {
        val mask = Brush.verticalGradient(0f to Color.Black, .3f to Color.Black.copy(.74f),
            .62f to Color.Black.copy(.16f), .86f to Color.Transparent)
        onDrawWithContent {
            drawContent()
            drawRect(mask, blendMode = BlendMode.DstIn)
        }
    } else Modifier.height(560.dp).clipToBounds().background(paper)
    Box(modifier.fillMaxWidth().then(field).testTag("detailBackdrop")) {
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
        if (!cinema) Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to paper.copy(alpha = 0f), .55f to paper.copy(alpha = .3f), 1f to paper)))
    }
}

@Composable
private fun DetailPage(
    film: Film, flyingId: State<String?>, model: JournalModel, revision: Int, remove: (Film) -> Unit,
    pull: DetailPullState, scroll: ScrollState, modifier: Modifier, infoAlpha: () -> Float, onPosterBounds: (Rect) -> Unit
) {
    val posterAction = Modifier.testTag("detailPoster")
        .clickable(interactionSource = null, indication = ripple(color = Color.White), onClickLabel = "更换海报") {
            model.pickPoster(film.record.title)
        }
    BoxWithConstraints(modifier.fillMaxSize().nestedScroll(pull.connection(scroll))) {
        val safe = WindowInsets.safeDrawing.asPaddingValues()
        val direction = LocalLayoutDirection.current
        val available = maxWidth - safe.calculateLeftPadding(direction) - safe.calculateRightPadding(direction)
        val wide = available >= 768.dp
        val narrow = available < 320.dp
        val poster = Modifier.width(if (wide) 320.dp else if (narrow) minOf(available * .54f, maxHeight * .32f) else 210.dp).aspectRatio(2f / 3)
            .onGloballyPositioned { if (it.isAttached) onPosterBounds(it.boundsInWindow(clipBounds = false)) }
            .graphicsLayer { alpha = if (flyingId.value == film.id) 0f else 1f }
        Column(Modifier.fillMaxSize()
            .verticalScroll(scroll).safeDrawingPadding().padding(horizontal = if (wide) 32.dp else if (narrow) 10.dp else 20.dp)
            .padding(top = 72.dp, bottom = 38.dp + if (colors.isCinema) 84.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (wide) {
                Row(Modifier.widthIn(max = 1000.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(48.dp,Alignment.CenterHorizontally)) {
                    Poster(film, poster, radius = 15.dp, shadow = 23.dp, size = 500, surface = posterAction)
                    Column(Modifier.widthIn(max = 520.dp).weight(1f, fill = false).graphicsLayer { alpha = infoAlpha() },
                        horizontalAlignment = Alignment.Start) {
                        TicketInfo(film, model, revision, remove, wide = true)
                    }
                }
            } else {
                Poster(film, poster, radius = 13.dp, shadow = 24.dp, size = 500, surface = posterAction)
                Spacer(Modifier.height(if (narrow) 14.dp else 26.dp))
                Column(Modifier.widthIn(max = 520.dp).graphicsLayer { alpha = infoAlpha() },
                    horizontalAlignment = Alignment.CenterHorizontally) { TicketInfo(film, model, revision, remove, narrow = narrow) }
            }
        }
    }
}

@Composable
private fun TicketInfo(film: Film, model: JournalModel, revision: Int, remove: (Film) -> Unit, wide: Boolean = false, narrow: Boolean = false) {
    val align = if (wide) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.Center
    Text(film.record.title, color = colors.ink, fontSize = if (wide) 34.sp else if (narrow) 20.sp else 26.sp,
        lineHeight = if (wide) 41.sp else if (narrow) 25.sp else 33.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp,
        style = androidx.compose.ui.text.TextStyle(lineBreak = androidx.compose.ui.text.style.LineBreak.Heading),
        textAlign = align, modifier = Modifier.testTag("detailTitle").semantics { heading() })
    if (film.posterCaption.isNotEmpty()) Text(film.posterCaption, Modifier.padding(top = 7.dp),
        color = colors.muted, fontSize = 13.sp, lineHeight = 18.sp, textAlign = align)
    Spacer(Modifier.height(if (narrow) 14.dp else 26.dp))
    TicketStub(film)
    ArchivedTicketRow(model.photos, film.id, revision)
    Spacer(Modifier.height(if (colors.isCinema) 12.dp else 18.dp))
    FilmSection(film, model)
    Spacer(Modifier.height(24.dp))
    JournalTextButton({ remove(film) }, Modifier.testTag("delete")) {
        Icon(Icons.Default.Delete, null, Modifier.size(18.dp), MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(6.dp))
        Text("删除这条记录",color = MaterialTheme.colorScheme.error)
    }
}
