package app.yingjian.android

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.shadow.Shadow as DropShadow
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.layout.ContentScale
import androidx.core.graphics.scale
import androidx.core.view.ViewCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlin.math.*

class Screening(val films: List<Film>, start: String?, random: Boolean) {
    var playing by mutableStateOf(true)
    var shuffled by mutableStateOf(random)
    var order by mutableStateOf(if (random) films.shuffled() else films)
    var index by mutableIntStateOf(order.indexOfFirst { it.id == start }.coerceAtLeast(0))
    var back by mutableStateOf(false)
    var visible by mutableStateOf(true)
    var wake by mutableIntStateOf(0)
    var position by mutableFloatStateOf(index.toFloat())
        private set
    val center by derivedStateOf { position.roundToInt().coerceIn(order.indices) }
    var dragging by mutableStateOf(false)
        private set
    var scrubbing by mutableStateOf(false)
        private set
    private var origin = 0
    private var finger = 0f
    internal class Slide(val target: Int, val velocity: Float)
    internal var slide by mutableStateOf<Slide?>(null)
        private set

    fun reveal() { visible = true; wake++ }
    fun toggleControls() { if (visible) visible = false else reveal() }

    fun startDrag() {
        slide = null
        back = false
        dragging = true
        origin = center
        finger = position
    }

    fun dragBy(pages: Float) {
        if (!dragging) return
        finger += pages
        val edge = finger.coerceIn(0f, order.lastIndex.toFloat())
        position = edge + (finger - edge) * .25f
    }

    fun release(velocity: Float) {
        if (!dragging) return
        // 速度以张/秒计。下一次按下从实际画面接手，不必等上一段滑行结束。
        val projected = (position + velocity * .18f).roundToInt()
        jump(projected.coerceIn(origin - 4, origin + 4), velocity)
    }

    fun scrub(to: Float) {
        slide = null
        back = false
        scrubbing = true
        position = to.coerceIn(0f, order.lastIndex.toFloat())
    }

    fun jump(to: Int, velocity: Float = 0f) {
        back = false
        dragging = false
        scrubbing = false
        index = to.coerceIn(order.indices)
        val remaining = index - position
        val speed = velocity.coerceIn(min(0f, remaining * 12f), max(0f, remaining * 12f))
        slide = if (remaining == 0f) null else Slide(index, speed)
    }

    internal suspend fun settle(move: Slide, reduced: Boolean) {
        val target = move.target.toFloat()
        if (!reduced && abs(target - position) <= 5f) {
            animate(position, target, move.velocity, spring(.92f, 270f, .002f)) { value, _ ->
                if (slide === move) position = value
            }
        }
        if (slide === move) {
            position = target
            slide = null
        }
    }

    internal fun centerOn(id: String?) {
        position = order.indexOfFirst { it.id == id }.coerceAtLeast(0).toFloat()
        jump(position.toInt())
    }

    fun step(n: Int) { jump((index + n + order.size) % order.size) }
    fun flip() { back = !back }
    fun toggle() { playing = !playing; if (playing) back = false }
    fun shuffle() {
        val current = order[center]
        shuffled = !shuffled
        order = if (shuffled) listOf(current) + films.filter { it.id != current.id }.shuffled() else films
        position = order.indexOf(current).toFloat()
        jump(position.toInt())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScreeningScreen(
    reel: Screening, reduced: Boolean, reading: Boolean, onExit: () -> Unit,
    activePage: Boolean = true, onDetail: ((String) -> Unit)? = null, onHome: (() -> Unit)? = null,
    onSwitchWall: (() -> Unit)? = null, onPickup: (() -> Unit)? = null
) {
    val cover = onDetail != null
    val view = LocalView.current
    val focus = remember { FocusRequester() }
    var active by remember { mutableStateOf(false) }
    LifecycleResumeEffect(reel) {
        active = true
        view.keepScreenOn = !cover
        onPauseOrDispose {
            active = false
            view.keepScreenOn = false
            if (reel.dragging || reel.scrubbing) reel.jump(reel.center)
        }
    }
    LaunchedEffect(active, activePage) { if (active && activePage) focus.requestFocus() }
    val slide = reel.slide
    LaunchedEffect(slide, reduced) { if (slide != null) reel.settle(slide, reduced) }
    val projecting = active && !cover && reel.playing && !reel.back && !reel.scrubbing
    val canPlay = projecting && !reel.dragging
    LaunchedEffect(canPlay, reel.index, reel.shuffled) {
        if (canPlay && reel.order.size > 1) {
            delay(6000)
            reel.step(1)
        }
    }
    LaunchedEffect(reading, reel) {
        if (reading) {
            reel.playing = false
            reel.reveal()
        }
    }
    // 横滑只重置自动换片。控制栏到时若仍在拖海报，等松手再隐去。
    val autoHide = (projecting || (cover && active && !reel.scrubbing)) && reel.visible && !reading
    LaunchedEffect(autoHide, reel.wake) {
        if (autoHide) {
            delay(3500)
            snapshotFlow { reel.dragging }.first { !it }
            reel.visible = false
        }
    }
    val turn = backProgress(enabled = reel.back && activePage) { reel.flip() }
    val film = reel.order[reel.center]
    if (cover && active) {
        val catalog = LocalFilms.current
        LaunchedEffect(reel) {
            snapshotFlow { reel.center }.drop(1).collect {
                view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        // 舞台已经加载了前后三张。停稳后只预取可视范围外紧邻的两张。
        LaunchedEffect(reel.index, reel.dragging, reel.scrubbing, slide) {
            if (!reel.dragging && !reel.scrubbing && slide == null) {
                for (i in listOf(reel.index + 4, reel.index - 4)) {
                    val path = reel.order.getOrNull(i)?.poster?.poster ?: continue
                    if (catalog.thumbnail(path, 342) == null) catalog.image(path, 342) {}
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).testTag("screening")
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionLeft -> reel.step(-1)
                Key.DirectionRight -> reel.step(1)
                Key.Spacebar -> if (cover) reel.flip() else reel.toggle()
                Key.Enter, Key.NumPadEnter -> reel.flip()
                Key.Escape -> if (reel.back) reel.flip() else onExit()
                else -> return@onPreviewKeyEvent false
            }
            reel.reveal()
            true
        }.focusRequester(focus).focusable()
        .semantics {
            onClick(label = if (reel.visible) "隐藏控制栏" else "显示控制栏") { reel.toggleControls(); true }
        }) {
        val stub = coverStubBounds()
        val compact = cover || stub != null || maxWidth < 320.dp || maxHeight < 300.dp
        val radius = if (!compact && maxWidth > maxHeight) 5 else 3
        val landscape = maxHeight < 455.dp && maxWidth > maxHeight
        val poster = minOf(if (landscape) maxWidth * .33f else maxWidth * .62f,
            maxHeight * (if (landscape) .44f else .31f), 260.dp)
        val backdrop = rememberHazeState()
        val stride = with(LocalDensity.current) {
            (if (compact) (maxWidth * .33f).coerceIn(72.dp, 140.dp) else maxOf(110.dp, poster * .68f)).toPx()
        }
        val swipe = rememberDraggableState { dx -> reel.dragBy(-dx / stride) }
        // 侧滑时系统栏会暂时出现，保持海报和底部控制条的位置不变。
        val stageInsets = WindowInsets.displayCutout.union(WindowInsets.captionBar).union(WindowInsets.navigationBarsIgnoringVisibility)
        CompositionLocalProvider(LocalContentBackdrop provides backdrop) {
            Box(Modifier.matchParentSize().hazeSource(backdrop)
                .draggable(swipe, Orientation.Horizontal, enabled = reel.order.size > 1,
                    onDragStarted = { reel.startDrag() },
                    onDragStopped = { reel.release(-it / stride) })
                .pointerInput(reel) { detectTapGestures { reel.toggleControls() } }) {
                ScreeningBackdrop(reel, reduced, Modifier.matchParentSize())
                if (compact) {
                    if (stub != null) CoverStub(film, stub, onHome, dark = true, onSwitchWall = onSwitchWall)
                    CoverStage(reel, film, reduced, turn, stub != null,
                        Modifier.fillMaxSize().windowInsetsPadding(stageInsets))
                } else if (landscape) {
                    Row(Modifier.fillMaxSize().windowInsetsPadding(stageInsets).padding(bottom = 84.dp), verticalAlignment = Alignment.CenterVertically) {
                        Stage(reel, poster, reduced, Modifier.weight(1.4f), radius, turn)
                        ProjectionTitle(film, Modifier.weight(1f).padding(end = 22.dp), compact = true)
                    }
                } else {
                    Column(Modifier.fillMaxSize().windowInsetsPadding(stageInsets).padding(top = 54.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                            Stage(reel, minOf(poster, maxHeight / 1.89f), reduced, Modifier.fillMaxWidth(), radius, turn)
                        }
                        ProjectionTitle(film, Modifier.padding(horizontal = 24.dp).widthIn(max = 340.dp).fillMaxWidth())
                    }
                }
            }
            val fade = if (reduced) 0 else 280
            if (onDetail != null) {
                AnimatedVisibility(reel.visible, Modifier.align(Alignment.TopStart)
                    .windowInsetsPadding(stageInsets).padding(start = 10.dp, top = 6.dp),
                    enter = fadeIn(tween(fade)), exit = fadeOut(tween(fade))) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (stub == null && onSwitchWall != null) CoverModeButton(CoverMode.Wall, onSwitchWall)
                        if (stub == null && onHome != null) CoverLink("影见 ↗", "coverHome", onClick = onHome)
                        CoverLink("详情 ↗", "coverDetail", frosted = true) { onDetail(reel.order[reel.center].id) }
                    }
                }
            }
            Row(Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.statusBarsIgnoringVisibility))
                .padding(end = 14.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (onPickup != null) CoverPickupButton(onPickup)
                AnimatedVisibility(reel.visible, enter = fadeIn(tween(fade)), exit = fadeOut(tween(fade))) {
                    CoverButton("closePlay", "退出放映", onExit) {
                        BarSymbol.Close.Draw(Modifier.size(21.dp), Color.White)
                    }
                }
            }
            AnimatedVisibility(reel.visible, Modifier.align(Alignment.BottomCenter)
                .windowInsetsPadding(stageInsets).padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                enter = fadeIn(tween(fade)), exit = fadeOut(tween(fade))) {
                PlaybackControls(reel, cover)
            }
        }
    }
}

@Composable
private fun ScreeningBackdrop(reel: Screening, reduced: Boolean, modifier: Modifier) {
    val position = reel.position.coerceIn(0f, reel.order.lastIndex.toFloat())
    val left = reel.order[position.toInt()]
    val right = reel.order[ceil(position).toInt()]
    val fraction = position - position.toInt()
    ScreeningBackdrop(reel.order[reel.center], reduced, modifier, left, right, fraction)
}

@Composable
internal fun ScreeningBackdrop(
    film: Film, reduced: Boolean, modifier: Modifier, left: Film = film, right: Film = film, fraction: Float = 0f
) {
    // 拖动时按实际位置混色，首尾跳转与快扫也从屏幕当前的颜色过渡。
    @Composable fun tone(a: String, b: String): State<Color> {
        val from = remember(a) { hex(a) }
        val to = remember(b) { hex(b) }
        return animateColorAsState(lerp(from, to, fraction),
            if (reduced) snap() else tween(320, easing = LinearOutSlowInEasing), label = "放映底色")
    }
    val top = tone(left.topColor, right.topColor)
    val bottom = tone(left.bottomColor, right.bottomColor)
    val path = film.poster?.poster
    val photo = rememberCover(path, 342)
    // 快扫时略过一闪而过的图片，只在模糊层交叉淡化。
    var backdrop by remember { mutableStateOf(photo) }
    LaunchedEffect(path, photo, reduced) {
        if (!reduced) delay(70)
        backdrop = photo
    }
    Box(modifier.clipToBounds().testTag("screeningBackdrop").drawBehind {
        drawRect(Brush.verticalGradient(listOf(top.value.copy(.23f), top.value.copy(.40f), bottom.value.copy(.38f))))
    }) {
        Crossfade(backdrop, Modifier.matchParentSize().scale(1.16f).blur(50.dp).graphicsLayer { alpha = .28f },
            animationSpec = tween(if (reduced) 0 else 380), label = "放映海报") { picture ->
            if (picture != null) {
                val bitmap = remember(picture) { picture.scale(6, 9).asImageBitmap() }
                Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(.25f),
            Color.Transparent, Color.Black.copy(.76f)))))
    }
}

@Composable
internal fun BoxWithConstraintsScope.coverStubBounds(): DpRect? {
    val density = LocalDensity.current
    val cutout = WindowInsets.displayCutout
    val left = cutout.getLeft(density, LayoutDirection.Ltr)
    val right = cutout.getRight(density, LayoutDirection.Ltr)
    val side = maxOf(left, right)
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    if (side < with(density) { 88.dp.roundToPx() }) return null
    val onLeft = left > right
    val holes = ViewCompat.getRootWindowInsets(LocalView.current)?.displayCutout?.boundingRects
        ?.filter { if (onLeft) it.left < side else it.right > width - side }.orEmpty()
    if (holes.isEmpty()) return null
    // 两颗镜头可能合并成一个矩形。只使用整个镜头组上方或下方连续的空白。
    val above = holes.minOf { it.top }
    val below = holes.maxOf { it.bottom }
    val top = if (above > height - below) 0 else below
    val bottom = if (top == 0) above else height
    return with(density) {
        if ((bottom - top).toDp() < 132.dp) null
        else DpRect(if (onLeft) 0.dp else (width - side).toDp(), top.toDp(),
            if (onLeft) side.toDp() else width.toDp(), bottom.toDp())
    }
}

@Composable
internal fun CoverLink(label: String, tag: String, frosted: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val surface = if (frosted) Modifier.frostedSurface(FrostKind.DarkStage, CircleShape)
        else Modifier.clip(CircleShape).background(Color.White.copy(.13f))
    Box(Modifier.testTag(tag).heightIn(min = 48.dp)
        .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
        .padding(2.dp),
        contentAlignment = Alignment.Center) {
        Text(label, surface.indication(interaction, ripple(bounded = false, color = Color.White))
            .padding(horizontal = 6.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge, fontWeight = if (frosted) FontWeight.Medium else FontWeight.SemiBold,
            color = Color.White, autoSize = TextAutoSize.StepBased(9.sp, 13.sp), maxLines = 1)
    }
}

@Composable
internal fun CoverStub(
    film: Film, area: DpRect, onHome: (() -> Unit)?, dark: Boolean,
    onSwitchWall: (() -> Unit)? = null, onSwitchFlow: (() -> Unit)? = null
) {
    val r = film.record
    val compact = area.height < 180.dp && (onSwitchWall != null || onSwitchFlow != null)
    StubLayout(film, area, onHome, dark, onSwitchWall, onSwitchFlow) { ink ->
        for (line in listOf(r.hall, r.seat).filter { it.isNotBlank() && it != "?" && it != "？" }) {
            Text(line, color = ink.copy(.9f), fontSize = 13.sp, lineHeight = 17.sp,
                autoSize = if (compact) TextAutoSize.StepBased(9.sp, 13.sp) else null,
                maxLines = if (compact) 1 else 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
        }
        if (r.hall.isBlank() && r.seat.isBlank()) {
            Text(film.shortFormat, color = ink.copy(.8f), fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun StubLayout(
    film: Film, area: DpRect, onHome: (() -> Unit)?, dark: Boolean,
    onSwitchWall: (() -> Unit)?, onSwitchFlow: (() -> Unit)?,
    showYear: Boolean = false, content: @Composable (Color) -> Unit
) {
    val switch = onSwitchWall ?: onSwitchFlow
    val ink = if (dark) Color.White else colors.ink
    val accent = if (dark) colors.amber else colors.accent
    val year = film.viewingYear.toString().takeIf { showYear && !film.shortDate.startsWith(it) }
    val gap = if (year != null) 4.dp else 5.dp
    Column(Modifier.absoluteOffset(area.left, area.top).size(area.width, area.height).padding(if (switch == null) 12.dp else 5.dp)
        .testTag("coverStub"), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically)) {
        Column(Modifier.weight(1f, fill = false).clipToBounds(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(gap)) {
            Column(Modifier.clearAndSetSemantics { contentDescription = film.spokenDate },
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (year != null) {
                    Text(year, Modifier.testTag("stubYear"), color = accent.copy(.78f), fontFamily = mono,
                        fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 13.sp,
                        letterSpacing = 1.sp, maxLines = 1)
                }
                Text(film.shortDate, Modifier.testTag("stubDate"), color = accent, fontFamily = mono,
                    fontWeight = FontWeight.Bold,
                    autoSize = TextAutoSize.StepBased(13.sp, if (year != null) 20.sp else 23.sp), maxLines = 1)
            }
            Canvas(Modifier.width(58.dp).height(5.dp)) {
                drawLine(ink.copy(.38f), Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
            }
            content(ink)
        }
        if (switch != null || onHome != null) Row(verticalAlignment = Alignment.CenterVertically) {
            if (switch != null) CoverModeButton(if (onSwitchWall != null) CoverMode.Wall else CoverMode.Flow, switch, stub = true)
            if (onHome != null) CoverLink("影见 ↗", "coverHome", onClick = onHome)
        }
    }
}

@Composable
private fun CoverStage(
    reel: Screening, film: Film, reduced: Boolean, turn: State<Float>, hasStub: Boolean, modifier: Modifier
) {
    BoxWithConstraints(modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        val wide = maxWidth > maxHeight * 1.5f
        @Composable fun Caption(modifier: Modifier) {
            Column(modifier.padding(horizontal = 10.dp).graphicsLayer { alpha = if (reel.visible && !wide) 0f else 1f },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(film.relativeDate?.let { "待看 · $it" } ?: "第 ${film.ordinal} 部 · ${film.viewingYear}",
                    Modifier.testTag("playCaption"), color = colors.amber, fontSize = 11.sp, lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, maxLines = 1)
                Text(film.record.title, Modifier.testTag("playTitle"), color = Color.White, fontFamily = serif,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 22.sp,
                    autoSize = TextAutoSize.StepBased(14.sp, 19.sp), overflow = TextOverflow.Ellipsis)
                val cinema = film.record.cinema
                Text(if (hasStub && cinema.isNotBlank() && cinema != "?" && cinema != "？") cinema else film.fullDate,
                    color = Color.White.copy(.74f), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1,
                    textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            }
        }
        if (wide) {
            val width = minOf(maxHeight / 1.89f, maxWidth * .38f, 260.dp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Stage(reel, width, reduced, Modifier.weight(1.5f), 3, turn, cover = true)
                Caption(Modifier.weight(1f))
            }
        } else {
            val limit = minOf(maxWidth * .67f, 260.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Stage(reel, minOf(limit, maxHeight / 1.89f), reduced, Modifier.fillMaxWidth(), 3, turn, cover = true)
                }
                Caption(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Stage(
    reel: Screening, width: Dp, reduced: Boolean, modifier: Modifier, radius: Int, turn: State<Float>, cover: Boolean = false
) {
    val h = width * 1.5f
    val center = reel.center
    val first = max(0, center - radius)
    val last = min(reel.order.lastIndex, center + radius)
    val shape = RoundedCornerShape(width * .05f)
    val mask = remember { Brush.verticalGradient(0f to Color.Black, .81f to Color.Black, 1f to Color.Transparent) }
    val edges = if (cover) remember { Brush.horizontalGradient(
        0f to Color.Transparent, .07f to Color.Black, .93f to Color.Black, 1f to Color.Transparent
    ) } else null
    Box(modifier.height(h * 1.26f).clipToBounds().testTag("stage")
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(mask, blendMode = BlendMode.DstIn)
            if (edges != null) drawRect(edges, blendMode = BlendMode.DstIn)
        }, contentAlignment = Alignment.TopCenter) {
        for (i in first..last) {
            val film = reel.order[i]
            key(film.id) {
                val preview = if (i == reel.index) abs(turn.value) else 0f
                val flip by animateFloatAsState(if (reel.back && reel.index == i) 180f * (1f - preview) else 0f,
                    if (reduced || preview > 0f) snap() else tween(380), label = "翻票")
                val showingBack = flip >= 90f
                val art = rememberGraphicsLayer()
                // 只有最近的影片变更时才重排层级，逐帧位移和透视在绘制层读取。
                val card = Modifier.size(width, h)
                Box(Modifier.zIndex(-abs(center - i).toFloat()).padding(top = h * .018f)) {
                    Box(card.project(reel, i, radius, reduced, flip).clip(shape).testTag("cover-${film.id}")
                        .clickable(interactionSource = null, indication = ripple(color = Color.White),
                            onClickLabel = if (center != i) "切换到${film.record.title}" else if (reel.back) "翻回海报" else "查看票根") {
                            // 点击海报以手指下的影片为准，控制栏和键盘则操作已选中的影片。
                            val centered = reel.center == i
                            if (!centered || reel.index != i) reel.jump(i)
                            if (centered) reel.flip()
                        }.drawWithContent {
                            art.record { this@drawWithContent.drawContent() }
                            drawLayer(art)
                            val distance = abs(i - reel.position)
                            val t = distance.coerceAtMost(1f)
                            val dim = min(.66f, t * t * (3 - 2 * t) * .28f + max(0f, distance - 1) * .1f)
                            if (dim > 0f) drawRect(Color.Black, alpha = dim)
                        }) {
                        if (showingBack) TicketBack(film, width, cover)
                        else Poster(film, Modifier.fillMaxSize(), width * .05f, 0.dp, if (abs(center - i) <= 1) 500 else 342)
                    }
                    // 倒影复用正面的绘制结果，不再另起一份海报加载和排版。
                    if (abs(i - center) <= 2) {
                        Spacer(card.project(reel, i, radius, reduced, flip, reflection = true)
                            .clip(shape).drawBehind {
                                if (showingBack) drawRect(Color(0xFF3B3430)) else drawLayer(art)
                            })
                    }
                }
            }
        }
    }
}

private fun Modifier.project(
    reel: Screening, index: Int, radius: Int, reduced: Boolean, flip: Float, reflection: Boolean = false
) = graphicsLayer {
    val delta = index - reel.position
    val distance = abs(delta)
    val t = distance.coerceAtMost(1f)
    val smooth = t * t * (3 - 2 * t)
    val displacement = if (distance <= 1) .72f * t * (1.4f - .4f * t) else .72f + (distance - 1) * .30f
    val scale = if (distance <= 1) 1 - .20f * smooth else max(.64f, .80f - (distance - 1) * .035f)
    cameraDistance = 15f
    translationX = size.width * displacement * sign(delta)
    scaleX = scale
    scaleY = if (reflection) -scale else scale
    rotationY = if (reduced) 0f else -sign(delta) * 56f * smooth + flip - if (flip >= 90f) 180f else 0f
    alpha = ((radius - distance) / .85f).coerceIn(0f, 1f)
    if (reflection) {
        translationY = size.height * (1f + (scale - 1f) * .76f) + 3.dp.toPx()
        alpha *= .20f * (1f - smooth * .28f) * ((2.4f - distance) / .4f).coerceIn(0f, 1f)
    }
}

private val Film.screeningCaption: String
    get() = relativeDate?.let { "待看 · $it" } ?: "第 $ordinal 部 · $viewingYear 年第 $yearOrdinal 部"

@Composable
private fun ProjectionTitle(film: Film, modifier: Modifier, compact: Boolean = false) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(film.screeningCaption, Modifier.testTag("playCaption"), fontSize = 11.sp,
            color = colors.amber, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, maxLines = 1)
        Text(film.record.title, Modifier.testTag("playTitle"), fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
            color = Color.White, autoSize = TextAutoSize.StepBased(15.sp, if (compact) 21.sp else 24.sp),
            lineHeight = if (compact) 25.sp else 29.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOf(film.fullDate, film.record.cinema).filter { it.isNotBlank() }.joinToString("  ·  "),
            Modifier.clearAndSetSemantics {
                contentDescription = listOf(film.spokenDate, film.record.cinema).filter { it.isNotBlank() }.joinToString("，")
            }, color = Color.White.copy(.76f), fontSize = if (compact) 12.5.sp else 13.sp,
            fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        ProjectionFormats(film)
    }
}

@Composable
private fun ProjectionFormats(film: Film) {
    val p = film.print
    val hall = p.hallLogo
    val primary = p.primaryLogo
    val led = primary == "format-cinity-led"
    val merged = hall != null && (primary == hall || led && hall == "format-cinity")
    val labels = listOfNotNull(p.dimension, p.extra.takeIf { !led })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp), maxLines = 2) {
        if (primary != null) {
            val detail = if (led) "" else if (merged) p.variant else p.extra
            Badge(film.record.format, primary, onBlack = true, suffix = detail.orEmpty())
            p.dimension?.let { Badge(it, onBlack = true) }
        } else if (labels.isNotEmpty()) {
            Badge(labels.joinToString(" "), onBlack = true)
        } else if (p.soundLogos.isEmpty()) {
            Badge(film.record.format, onBlack = true)
        }
        for (logo in p.soundLogos) {
            val dolby = hall?.startsWith("format-dolby-cinema") == true || hall == "format-dolby-vision-atmos"
            if (logo != hall && !(dolby && logo.startsWith("format-dolby-atmos"))) Badge(film.record.format, logo, onBlack = true)
        }
        if (!merged && !film.record.special.isNullOrBlank() && film.record.special !in labels) {
            Badge(film.record.special, hall, onBlack = true, suffix = p.variant.orEmpty())
        }
    }
}

@Composable
internal fun TicketBack(film: Film, width: Dp, cover: Boolean) {
    val ink = Color.White.copy(.91f)
    val muted = Color.White.copy(.55f)
    val compact = width < 192.dp
    val small = cover && compact
    val tiny = small && width < 128.dp
    Column(Modifier.fillMaxSize().testTag("ticketBack").border(1.dp, Color.White.copy(.18f), RoundedCornerShape(width * .05f))
        .background(Color(0xFF1C1917)).padding(if (tiny) 7.dp else if (compact) 12.dp else 18.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp)) {
        if (!small) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(film.screeningCaption, Modifier.weight(1f), color = colors.amber, fontWeight = FontWeight.Bold,
                    lineHeight = 13.sp, letterSpacing = .6.sp, autoSize = TextAutoSize.StepBased(7.sp, 10.5.sp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.Refresh, null, Modifier.size(14.dp), tint = muted)
            }
            Text(film.record.title, color = ink, fontWeight = FontWeight.ExtraBold,
                autoSize = TextAutoSize.StepBased(12.sp, if (compact) 16.sp else 19.sp),
                lineHeight = if (compact) 19.sp else 23.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (film.posterCaption.isNotBlank()) Text(film.posterCaption, fontSize = 11.sp, lineHeight = 14.sp,
                color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.width(28.dp).height(1.5.dp).background(colors.amber.copy(.75f)))
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val r = film.record
            if (small) {
                Text(film.fullDate, color = colors.amber, fontSize = 11.sp, lineHeight = 15.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.clearAndSetSemantics {
                        contentDescription = "日期，${film.spokenDate}"
                    })
            }
            listOf("日期" to if (small) "" else film.fullDate, "影院" to r.cinema, "场次" to film.placeLine,
                "特效厅" to r.special.orEmpty(), "制式" to r.format, "票价" to film.priceLabel.takeIf { r.price != null }.orEmpty(),
                "备注" to r.note.orEmpty()).forEach { (name, value) ->
                if (value.isNotBlank()) {
                    Column(Modifier.clearAndSetSemantics {
                        val spoken = when (name) {
                            "日期" -> film.spokenDate
                            "票价" -> film.spokenPrice
                            else -> value
                        }
                        contentDescription = "$name，$spoken"
                    }) {
                        if (!small || name == "备注") Text(name, fontSize = 10.sp, lineHeight = 14.sp, color = muted)
                        when (name) {
                            "特效厅" -> HallBadge(film, onBlack = true)
                            "制式" -> FilmBadges(film, onBlack = true)
                            else -> Text(value, fontSize = 13.sp, lineHeight = 17.sp, color = ink,
                                fontFamily = if (name == "日期" || name == "票价") mono else null,
                                maxLines = if (cover) Int.MAX_VALUE else if (name == "备注") 4 else 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().height(1.dp)) {
            drawLine(Color.White.copy(.28f), Offset.Zero, Offset(size.width, 0f), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx())))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom) {
            Column(Modifier.fillMaxWidth(if (small) 1f else .58f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Barcode(film.ticketNumber, Modifier.fillMaxWidth().height(if (tiny) 10.dp else if (compact) 16.dp else 22.dp), color = ink)
                Text(film.ticketNumber, color = muted, fontFamily = mono, fontSize = 9.sp, lineHeight = 11.sp,
                    letterSpacing = 1.4.sp, maxLines = 1)
            }
            if (!small) Text("轻点翻回", color = muted, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
        }
    }
}

@Composable
private fun PlaybackControls(reel: Screening, cover: Boolean) {
    val amber = colors.amber
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (reel.order.size > 1) PlaybackScrubber(reel, cover)
        Row(Modifier.widthIn(max = if (!cover) 228.dp else if (reel.order.size > 1) 156.dp else 60.dp).fillMaxWidth()
            .frostedSurface(FrostKind.DarkStage, CircleShape).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            @Composable fun KeyButton(name: String, tag: String, action: () -> Unit, icon: @Composable () -> Unit) {
                IconButton({ action(); reel.reveal() }, Modifier.weight(1f).height(44.dp).testTag(tag)
                    .semantics { contentDescription = name }, colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White)) { icon() }
            }
            if (!cover || reel.order.size > 1) KeyButton("上一部", "previous", { reel.step(-1) }) { TransportGlyph(-1) }
            if (!cover) KeyButton(if (reel.playing) "暂停" else "播放", "pause", reel::toggle) {
                if (reel.playing) TransportGlyph(0) else Icon(Icons.Default.PlayArrow, null, Modifier.size(22.dp), tint = Color.White)
            }
            if (!cover) KeyButton("下一部", "next", { reel.step(1) }) { TransportGlyph(1) }
            if (!cover) VerticalDivider(Modifier.padding(horizontal = 4.dp).height(16.dp), color = Color.White.copy(.25f))
            KeyButton(if (reel.back) "翻回海报" else "查看票根", "flip", reel::flip) {
                TicketMark(Modifier.size(19.dp), if (reel.back) amber else Color.White)
            }
            if (cover && reel.order.size > 1) KeyButton("下一部", "next", { reel.step(1) }) { TransportGlyph(1) }
            if (!cover) KeyButton(if (reel.shuffled) "按顺序" else "随机", "shuffle", reel::shuffle) {
                ShuffleGlyph(Modifier.size(17.dp), if (reel.shuffled) amber else Color.White)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackScrubber(reel: Screening, cover: Boolean) {
    val amber = colors.amber
    val held = reel.scrubbing
    val thumbWidth = if (held) 30.dp else 22.dp
    val last = reel.order.lastIndex.toFloat()
    val slider = remember(reel) { SliderState(reel.position, 0, 0f..last) }
    slider.value = reel.position.coerceIn(0f, last)
    Slider(slider, onValueChange = reel::scrub, onValueChangeFinished = {
        reel.jump(reel.center)
        reel.reveal()
    }, thumb = {
        Spacer(Modifier.size(thumbWidth, 16.dp))
    }, track = {
        // 让滑块和轨道共用中线，Slider 负责触摸、键盘和无障碍进度。
        BoxWithConstraints(Modifier.fillMaxWidth().height(16.dp).drawBehind {
            val thickness = 3.5.dp.toPx()
            val extension = (thumbWidth.toPx() - thickness) / 2
            drawLine(Color.White.copy(.20f), Offset(-extension, center.y),
                Offset(size.width + extension, center.y), strokeWidth = thickness, cap = StrokeCap.Round)
        }, contentAlignment = Alignment.CenterStart) {
            val span = constraints.maxWidth
            Spacer(Modifier.size(thumbWidth, if (held) 6.5.dp else 5.dp)
                .graphicsLayer { translationX = span * slider.value / last - size.width / 2 }
                .dropShadow(CircleShape, DropShadow(if (held) 8.dp else 3.dp, amber.copy(.45f)))
                .background(amber, CircleShape))
        }
    }, modifier = Modifier.width(if (cover) 240.dp else 260.dp).height(34.dp).testTag("scrubber").semantics {
        contentDescription = "放映进度"
        stateDescription = "第${reel.center + 1} 部，共${reel.order.size} 部"
    })
}

@Composable
private fun TransportGlyph(direction: Int) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        if (direction == 0) {
            for (left in listOf(.22f, .58f)) drawRoundRect(Color.White, Offset(w * left,w * .19f),
                Size(w * .20f, w * .62f), CornerRadius(1.dp.toPx()))
        } else for (x in listOf(.25f, .75f)) {
            val cx = w * x
            drawPath(Path().apply {
                moveTo(cx - direction * w * .24f, w * .18f)
                lineTo(cx + direction * w * .24f, w * .5f)
                lineTo(cx - direction * w * .24f, w * .82f)
                close()
            }, Color.White)
        }
    }
}

@Composable
fun ShuffleGlyph(modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val w = size.width
        for (d in listOf(.24f,.76f)) {
            drawPath(Path().apply {
                moveTo(.04f * w, d * w)
                cubicTo(.53f * w, d * w, .47f * w, (1 - d) * w, .92f * w, (1 - d) * w)
                moveTo(.75f * w, (d - .15f) * w)
                lineTo(.94f * w, d * w)
                lineTo(.75f * w, (d + .15f) * w)
            }, color, style = androidx.compose.ui.graphics.drawscope.Stroke(.085f * w, cap = StrokeCap.Round))
        }
    }
}
