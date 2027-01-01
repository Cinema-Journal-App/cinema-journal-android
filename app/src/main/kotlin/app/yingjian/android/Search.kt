package app.yingjian.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class SearchFilter(
    val query: String = "", val year: Int? = null, val region: String? = null,
    val formatCategory: String? = null, val cinema: String? = null, val sort: String = "dateDesc",
    val onlyWithPhoto: Boolean = false, val photoIDs: List<String> = emptyList(),
    @Transient val cinemaRegion: String? = null
) {
    val cinemaKey get() = cinema?.let { "${cinemaRegion}\n$it" }
    val filtered get() = year != null || region != null || formatCategory != null || cinema != null ||
        onlyWithPhoto || sort != "dateDesc"
    val active get() = query.isNotBlank() || filtered
}

@Serializable
data class CinemaHit(val name: String, val region: String, val visits: Int, val id: String)
@Serializable
data class Results(val ids: List<String>, val cinemas: List<CinemaHit>)

class SearchSession {
    var filter by mutableStateOf(SearchFilter())
    var photos by mutableStateOf(emptyList<String>())
    var results by mutableStateOf<Results?>(null)
    var focused = false
}

private val sorts = linkedMapOf("dateDesc" to "最新观影", "dateAsc" to "最早观影", "priceDesc" to "票价从高到低",
    "priceAsc" to "票价从低到高", "titleAsc" to "片名 A–Z")

@Composable
fun ToolHeader(title: String, model: JournalModel, end: @Composable () -> Unit = {}) {
    JournalBar(title = title) {
        BarButton(BarSymbol.Back, "返回", model::back, Modifier.align(Alignment.CenterStart))
        Box(Modifier.align(Alignment.CenterEnd)) { end() }
    }
}

@Composable
fun QueryField(value: String, prompt: String, tag: String, change: (String) -> Unit,
               focus: Boolean = false, submit: (() -> Unit)? = null, dismissKeyboard: Boolean = false) {
    val manager = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    val run = { manager.clearFocus(); submit?.invoke(); Unit }
    var active by remember { mutableStateOf(false) }
    val showDismiss = dismissKeyboard && active
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = if (showDismiss) 14.dp else 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).toolbarPill(focused = active).heightIn(min = if (dismissKeyboard) 48.dp else 46.dp)
            .padding(start = 14.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            BarSymbol.Search.Draw(Modifier.size(20.dp))
            BasicTextField(value, change, Modifier.weight(1f).focusRequester(requester).testTag(tag)
                .onFocusChanged { active = it.isFocused }
                .padding(horizontal = 8.dp, vertical = 10.dp), singleLine = true,
                textStyle = TextStyle(fontSize = 16.sp, color = colors.ink), cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { run() }), decorationBox = { inner ->
                    Box {
                        if (value.isEmpty()) Text(prompt, fontSize = 15.sp, color = colors.muted, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        inner()
                    }
                })
            if (value.isNotEmpty()) IconButton({ change(""); requester.requestFocus() }, Modifier.size(40.dp), shape = iconButtonShape) {
                BarSymbol.Close.Draw(Modifier.size(18.dp).semantics { contentDescription = "清空输入" }, colors.muted)
            }
            if (submit != null) JournalTextButton(run, enabled = value.isNotBlank(), modifier = Modifier.testTag("submitQuery")) {
                Text("搜索")
            }
        }
        if (showDismiss) {
            // 按钮就在页面取样层内，使用纸面底色，避免把自身阴影再次模糊。
            CompositionLocalProvider(LocalContentBackdrop provides null) {
                BarButton(BarSymbol.Close, "收起键盘", { manager.clearFocus() }, Modifier.testTag("endSearch"), tint = colors.ink)
            }
        }
    }
    if (focus) LaunchedEffect(Unit) { requester.requestFocus() }
}

@Composable
private fun FilterChip(label: String, active: Boolean, tag: String, menu: Boolean = false, click: () -> Unit) {
    val tint = if (active && colors.isCinema) colors.cinema.accentControl.content
        else if (active) colors.accent else colors.ink
    Row(Modifier.heightIn(min = 44.dp).testTag(tag).pillClick(keyActive = active, onClick = click)
        .then(if (colors.isCinema) Modifier else Modifier.background(if (active) tint.copy(alpha = .14f) else colors.surface)
                .border(1.dp, if (active) tint.copy(alpha = .46f) else colors.line, CircleShape))
        .padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (tag == "filter-排序") JournalImage("action_sort", "", Modifier.size(13.dp), tint)
        if (tag == "photos") TicketMark(Modifier.size(14.dp), tint)
        Text(label, fontSize = 12.5.sp, lineHeight = 16.sp, letterSpacing = 0.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = tint, maxLines = 1)
        if (menu) Chevron(tint.copy(.73f), Modifier.size(10.dp).rotate(90f))
    }
}

@Composable
fun Choices(label: String, all: String?, selected: String?, options: List<String>,
            display: (String) -> String = { it }, choose: (String?) -> Unit) {
    val manager = LocalFocusManager.current
    JournalMenu(Modifier.heightIn(max = 384.dp).widthIn(max = 310.dp), onOpen = { manager.clearFocus() }, anchor = { open ->
        val text = selected?.let(display)
        val caption = if (text != null && label == "影院" && text.length > 8) text.take(7) + "…" else text
        FilterChip(caption ?: label, selected != null, "filter-$label", true, open)
    }) { close ->
        for (option in listOfNotNull(all) + options) {
            val item = option.takeUnless { it == all }
            val title = item?.let(display) ?: option
            JournalMenuItem(text = { Text(title, fontSize = 15.sp) },
                modifier = Modifier.testTag("choose-$title"),
                trailingIcon = { if (item == (selected ?: if (all == null) options.first() else null))
                    Icon(Icons.Default.Check, "已选", tint = colors.accent) },
                onClick = { close(); choose(item) })
        }
    }
}

@Composable
private fun Filters(library: Library, session: SearchSession) {
    val f = session.filter
    val manager = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 4.dp).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        Choices("年份", "全部年份", f.year?.let { "$it 年" }, library.sections.map { "${it.year} 年" }) {
            session.filter = f.copy(year = it?.substringBefore(' ')?.toIntOrNull())
        }
        if (library.regions.isNotEmpty()) Choices("地区", "全部城市", f.region, library.regions) {
            session.filter = if (f.cinemaRegion == it) f.copy(region = it)
                else f.copy(region = it, cinema = null, cinemaRegion = null)
        }
        if (library.formats.isNotEmpty()) Choices("制式", "全部制式", f.formatCategory, library.formats) {
            session.filter = f.copy(formatCategory = it)
        }
        val branches = remember(library, f.region) {
            library.cinemas.filter { f.region == null || it.region == f.region }.map { it.key }
        }
        val branch = f.cinemaKey
        if (branches.isNotEmpty() || branch != null) Choices("影院", "全部影院", branch, branches,
            display = { library.byCinema[it]?.label ?: it.substringAfter('\n') }) { key ->
            val selected = key?.let(library.byCinema::get)
            session.filter = f.copy(cinema = selected?.name, cinemaRegion = selected?.region)
        }
        if (session.photos.isNotEmpty() || f.onlyWithPhoto) FilterChip("有原图", f.onlyWithPhoto, "photos") {
            manager.clearFocus()
            session.filter = f.copy(onlyWithPhoto = !f.onlyWithPhoto)
        }
        Choices("排序", null, if (f.sort == "dateDesc") null else sorts[f.sort], sorts.values.toList()) { label ->
            session.filter = f.copy(sort = sorts.entries.first { it.value == label }.key)
        }
        if (f.filtered) IconButton({ manager.clearFocus(); session.filter = SearchFilter(query = f.query) },
            Modifier.testTag("resetFilters"), shape = iconButtonShape) {
            BarSymbol.Close.Draw(Modifier.size(18.dp).semantics { contentDescription = "重置筛选" }, colors.muted)
        }
    }
    EmbossedDivider(color = colors.line)
}

@Composable
private fun Suggestions(library: Library, session: SearchSession) {
    val focus = LocalFocusManager.current
    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        for ((title, values) in listOf("城市" to library.regions, "制式与特效厅" to library.formats)) {
            if (values.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Eyebrow(title)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (item in values.take(8)) FilterChip(item, false, "suggest-$item") {
                        focus.clearFocus()
                        session.filter = if (title == "城市") SearchFilter(region = item) else SearchFilter(formatCategory = item)
                    }
                }
            }
        }
        Text("用空格分隔多个关键词，可叠加年份、地区、制式、影院筛选与排序。", fontSize = 13.sp, lineHeight = 20.sp, color = colors.muted)
    }
}

@Composable
fun SearchScreen(ui: JournalState, model: JournalModel) {
    val library = ui.shelf?.library ?: return
    val session = model.search
    val f = session.filter
    val results = session.results
    Column(Modifier.fillMaxSize().cinemaCanvas()) {
        ToolHeader("搜索与筛选", model) {
            BarButton(if (ui.tickets) BarSymbol.Grid else BarSymbol.Ticket,
                if (ui.tickets) "切换为海报墙" else "切换为票根卡片", model::toggleLayout, Modifier.testTag("resultLayout"))
        }
        key(session) {
            QueryField(f.query, "片名、影院、城市、制式、备注", "query", { session.filter = f.copy(query = it) },
                focus = !session.focused, dismissKeyboard = true)
            LaunchedEffect(Unit) { session.focused = true }
            Filters(library, session)
            LaunchedEffect(f, library, session.photos) {
                if (!f.active) { session.results = null; return@LaunchedEffect }
                if (f.cinemaKey?.let { it !in library.byCinema } == true) {
                    session.filter = f.copy(cinema = null, cinemaRegion = null)
                    return@LaunchedEffect
                }
                if (f.query.isNotEmpty()) delay(80)
                session.results = model.searchRecords(f.copy(region = f.cinemaRegion ?: f.region,
                    photoIDs = if (f.onlyWithPhoto) session.photos else emptyList()))
            }
        }
        when {
            !f.active -> Suggestions(library, session)
            results == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            results.ids.isEmpty() && results.cinemas.isEmpty() -> {
                Column(Modifier.fillMaxSize().padding(26.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
                    BarSymbol.Search.Draw(Modifier.size(40.dp), colors.muted)
                    Text("没有符合条件的记录", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    JournalTextButton({ session.filter = SearchFilter() }, Modifier.testTag("resetAll")) {
                        Text("重置搜索与筛选")
                    }
                }
            }
            else -> ResultGrid(results, ui, model, f)
        }
    }
}

@Composable
internal fun ResultGrid(results: Results, ui: JournalState, model: JournalModel, filter: SearchFilter?) {
    val library = ui.shelf?.library ?: return
    val tickets = ui.tickets
    val manager = LocalFocusManager.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = RecordGrid(maxWidth, LocalDensity.current.fontScale, ui.posterColumns, tickets)
        val grid = rememberLazyGridState()
        var previous by remember { mutableStateOf(filter) }
        LaunchedEffect(filter) {
            if (previous != filter) { grid.requestScrollToItem(0); previous = filter }
        }
        LaunchedEffect(grid) { snapshotFlow { grid.isScrollInProgress }.collect { if (it) manager.clearFocus() } }
        val ids = remember(results, library) { results.ids.filter { it in library.byId } }
        // 详情预览期间结果网格保持原位，仅提交返回后按 returnTo 恢复落点。
        LazyVerticalGrid(GridCells.Fixed(layout.count), state = grid, modifier = Modifier.fillMaxSize().testTag("results"),
            horizontalArrangement = Arrangement.spacedBy(layout.gap),
            contentPadding = PaddingValues(layout.margin, 14.dp, layout.margin, 68.dp + bottomInset)) {
            if (results.cinemas.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Eyebrow("影院")
                    Column(Modifier.fillMaxWidth().journalCard(RoundedCornerShape(colors.card))) {
                        results.cinemas.forEachIndexed { i, c ->
                            if (i > 0) EmbossedDivider(Modifier
                                .padding(if (colors.isCinema) cinemaVenueDivider else PaddingValues(start = 66.dp)), color = colors.line)
                            Row(Modifier.fillMaxWidth().testTag("cinema-${c.name}").clip(rowShape).clickable {
                                manager.clearFocus(); model.cinema("${c.region}\n${c.name}")
                            }.padding(if (colors.isCinema) cinemaRowPadding
                                else PaddingValues(horizontal = 14.dp, vertical = 11.dp)), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                val logo = library.byId[c.id]?.print?.chainLogo
                                if (logo != null) JournalImage(logo, c.name, Modifier.size(if (colors.isCinema) 42.dp else 40.dp))
                                else TicketMark(Modifier.size(if (colors.isCinema) 42.dp else 36.dp), colors.accent)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(c.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = colors.ink)
                                    Text("${c.region.ifEmpty { "城市未填" }} · 去过 ${c.visits} 次", fontSize = 12.sp, color = colors.muted)
                                }
                                Chevron(colors.muted.copy(.65f))
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("${ids.size} 场", Modifier.padding(start = 4.dp, bottom = 11.dp).testTag("resultCount"),
                    color = colors.muted, fontSize = 12.sp, letterSpacing = 1.sp)
            }
            items(ids, key = { it }) { id ->
                val film = library.byId.getValue(id)
                val tile = Modifier.fillMaxWidth()
                    .padding(bottom = if (tickets && colors.isCinema) 14.dp else if (tickets) 18.dp else 22.dp)
                    .testTag("result-$id")
                val open = {
                    manager.clearFocus()
                    model.openResult(id, ids)
                }
                if (tickets) TicketCard(film, layout.wide, layout.tileWidth, tile, onClick = open)
                else PosterTile(film, tile, onClick = open)
            }
        }
    }
}
