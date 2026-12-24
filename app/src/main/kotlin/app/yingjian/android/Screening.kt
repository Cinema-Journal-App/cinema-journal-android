package app.yingjian.android

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlin.math.*

class Screening(val films: List<Film>, start: String?, random: Boolean) {
    var playing by mutableStateOf(true)
    var shuffled by mutableStateOf(random)
    var order by mutableStateOf(if (random) films.shuffled() else films)
    var index by mutableIntStateOf(order.indexOfFirst { it.id == start }.coerceAtLeast(0))
    var back by mutableStateOf(false)
    var drag by mutableStateOf<Float?>(null)
    var visible by mutableStateOf(true)
    var wake by mutableIntStateOf(0)
    val position get() = drag ?: index.toFloat()
    val center get() = position.roundToInt().coerceIn(order.indices)

    fun reveal() { visible = true; wake++ }
    fun jump(to: Int) {
        back = false
        index = to.coerceIn(order.indices)
        drag = null
    }
    fun step(n: Int) { jump((index + n + order.size) % order.size) }
    fun flip() { back = !back; reveal() }
    fun toggle() { playing = !playing; if (playing) back = false; reveal() }
    fun shuffle() {
        val current = order[center]
        shuffled = !shuffled
        order = if (shuffled) listOf(current) + films.filter { it.id != current.id }.shuffled() else films
        jump(order.indexOf(current))
        reveal()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScreeningScreen(ui: JournalState, model: JournalModel, reduced: Boolean, reading: Boolean) {
    val reel = remember { ui.screening } ?: return
    val view = LocalView.current
    val focus = remember { FocusRequester() }
    var active by remember { mutableStateOf(false) }
    LifecycleResumeEffect(reel) {
        active = true
        view.keepScreenOn = true
        onPauseOrDispose {
            active = false
            view.keepScreenOn = false
            reel.drag = null
        }
    }
    LaunchedEffect(active) { if (active) focus.requestFocus() }
    val canPlay = active && reel.playing && !reel.back && reel.drag == null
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
    LaunchedEffect(canPlay, reel.wake, reading) {
        if (canPlay && !reading) {
            delay(3500)
            reel.visible = false
        }
    }
    val turn = backProgress(enabled = reel.back && ui.screening != null) { reel.flip() }
    val film = reel.order[reel.center]
    val glass = Color.White.copy(.13f)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).testTag("screening")
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionLeft -> reel.step(-1)
                Key.DirectionRight -> reel.step(1)
                Key.Spacebar -> reel.toggle()
                Key.Enter, Key.NumPadEnter -> reel.flip()
                Key.Escape -> if (reel.back) reel.flip() else model.back()
                else -> return@onPreviewKeyEvent false
            }
            reel.reveal()
            true
        }.focusRequester(focus).focusable()
        .pointerInput(reel) { detectTapGestures { reel.reveal() } }
        .semantics { onClick(label = "显示控制栏") { reel.reveal(); true } }) {
        val radius = if (maxWidth > maxHeight) 5 else 3
        val landscape = maxHeight < 455.dp && maxWidth > maxHeight
        val poster = minOf(if (landscape) maxWidth * .33f else maxWidth * .62f,
            maxHeight * (if (landscape) .44f else .31f), 260.dp)
        val backdrop = rememberHazeState()
        // 侧滑时系统栏会暂时出现，保持海报和底部控制条的位置不变。
        val stageInsets = WindowInsets.displayCutout.union(WindowInsets.captionBar).union(WindowInsets.navigationBarsIgnoringVisibility)
        CompositionLocalProvider(LocalContentBackdrop provides backdrop) {
            Box(Modifier.matchParentSize().hazeSource(backdrop)) {
                val col = hex(film.topColor)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    listOf(col.copy(.23f), col.copy(.40f), Color.Black))))
                CoverImage(film.poster?.poster, 342, Modifier.matchParentSize().blur(50.dp).graphicsLayer { alpha = .21f })
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(.25f),
                    Color.Transparent, Color.Black.copy(.96f)))))
                if (landscape) {
                    Row(Modifier.fillMaxSize().windowInsetsPadding(stageInsets).padding(bottom = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                        Stage(reel, poster, reduced, Modifier.weight(1.4f), radius, turn)
                        ProjectionTitle(film, Modifier.weight(1f).padding(end = 22.dp))
                    }
                } else {
                    Column(Modifier.fillMaxSize().windowInsetsPadding(stageInsets).padding(top = 54.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                            Stage(reel, minOf(poster, maxHeight / 1.89f), reduced, Modifier.fillMaxWidth(), radius, turn)
                        }
                        ProjectionTitle(film, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    }
                }
            }
            AnimatedVisibility(reel.visible, Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.statusBarsIgnoringVisibility))
                .padding(horizontal = 14.dp).height(barHeight),
                enter = fadeIn(), exit = fadeOut()) {
                Box(contentAlignment = Alignment.Center) {
                    BarButton(BarSymbol.Close, "退出放映", model::back, Modifier.testTag("closePlay"), kind = FrostKind.DarkStage)
                }
            }
            AnimatedVisibility(reel.visible, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(stageInsets).padding(bottom = 7.dp),
                enter = fadeIn(), exit = fadeOut()) {
                PlaybackControls(reel, glass, landscape)
            }
        }
    }
}

@Composable
private fun Stage(reel: Screening, width: Dp, reduced: Boolean, modifier: Modifier, radius: Int, turn: State<Float>) {
    val pixels = with(LocalDensity.current) { width.toPx() }
    val h = width * 1.5f
    val center = reel.center
    val first = max(0, center - radius)
    val last = min(reel.order.lastIndex, center + radius)
    Box(modifier.height(h * 1.26f).clipToBounds().testTag("stage")
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(0f to Color.Black, .81f to Color.Black, 1f to Color.Transparent),
                blendMode = BlendMode.DstIn)
        }
        .pointerInput(reel, pixels) {
            detectHorizontalDragGestures(onDragStart = {
                reel.back = false
                reel.drag = reel.index.toFloat()
                reel.reveal()
            }, onDragEnd = { reel.jump(reel.center) }, onDragCancel = { reel.drag = null }) { change, dx ->
                change.consume()
                reel.drag = (reel.position - dx / (pixels * .72f)).coerceIn(0f, reel.order.lastIndex.toFloat())
            }
        }, contentAlignment = Alignment.TopCenter) {
        for (i in first..last) {
            val film = reel.order[i]
            key(film.id) {
                val delta by animateFloatAsState(reel.position.let { i - it },
                    if (reduced || reel.drag != null) snap() else tween(400, easing = FastOutSlowInEasing), label = "放映位置")
                val preview = if (i == reel.index) abs(turn.value) else 0f
                val flip by animateFloatAsState(if (reel.back && reel.index == i) 180f * (1f - preview) else 0f,
                    if (reduced || preview > 0f) snap() else tween(460), label = "翻票")
                val showingBack = flip >= 90f
                val distance = abs(delta)
                val t = distance.coerceAtMost(1f)
                val smooth = t * t * (3 - 2 * t)
                val displacement = if (distance <= 1) .72f * t * (1.4f - .4f * t) else .72f + (distance - 1) * .30f
                val scale = if (distance <= 1) 1 - .20f * smooth else max(.64f, .80f - (distance - 1) * .035f)
                val dim = min(.66f, smooth * .28f + max(0f, distance - 1) * .1f)
                val place = Modifier.size(width, h).graphicsLayer {
                    alpha = ((radius - distance) / .85f).coerceIn(0f, 1f)
                    cameraDistance = 15f
                    translationX = pixels * displacement * sign(delta)
                    scaleX = scale
                    scaleY = scale
                    rotationY = if (reduced) 0f else -sign(delta) * 56f * smooth + flip - if (showingBack) 180f else 0f
                }
                Box(Modifier.zIndex(-distance).padding(top = h * .018f)) {
                    Box(place.clip(RoundedCornerShape(width * .05f)).testTag("cover-${film.id}")
                        .clickable(interactionSource = null, indication = null,
                            onClickLabel = if (center != i) "切换到${film.record.title}" else if (reel.back) "翻回海报" else "查看票根") {
                            if (center == i) reel.flip() else { reel.jump(i); reel.reveal() }
                        }) {
                        if (showingBack) TicketBack(film, width)
                        else Poster(film, Modifier.fillMaxSize(), width * .05f, 0.dp, if (center == i) 500 else 342)
                        Box(Modifier.matchParentSize().background(Color.Black.copy(dim)))
                    }
                    if (distance < 2.2f) {
                        Box(Modifier.offset(y = h * (1f + (scale - 1f) * .76f) + 3.dp).then(place)
                            .graphicsLayer { scaleY = -1f; alpha = .20f * (1 - dim) }.clearAndSetSemantics {}) {
                            if (showingBack) Box(Modifier.fillMaxSize().background(Color(0xFF3B3430)))
                            else Poster(film, Modifier.fillMaxSize(), width * .05f, 0.dp)
                        }
                    }
                }
            }
        }
    }
}

private val Film.screeningCaption: String
    get() = relativeDate?.let { "待看 · $it" } ?: "第 $ordinal 部 · $viewingYear 年第 $yearOrdinal 部"

@Composable
private fun ProjectionTitle(film: Film, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(film.screeningCaption, Modifier.testTag("playCaption"), fontSize = 11.sp,
            color = colors.amber, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, maxLines = 1)
        Text(film.record.title, Modifier.testTag("playTitle"), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            color = Color.White, fontSize = 23.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(listOf(film.fullDate, film.record.cinema).filter { it.isNotBlank() }.joinToString("  ·  "),
            Modifier.clearAndSetSemantics {
                contentDescription = listOf(film.spokenDate, film.record.cinema).filter { it.isNotBlank() }.joinToString("，")
            }, color = Color.White.copy(.74f), fontSize = 13.sp, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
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
private fun TicketBack(film: Film, width: Dp) {
    val ink = Color.White.copy(.91f)
    val muted = Color.White.copy(.55f)
    val compact = width < 192.dp
    Column(Modifier.fillMaxSize().testTag("ticketBack").border(1.dp, Color.White.copy(.18f), RoundedCornerShape(width * .05f))
        .background(Color(0xFF1C1917)).padding(if (compact) 12.dp else 18.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp)) {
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
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val r = film.record
            listOf("日期" to film.fullDate, "影院" to r.cinema, "场次" to film.placeLine,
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
                        Text(name, fontSize = 10.sp, lineHeight = 14.sp, color = muted)
                        when (name) {
                            "特效厅" -> HallBadge(film, onBlack = true)
                            "制式" -> FilmBadges(film, onBlack = true)
                            else -> Text(value, fontSize = 13.sp, lineHeight = 17.sp, color = ink,
                                fontFamily = if (name == "日期" || name == "票价") mono else null,
                                maxLines = if (name == "备注") 4 else 2, overflow = TextOverflow.Ellipsis)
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
            Column(Modifier.fillMaxWidth(.58f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Barcode(film.ticketNumber, Modifier.fillMaxWidth().height(if (compact) 16.dp else 22.dp), color = ink)
                Text(film.ticketNumber, color = muted, fontFamily = mono, fontSize = 9.sp, lineHeight = 11.sp,
                    letterSpacing = 1.4.sp, maxLines = 1)
            }
            Text("轻点翻回", color = muted, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackControls(reel: Screening, glass: Color, landscape: Boolean) {
    val amber = colors.amber
    val rail: @Composable () -> Unit = {
        if (reel.order.size > 1) {
            val slider = remember(reel.order.size) { SliderState(reel.position, 0, 0f..reel.order.lastIndex.toFloat()) }
            slider.value = reel.position
            Slider(slider, onValueChange = {
                reel.drag = it
                reel.back = false
                reel.reveal()
            }, onValueChangeFinished = {
                reel.jump(reel.center)
            }, thumb = {
                Spacer(Modifier.size(22.dp, 5.dp))
            }, track = {
                Canvas(Modifier.fillMaxWidth().height(5.dp)) {
                    drawLine(Color.White.copy(.21f), Offset(0f, center.y), Offset(size.width, center.y),
                        strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                    val x = size.width * reel.position / reel.order.lastIndex
                    val half = 8.5.dp.toPx()
                    drawLine(amber, Offset(x - half, center.y), Offset(x + half, center.y),
                        strokeWidth = size.height, cap = StrokeCap.Round)
                }
            }, modifier = Modifier.width(if (landscape) 176.dp else 274.dp).height(40.dp)
                .testTag("scrubber").semantics {
                    contentDescription = "放映进度"
                    stateDescription = "第${reel.center + 1} 部，共${reel.order.size} 部"
                })
        }
    }
    val controls: @Composable () -> Unit = {
        Row(Modifier.padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable fun KeyButton(name: String, tag: String, action: () -> Unit, icon: @Composable () -> Unit) {
                IconButton({ action(); reel.reveal() }, Modifier.size(43.dp).testTag(tag)
                    .semantics { contentDescription = name }) { icon() }
            }
            KeyButton("上一部", "previous", { reel.step(-1) }) { TransportGlyph(-1) }
            KeyButton(if (reel.playing) "暂停" else "播放", "pause", reel::toggle) {
                if (reel.playing) TransportGlyph(0) else Icon(Icons.Default.PlayArrow, null, tint = Color.White)
            }
            KeyButton("下一部", "next", { reel.step(1) }) { TransportGlyph(1) }
            VerticalDivider(Modifier.height(17.dp), color = Color.White.copy(.26f))
            KeyButton(if (reel.back) "翻回海报" else "查看票根", "flip", reel::flip) {
                TicketMark(Modifier.size(21.dp), if (reel.back) amber else Color.White)
            }
            KeyButton(if (reel.shuffled) "按顺序" else "随机", "shuffle", reel::shuffle) {
                ShuffleGlyph(Modifier.size(19.dp), if (reel.shuffled) amber else Color.White)
            }
        }
    }
    val chrome: @Composable () -> Unit = {
        if (landscape) Row(Modifier.frostedSurface(FrostKind.DarkStage, RoundedCornerShape(30.dp))
            .padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            rail()
            controls()
        } else Column(Modifier.frostedSurface(FrostKind.DarkStage, RoundedCornerShape(28.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            rail()
            controls()
        }
    }
    chrome()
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
