package app.yingjian.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.util.Calendar
import java.util.GregorianCalendar
import kotlin.math.roundToLong

internal fun LazyListScope.ledger(
    s: Statistics, wide: Boolean, shelf: Shelf, model: JournalModel, reportYear: Int, share: () -> Unit,
    selectYear: (Int) -> Unit, date: Int, selectDate: (Int) -> Unit
) {
    val links: @Composable () -> Unit = { FootprintLinks(shelf.library, model, reportYear, share) }
    pairSections(wide, {
        Spending(s, shelf.options, model)
        if (wide) {
            Spacer(Modifier.height(22.dp))
            links()
        }
    }, {
        if (s.selectedYear == null) YearlyLedger(s.yearlyTrend, selectYear)
        else MonthCalendar(s.selectedYear, s, shelf.library, model, date, selectDate)
    })
    if (!wide) item { Column { links() } }
}

@Composable
private fun Spending(s: Statistics, options: Options, model: JournalModel) {
    StatHeading("票价账单") {
        if (s.spending.size > 1) Text("${s.spending.size} 种币种", color = colors.muted, fontSize = 12.sp)
    }
    StatCard(spacing = 12.dp) {
        if (s.spending.isEmpty()) Text("暂未记录票价", color = colors.muted)
        s.spending.forEachIndexed { i, item ->
            if (i > 0) EmbossedDivider(color = colors.line)
            Row(Modifier.fillMaxWidth().testTag("spend-${item.currency}"), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.label(options), fontFamily = serif, fontSize = if (i == 0) 32.sp else 22.sp)
                    Text("${item.currency} · ${item.count} 场有票价", fontSize = 11.5.sp, color = colors.muted)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("场均", fontSize = 11.sp, color = colors.muted)
                    Text(item.label(options, true), fontFamily = mono, fontWeight = FontWeight.SemiBold,
                        color = colors.accent, fontSize = 14.sp)
                }
            }
        }
        val spread = s.priceSpread
        if (spread != null && (s.spending.firstOrNull()?.count ?: 0) >= 2) {
            EmbossedDivider(color = colors.line)
            Row(verticalAlignment = Alignment.CenterVertically) {
                @Composable fun price(label: String, value: Double, title: String, id: String?, high: Boolean = false) {
                    val click = if (id == null) Modifier else Modifier.clip(rowShape).clickable { model.openResult(id, listOf(id)) }
                    Column(Modifier.weight(1f).then(click).padding(horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(label, fontSize = 11.sp, color = colors.muted)
                        Text(priceLabel(options, spread.currency, value, mean = id == null), fontFamily = mono,
                            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (high) colors.accent else colors.ink)
                        Text(title, fontSize = 10.sp, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                price("最低票价", spread.min, spread.minTitle, spread.minRecordID)
                EmbossedDivider(Modifier.height(34.dp), vertical = true)
                price("中位数", spread.median, "单场中位", null)
                EmbossedDivider(Modifier.height(34.dp), vertical = true)
                price("最高票价", spread.max, spread.maxTitle, spread.maxRecordID, true)
            }
        }
    }
}

@Composable
private fun YearlyLedger(years: List<Trend>, select: (Int) -> Unit) {
    StatHeading("历年账单") { Text("点击进入单年统计", color = colors.muted, fontSize = 11.sp) }
    val peak = years.maxOf { it.count }
    StatCard(spacing = 0.dp) {
        years.asReversed().forEachIndexed { index, point ->
            if (index > 0) EmbossedDivider(color = colors.line)
            Row(Modifier.fillMaxWidth().clip(rowShape).clickable { select(point.year!!) }
                .padding(horizontal = if (colors.isCinema) 4.dp else 0.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(point.year.toString(), fontFamily = serif, fontSize = 22.sp)
                MicroBar(point.count.toFloat() / peak, colors.amber, Modifier.weight(1f).height(6.dp))
                Column(Modifier.widthIn(min = 56.dp), horizontalAlignment = Alignment.End) {
                    Text("${point.count} 场", fontSize = 13.sp, fontFamily = mono)
                    if (point.cnySpend > 0) Text("¥${point.cnySpend.roundToLong()}", fontFamily = mono,
                        color = colors.muted, fontSize = 11.sp)
                }
                Chevron(colors.muted, Modifier.size(10.dp))
            }
        }
    }
}

@Composable
private fun MonthCalendar(year: Int, s: Statistics, library: Library, model: JournalModel, date: Int, select: (Int) -> Unit) {
    val month = date / 100
    val day = date % 100
    val offset = remember(year, month) { GregorianCalendar(year, month - 1, 1).get(Calendar.DAY_OF_WEEK) - 1 }
    val days = s.days(month)
    val strip = rememberLazyListState()
    val tickets = remember { BringIntoViewRequester() }
    var reveal by remember { mutableStateOf(false) }
    LaunchedEffect(date, reveal) {
        if (reveal && day > 0) tickets.bringIntoView()
        reveal = false
    }
    LaunchedEffect(month) { strip.scrollToItem((month - 3).coerceAtLeast(0)) }
    StatHeading("$year 年观影日历") {
        Text("共 ${s.activeDays} 个观影日", color = colors.muted, fontSize = 11.sp)
    }
    StatCard(Modifier.testTag("calendar"), spacing = 10.dp) {
        LazyRow(Modifier.testTag("months"), state = strip, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(12) { index ->
                val m = index + 1
                val active = month == m
                val hasFilms = s.monthlyTrend[index].count > 0
                Column(Modifier.width(48.dp).testTag("month-$m").then(if (colors.isCinema) Modifier.cinemaKey(active, rowShape)
                    else Modifier.clip(rowShape).background(if (active) colors.amber else colors.ink.copy(.05f)))
                    .semantics { selected = active }.clickable { select(s.calendarDate(m)) }.padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("${m}月", fontSize = 13.sp, color = if (active && colors.isCinema) Color.White else if (active) Color.Black else if (hasFilms) colors.ink else colors.muted)
                    Box(Modifier.size(4.dp).background(when {
                        !hasFilms -> Color.Transparent
                        active -> if (colors.isCinema) Color.White else Color.Black.copy(.65f)
                        else -> colors.amber
                    }, CircleShape))
                }
            }
        }
        Row {
            for (w in "日一二三四五六") Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(w.toString(), fontSize = 11.sp, color = colors.muted)
            }
        }
        val single = colors.amber.copy(.3f)
        val shape = if (colors.isCinema) rowShape else RoundedCornerShape(9.dp)
        Column {
            for (week in 0 until (offset + days + 6) / 7) Row {
                for (column in 0..6) {
                    val d = week * 7 + column - offset + 1
                    if (d !in 1..days) {
                        Spacer(Modifier.weight(1f))
                        continue
                    }
                    val key = "$month-$d"
                    val count = s.dayCounts[key] ?: 0
                    val fill = when (count) { 0 -> Color.Transparent; 1 -> single; else -> colors.amber }
                    val ink = when (count) { 0 -> colors.muted; 1 -> colors.ink; else -> Color.Black }
                    Column(Modifier.weight(1f).testTag("day-$key").semantics {
                        contentDescription = "${month}月${d}日，${count}场"
                        selected = d == day
                    }.clip(shape).clickable {
                        reveal = d != day && count > 0
                        select(month * 100 + if (d == day) 0 else d)
                    }
                        .padding(2.dp).background(fill, shape)
                        .then(if (d == day) Modifier.border(1.6.dp, colors.ink, shape) else Modifier)
                        .heightIn(min = 42.dp), verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$d", fontFamily = mono, fontSize = 13.sp, lineHeight = 16.sp, color = ink,
                            fontWeight = if (count > 0) FontWeight.Bold else FontWeight.Normal)
                        if (count >= 2) Text("${count}场", fontSize = 9.sp, lineHeight = 12.sp, color = ink)
                    }
                }
            }
        }
        if (day > 0) Box(Modifier.bringIntoViewRequester(tickets)) {
            DayTickets(month, day, s.dayRecordIDs["$month-$day"].orEmpty(), library, model)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            val peak = s.busiestDay
            if (peak == null) Text("暂无完整日期", Modifier.weight(1f), color = colors.muted, fontSize = 11.sp)
            else Text("最多 ${peak.month}月${peak.day}日（${peak.count} 场）",
                Modifier.weight(1f).labelClick { select(s.calendarDate(peak.month, peak.day)) }.padding(vertical = 7.dp),
                fontSize = 11.sp, color = colors.accent)
            for ((fill, label) in listOf(single to "1场", colors.amber to "2场+")) {
                Box(Modifier.size(10.dp).background(fill, RoundedCornerShape(3.dp)))
                Text(label, color = colors.muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun DayTickets(month: Int, day: Int, ids: List<String>, library: Library, model: JournalModel) {
    Column(Modifier.fillMaxWidth().then(if (colors.isCinema) Modifier.recessedWell(rowShape)
        else Modifier.background(colors.paper.copy(.7f), rowShape)).padding(if (colors.isCinema) 12.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Text("$month 月 $day 日", Modifier.weight(1f), fontSize = 12.sp, color = colors.accent)
            Text(if (ids.isEmpty()) "未观影" else "${ids.size} 场", fontSize = 11.sp, color = colors.muted)
        }
        ids.forEach { id ->
            val film = library.byId[id] ?: return@forEach
            Row(Modifier.fillMaxWidth().testTag("dayFilm-$id").clip(rowShape)
                .clickable { model.openResult(id, ids) }.padding(vertical = if (colors.isCinema) 6.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Poster(film, Modifier.size(30.dp, 45.dp), 5.dp, 2.dp, 154)
                Column(Modifier.weight(1f)) {
                    Text(film.record.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(film.placeLine, film.shortFormat).filter { it.isNotBlank() }.joinToString(" · "),
                        fontSize = 11.sp, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (film.record.price != null) Text(film.priceLabel, fontSize = 11.sp, fontFamily = mono)
                Chevron(colors.muted, Modifier.size(10.dp))
            }
        }
    }
}

@Composable
private fun FootprintLinks(library: Library, model: JournalModel, year: Int, share: () -> Unit) {
    StatHeading("足迹与回顾")
    StatCard(spacing = 0.dp) {
        @Composable fun link(icon: String, tint: Color, title: String, note: String, open: () -> Unit) {
            Row(Modifier.fillMaxWidth().clip(rowShape).clickable(onClick = open)
                .padding(if (colors.isCinema) PaddingValues(4.dp, 10.dp) else PaddingValues(vertical = 12.dp)),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                JournalImage("action_$icon", "", Modifier.background(tint.copy(.14f), rowShape).padding(8.dp).size(18.dp), tint)
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(note, color = colors.muted, fontSize = 11.sp)
                }
                Chevron(colors.muted, Modifier.size(10.dp))
            }
        }
        link("map", if (colors.dark) Color(0xff34d399) else Color(0xff059669), "观影地图",
            "已点亮 ${library.regionCount} 座城市 · 查看城市与影院标点") { model.venues(Page.Map) }
        EmbossedDivider(Modifier.padding(start = if (colors.isCinema) 50.dp else 46.dp), color = colors.line)
        link("cinema", if (colors.dark) Color(0xff38bdf8) else Color(0xff0284c7), "影院总览",
            "全部 ${library.cinemaCount} 家影院与院线分布") { model.venues(Page.Cinemas) }
        EmbossedDivider(Modifier.padding(start = if (colors.isCinema) 50.dp else 46.dp), color = colors.line)
        link("share", colors.accent, "生成 $year 年度报告", "导出观影长图与分享卡片", share)
    }
}
