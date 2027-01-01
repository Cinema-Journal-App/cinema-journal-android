package app.yingjian.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*

@Composable
internal fun Switch(labels: List<String>, selected: Int, tag: String, onSelect: (Int) -> Unit) {
    val track = if (colors.isCinema) Modifier.recessedWell(rowShape)
        else Modifier.background(colors.ink.copy(alpha = .07f), CircleShape)
    val thumb = if (colors.isCinema) segmentThumbShape else CircleShape
    Row(track.padding(3.dp)) {
        labels.forEachIndexed { i, label ->
            val bg by animateColorAsState(if (i == selected) colors.surface else Color.Transparent, tween(160))
            Text(label, Modifier.testTag("$tag-$i").clip(thumb)
                .then(if (colors.isCinema && i == selected) Modifier.tactileSurface(colors.cinema.control, thumb)
                    else Modifier.background(bg))
                .semantics { this.selected = i == selected }.clickable { onSelect(i) }
                .padding(horizontal = 13.dp, vertical = 5.dp),
                fontSize = 12.5.sp, lineHeight = 16.sp, color = if (colors.isCinema && i == selected) colors.accent else colors.ink, fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

@Composable
internal fun Chart(title: String, points: List<Trend>, spend: Boolean, change: ((Boolean) -> Unit)?, foreign: Boolean = false, open: (Trend) -> Unit = {}) {
    if (points.isEmpty()) return
    var selected by rememberSaveable(title) { mutableIntStateOf(-1) }
    LaunchedEffect(spend) { selected = -1 }
    val distribution = change == null
    val tone = when {
        distribution -> if (colors.dark) Color(0xFFA68AFF) else Color(0xFF7743ED)
        spend -> if (colors.dark) Color(0xFF38BDF8) else Color(0xFF0284C7)
        else -> colors.amber
    }
    val chosen = points.getOrNull(selected)
    val peak = points.maxBy { it.count }
    var scanning by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    fun toggle(i: Int) { selected = if (selected == i) -1 else i }
    val readout = when {
        chosen != null && distribution -> "${chosen.label} · 历年共 ${chosen.count} 场"
        chosen != null -> "${chosen.label} · ${chosen.count} 场" +
            if (chosen.cnySpend > 0 || spend) " · ¥${chosen.cnySpend.roundToLong()}" else ""
        distribution -> "最常观影 ${peak.month} 月 · 合计 ${peak.count} 场"
        spend -> "人民币累计 ¥${points.sumOf { it.cnySpend }.roundToLong()}"
        else -> "峰值 ${peak.label} · ${peak.count} 场"
    }
    val name = if (distribution) "monthly" else "trend"
    StatHeading(title) {
        if (change != null) Switch(listOf("场次", "花费"), if (spend) 1 else 0, "metricMode") { change(it == 1) }
    }
    StatCard(Modifier.testTag(name), spacing = 7.dp) {
        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(readout, Modifier.weight(1f).testTag("$name-value"), fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold, color = when {
                    chosen == null -> colors.ink
                    distribution -> tone
                    else -> colors.accent
                })
            if (chosen == null) Text("点按或长按扫查", color = colors.muted, fontSize = 11.sp)
            else if (!scanning) {
                if (!distribution && (chosen.year != null || chosen.count > 0)) {
                    Text(if (chosen.year != null) "查看该年 ›" else "看月历 ›",
                        Modifier.testTag("trendOpen").pillClick { open(chosen) }.padding(4.dp),
                        fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                }
                Box(Modifier.size(36.dp).testTag("$name-close").clip(chipShape)
                    .semantics { contentDescription = "退出选中" }.clickable { selected = -1 },
                    contentAlignment = Alignment.Center) {
                    Text("×", Modifier.background(colors.ink.copy(.085f), chipShape).padding(horizontal = 6.dp),
                        color = colors.ink, fontSize = 18.sp, lineHeight = 22.sp)
                }
            }
        }
        val values = points.map { if (spend) it.cnySpend.toFloat() else it.count.toFloat() }
        val high = values.max().coerceAtLeast(1f)
        val base = 10f.pow(floor(log10(high)))
        val step = listOf(.25f, .5f, 1f, 2f, 2.5f).first { it * base * 4 >= high } * base
        val gap = ceil(step).coerceAtLeast(1f)
        val rows = ceil(high / gap).toInt()
        val limit = gap * rows
        val gridColor = colors.line
        val ruler = colors.ink.copy(.42f)
        val accent = colors.accent
        val height = if (distribution) 156.dp else 172.dp
        Row(Modifier.padding(top = 4.dp)) {
            Column(Modifier.height(height + 12.dp), verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End) {
                for (i in rows downTo 0) Text((if (spend) "¥" else "") + (gap * i).roundToLong().toString(), fontSize = 10.sp,
                    color = colors.muted, fontFamily = mono, lineHeight = 12.sp)
            }
            BoxWithConstraints(Modifier.weight(1f).padding(start = 6.dp, top = 6.dp)) {
                val spacing = maxWidth / points.size
                val fontScale = LocalDensity.current.fontScale
                val ticks = if (points.first().year == null) setOf(0, 2, 5, 8, 11) else {
                    val count = minOf(points.size, (maxWidth / (36.dp * fontScale)).toInt().coerceIn(2, 6))
                    if (count == 1) setOf(0) else (0 until count).map {
                        (it * points.lastIndex.toFloat() / (count - 1)).roundToInt()
                    }.toSet()
                }
                val dashPx = with(LocalDensity.current) { 3.dp.toPx() }
                val dashEffect = remember(dashPx) { PathEffect.dashPathEffect(floatArrayOf(dashPx, dashPx)) }
                val areaBrush = remember(tone) { Brush.verticalGradient(listOf(tone.copy(.3f), tone.copy(.01f))) }
                Canvas(Modifier.fillMaxWidth().height(height)) {
                    val w = size.width / points.size
                    val h = size.height
                    for (r in 0..rows) drawLine(gridColor, Offset(0f, h * r / rows), Offset(size.width, h * r / rows),
                        .7.dp.toPx(), pathEffect = dashEffect)
                    val nodes = values.mapIndexed { i, n -> Offset((i + .5f) * w, h - h * n / limit) }
                    if (spend) {
                        val path = Path().apply {
                            moveTo(nodes.first().x, nodes.first().y)
                            nodes.zipWithNext { a, b ->
                                val x = (a.x + b.x) / 2
                                cubicTo(x, a.y, x, b.y, b.x, b.y)
                            }
                        }
                        drawPath(path, tone, style = Stroke(2.4.dp.toPx()))
                        path.lineTo(nodes.last().x, h)
                        path.lineTo(nodes.first().x, h)
                        path.close()
                        drawPath(path, areaBrush)
                    }
                    nodes.forEachIndexed { i, p ->
                        if (i == selected) drawLine(ruler, Offset(p.x, 0f), Offset(p.x, h), 1.dp.toPx(),
                            pathEffect = dashEffect)
                        if (spend && (values[i] > 0 || i == selected)) {
                            drawCircle(tone, (if (i == selected) 5.dp else 3.dp).toPx(), p)
                        }
                    }
                }
                Row(Modifier.testTag("$name-plot").pointerInput(points) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        fun index(x: Float) = (x / size.width * points.size).toInt().coerceIn(points.indices)
                        // 移动超过触摸阈值时让列表或分页接管，长按成立前不消费移动。
                        val tap = withTimeoutOrNull(220L) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val finger = event.changes.first()
                                if (event.changes.size != 1 || finger.isConsumed ||
                                    (finger.position - down.position).getDistance() > viewConfiguration.touchSlop
                                ) return@withTimeoutOrNull false
                                if (!finger.pressed) {
                                    finger.consume()
                                    break
                                }
                            }
                            true
                        }
                        if (tap == true) toggle(index(down.position.x))
                        if (tap != null) return@awaitEachGesture
                        scanning = true
                        selected = index(down.position.x)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val finger = event.changes.first()
                                event.changes.forEach { it.consume() }
                                if (!finger.pressed) break
                                val next = index(finger.position.x)
                                if (next != selected) {
                                    selected = next
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        } finally {
                            scanning = false
                            selected = -1
                        }
                    }
                }) {
                    val barWidth = minOf(spacing * .62f, 34.dp)
                    val radius = minOf(5.dp, barWidth / 2)
                    val shape = RoundedCornerShape(topStart = radius, topEnd = radius)
                    points.forEachIndexed { i, p ->
                        Box(Modifier.weight(1f).height(height + 22.dp).testTag("$name-$i")
                            .clearAndSetSemantics {
                                contentDescription = "${p.label}，${p.count} 场，人民币 ${p.cnySpend} 元"
                                this.selected = i == selected
                                onClick { toggle(i); true }
                            }, contentAlignment = Alignment.BottomCenter) {
                            if (!spend && colors.isCinema) {
                                Spacer(Modifier.padding(bottom = 22.dp).size(barWidth, height).background(colors.ink.copy(.055f), shape))
                            }
                            if (!spend && values[i] > 0) {
                                val targetAlpha = if (selected == i || chosen == null) 1f else .3f
                                val alpha by animateFloatAsState(
                                    targetValue = targetAlpha,
                                    animationSpec = tween(durationMillis = if (scanning) 45 else 150)
                                )
                                val bottom = if (distribution) tone else accent.copy(.82f)
                                val barBrush = remember(tone, bottom) { Brush.verticalGradient(listOf(tone, bottom)) }
                                Spacer(Modifier.padding(bottom = 22.dp).size(barWidth, height * (values[i] / limit))
                                    .graphicsLayer { this.alpha = alpha }.clip(shape)
                                    .background(barBrush))
                            }
                            if (i in ticks) Text(p.year?.toString() ?: "${p.month}月",
                                Modifier.wrapContentWidth(unbounded = true), maxLines = 1,
                                softWrap = false, overflow = TextOverflow.Visible, fontFamily = mono,
                                fontSize = 10.sp, color = if (i == selected) colors.accent else colors.muted)
                        }
                    }
                }
            }
        }
        if (spend && foreign) Text("花费趋势仅统计人民币票价", fontSize = 11.sp, color = colors.muted)
    }
}

internal fun LazyListScope.trends(
    stats: Statistics, wide: Boolean, model: JournalModel, spend: Boolean, change: (Boolean) -> Unit,
    year: (Int) -> Unit, calendar: (Int, Int?) -> Unit
) {
    val y = stats.selectedYear
    val primary: @Composable () -> Unit = {
        Chart(if (y == null) "年度观影节律" else "$y 年各月节律",
            if (y == null) stats.yearlyTrend else stats.monthlyTrend,
            spend, change, stats.spending.any { it.currency != "CNY" }) {
            if (it.year != null) year(it.year) else calendar(requireNotNull(it.month), null)
        }
    }
    val comparison = stats.comparison
    if (y != null && comparison == null) item { Column { primary() } }
    else pairSections(wide, primary) {
        if (comparison != null) ComparisonCard(comparison)
        else Chart("历年月份偏好", stats.monthlyTrend, false, null)
    }
    item { Column { Insights(stats, wide, model, year, calendar) } }
}

@Composable
internal fun MicroBar(ratio: Float, tint: Color, modifier: Modifier = Modifier) {
    Box(if (colors.isCinema) modifier.recessedWell(rowShape)
        else modifier.clip(CircleShape).background(colors.ink.copy(.06f))) {
        if (ratio > 0) Spacer(Modifier.fillMaxWidth(ratio.coerceAtLeast(.04f)).fillMaxHeight().background(tint, chipShape))
    }
}

@Composable
private fun ComparisonCard(y: Comparison) {
    StatHeading("同期对比 · 1–${y.maxMonth} 月")
    StatCard(Modifier.testTag("yoy")) {
        @Composable fun compare(title: String, current: Double, previous: Double, delta: Long, percent: Long?, money: Boolean) {
            fun label(n: Double) = if (money) "¥${n.roundToLong()}" else "${n.roundToLong()} 场"
            val peak = maxOf(current, previous, 1.0)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$title  ", color = colors.muted, fontSize = 12.sp)
                Text(label(current), Modifier.weight(1f), fontFamily = mono, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Delta(delta, percent, if (money) "¥" else "")
            }
            val tint = if (colors.dark) Color(0xff38bdf8) else Color(0xff0284c7)
            MicroBar((current / peak).toFloat(), if (money) tint else colors.amber, Modifier.fillMaxWidth().height(8.dp))
            MicroBar((previous / peak).toFloat(), colors.muted.copy(.45f), Modifier.fillMaxWidth().height(5.dp))
            Text("${y.previousYear} 年同期 ${label(previous)}", color = colors.muted, fontSize = 11.sp)
        }
        compare("观影场次", y.count.toDouble(), y.previousCount.toDouble(), y.countDelta.toLong(), y.countPercent?.toLong(), false)
        if (y.previousCNYSpend > 0 || y.cnySpend > 0) {
            EmbossedDivider(color = colors.line)
            compare("人民币花费", y.cnySpend, y.previousCNYSpend, y.spendDelta, y.spendPercent, true)
        }
    }
}

@Composable
private fun Insights(s: Statistics, wide: Boolean, model: JournalModel, year: (Int) -> Unit, calendar: (Int, Int?) -> Unit) {
    StatHeading("观影速写")
    val peak = s.yearlyTrend.maxWith(compareBy({ it.count }, { it.year }))
    val busy = s.busiestDay
    val favorite = s.weekdayCounts.indices.maxByOrNull { s.weekdayCounts[it] }
    val days = s.uniqueViewingDays
    val missing = "暂无完整日期"
    val active = when {
        days == 0 -> missing
        s.selectedYear == null && s.yearlyTrend.size > 1 -> "横跨 ${s.yearlyTrend.size} 个观影年份"
        else -> "观影日均 %.1f 场".format(s.datedCount.toDouble() / days)
    }
    val gap = if (colors.isCinema) 12.dp else 10.dp
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        (0..3).chunked(if (wide) 4 else 2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                @Composable fun tile(index: Int, icon: String, title: String, value: Int?, unit: String, note: String, action: (() -> Unit)? = null) {
                    val click = if (action == null) Modifier else Modifier.clip(RoundedCornerShape(colors.card)).clickable(onClick = action)
                    StatCard(Modifier.weight(1f).testTag("insight-$index").then(click).semantics(mergeDescendants = true) {}, spacing = 5.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            JournalImage("action_$icon", "", Modifier.size(14.dp), colors.accent)
                            Text(title, Modifier.weight(1f), color = colors.muted, fontSize = 12.sp)
                            if (action != null) Chevron(colors.accent, Modifier.size(10.dp))
                        }
                        Row {
                            Text(value?.toString() ?: "—", Modifier.alignByBaseline(), fontFamily = serif, fontSize = 28.sp)
                            if (value != null) Text(" $unit", Modifier.alignByBaseline(), fontSize = 12.sp, color = colors.muted)
                        }
                        Text(note, fontSize = 11.sp, color = if (action == null) colors.muted else colors.accent)
                    }
                }
                for (i in row) when (i) {
                    0 -> tile(i, "table", "观影活跃日", days.takeIf { it > 0 }, "天", active)
                    1 -> when {
                        s.selectedYear == null -> tile(i, "film", "最忙年份", peak.year, "年", "共观影 ${peak.count} 场") { year(peak.year!!) }
                        busy != null -> tile(i, "ticket", "单日最高", busy.count, "场", "${busy.month}月${busy.day}日 · 看日历") {
                            calendar(busy.month, busy.day)
                        }
                        else -> tile(i, "ticket", "单日最高", null, "", missing)
                    }
                    2 -> if (favorite != null && s.datedCount > 0) tile(i, "screen", "周末观影",
                        (100.0 * s.weekendCount / s.datedCount).roundToInt(), "%",
                        "最爱周${"日一二三四五六"[favorite]} · ${s.weekdayCounts[favorite]} 场")
                    else tile(i, "screen", "周末观影", null, "", missing)
                    3 -> if (s.uniqueRegions > 0) tile(i, "map", "观影地图", s.uniqueRegions, "城",
                        "${s.uniqueCinemas} 家打卡影院") { model.venues(Page.Map) }
                    else tile(i, "cinema", "打卡影院", s.uniqueCinemas, "家", "进入影院总览") { model.venues(Page.Cinemas) }
                }
            }
        }
    }
}
