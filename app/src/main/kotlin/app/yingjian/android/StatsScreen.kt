package app.yingjian.android

import androidx.compose.foundation.*
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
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
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import kotlin.math.*

@Composable
fun VisitsScreen(ui: JournalState, model: JournalModel) {
    val group = remember { ui.visits } ?: return
    Column(Modifier.fillMaxSize().cinemaCanvas()) {
        ToolHeader(group.title, model)
        ResultGrid(Results(group.ids, emptyList()), ui, model, null)
    }
}

@Composable
internal fun StatCard(modifier: Modifier = Modifier, spacing: Dp = 9.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().journalCard(RoundedCornerShape(colors.card), .8.dp)
        .padding(if (colors.isCinema) cinemaCardPadding else PaddingValues(horizontal = 14.dp, vertical = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(spacing), content = content)
}

@Composable
internal fun StatHeading(title: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp, color = colors.muted, letterSpacing = colors.tracking)
        trailing()
    }
    Spacer(Modifier.height(if (colors.isCinema) 10.dp else 7.dp))
}

@Composable
internal fun Delta(delta: Long, percent: Long?, prefix: String = "") {
    val tint = when {
        delta == 0L -> colors.muted
        delta > 0 -> if (colors.dark) Color(0xff34d399) else Color(0xff047857)
        else -> if (colors.dark) Color(0xfffb7185) else Color(0xffbe123c)
    }
    val arrow = if (delta > 0) "↑" else "↓"
    val suffix = percent?.let { " · ${if (it > 0) "+" else ""}$it%" }.orEmpty()
    Text(if (delta == 0L) "持平" else "$arrow$prefix${abs(delta)}$suffix",
        Modifier.background(tint.copy(.12f), chipShape).padding(8.dp, 3.dp),
        color = tint, fontSize = 11.sp, fontFamily = mono, fontWeight = FontWeight.Bold)
}

@Composable
fun StatsScreen(ui: JournalState, model: JournalModel, reduced: Boolean, initialYear: Int? = null) {
    val shelf = ui.shelf ?: return
    val library = shelf.library
    val years = remember(library.sections) { library.sections.map { it.year } }
    val isDrillDown = initialYear != null
    var selection by rememberSaveable(initialYear) { mutableStateOf(initialYear) }
    val year = selection?.takeIf { it in years }
    LaunchedEffect(years) { selection = year }
    val reportYear = year ?: years.firstOrNull()
    val share: () -> Unit = { reportYear?.let { model.share(ShareTarget(year = it)) } }
    val pager = rememberPagerState { 3 }
    val scope = rememberCoroutineScope()
    fun page(index: Int) {
        scope.launch { if (reduced) pager.scrollToPage(index) else pager.animateScrollToPage(index) }
    }
    fun switchYear(target: Int?) {
        if (isDrillDown && target == null) model.back() else selection = target
    }
    fun drillDown(target: Int) {
        if (isDrillDown) selection = target else model.openStatsYear(target)
    }
    var spend by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().cinemaCanvas(), horizontalAlignment = Alignment.CenterHorizontally) {
        ToolHeader(if (isDrillDown) "${year ?: initialYear} 年统计" else "观影统计", model) {
            if (reportYear != null) BarButton(BarSymbol.Share, "年度报告", share, Modifier.testTag("annual"))
        }
        if (reportYear == null) {
            EmptyState("还没有观影数据", "记下第一场电影后，这里会汇总你的场次、花费与偏好")
            return@Column
        }
        val stats = key(year) {
            produceState(library.reports[year ?: 0], library) { value = library.statistics(year) }.value
        }
        val cinema = colors.isCinema
        BoxWithConstraints(Modifier.widthIn(max = 1100.dp).fillMaxSize()) {
            val wide = maxWidth >= 720.dp
            val margin = if (wide) 24.dp else 18.dp
            Column {
                if (cinema) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = margin).padding(top = 12.dp, bottom = 10.dp)
                        .journalCard(RoundedCornerShape(colors.card)).padding(cinemaCardPadding)) {
                        Summary(stats, shelf.options, years, year, ::switchYear)
                    }
                    Segments(pager, year != null, ::page)
                } else {
                    Column(Modifier.padding(horizontal = margin).padding(bottom = 12.dp)) {
                        Column { Summary(stats, shelf.options, years, year, ::switchYear) }
                        Segments(pager, year != null, ::page)
                    }
                    EmbossedDivider(color = colors.line)
                }
                key(year) {
                    var date by rememberSaveable { mutableStateOf<Int?>(null) }
                    var jump by remember { mutableStateOf(false) }
                    HorizontalPager(pager, modifier = Modifier.fillMaxSize().testTag("statsPager")) { index ->
                        if (stats == null) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            return@HorizontalPager
                        }
                        val list = rememberLazyListState()
                        if (index == 2 && jump) LaunchedEffect(Unit) {
                            list.scrollToItem(if (wide) 0 else 1)
                            jump = false
                        }
                        LazyColumn(Modifier.fillMaxSize().testTag("statsBody-$index"), state = list,
                            contentPadding = PaddingValues(margin, 14.dp, margin, 44.dp + bottomInset),
                            verticalArrangement = Arrangement.spacedBy(22.dp)) {
                            when (index) {
                                0 -> trends(stats, wide, model, spend, { spend = it }, ::drillDown) { month, day ->
                                    date = stats.calendarDate(month, day)
                                    jump = true
                                    page(2)
                                }
                                1 -> preferences(stats, wide, library, model)
                                2 -> ledger(stats, wide, shelf, model, reportYear, share, ::drillDown,
                                    date ?: stats.calendarDate(), { date = it })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Summary(stats: Statistics?, options: Options, years: List<Int>, year: Int?, choose: (Int?) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    fun label(y: Int?) = y?.let { "$it 年" } ?: "全部年份"
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stats?.totalScreenings?.toString() ?: "—", Modifier.alignByBaseline().testTag("statsCount"),
                fontFamily = serif, fontSize = 38.sp, lineHeight = 45.sp, color = colors.ink)
            Text("场", Modifier.alignByBaseline(), color = colors.muted, fontSize = 13.sp)
            stats?.comparison?.takeIf { it.previousCount > 0 && it.countDelta != 0 }?.let {
                Delta(it.countDelta.toLong(), it.countPercent?.toLong())
            }
        }
        Box {
            Text(label(year) + "  ▾", Modifier.testTag("statsYear").pillClick(keyActive = false) { menu = true }
                .then(if (colors.isCinema) Modifier else Modifier.background(colors.surface).border(1.dp, colors.line, CircleShape)).padding(13.dp, 7.dp),
                fontSize = 13.sp, color = colors.accent, fontWeight = FontWeight.SemiBold)
            val shape = if (colors.isCinema) RoundedCornerShape(colors.card) else MenuDefaults.shape
            DropdownMenu(menu, { menu = false }, shape = shape,
                modifier = Modifier.tactileSurface(colors.cinema.surface, shape, elevation = 0.dp),
                containerColor = if (colors.isCinema) Color.Transparent else colors.surface) {
                for (y in listOf(null) + years) {
                    DropdownMenuItem({ Text(label(y)) }, { menu = false; choose(y) },
                        Modifier.testTag("stats-${y ?: 0}").semantics { selected = y == year },
                        trailingIcon = { if (y == year) Text("✓", color = colors.accent) })
                }
            }
        }
    }
    val subtitle = buildList {
        if (stats == null) return@buildList
        add("${stats.uniqueFilms} 部影片")
        if (stats.uniqueCinemas > 0) add("${stats.uniqueCinemas} 家影院")
        stats.spending.firstOrNull()?.let {
            val suffix = if (stats.spending.size > 1) " 等 ${stats.spending.size} 种币种" else " · 均价 ${it.label(options, true)}"
            add("累计 ${it.label(options)}$suffix")
        }
    }
    Text(subtitle.joinToString(" · "), Modifier.testTag("statsSummary")
        .then(if (colors.isCinema) Modifier.padding(top = 4.dp) else Modifier.padding(bottom = 12.dp)),
        color = colors.muted, fontSize = 12.5.sp, lineHeight = 17.sp)
}

@Composable
private fun Segments(pager: PagerState, annual: Boolean, select: (Int) -> Unit) {
    val choices = listOf("趋势", "偏好", if (annual) "账单与日历" else "账单与足迹")
    if (colors.isCinema) {
        val orange = colors.accent
        Row(Modifier.fillMaxWidth().cinemaStrip(colors.cinema.tabs).drawWithContent {
            drawContent()
            val width = size.width / choices.size
            val height = 2.5.dp.toPx()
            val page = pager.currentPage + pager.currentPageOffsetFraction
            drawRect(orange, Offset(width * page, size.height - height), Size(width, height))
        }.selectableGroup()) {
            choices.forEachIndexed { i, title ->
                val active = pager.currentPage == i
                Box(Modifier.weight(1f).heightIn(min = 46.dp).testTag("statsTab-$i")
                    .selectable(active, role = Role.Tab) { select(i) }, contentAlignment = Alignment.Center) {
                    Text(title, fontSize = 14.sp, color = if (active) orange else colors.ink,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
        return
    }
    val shape = RoundedCornerShape(9.dp)
    Box(Modifier.fillMaxWidth().background(colors.ink.copy(.065f), rowShape).padding(3.dp)) {
        Spacer(Modifier.matchParentSize().wrapContentWidth(Alignment.Start).fillMaxWidth(1f / 3)
            .fillMaxHeight().graphicsLayer {
                translationX = size.width * (pager.currentPage + pager.currentPageOffsetFraction)
            }.shadow(2.dp, shape).background(colors.surface).border(.8.dp, colors.line, shape))
        Row {
            choices.forEachIndexed { i, title ->
                val active = pager.currentPage == i
                Box(Modifier.weight(1f).heightIn(min = 38.dp).testTag("statsTab-$i").clip(shape)
                    .semantics { selected = active; role = Role.Tab }.clickable { select(i) },
                    contentAlignment = Alignment.Center) {
                    Text(title, fontSize = 13.sp, color = if (active) colors.ink else colors.muted,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

internal fun LazyListScope.pairSections(wide: Boolean, first: @Composable () -> Unit, second: @Composable () -> Unit) {
    if (wide) item {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) { first() }
            Column(Modifier.weight(1f)) { second() }
        }
    } else {
        item { Column { first() } }
        item { Column { second() } }
    }
}
