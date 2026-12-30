package app.yingjian.android

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import kotlin.math.*

@Composable
fun VisitsScreen(ui: JournalState, model: JournalModel) {
    val group = remember { ui.visits } ?: return
    Column(Modifier.fillMaxSize().background(colors.paper)) {
        ToolHeader(group.title, model)
        ResultGrid(Results(group.ids, emptyList()), ui, model, null)
    }
}

@Composable
fun StatsScreen(ui: JournalState, model: JournalModel, reduced: Boolean) {
    val shelf = ui.shelf ?: return
    val years by rememberUpdatedState(remember(shelf.library.sections) {
        listOf(null) + shelf.library.sections.map { it.year }
    })
    val pager = rememberPagerState { years.size }
    val tabs = rememberLazyListState()
    val active = pager.currentPage.coerceIn(years.indices)
    val scope = rememberCoroutineScope()
    var spend by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(active) {
        val visible = tabs.layoutInfo.visibleItemsInfo
        if (visible.none { it.index == active && it.offset >= 0 && it.offset + it.size <= tabs.layoutInfo.viewportEndOffset }) {
            val first = (active - 1).coerceAtLeast(0)
            if (reduced) tabs.scrollToItem(first) else tabs.animateScrollToItem(first)
        }
    }
    Column(Modifier.fillMaxSize().background(colors.paper), horizontalAlignment = Alignment.CenterHorizontally) {
        ToolHeader("观影统计", model) {
            val year = years[active] ?: years.getOrNull(1)
            if (year != null) BarButton(BarSymbol.Share, "年度报告",
                { model.share(ShareTarget(year = year)) }, Modifier.testTag("annual"))
        }
        if (years.size == 1) {
            Text("记下第一场电影后，这里会汇总你的场次、花费与偏好", Modifier.padding(24.dp), color = colors.muted)
            return@Column
        }
        HorizontalDivider(color = colors.line)
        LazyRow(Modifier.widthIn(max = 1100.dp).fillMaxWidth(), state = tabs,
            contentPadding = PaddingValues(16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(years, key = { _, year -> year ?: 0 }) { i, year ->
                val selected = active == i
                Text(year?.let { "$it 年" } ?: "全部年份", fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    color = if (selected) Color(0xFF211806) else colors.ink,
                    modifier = Modifier.testTag("stats-${year ?: 0}")
                        .semantics { this.selected = selected }.pillClick {
                            scope.launch { if (reduced) pager.scrollToPage(i) else pager.animateScrollToPage(i) }
                        }
                        .background(if (selected) colors.amber else colors.surface)
                        .border(.7.dp, colors.line, CircleShape).padding(horizontal = 13.dp, vertical = 6.dp), lineHeight = 16.sp)
            }
        }
        HorizontalDivider(color = colors.line)
        HorizontalPager(pager, key = { years[it] ?: 0 }, modifier = Modifier.fillMaxSize().testTag("statsPager")) { i ->
            val year = years[i]
            val report by produceState<Statistics?>(null, shelf.library, year) {
                value = shelf.library.statistics(year)
            }
            val stats = report
            if (stats == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            } else StatsContent(stats, shelf, model, spend) { spend = it }
        }
    }
}

@Composable
private fun StatsContent(stats: Statistics, shelf: Shelf, model: JournalModel, spend: Boolean, metric: (Boolean) -> Unit) {
    val y = stats.selectedYear
    val trend: @Composable () -> Unit = {
        Chart(if (y == null) "每年观影趋势" else "$y 年各月趋势",
            if (y == null) stats.yearlyTrend else stats.monthlyTrend, spend, metric)
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 720.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        LazyColumn(Modifier.widthIn(max = 1100.dp).fillMaxSize().testTag("statsBody-${y ?: 0}"),
            contentPadding = PaddingValues(16.dp, 14.dp, 16.dp, 48.dp + bottomInset),
            verticalArrangement = Arrangement.spacedBy(13.dp)) {
            item("metrics") { Metrics(stats, wide, model) }
            item("spending") { Spending(stats.spending, shelf.options) }
            stats.comparison?.let { item("comparison") { Changes(it) } }
            if (wide) {
                item("charts") {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(Modifier.weight(1f)) { trend() }
                        Column(Modifier.weight(1f)) { Formats(stats) }
                    }
                }
                item("ranks") {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(Modifier.weight(1f)) { Ranks(stats.topCinemas, shelf.library, model) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                            if (y == null) Chart("月份分布（历年合计）", stats.monthlyTrend, false, null)
                            if (stats.rewatched.isNotEmpty()) Rewatches(stats.rewatched, shelf.library, model)
                        }
                    }
                }
            } else {
                item("trend") { trend() }
                if (stats.formats.isNotEmpty()) item("formats") { Formats(stats) }
                item("ranks") { Ranks(stats.topCinemas, shelf.library, model) }
                if (y == null) item("monthly") { Chart("月份分布（历年合计）", stats.monthlyTrend, false, null) }
                if (stats.rewatched.isNotEmpty()) item("rewatches") { Rewatches(stats.rewatched, shelf.library, model) }
            }
            if (y != null) item("calendar") { Calendar(y, stats, shelf.library, model) }
        }
    }
}

@Composable
internal fun StatCard(modifier: Modifier = Modifier, spacing: Dp = 9.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(colors.card)).background(colors.surface)
        .border(.8.dp, colors.line, RoundedCornerShape(colors.card)).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(spacing), content = content)
}

@Composable
internal fun Caption(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = colors.ink)
}

@Composable
private fun Metrics(s: Statistics, wide: Boolean, model: JournalModel) {
    val values = listOf(s.totalScreenings, s.uniqueFilms, s.uniqueCinemas, s.uniqueRegions)
    val labels = listOf("观影场次", "不同影片", "打卡影院", "打卡城市")
    val icons = listOf("action_ticket", "action_film", "action_cinema", "action_pin")
    val across = if (wide) 4 else 2
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        values.indices.chunked(across).forEach { indices ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (i in indices) {
                    val action = if (i == 2) Modifier.clip(RoundedCornerShape(colors.card)).clickable {
                        model.venues(Page.Cinemas)
                    } else Modifier
                    StatCard(Modifier.weight(1f).testTag("metric-$i").then(action).semantics(mergeDescendants = true) {}, spacing = 5.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            JournalImage(icons[i], "", Modifier.size(14.dp), colors.accent)
                            Text(labels[i], Modifier.weight(1f), fontSize = 12.sp, lineHeight = 15.sp, color = colors.muted)
                            if (i == 2) Chevron(colors.accent, Modifier.size(10.dp))
                        }
                        Text(values[i].toString(), fontFamily = serif, fontSize = 30.sp, lineHeight = 33.sp, color = colors.ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun Spending(items: List<Spend>, options: Options) {
    StatCard(spacing = 8.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            JournalImage("action_cost", "", Modifier.size(14.dp), colors.muted)
            Text("累计花费与均价", Modifier.weight(1f), color = colors.muted, fontSize = 12.sp, lineHeight = 15.sp)
            if (items.size > 1) Text("${items.size} 种币种", color = colors.muted, fontSize = 11.sp)
        }
        if (items.isEmpty()) Text("暂未记录票价", color = colors.muted)
        items.forEachIndexed { i, item ->
            if (i != 0) HorizontalDivider(color = colors.line)
            Row(Modifier.fillMaxWidth().testTag("spend-${item.currency}"), verticalAlignment = Alignment.CenterVertically) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp),
                    itemVerticalAlignment = Alignment.Bottom) {
                    Text(item.label(options), fontSize = if (i == 0) 26.sp else 20.sp,
                        lineHeight = if (i == 0) 30.sp else 24.sp, letterSpacing = (-.4).sp,
                        color = colors.ink, fontFamily = serif)
                    Text("${item.count} 场有票价", Modifier.padding(bottom = 3.dp), color = colors.muted, fontSize = 11.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("均价", color = colors.muted, fontSize = 10.sp, lineHeight = 13.sp)
                    Text(item.label(options, true), fontWeight = FontWeight.SemiBold, color = colors.accent,
                        fontSize = 13.sp, lineHeight = 16.sp, fontFamily = mono)
                }
            }
        }
    }
}

@Composable
private fun Changes(y: Comparison) {
    StatCard(Modifier.testTag("yoy")) {
        Text(y.period, fontSize = 12.sp, color = colors.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            @Composable fun ColumnPair(label: String, value: String, last: String, difference: String, sign: Long) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(label, fontSize = 12.sp, color = colors.muted)
                        Text(value, fontFamily = mono, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("去年 $last", fontSize = 11.sp, color = colors.muted)
                        Text(difference, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = when {
                            sign < 0 -> colors.accent
                            sign == 0L -> colors.muted
                            colors.dark -> Color(0xFF42D7A7)
                            else -> Color(0xFF008860)
                        })
                    }
                }
            }
            ColumnPair("场次", "${y.count} 场", "${y.previousCount} 场", y.shows, y.countDelta.toLong())
            if (y.previousCNYSpend > 0) {
                VerticalDivider(Modifier.height(36.dp), color = colors.line)
                ColumnPair("人民币花费", "¥${y.cnySpend.roundToLong()}", "¥${y.previousCNYSpend.roundToLong()}", y.money, y.spendDelta)
            }
        }
    }
}

@Composable
private fun Ranks(ranks: List<Rank>, library: Library, model: JournalModel) {
    StatCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Caption("常去影院 TOP 10", Modifier.weight(1f))
            Row(Modifier.testTag("allVenues").clip(CircleShape).clickable { model.venues(Page.Cinemas) }.padding(7.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("全部", fontSize = 13.sp, color = colors.accent)
                Chevron(colors.accent, Modifier.size(10.dp))
            }
        }
        if (ranks.isEmpty()) Text("暂未记录影院", color = colors.muted, fontSize = 13.sp)
        ranks.forEachIndexed { i, rank ->
            val logo = remember(rank, library) { rank.logo(library) }
            Row(Modifier.fillMaxWidth().testTag("rank-$i").labelClick { model.cinema(rank.key) }.padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Text((i + 1).toString().padStart(2,'0'), color = if (i < 3) colors.accent else colors.muted,
                    fontFamily = mono, fontSize = 11.sp)
                val logoSize = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp))
                if (logo != null) JournalImage(logo, rank.chain, logoSize)
                else Box(logoSize.background(Color(0xFF827E4A)), contentAlignment = Alignment.Center) {
                    Text(rank.chain.ifBlank { rank.name }.take(2), fontSize = 10.sp, color = Color.White, maxLines = 1)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rank.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(rank.region.ifBlank { "未填城市" }, fontSize = 11.sp, color = colors.muted)
                        }
                        Text("${rank.count} 场", fontSize = 12.sp, fontFamily = mono)
                    }
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(colors.line)) {
                        Box(Modifier.fillMaxWidth(rank.count.toFloat() / ranks.first().count).fillMaxHeight()
                            .background(if (i == 0) colors.amber else colors.ink.copy(.48f), CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
private fun Rewatches(items: List<Rewatch>, library: Library, model: JournalModel) {
    StatCard(Modifier.testTag("rewatches")) {
        Caption("二刷榜")
        items.forEachIndexed { i, item ->
            Row(Modifier.fillMaxWidth().testTag("rewatch-$i").labelClick { model.visits(item.title, item.recordIDs) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                library.byId[item.recordIDs.first()]?.let { Poster(it, Modifier.size(36.dp, 54.dp), 5.dp, 2.dp, 154) }
                Text(item.title, Modifier.weight(1f), color = colors.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("×${item.count}", color = colors.accent, fontSize = 14.sp, fontFamily = mono)
                Chevron(colors.muted.copy(.65f))
            }
        }
    }
}

internal fun heat(count: Int) = when (count) { 0 -> 0f; 1 -> .42f; 2 -> .72f; else -> 1f }

@Composable
private fun Calendar(year: Int, stats: Statistics, library: Library, model: JournalModel) {
    var date by rememberSaveable(year) { mutableStateOf("") }
    val day = date.substringAfter('-').toIntOrNull()
    val month = date.substringBefore('-').toIntOrNull()
    val films = remember(library, date) {
        if (day == null) emptyList() else library.items.filter {
            it.viewingYear == year && it.month == month && it.record.date.substringAfterLast('.').toIntOrNull() == day
        }
    }
    val peak = stats.busiestDay
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(date) { if (date.isNotEmpty()) requester.bringIntoView() }
    StatCard(Modifier.testTag("calendar").bringIntoViewRequester(requester)) {
        Caption("$year 年观影日历")
        Text("共观影 ${stats.activeDays} 天" + (peak?.let { " · 最多 ${it.month}月${it.day}日（${it.count} 场）" } ?: ""),
            fontSize = 12.sp, color = colors.muted)
        val base = colors.ink.copy(.075f)
        val amber = colors.accent
        val shape = RoundedCornerShape(2.dp)
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            for (m in 1..12) Row(Modifier.heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${m}月", Modifier.width(33.dp * LocalDensity.current.fontScale), color = colors.muted, fontSize = 11.sp)
                for (d in 1..31) {
                    val key = "$m-$d"
                    if (d > stats.days(m)) Spacer(Modifier.weight(1f)) else {
                        val count = stats.dayCounts[key] ?: 0
                        val fill = if (count == 0) base else amber.copy(heat(count))
                        val interaction = remember { MutableInteractionSource() }
                        Box(Modifier.weight(1f).height(20.dp).testTag("day-$key").semantics {
                            contentDescription = "${m}月${d}日，${count}场"
                            selected = key == date
                        }.clickable(interaction, indication = null) { date = if (date == key) "" else key },
                            contentAlignment = Alignment.Center) {
                            Box(Modifier.padding(1.dp).sizeIn(maxWidth = 18.dp, maxHeight = 18.dp).aspectRatio(1f)
                                .clip(shape).background(fill).indication(interaction, ripple(bounded = false))
                                .then(if (key == date) Modifier.border(1.5.dp, amber, shape) else Modifier))
                        }
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("少", fontSize = 10.sp, color = colors.muted)
            for (n in 0..3) Box(Modifier.size(9.dp).background(if (n == 0) base else amber.copy(heat(n)), shape))
            Text("多", fontSize = 10.sp, color = colors.muted)
        }
        if (date.isNotEmpty()) {
            HorizontalDivider(color = colors.line)
            Text("${month} 月 $day 日 · " + if (films.isEmpty()) "未观影" else "${films.size} 场",
                color = colors.accent, fontSize = 13.sp)
            films.forEach { film ->
                Row(Modifier.fillMaxWidth().testTag("dayFilm-${film.id}").clip(rowShape).clickable {
                    model.openResult(film.id, films.map { it.id })
                }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(film.record.title, Modifier.weight(1f), fontSize = 14.sp, color = colors.ink)
                    Text(film.shortFormat + "   ›", fontSize = 12.sp, color = colors.muted)
                }
            }
        }
    }
}
