package app.yingjian.android

import android.graphics.Typeface
import kotlin.math.roundToInt
import androidx.core.graphics.withTranslation
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.shadow.Shadow as DropShadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

internal fun Modifier.cinemaPosterShadow(shadow: Dp, dark: Boolean): Modifier {
    if (shadow <= 0.dp) return this
    val ambient = (shadow + 6.dp).coerceAtMost(32.dp)
    val down = (shadow * .46f).coerceIn(4.dp, 13.dp)
    val contact = (shadow * .35f).coerceIn(2.dp, 6.dp)
    val contactDown = (shadow * .20f).coerceIn(1.5.dp, 4.5.dp)
    return this
        .dropShadow(RectangleShape, DropShadow(ambient, Color.Black.copy(if (dark) .58f else .32f), offset = DpOffset(0.dp, down)))
        .dropShadow(RectangleShape, DropShadow(contact, Color.Black.copy(if (dark) .48f else .24f), offset = DpOffset(0.dp, contactDown)))
}

@Composable
fun Poster(
    film: Film, modifier: Modifier, radius: Dp = colors.posterRadius, shadow: Dp = 6.dp,
    size: Int = 342, surface: Modifier = Modifier
) {
    val path = film.poster?.poster
    val loaded = rememberCoverLoad(path, size)
    val realPrint = colors.isCinema
    val shape = if (realPrint) RectangleShape else RoundedCornerShape(radius)
    val depth = when {
        realPrint -> Modifier.cinemaPosterShadow(shadow, colors.dark).clip(shape)
        else -> Modifier.shadow(shadow, shape, clip = true)
    }
    val cover = modifier.then(depth)
        .background(Brush.verticalGradient(listOf(hex(film.topColor), hex(film.bottomColor))))
        .then(when {
            realPrint && shadow == 0.dp -> Modifier
            realPrint -> Modifier.border(.5.dp, if (colors.dark) Color.White.copy(.14f) else Color.Black.copy(.13f), shape)
            else -> Modifier.border(.6.dp, Color.White.copy(alpha = .12f), shape)
        })
        .then(surface)
        .clearAndSetSemantics { contentDescription = film.record.title }
    Box(if (loaded.fallback) cover.posterLettering(film) else cover) {
        loaded.bitmap?.let { CoverBitmap(it, path.orEmpty(), size, Modifier.matchParentSize()) }
    }
}

// 文字跟随共享海报的实际边界缩放，横票、竖海报和过渡中的字号使用同一比例。
private fun Modifier.posterLettering(film: Film) = drawWithCache {
    val width = size.width
    val lines = film.posterText.count { it == '\n' } + 1
    val scale = if (film.vertical) minOf(.19f, 1.15f / (lines * 1.2f)) else .13f
    val title = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        color = Color.White.copy(alpha = .93f).toArgb()
        textSize = width * scale
    }
    val text = StaticLayout.Builder.obtain(film.posterText, 0, film.posterText.length, title,
        (width * .78f).toInt().coerceAtLeast(1)).setIncludePad(false).setMaxLines(6)
        .setEllipsize(TextUtils.TruncateAt.END).build()
    val stamp = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.White.copy(alpha = .42f).toArgb()
        textSize = (width * .065f).coerceAtLeast(7.dp.toPx())
        textAlign = android.graphics.Paint.Align.RIGHT
    }
    onDrawBehind {
        val canvas = drawContext.canvas.nativeCanvas
        canvas.withTranslation(width * .11f, width * .11f) { text.draw(this) }
        canvas.drawText("影 见", width * .91f, size.height - width * .09f - stamp.descent(), stamp)
    }
}

@Composable
private fun Upcoming(modifier: Modifier) {
    val stamp = if (colors.isCinema) Modifier.tactileSurface(colors.cinema.accentControl, chipShape, elevation = 2.dp)
        else Modifier.background(colors.amber, CircleShape)
    Text("待看", modifier.padding(6.dp).then(stamp).padding(horizontal = 7.dp, vertical = 2.dp),
        color = if (colors.isCinema) Color.White else Color.Black, fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 13.sp)
}

private fun Modifier.recordClick(
    film: Film, interaction: MutableInteractionSource, onLongClick: (() -> Unit)?, onClick: () -> Unit
) = combinedClickable(interactionSource = interaction, indication = null, onClickLabel = "查看场次",
    onLongClickLabel = if (onLongClick == null) null else "管理场次", onLongClick = onLongClick, onClick = onClick)
    .clearAndSetSemantics { contentDescription = film.spokenSummary }

@Composable
fun PosterTile(
    film: Film, modifier: Modifier, reducedMotion: Boolean = true,
    onLongClick: (() -> Unit)? = null, onClick: () -> Unit
) {
    // 片名和日期与海报共用热区，按压只点亮海报，阴影和文字保持原样。
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.recordClick(film, interaction, onLongClick, onClick)) {
        Box {
            Poster(film, Modifier.fillMaxWidth().aspectRatio(2f/3).posterFlight(film.id),
                surface = Modifier.indication(interaction, ripple(bounded = false, color = Color.White)))
            if (film.upcoming) Upcoming(Modifier.align(Alignment.TopEnd))
        }
        Spacer(Modifier.height(if (colors.isCinema) 5.dp else 8.dp))
        BasicText(film.record.title, Modifier.padding(horizontal = 2.dp),
            style = TextStyle(fontWeight = FontWeight.Medium, fontSize = 13.sp, color = colors.ink, lineHeight = 17.sp),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(start = 2.dp, end = 2.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            BasicText(film.shortDate, style = TextStyle(color = colors.muted, fontFamily = mono, fontSize = 11.sp, lineHeight = 15.sp), maxLines = 1)
            if (film.shortFormat.isNotEmpty()) {
                Box(Modifier.size(5.dp).background(hex(film.print.tint), CircleShape))
                val banner = if (reducedMotion) Modifier else Modifier.basicMarquee(
                    iterations = Int.MAX_VALUE, initialDelayMillis = 1800, repeatDelayMillis = 1800,
                    spacing = MarqueeSpacing(16.dp), velocity = 22.dp)
                BasicText(film.shortFormat, banner, style = TextStyle(color = colors.muted, fontSize = 11.sp,
                    lineHeight = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

internal fun toothCount(length: Float, pitch: Float) = (length / pitch).roundToInt().coerceAtLeast(1)

// 两端都落在齿尖，整条边均分余量。
internal inline fun ticketOutline(size: Size, side: Boolean, pitch: Float, depth: Float, line: (Offset) -> Unit) {
    val right = Offset(size.width, 0f)
    val bottom = Offset(0f, size.height)
    val from = if (side) right else right + bottom
    val delta = if (side) bottom else -right
    val inward = if (side) Offset(-depth, 0f) else Offset(0f, -depth)
    line(right)
    if (!side) line(from)
    serrations(from, delta, inward, pitch, line)
    if (side) line(bottom)
}

private inline fun serrations(from: Offset, delta: Offset, inward: Offset, pitch: Float, line: (Offset) -> Unit) {
    val n = toothCount(delta.getDistance(), pitch)
    for (i in 0 until n) {
        line(from + delta * ((i + .5f) / n) + inward)
        line(from + delta * ((i + 1f) / n))
    }
}

private fun Density.serratedTicketShape(side: Boolean, miniature: Boolean, stub: Dp, notch: Dp): Shape {
    val pitch = (if (miniature) 3.dp else 6.dp).toPx()
    val depth = (if (miniature) 1.dp else 2.dp).toPx()
    val split = stub.toPx()
    val r = notch.toPx()
    return GenericShape { size, _ ->
        val w = size.width
        val h = size.height
        val edge = Path().apply {
            moveTo(0f, 0f)
            if (!side && !miniature) {
                lineTo(w, 0f)
                serrations(Offset(w, 0f), Offset(0f, h), Offset(-depth, 0f), pitch) { lineTo(it.x, it.y) }
                serrations(Offset(w, h), Offset(-w, 0f), Offset(0f, -depth), pitch) { lineTo(it.x, it.y) }
            } else ticketOutline(size, side, pitch, depth) { lineTo(it.x, it.y) }
            close()
        }
        val holes = Path().apply {
            addOval(Rect(if (side) Offset(w - split, 0f) else Offset(0f, h - split), r))
            addOval(Rect(if (side) Offset(w - split, h) else Offset(w, h - split), r))
        }
        addPath(Path.combine(PathOperation.Difference, edge, holes))
    }
}

@Composable
internal fun Modifier.proposalCard(): Modifier = cardBackground(RoundedCornerShape(colors.card))

@Composable
internal fun Modifier.ticketPaper(side: Boolean, stub: Dp, miniature: Boolean = false): Modifier {
    val palette = colors
    val corner = if (miniature && !palette.isCinema) 5.dp else if (side) palette.sideTicket else palette.ticket
    val notch = if (miniature) 3.dp else if (side) 9.dp else 11.dp
    val density = LocalDensity.current
    val paper = remember(side, stub, corner, density, miniature, palette.isCinema) {
        if (palette.isCinema) return@remember density.serratedTicketShape(side, miniature, stub, notch)
        with(density) {
            val r = notch.toPx()
            val split = stub.toPx()
            val radius = CornerRadius(corner.toPx())
            GenericShape { size, _ ->
                val edge = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), radius)) }
                val holes = Path().apply {
                    val x = size.width - split
                    val y = size.height - split
                    addOval(Rect(if (side) Offset(x, 0f) else Offset(0f, y), r))
                    addOval(Rect(if (side) Offset(x, size.height) else Offset(size.width, y), r))
                }
                addPath(Path.combine(PathOperation.Difference, edge, holes))
            }
        }
    }
    if (palette.isCinema) {
        val c = palette.cinema
        val sheet = if (side || miniature) this else binderSheet(paper, palette, stub)
        return sheet.cardShadow(paper, c.surface.shadow)
            .clip(paper).drawWithCache {
                val split = stub.toPx()
                val start = if (side) Offset(size.width - split, 0f) else Offset(0f, size.height - split)
                val end = if (side) Offset(start.x, size.height) else Offset(size.width, start.y)
                val r = notch.toPx()
                val gap = r + (if (miniature) 1.dp else 3.dp).toPx()
                val inset = if (side) Offset(0f, gap) else Offset(gap, 0f)
                val weight = if (miniature) 1f else .7.dp.toPx()
                val shift = if (side) Offset(weight, 0f) else Offset(0f, weight)
                val dash = PathEffect.dashPathEffect(floatArrayOf(weight * 4, weight * 4.5f))
                val face = Brush.verticalGradient(listOf(c.surface.top, c.surface.bottom))
                val outline = paper.createOutline(size, layoutDirection, this)
                val rim = Stroke(2.dp.toPx())
                val bevel = Stroke(rim.width + 2.4.dp.toPx())
                val light = Brush.verticalGradient(listOf(c.surface.innerLit, Color.Transparent))
                onDrawWithContent {
                    drawRect(face)
                    drawRect(c.stub, start, Size(size.width - start.x, size.height - start.y))
                    drawContent()
                    drawOutline(outline, light, style = bevel)
                    drawOutline(outline, c.surface.border, style = rim)
                    drawLine(c.crease, start + inset, end - inset, weight, pathEffect = dash)
                    drawLine(c.ridge, start + inset + shift, end - inset + shift, weight, pathEffect = dash)
                }
            }
    }
    // 外框只沿矩形绘制，缺口由纸张轮廓裁掉。
    return shadow(if (side) 5.dp else 8.dp, paper, clip = true).background(palette.surface)
        .border(.7.dp, palette.line, RoundedCornerShape(corner)).drawWithCache {
            val x = size.width - stub.toPx()
            val y = size.height - stub.toPx()
            val start = if (side) Offset(x, 0f) else Offset(0f, y)
            val end = if (side) Offset(x, size.height) else Offset(size.width, y)
            val radius = notch.toPx()
            val padding = radius + 3.dp.toPx()
            val inset = if (side) Offset(0f, padding) else Offset(padding, 0f)
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()))
            val rule = palette.muted.copy(alpha = .36f)
            onDrawWithContent {
                drawContent()
                drawLine(rule, start + inset, end - inset, 1.dp.toPx(), pathEffect = dash)
            }
        }
}

@Composable
internal fun Barcode(number: String, modifier: Modifier, vertical: Boolean = false, color: Color = colors.ink) {
    val ink = color.copy(alpha = .85f)
    Spacer(modifier.clipToBounds().drawWithCache {
        val bars = Path()
        val unit = (if (vertical) .5.dp else .6.dp).toPx()
        var state = number.toDouble() * 2654435761.0 % 4294967296.0
        fun random(): Double {
            state = (state * 1103515245.0 + 12345.0) % 4294967296.0
            return state / 4294967295.0
        }
        var x = 0f
        while (x < if (vertical) size.height else size.width) {
            val w = (2 + (random()*5).toInt()) * unit
            if (random() > .45) {
                bars.addRect(if (vertical) Rect(0f, size.height - x - w, size.width, size.height - x)
                    else Rect(x, 0f, x + w, size.height))
            }
            x += w + 2 * unit
        }
        onDrawBehind { drawPath(bars, ink) }
    })
}

@Composable
internal fun TicketCover(film: Film, modifier: Modifier, badge: Modifier = Modifier) {
    Box(modifier) {
        Poster(film, Modifier.fillMaxSize(), radius = 0.dp, shadow = 0.dp)
        if (film.upcoming) {
            Upcoming(badge.align(if (film.poster?.poster.isNullOrBlank()) Alignment.TopEnd else Alignment.TopStart))
        }
    }
}

private val ticketWidth = 380.dp

// 展开的大折叠每张横票留出 300 dp 即可并排，三列起仍按完整票宽排版。
internal fun ticketColumns(contentWidth: Dp, gap: Dp, scale: Float): Int {
    if (contentWidth < 300.dp * 2 * scale + gap) return 1
    return ((contentWidth + gap) / (ticketWidth * scale + gap)).toInt().coerceAtLeast(2)
}

@Composable
fun TicketCard(
    film: Film, wide: Boolean, tileWidth: Dp, modifier: Modifier,
    onLongClick: (() -> Unit)? = null, onClick: () -> Unit
) {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val narrow = tileWidth < 268.dp
    val compact = wide && tileWidth < ticketWidth * scale
    val stub = if (compact) 52.dp else (tileWidth * .16f).coerceIn(if (narrow) 35.dp else 48.dp, 64.dp)
    val cover = minOf(tileWidth / (if (narrow) 3.55f else 3f), if (wide) 131.dp else 120.dp)
    val inset = if (colors.isCinema) {
        if (narrow || compact) 10.dp else 14.dp
    } else if (narrow || compact) 8.dp else 12.dp
    val detailsWidth = tileWidth - stub - cover - inset * 2
    val separatePrice = !narrow && film.record.price != null && detailsWidth < 104.dp * scale
    val height = (if (wide && !compact) 196.dp else if (narrow) 154.dp else 188.dp) + 143.dp * (scale - 1f) +
        (if (separatePrice) 22.dp * scale else 0.dp)
    val rec = film.record
    val interaction = remember { MutableInteractionSource() }
    val pressed = interaction.collectIsPressedAsState()
    val focused = interaction.collectIsFocusedAsState()
    val tint = colors.ink.copy(alpha = .085f)
    Row(modifier.height(height).tearStub(film.id, stub).ticketPaper(true, stub)
        .recordClick(film, interaction, onLongClick, onClick)
        .drawWithContent {
            drawContent()
            if (pressed.value || focused.value) drawRect(tint)
        }) {
        TicketCover(film, Modifier.fillMaxHeight().width(cover)
            .posterFlight(film.id, sourceCorner = if (colors.isCinema) 0.dp else colors.sideTicket, endCorner = 0.dp, ticket = true))
        Column(Modifier.fillMaxHeight().weight(1f)
            .padding(horizontal = inset, vertical = if (narrow) 9.dp else 14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (detailsWidth >= 191.dp * scale) Eyebrow("ADMIT ONE", colors.accent)
                Text(film.fullDate.substringBefore(' '), color = colors.muted, fontSize = 11.sp, lineHeight = 14.sp,
                    fontFamily = mono, maxLines = 1, autoSize = TextAutoSize.StepBased(8.sp, 11.sp))
            }
            Spacer(Modifier.height(10.dp))
            Text(rec.title, color = colors.ink, fontSize = if (narrow) 16.sp else colors.ticketTitle,
                lineHeight = if (narrow) 19.sp else 23.sp,
                letterSpacing = 0.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                style = TextStyle(lineBreak = LineBreak.Heading),
                autoSize = if (compact) TextAutoSize.StepBased(16.sp, colors.ticketTitle) else null,
                overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            if (rec.cinema.isNotBlank()) Text(rec.cinema, color = colors.ink, fontSize = 13.sp, lineHeight = 16.sp,
                style = TextStyle(lineBreak = LineBreak.Heading),
                fontWeight = FontWeight.Medium, maxLines = if (compact) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (film.placeLine.isNotBlank()) Text(film.placeLine, Modifier.padding(top = 3.dp), color = colors.muted,
                autoSize = if (compact) TextAutoSize.StepBased(10.sp, 12.sp) else null,
                fontSize = 12.sp, letterSpacing = 0.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Spacer(Modifier.height(10.dp))
            if (narrow) {
                Text(listOf(film.shortFormat, film.priceLabel.takeIf { rec.price != null }.orEmpty())
                    .filter { it.isNotBlank() }.joinToString(" · "), fontSize = 11.sp, lineHeight = 14.sp,
                    color = colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else if (separatePrice) {
                CompactTags(film)
                Text(film.priceLabel, Modifier.padding(top = 4.dp), color = colors.ink,
                    fontSize = 12.sp, lineHeight = 16.sp, fontFamily = mono, maxLines = 1)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { CompactTags(film) }
                    if (rec.price != null) Text(film.priceLabel, color = colors.ink, fontSize = 12.sp,
                        fontWeight = FontWeight.Medium, fontFamily = mono, maxLines = 1)
                }
            }
        }
        Column(Modifier.fillMaxHeight().width(stub)
            .padding(if (colors.isCinema) PaddingValues(start = 2.dp, end = 4.dp, top = 14.dp, bottom = 14.dp)
                else PaddingValues(vertical = 16.dp)), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No.", fontFamily = mono, fontSize = 9.sp, color = colors.muted, lineHeight = 12.sp)
            Text(film.ordinal.toString(), Modifier.padding(horizontal = 4.dp), fontFamily = serif,
                autoSize = TextAutoSize.StepBased(12.sp, 26.sp), color = colors.ink, maxLines = 1)
            Spacer(Modifier.weight(1f))
            Barcode(film.ticketNumber, Modifier.size(18.dp, height - 100.dp), true)
        }
    }
}

@Composable
private fun TicketField(
    label: String, value: String, modifier: Modifier = Modifier, numeric: Boolean = false, spoken: String = value
) {
    Column(modifier.clearAndSetSemantics { contentDescription = "$label，${spoken.ifBlank { "未记录" }}" },
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Eyebrow(label)
        Text(value.ifBlank { "—" }, fontSize = colors.ticketField, lineHeight = 21.sp, fontWeight = FontWeight.Medium,
            letterSpacing = 0.sp, fontFamily = if (numeric) mono else FontFamily.Default, color = colors.ink)
    }
}

@Composable
internal fun HallBadge(film: Film, onBlack: Boolean = false) {
    val p = film.print
    Badge(film.record.special.orEmpty(), p.hallLogo, hex(p.hallColor), onBlack,
        suffix = if (p.hallLogo == "format-cinity-led") "" else p.variant.orEmpty())
}

@Composable
internal fun FilmBadges(film: Film, onBlack: Boolean = false) {
    val p = film.print
    val format = film.record.format
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (p.filmLogo != null) Badge(format, p.filmLogo, hex(p.filmColor), onBlack,
            suffix = if (p.filmLogo == "format-cinity-led") "" else p.extra.orEmpty())
        if (p.dimension != null) Badge(p.dimension, onBlack = onBlack)
        if (p.filmLogo == null && p.extra != null) Badge(p.extra, onBlack = onBlack)
        p.soundLogos.forEach { Badge(format, it, hex(p.filmColor), onBlack) }
        if (format.isEmpty()) Text("—", color = colors.ink, fontSize = colors.ticketField)
    }
}

@Composable
fun TicketStub(film: Film) {
    val r = film.record
    val scale = LocalDensity.current.fontScale
    val start = if (colors.isCinema) 36.dp else 22.dp
    Column(Modifier.fillMaxWidth().unfoldTicket(film.id).ticketPaper(false, 100.dp)) {
        Column(Modifier.fillMaxWidth().padding(start = start, end = 22.dp, top = if (colors.isCinema) 22.dp else 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Eyebrow("影见 · ADMIT ONE", colors.accent)
                Text(film.relativeDate?.let { "待看 · $it" } ?: "No.${film.ticketNumber}",
                    fontFamily = if (film.upcoming) FontFamily.Default else mono, fontWeight = if (film.upcoming) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (film.upcoming) colors.accent else colors.muted, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp)
            }
            TicketField("日期", film.fullDate, numeric = true, spoken = film.spokenDate)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                TicketField("影院", r.cinema)
                if (r.region.isNotBlank()) Text(r.region, fontSize = 12.sp, lineHeight = 16.sp, color = colors.muted)
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth < 228.dp * scale) 1 else 2
                FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = columns,
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Eyebrow("影厅")
                        if (r.hall.isNotBlank() || r.special.isNullOrBlank()) {
                            Text(r.hall.ifBlank { "—" }, color = colors.ink, fontSize = colors.ticketField,
                                lineHeight = 21.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp)
                        }
                        if (!r.special.isNullOrBlank()) {
                            HallBadge(film)
                        }
                    }
                    TicketField("座位", r.seat, Modifier.weight(1f))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Eyebrow("制式")
                        FilmBadges(film)
                    }
                    TicketField("票价", film.priceLabel, Modifier.weight(1f), numeric = true, spoken = film.spokenPrice)
                }
            }
            r.note?.takeIf { it.isNotBlank() }?.let { TicketField("备注", it) }
        }
        Row(Modifier.height(100.dp).fillMaxWidth().padding(start = start, end = 22.dp, bottom = if (colors.isCinema) 4.dp else 0.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Barcode(film.ticketNumber, Modifier.widthIn(max = 140.dp).fillMaxWidth().height(34.dp))
                Text(film.ticketNumber, color = colors.muted, fontFamily = mono, lineHeight = 13.sp, letterSpacing = 2.sp,
                    maxLines = 1, autoSize = TextAutoSize.StepBased(7.sp, 10.sp))
            }
            Column(Modifier.weight(1.16f, fill = false), horizontalAlignment = Alignment.End) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("第", Modifier.alignByBaseline(), fontSize = 12.sp, color = colors.muted)
                    Text(film.ordinal.toString(), Modifier.weight(1f, fill = false).alignByBaseline(), fontFamily = serif,
                        maxLines = 1, autoSize = TextAutoSize.StepBased(14.sp, 40.sp), color = colors.ink)
                    Text("部", Modifier.alignByBaseline(), fontSize = 12.sp, color = colors.muted)
                }
                Text("${film.viewingYear} 年第 ${film.yearOrdinal} 部", color = colors.muted, maxLines = 1,
                    autoSize = TextAutoSize.StepBased(8.sp, 11.sp))
            }
        }
    }
}
