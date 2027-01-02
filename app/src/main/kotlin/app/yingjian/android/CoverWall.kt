package app.yingjian.android

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.*

internal fun wallSlots(count: Int, width: Float): List<Offset> {
    val stepX = width * 1.18f
    val stepY = width * 1.5f * 1.14f
    val radius = ceil(sqrt(count.toFloat())).toInt()
    return buildList {
        for (row in -radius..radius) for (col in -radius..radius) {
            add(Offset((col + if (row % 2 == 0) 0f else .5f) * stepX, row * stepY))
        }
    }.sortedWith(compareBy({ hypot(it.x, it.y) }, { atan2(it.y, it.x) })).take(count)
}

internal data class WallProjection(val offset: Offset, val u: Float, val scale: Float, val dim: Float, val alpha: Float)

internal fun wallLens(delta: Offset, stage: Size): WallProjection {
    fun smoothstep(start: Float, end: Float, x: Float): Float {
        val t = ((x - start) / (end - start)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
    val u = hypot(delta.x / (stage.width * .54f), delta.y / (stage.height * .54f))
    val focus = exp(-.95f * u * u)
    val gain = 1f + .14f * exp(-1.1f * u * u) - .14f * smoothstep(.65f, 1.45f, u)
    return WallProjection(delta * gain, u, .42f + .76f * focus, (1f - focus) * .28f,
        (1.15f - .55f * smoothstep(.70f, 1.45f, u)).coerceIn(0f, 1f))
}

private class WallCamera(val slots: List<Offset>, val width: Float, val stage: Size, start: Int) {
    private val bounds = Rect(slots.minOf { it.x }, slots.minOf { it.y }, slots.maxOf { it.x }, slots.maxOf { it.y })
    private val rows = slots.indices.groupBy { slots[it].y }.values.map { row -> row.sortedBy { slots[it].x } }
    private val step = width * 1.18f
    private var finger by mutableStateOf(slots[start])
    var moving by mutableStateOf(false)
    private var fling: Job? = null

    private fun clamp(p: Offset) = Offset(p.x.coerceIn(bounds.left, bounds.right), p.y.coerceIn(bounds.top, bounds.bottom))
    private val pan by derivedStateOf {
        val edge = clamp(finger)
        edge + (finger - edge) * .25f
    }

    // 每排连续，离镜头最近的一张只需比较各排横坐标最近的格子。
    val nearest by derivedStateOf {
        val p = pan
        var best = 0
        var distance = Float.POSITIVE_INFINITY
        for (row in rows) {
            val first = slots[row.first()]
            val dy = first.y - p.y
            if (dy * dy > distance) continue
            val i = row[((p.x - first.x) / step).roundToInt().coerceIn(row.indices)]
            val d = (slots[i] - p).getDistanceSquared()
            if (d < distance) {
                best = i
                distance = d
            }
        }
        best
    }

    fun project(i: Int) = wallLens(slots[i] - pan, stage)

    // 最小增益为 .86，先按世界坐标跳过整排和远端列，再按投影边界裁剪。
    fun visible(margin: Float): List<Int> = buildList {
        val p = pan
        val reach = (stage.width / 2 + width * (margin + .59f)) / .86f
        for (row in rows) {
            val first = slots[row.first()]
            if (abs(first.y - p.y) * .86f > stage.height / 2 + width * 1.5f * (margin + .59f)) continue
            val x = p.x - first.x
            val from = max(0, floor((x - reach) / step).toInt())
            val to = min(row.lastIndex, ceil((x + reach) / step).toInt())
            for (col in from..to) {
                val i = row[col]
                val lens = project(i)
                val half = width * (margin + lens.scale / 2)
                if (abs(lens.offset.x) <= stage.width / 2 + half &&
                    abs(lens.offset.y) <= stage.height / 2 + half * 1.5f) add(i)
            }
        }
    }

    fun stop() {
        fling?.cancel()
        moving = false
    }

    fun drag(delta: Offset) {
        moving = true
        finger -= delta
    }

    fun release(scope: CoroutineScope, velocity: Offset, reduced: Boolean) {
        if (reduced || (velocity == Offset.Zero && finger == clamp(finger))) {
            finger = clamp(finger)
            moving = false
            return
        }
        // 一轴触边回弹时，另一轴仍可沿边滑行。
        suspend fun settle(start: Float, speed: Float, low: Float, high: Float, update: (Float) -> Unit) {
            var position = start
            if (start in low..high && speed != 0f) {
                AnimationState(start, speed).animateDecay(exponentialDecay()) {
                    position = value
                    update(value)
                    if (value !in low..high) cancelAnimation()
                }
            }
            val edge = position.coerceIn(low, high)
            if (edge != position) animate(position, edge, animationSpec = spring(.88f, 330f)) { value, _ -> update(value) }
        }
        fling = scope.launch {
            coroutineScope {
                launch { settle(finger.x, velocity.x, bounds.left, bounds.right) { finger = finger.copy(x = it) } }
                settle(finger.y, velocity.y, bounds.top, bounds.bottom) { finger = finger.copy(y = it) }
            }
            moving = false
        }
    }
}

private fun Modifier.panWall(camera: WallCamera, reduced: Boolean) = pointerInput(camera, reduced) {
    coroutineScope {
        val scope = this
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            camera.stop()
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            val start = awaitTouchSlopOrCancellation(down.id) { change, over ->
                change.consume()
                camera.drag(over)
                tracker.addPointerInputChange(change)
            }
            val released = start != null && drag(start.id) { change ->
                tracker.addPointerInputChange(change)
                camera.drag(change.positionChange())
                change.consume()
            }
            val speed = if (released) tracker.calculateVelocity() else Velocity.Zero
            camera.release(scope, Offset(-speed.x, -speed.y), reduced)
        }
    }
}

// 主墙贴近侧栏或挖孔的一侧羽化隐入共享背景，避免海报被硬边界截断。
internal fun Modifier.wallEdgeFade(left: Boolean, right: Boolean, top: Boolean, bottom: Boolean): Modifier {
    if (!left && !right && !top && !bottom) return this
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val fadeX = minOf((size.width * .18f).coerceIn(28.dp.toPx(), 56.dp.toPx()), size.width / 2f)
        val fadeY = minOf((size.height * .14f).coerceIn(22.dp.toPx(), 44.dp.toPx()), size.height / 2f)
        if (left && fadeX > 0f) drawRect(
            Brush.horizontalGradient(
                0f to Color.Transparent,
                .28f to Color.Black.copy(.22f),
                .60f to Color.Black.copy(.68f),
                .85f to Color.Black.copy(.93f),
                1f to Color.Black,
                startX = 0f, endX = fadeX
            ),
            topLeft = Offset.Zero, size = Size(fadeX, size.height), blendMode = BlendMode.DstIn
        )
        if (right && fadeX > 0f) drawRect(
            Brush.horizontalGradient(
                0f to Color.Black,
                .15f to Color.Black.copy(.93f),
                .40f to Color.Black.copy(.68f),
                .72f to Color.Black.copy(.22f),
                1f to Color.Transparent,
                startX = size.width - fadeX, endX = size.width
            ),
            topLeft = Offset(size.width - fadeX, 0f), size = Size(fadeX, size.height), blendMode = BlendMode.DstIn
        )
        if (top && fadeY > 0f) drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent,
                .28f to Color.Black.copy(.22f),
                .60f to Color.Black.copy(.68f),
                .85f to Color.Black.copy(.93f),
                1f to Color.Black,
                startY = 0f, endY = fadeY
            ),
            topLeft = Offset.Zero, size = Size(size.width, fadeY), blendMode = BlendMode.DstIn
        )
        if (bottom && fadeY > 0f) drawRect(
            Brush.verticalGradient(
                0f to Color.Black,
                .15f to Color.Black.copy(.93f),
                .40f to Color.Black.copy(.68f),
                .72f to Color.Black.copy(.22f),
                1f to Color.Transparent,
                startY = size.height - fadeY, endY = size.height
            ),
            topLeft = Offset(0f, size.height - fadeY), size = Size(size.width, fadeY), blendMode = BlendMode.DstIn
        )
    }
}

@Composable
private fun WallTiles(
    films: List<Film>, camera: WallCamera, width: Dp, hidden: Film?, reduced: Boolean, active: Boolean,
    fadeLeft: Boolean, fadeRight: Boolean, fadeTop: Boolean, fadeBottom: Boolean,
    inspect: (Film, WallProjection) -> Unit
) {
    val catalog = LocalFilms.current
    val visible by remember(camera) { derivedStateOf { camera.visible(1f) } }
    // 拖动与静置期间按当前中心持续从磁盘预热外圈海报，减少滚入视野时的解码空窗。
    LaunchedEffect(camera, active) {
        if (!active) return@LaunchedEffect
        snapshotFlow { camera.nearest }.collectLatest {
            val around = camera.visible(3f).sortedBy { camera.project(it).u }
            coroutineScope {
                for (i in around.take(28)) {
                    val path = films[i].poster?.poster ?: continue
                    if (catalog.thumbnail(path, 342) == null) {
                        launch { catalog.warm(path, 342) }
                    }
                }
            }
        }
    }
    LaunchedEffect(camera, active, camera.moving) {
        if (active && !camera.moving) {
            val outside = camera.visible(3f).filter { it !in visible }.sortedBy { camera.project(it).u }
            for (i in outside.take(12)) {
                val path = films[i].poster?.poster ?: continue
                if (catalog.thumbnail(path, 342) == null) catalog.image(path, 342) {}
            }
        }
    }
    Box(Modifier.fillMaxSize().clipToBounds().wallEdgeFade(fadeLeft, fadeRight, fadeTop, fadeBottom)
        .testTag("coverWall").panWall(camera, reduced)
        .then(if (hidden == null) Modifier else Modifier.clearAndSetSemantics {}), contentAlignment = Alignment.Center) {
        for (i in visible) {
            val film = films[i]
            if (film === hidden) continue
            key(film.id) {
                val lens = camera.project(i)
                Box(Modifier.size(width, width * 1.5f).zIndex(-lens.u).graphicsLayer {
                    translationX = lens.offset.x
                    translationY = lens.offset.y
                    scaleX = lens.scale
                    scaleY = lens.scale
                    alpha = lens.alpha
                }.clip(RoundedCornerShape(width * .08f)).testTag("wall-${film.id}")
                    .clickable(onClickLabel = "查看票根") {
                        camera.stop()
                        inspect(film, camera.project(i))
                    }.clearAndSetSemantics { contentDescription = film.spokenSummary }
                    .drawWithContent {
                        drawContent()
                        drawRect(Color.Black, alpha = lens.dim)
                    }) {
                    // 海报墙单卡最大约 132 dp，统一使用 342 档位，避免经过中心时反复切换尺寸并挤占内存缓存。
                    Poster(film, Modifier.fillMaxSize(), width * .08f, 0.dp, 342)
                    if (film.upcoming) Text("待看", Modifier.align(Alignment.TopEnd).padding(4.dp)
                        .background(colors.amber, CircleShape).padding(horizontal = 5.dp, vertical = 2.dp),
                        color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 12.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CoverWall(
    films: List<Film>, startId: String?, backId: String?, reduced: Boolean, activePage: Boolean,
    onExit: () -> Unit, onDetail: (String) -> Unit, onHome: () -> Unit,
    onFocus: (String) -> Unit, onBackId: (String?) -> Unit,
    onPickup: (() -> Unit)? = null, onSwitchFlow: () -> Unit
) {
    val view = LocalView.current
    val focus = remember { FocusRequester() }
    var active by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        view.keepScreenOn = false
        active = true
        onPauseOrDispose { active = false }
    }
    LaunchedEffect(active, activePage) { if (active && activePage) focus.requestFocus() }
    val dismiss = { onBackId(null) }
    val turn = backProgress(backId != null && activePage, dismiss)
    val preview = abs(turn.value)
    val progress by animateFloatAsState(if (backId == null) 0f else 1f - preview,
        if (reduced || preview > 0f) snap() else tween(380, easing = FastOutSlowInEasing), label = "翻票")
    var ticket by remember { mutableStateOf(films.firstOrNull { it.id == backId }) }
    LaunchedEffect(backId, films) { if (backId != null) ticket = films.firstOrNull { it.id == backId } }
    var origin by remember { mutableStateOf<WallProjection?>(null) }
    var focusedId by remember(films) { mutableStateOf(startId) }
    val inspected = ticket.takeIf { backId != null || progress > 0f }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent {
        if (it.type != KeyEventType.KeyDown || it.key != Key.Escape) return@onPreviewKeyEvent false
        if (backId != null) dismiss() else onExit()
        true
    }.focusRequester(focus).focusable()) {
        val stub = coverStubBounds()
        val backdrop = rememberHazeState()
        val cutout = WindowInsets.displayCutout
        val insets = cutout.union(WindowInsets.captionBar).union(WindowInsets.navigationBarsIgnoringVisibility)
        val density = LocalDensity.current
        val fadeLeft = cutout.getLeft(density, LayoutDirection.Ltr) > 0
        val fadeRight = cutout.getRight(density, LayoutDirection.Ltr) > 0
        val fadeTop = cutout.getTop(density) > 0
        val fadeBottom = cutout.getBottom(density) > 0
        val stage = with(density) {
            Size((constraints.maxWidth - insets.getLeft(this, LayoutDirection.Ltr) - insets.getRight(this, LayoutDirection.Ltr)).toFloat().coerceAtLeast(1f),
                (constraints.maxHeight - insets.getTop(this) - insets.getBottom(this)).toFloat().coerceAtLeast(1f))
        }
        val width = with(density) { (stage.minDimension * .30f).toDp().coerceIn(68.dp, 112.dp) }
        val camera = remember(stage, density, films) {
            val px = with(density) { width.toPx() }
            WallCamera(wallSlots(films.size, px), px, stage, films.indexOfFirst { it.id == focusedId }.coerceAtLeast(0))
        }
        val film = films[camera.nearest]
        var previous by remember(camera) { mutableStateOf(film.id) }
        LaunchedEffect(film.id) {
            if (activePage) {
                focusedId = film.id
                onFocus(film.id)
                if (active && previous != film.id) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                previous = film.id
            }
        }
        CompositionLocalProvider(LocalContentBackdrop provides backdrop) {
            Box(Modifier.matchParentSize().hazeSource(backdrop)) {
                ScreeningBackdrop(inspected ?: film, reduced, Modifier.matchParentSize())
                Box(Modifier.fillMaxSize().windowInsetsPadding(insets).clipToBounds(),
                    contentAlignment = Alignment.Center) {
                    WallTiles(films, camera, width, inspected, reduced, active && activePage,
                        fadeLeft, fadeRight, fadeTop, fadeBottom) { chosen, lens ->
                        origin = lens
                        ticket = chosen
                        onBackId(chosen.id)
                    }
                    if (inspected == null && stub == null) {
                        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.85f))))
                            .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(film.record.title, Modifier.testTag("wallTitle"), color = Color.White, fontFamily = serif,
                                fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(film.fullDate, color = colors.amber, fontSize = 11.sp, fontFamily = mono, maxLines = 1)
                        }
                    }
                }
                if (inspected != null) {
                    Box(Modifier.matchParentSize().background(Color.Black.copy(.76f * progress))
                        .clickable(interactionSource = null, indication = null, onClickLabel = "翻回海报", onClick = dismiss))
                    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(insets),
                        contentAlignment = Alignment.Center) {
                        val card = minOf(maxWidth * .67f, (maxHeight - 104.dp).coerceAtLeast(150.dp) / 1.5f, 240.dp)
                        WallTicket(inspected, origin, width, card, progress, reduced, dismiss)
                    }
                }
            }
            if (stub != null) {
                if (inspected == null) CoverWallStub(film, stub, onHome, onSwitchFlow)
                else CoverStub(inspected, stub, onHome, dark = true, onSwitchFlow = onSwitchFlow)
            }
            Row(Modifier.fillMaxWidth().windowInsetsPadding(insets).padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (stub == null) CoverModeButton(CoverMode.Flow, onSwitchFlow)
                if (backId != null) CoverLink("详情 ↗", "coverDetail", frosted = true) { onDetail(backId) }
                Spacer(Modifier.weight(1f))
                if (onPickup != null) CoverPickupButton(onPickup)
                if (stub == null && backId == null) CoverLink("影见 ↗", "coverHome", frosted = true, onClick = onHome)
                CoverButton("closePlay", "退出放映", onExit) { BarSymbol.Close.Draw(Modifier.size(21.dp), Color.White) }
            }
        }
    }
}

@Composable
private fun BoxScope.WallTicket(
    film: Film, origin: WallProjection?, width: Dp, card: Dp, progress: Float, reduced: Boolean, dismiss: () -> Unit
) {
    val flip = progress * 180f
    val remaining = 1f - progress
    Box(Modifier.size(card, card * 1.5f).graphicsLayer {
        val offset = origin?.offset ?: Offset.Zero
        translationX = offset.x * remaining
        translationY = offset.y * remaining
        scaleX = progress + remaining * (width / card) * (origin?.scale ?: 1.18f)
        scaleY = scaleX
        cameraDistance = 15f
        rotationY = if (reduced) 0f else flip - if (flip >= 90f) 180f else 0f
        alpha = progress + remaining * (origin?.alpha ?: 1f)
    }.clip(RoundedCornerShape(card * .05f))
        .clickable(interactionSource = null, indication = null, onClickLabel = "翻回海报", onClick = dismiss)) {
        if (flip >= 90f) TicketBack(film, card, cover = true)
        else Poster(film, Modifier.fillMaxSize(), card * .08f, 0.dp, 500)
    }
}

@Composable
internal fun CoverWallStub(film: Film, area: DpRect, onHome: () -> Unit, onSwitchFlow: () -> Unit) {
    StubLayout(film, area, onHome, true, null, onSwitchFlow, showYear = true) { ink ->
        Text(film.record.title, Modifier.testTag("wallTitle"), color = ink, fontFamily = serif,
            fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun CoverButton(
    tag: String, label: String, onClick: () -> Unit, stub: Boolean = false, icon: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val surface = if (stub) Modifier.clip(CircleShape).background(Color.White.copy(.13f))
        else Modifier.frostedSurface(FrostKind.DarkStage, CircleShape)
    Box(Modifier.size(48.dp).testTag(tag).semantics { contentDescription = label }
        .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
        .padding(6.dp).then(surface).indication(interaction, ripple(bounded = false, color = Color.White)),
        contentAlignment = Alignment.Center, content = { icon() })
}

@Composable
internal fun CoverPickupButton(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(Modifier.size(48.dp).testTag("coverPickup").semantics { contentDescription = "出示取票码" }
        .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
        .padding(6.dp).clip(CircleShape).background(colors.amber)
        .indication(interaction, ripple(bounded = false, color = Color.Black)),
        contentAlignment = Alignment.Center) {
        QrGlyph(Modifier.size(19.dp), Color.Black)
    }
}

@Composable
internal fun CoverModeButton(target: CoverMode, onClick: () -> Unit, stub: Boolean = false) {
    if (target == CoverMode.Wall) CoverButton("coverWallMode", "切换到海报墙", onClick, stub) {
        BarSymbol.Grid.Draw(Modifier.size(20.dp), Color.White)
    } else CoverButton("coverFlowMode", "切换到封面流", onClick, stub) {
        CoverFlowGlyph(Modifier.size(22.dp), Color.White)
    }
}

@Composable
private fun CoverFlowGlyph(modifier: Modifier, color: Color) {
    Canvas(modifier) {
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            drawRoundRect(color, Offset(7.5f, 4f), Size(9f, 16f), CornerRadius(1.5f), style = Stroke(1.8f))
            for (side in listOf(-1f, 1f)) {
                drawPath(Path().apply {
                    moveTo(12f + side * 7.5f, 5.5f)
                    lineTo(12f + side * 10.5f, 7f)
                    lineTo(12f + side * 10.5f, 17f)
                    lineTo(12f + side * 7.5f, 18.5f)
                }, color, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
