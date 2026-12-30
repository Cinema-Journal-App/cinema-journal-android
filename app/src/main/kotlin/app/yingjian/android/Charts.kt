package app.yingjian.android

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*

@Composable
internal fun Switch(labels: List<String>, selected: Int, tag: String, onSelect: (Int) -> Unit) {
    Row(Modifier.background(colors.ink.copy(alpha = .07f), CircleShape).padding(3.dp)) {
        labels.forEachIndexed { i, label ->
            Text(label, Modifier.testTag("$tag-$i").clip(CircleShape)
                .background(if (i == selected) colors.surface else Color.Transparent)
                .semantics { this.selected = i == selected }.clickable { onSelect(i) }
                .padding(horizontal = 13.dp, vertical = 5.dp),
                fontSize = 12.5.sp, lineHeight = 16.sp, color = colors.ink, fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

@Composable
internal fun Chart(title: String, points: List<Trend>, spend: Boolean, change: ((Boolean) -> Unit)?) {
    if (points.isEmpty()) return
    var selected by rememberSaveable(title) { mutableIntStateOf(-1) }
    val distribution = change == null
    val tone = when {
        distribution -> if (colors.dark) Color(0xFFA68AFF) else Color(0xFF7743ED)
        spend -> if (colors.dark) Color(0xFF4CDDB1) else Color(0xFF00897C)
        else -> colors.amber
    }
    val chosen = points.getOrNull(selected)
    val peak = points.maxBy { it.count }
    val readout = when {
        chosen != null -> "${chosen.label} · ${chosen.count} 场 · ¥${chosen.cnySpend.roundToLong()}"
        distribution -> "最多 ${peak.month} 月（${peak.count} 场）"
        spend -> "人民币票价累计 ¥${points.sumOf { it.cnySpend }.roundToLong()}（点击节点查看明细）"
        else -> "峰值 ${peak.label} · ${peak.count} 场（点击柱条查看明细）"
    }
    val name = if (distribution) "monthly" else "trend"
    StatCard(Modifier.testTag(name), spacing = 7.dp) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Caption(title)
            if (change != null) Switch(listOf("场次", "花费"), if (spend) 1 else 0, "metricMode") { change(it == 1) }
        }
        Text(readout, Modifier.testTag("$name-value"), fontSize = 11.sp,
            color = if (chosen != null) colors.accent else colors.muted)
        val values = points.map { if (spend) it.cnySpend.toFloat() else it.count.toFloat() }
        val high = values.max().coerceAtLeast(1f)
        val base = 10f.pow(floor(log10(high)))
        val step = listOf(.25f, .5f, 1f, 2f, 2.5f).first { it * base * 4 >= high } * base
        val gap = ceil(step).coerceAtLeast(1f)
        val rows = ceil(high / gap).toInt()
        val limit = gap * rows
        val gridColor = colors.line
        val height = if (distribution) 118.dp else 182.dp
        Row(Modifier.padding(top = 4.dp)) {
            Column(Modifier.height(height + 12.dp), verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End) {
                for (i in rows downTo 0) Text((gap * i).roundToLong().toString(), fontSize = 10.sp,
                    color = colors.muted, fontFamily = mono, lineHeight = 12.sp)
            }
            BoxWithConstraints(Modifier.weight(1f).padding(start = 6.dp, top = 6.dp)) {
                val spacing = maxWidth / points.size
                val stride = ceil((if (points.first().year == null) 18.dp else 29.dp) * LocalDensity.current.fontScale / spacing)
                    .toInt().coerceAtLeast(1)
                Canvas(Modifier.fillMaxWidth().height(height)) {
                    val w = size.width / points.size
                    val h = size.height
                    for (r in 0..rows) drawLine(gridColor, Offset(0f, h * r / rows), Offset(size.width, h * r / rows),
                        .7.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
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
                        drawPath(path, Brush.verticalGradient(listOf(tone.copy(.3f), tone.copy(.01f))))
                    }
                    nodes.forEachIndexed { i, p ->
                        if (i == selected) drawLine(tone.copy(.45f), Offset(p.x, 0f), Offset(p.x, h), 1.dp.toPx())
                        if (spend && (values[i] > 0 || i == selected)) {
                            drawCircle(tone, (if (i == selected) 5.dp else 3.dp).toPx(), p)
                        }
                    }
                }
                Row {
                    val barWidth = minOf(spacing * .62f, 34.dp)
                    val barShape = RoundedCornerShape(minOf(4.dp, barWidth / 3))
                    val diameter = minOf(spacing, 22.dp)
                    points.forEachIndexed { i, p ->
                        val interaction = remember { MutableInteractionSource() }
                        val barHeight = height * (values[i] / limit)
                        Box(Modifier.weight(1f).height(height + 22.dp).testTag("$name-$i")
                            .clearAndSetSemantics {
                                contentDescription = "${p.label}，${p.count} 场，人民币 ${p.cnySpend} 元"
                                onClick { selected = if (selected == i) -1 else i; true }
                            }.clickable(interaction, indication = null) { selected = if (selected == i) -1 else i },
                            contentAlignment = Alignment.BottomCenter) {
                            if (!spend && values[i] > 0) {
                                Spacer(Modifier.padding(bottom = 22.dp).size(barWidth, barHeight).clip(barShape)
                                    .background(tone.copy(if (selected == i || chosen == null) 1f else .36f))
                                    .indication(interaction, ripple(bounded = false, color = if (distribution) Color.White else Color.Black)))
                            } else {
                                Spacer(Modifier.align(Alignment.TopCenter).offset(y = height - barHeight - diameter / 2)
                                    .size(diameter).clip(CircleShape).indication(interaction, ripple(bounded = false, color = tone)))
                            }
                            if (i % stride == 0) Text((p.year ?: p.month).toString(), maxLines = 1,
                                fontSize = 10.sp, color = if (i == selected) colors.accent else colors.muted)
                        }
                    }
                }
            }
        }
        if (spend) Text("花费趋势仅统计人民币票价", fontSize = 11.sp, color = colors.muted)
    }
}

internal fun Slice.tone() = Color(colorHex or 0xff000000.toInt())

@Composable
internal fun Formats(stats: Statistics) {
    val parts = stats.formats
    if (parts.isEmpty()) return
    var index by rememberSaveable { mutableIntStateOf(-1) }
    val selected = parts.getOrNull(index)
    fun select(i: Int) { index = if (index == i) -1 else i }
    StatCard(Modifier.testTag("formats")) {
        Caption("制式分布")
        Box(Modifier.align(Alignment.CenterHorizontally).size(198.dp).pointerInput(parts) {
            detectTapGestures {
                val offset = it - size.center.toOffset()
                if (offset.getDistance() < size.width * .26f) index = -1 else {
                    val fraction = ((atan2(offset.y, offset.x) / (2 * PI) + 1.25) % 1).toFloat()
                    var n = 0f
                    select(parts.indexOfFirst { p -> n += p.share; n >= fraction })
                }
            }
        }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(7.dp)) {
                var start = -90f
                val line = size.width * .18f
                parts.forEachIndexed { i, part ->
                    val sweep = part.share * 360f
                    val gap = if (parts.size > 1) min(2.5f, sweep * .16f) else 0f
                    val inset = line / 2
                    drawArc(part.tone().copy(alpha = if (selected == null || index == i) 1f else .28f),
                        start + gap / 2, sweep - gap, false, Offset(inset, inset), Size(size.width - line, size.height - line),
                        style = Stroke(line * if (i == index) 1.14f else 1f))
                    start += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(selected?.let { "${(it.share * 100).roundToInt()}%" } ?: stats.totalScreenings.toString(),
                    fontFamily = serif, fontSize = 29.sp, color = colors.ink, maxLines = 1)
                Text(selected?.category ?: "共 ${parts.size} 种制式", fontSize = 11.sp, color = colors.muted)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val n = if (maxWidth < 282.dp * LocalDensity.current.fontScale) 1 else 2
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                parts.indices.chunked(n).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { i ->
                            val part = parts[i]
                            Row(Modifier.weight(1f).testTag("format-$i").clip(CircleShape)
                                .background(if (i == index) part.tone().copy(alpha = .2f) else colors.ink.copy(alpha = .045f))
                                .semantics { this.selected = i == index }.clickable { select(i) }.padding(9.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Box(Modifier.size(9.dp).background(part.tone(), CircleShape))
                                Text(part.category, Modifier.weight(1f), fontSize = 12.sp, color = colors.ink)
                                Text("${part.count}", fontFamily = mono, fontSize = 11.sp)
                                Text("${(part.share * 100).roundToInt()}%", fontSize = 10.sp, color = colors.muted)
                            }
                        }
                        if (row.size < n) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
