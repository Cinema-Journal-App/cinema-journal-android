package app.yingjian.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

@Composable
fun VenueScreen(page: Page, ui: JournalState, model: JournalModel) {
    val shelf = ui.shelf ?: return
    val library = shelf.library
    val filter = if (page == Page.Cinemas) model.places.filter else VenueFilter()
    val overview = filter == VenueFilter()
    val cached = if (overview) shelf.venueDesk else null
    val data by produceState(cached, shelf, filter) {
        if (cached != null) {
            value = cached
            return@produceState
        }
        if (filter.query.isNotBlank()) delay(75)
        val result = model.venueList(filter)
        if (overview) shelf.venueDesk = result
        value = result
    }
    val desk = data
    Box(Modifier.fillMaxSize().cinemaCanvas(), contentAlignment = Alignment.TopCenter) {
        val body = if (page == Page.Map) Modifier else Modifier.widthIn(max = 900.dp)
        Column(body.fillMaxSize()) {
            val proposals = desk?.proposals?.filterNot { it.hidden(ui.ignoredCinemas, desk.venues) }.orEmpty()
            if (page == Page.Cinemas) {
                Overview(desk, model, proposals, ui.ignoredCinemas.isNotEmpty())
                return@Column
            }
            if (desk == null) {
                if (page == Page.Map) Spacer(Modifier.height(topInset))
                ToolHeader("", model)
                LinearProgressIndicator(Modifier.fillMaxWidth())
                return@Column
            }
            val venue = desk.byKey[ui.cinema]
            when (page) {
                Page.Merges -> Merges(proposals, desk, model, ui.ignoredCinemas.isNotEmpty())
                Page.ChangeCinema -> ui.venueTask?.let { ChangeVenue(it, desk, library, model, ui.busy) }
                Page.Map -> FootprintMap(desk, model, ui.screens.last() == Page.Map)
                Page.Cinema, Page.Location -> when {
                    venue == null -> {
                        ToolHeader("影院详情", model)
                        Text("这家影院已没有记录", Modifier.padding(24.dp), color = colors.muted)
                    }
                    page == Page.Location -> LocationPage(venue, desk.cities.find { it.name == venue.region }?.center
                        ?: model.places.cityCenters[venue.region], model, ui.busy)
                    else -> VenueDetail(venue, library, model, ui.posterColumns)
                }
                else -> Unit
            }
        }
    }
}

@Composable
internal fun VenueMark(v: Venue, size: Dp = 42.dp) {
    ChainMark(v.chain, v.name, v.logo, size, v.unknown)
}

@Composable
internal fun ChainMark(chain: String, name: String, logo: String?, size: Dp, unknown: Boolean = false) {
    val shape = if (colors.isCinema) rowShape else RoundedCornerShape(size / 4)
    if (logo != null) JournalImage(logo, chain, Modifier.size(size).clip(shape))
    else Box(Modifier.size(size).clip(shape).background(if (unknown) colors.muted else hex("#827E4A")),
        contentAlignment = Alignment.Center) {
        Text(if (unknown) "?" else chain.ifBlank { name }.take(2), color = Color.White,
            fontSize = (size.value * .33f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

private fun chainColor(chain: String) = when (chain) {
    "万达" -> 0x005BAC
    "万象" -> 0x292524
    "CGV" -> 0xD91E2A
    "卢米埃" -> 0x5B2C82
    "博纳", "寰映", "上影", "中影" -> 0xC8102E
    "奥斯卡", "宝能" -> 0xB45309
    "幸福蓝海", "银兴" -> 0x0369A1
    "沃美" -> 0x0F766E
    "横店", "大地", "华夏", "新天地", "Cinemark" -> 0xB91C1C
    "英皇" -> 0xA16207
    "UME", "星美" -> 0x1D4ED8
    "金逸", "喜满客", "AMC" -> 0xDC2626
    "耀莱成龙" -> 0x92400E
    "星轶", "嘉华", "Cinema City" -> 0xBE123C
    "保利", "文投" -> 0x991B1B
    "百老汇", "嘉禾" -> 0xEA580C
    "MCL" -> 0xCA8A04
    "太平洋" -> 0x0284C7
    "苏宁" -> 0x1E40AF
    "海岸" -> 0x0E7490
    "百丽宫" -> 0x7F1D1D
    "飞扬" -> 0x2563EB
    else -> 0x1869AB
}.let { Color(it or 0xff000000.toInt()) }

@Composable
internal fun FavoriteVenue(chain: String, name: String, logo: String?, title: String, subtitle: String,
                           modifier: Modifier, open: () -> Unit) {
    val brand = chainColor(chain)
    val end = Color(0xff1c1b1a)
    Row(modifier.fillMaxWidth().then(if (colors.isCinema) Modifier.journalCard(RoundedCornerShape(colors.card))
        else Modifier.shadow(10.dp, RoundedCornerShape(colors.card))
            .background(Brush.horizontalGradient(listOf(brand, lerp(brand, end, .57f), end))))
        .clickable(interactionSource = null, indication = ripple(color = Color.White), onClick = open)
        .padding(if (colors.isCinema) cinemaCardPadding else PaddingValues(16.dp)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        ChainMark(chain, name, logo, 49.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Eyebrow(title, if (colors.isCinema) colors.accent else colors.amber)
            Text(name, fontSize = 16.sp, color = if (colors.isCinema) colors.ink else Color.White, fontWeight = FontWeight.Bold)
            Text(subtitle, fontSize = 12.sp, color = if (colors.isCinema) colors.muted else Color.White.copy(.8f))
        }
        Chevron(if (colors.isCinema) colors.muted else Color.White.copy(.72f))
    }
}

@Composable
private fun TinyStat(value: String, label: String, modifier: Modifier = Modifier, large: Boolean = false) {
    val date = label == "第一次来" || label == "最近一次"
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, fontSize = if (large) 35.sp else if (date) 13.sp else 24.sp,
            fontFamily = if (date) mono else serif, color = colors.ink, maxLines = 1,
            fontWeight = if (date) FontWeight.Medium else FontWeight.Normal)
        Text(label, fontSize = 11.sp, color = colors.muted)
    }
}

@Composable
private fun VenueLine(v: Venue, hint: String, modifier: Modifier, trailing: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth()
        .padding(if (colors.isCinema) cinemaRowPadding else PaddingValues(horizontal = 13.dp, vertical = 10.dp)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        VenueMark(v)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(v.label, color = colors.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(hint, color = colors.muted, fontSize = 12.sp)
        }
        trailing()
    }
}

@Composable
private fun CityFilter(label: String, count: Int?, active: Boolean, tag: String, action: () -> Unit) {
    Row(Modifier.heightIn(min = 44.dp).testTag(tag).semantics { selected = active }
        .pillClick(keyActive = active, onClick = action)
        .then(if (colors.isCinema) Modifier else Modifier.background(if (active) colors.amber else colors.surface)
                .border(.7.dp, if (active) colors.amber else colors.line, CircleShape))
        .padding(vertical = 6.dp, horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (active && colors.isCinema) Color.White else if (active) Color.Black else colors.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        if (count != null) Text("  $count", color = if (active && colors.isCinema) Color.White else if (active) hex("#694212") else colors.muted, fontSize = 11.sp)
    }
}

@Composable
private fun Overview(d: VenueDesk?, model: JournalModel, proposals: List<Proposal>, ignored: Boolean) {
    val pending = proposals.size
    val same = proposals.count { it.reason == "sameName" }
    val summary = when {
        pending > 0 -> listOfNotNull(
            "$same 组只差写法".takeIf { same > 0 }, "${pending - same} 组名字相近".takeIf { pending > same }
        ).joinToString(" · ") + "，确认后合并"
        ignored -> "恢复已忽略的建议"
        else -> "没发现重复影院，点进任意影院也可手动改名或并入"
    }
    val places = model.places
    val f = places.filter
    val manager = LocalFocusManager.current
    var search by rememberSaveable { mutableStateOf(f.query.isNotEmpty()) }
    ToolHeader("影院总览", model) {
        JournalMenu(anchor = { open ->
            BarButton(BarSymbol.Sort, "排序与搜索", open, Modifier.testTag("venueMenu"))
        }) { close ->
            for ((sort, label) in listOf("visits" to "去的次数", "recent" to "最近去过", "name" to "影院名称")) {
                JournalMenuItem({ Text(label) }, {
                    close()
                    places.filter = f.copy(sort = sort)
                }, trailingIcon = { if (f.sort == sort) Icon(Icons.Default.Check, "已选") })
            }
            EmbossedDivider(color = DividerDefaults.color)
            JournalMenuItem({ Text(if (search) "关闭搜索" else "搜索影院") }, {
                close(); search = !search
                if (!search) places.filter = f.copy(query = "")
            }, leadingIcon = { BarSymbol.Search.Draw(Modifier.size(20.dp)) })
            JournalMenuItem({ Text("观影地图") }, { close(); model.venues(Page.Map) },
                leadingIcon = { Icon(Icons.Default.LocationOn, null) })
        }
    }
    if (search) QueryField(f.query, "影院名或城市", "venueQuery", { places.filter = f.copy(query = it) }, focus = true)
    if (d == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    LazyColumn(Modifier.fillMaxSize().testTag("venueList"), contentPadding = PaddingValues(20.dp, 6.dp, 20.dp, 36.dp + bottomInset)) {
        item("stats") {
            Row(Modifier.padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(34.dp)) {
                TinyStat(d.count.toString(), "家影院", large = true)
                TinyStat(d.cities.size.toString(), "座城市", large = true,
                    modifier = Modifier.testTag("venueMap").labelClick { model.venues(Page.Map) })
                TinyStat(d.chainCount.toString(), "个院线", large = true)
            }
        }
        if (d.count > 0 && f.query.isBlank() && f.chain == null && f.region == null) item("favourite") {
            val v = d.venues.first()
            FavoriteVenue(v.chain, v.name, v.logo, "最常去", "${v.ids.size} 场 · 从 ${v.firstDate.take(7)} 起",
                Modifier.testTag("mostVisited")) { model.cinema(v.key) }
        }
        item("suggestions") {
            val teal = if (colors.dark) hex("#2DD4BF") else hex("#0F766E")
            BoxWithConstraints(Modifier.padding(top = 12.dp).journalCard(RoundedCornerShape(colors.card))
                .testTag("mergeList").clickable { model.venues(Page.Merges) }.padding(if (colors.isCinema) 16.dp else 14.dp)) {
                val compact = maxWidth < 291.dp * LocalDensity.current.fontScale
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    JournalImage("action_merge", "", Modifier.background(teal.copy(.14f), if (colors.isCinema) rowShape else RoundedCornerShape(11.dp))
                        .padding(9.dp).size(20.dp), teal)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("影院合并与纠错", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(summary, fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted)
                        if (compact && pending > 0) Text("$pending 处待确认", fontSize = 12.sp, color = colors.accent, fontWeight = FontWeight.Bold)
                    }
                    if (!compact && pending > 0) Text("$pending 处待确认", Modifier.background(colors.amber, chipShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                    Chevron(colors.muted.copy(.65f))
                }
            }
        }
        item("filters") {
            Column(Modifier.padding(top = 11.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    fun city(region: String?) {
                        manager.clearFocus()
                        val chain = f.chain?.takeIf { selected ->
                            d.venues.any { !it.unknown && (region == null || it.region == region) && it.chain == selected }
                        }
                        places.filter = f.copy(region = region, chain = chain)
                    }
                    CityFilter("全部城市", null, f.region == null, "allCities") { city(null) }
                    for (c in d.cities) CityFilter(c.name, c.keys.size, f.region == c.name, "city-${c.name}") { city(c.name) }
                    if (d.unassigned > 0) CityFilter("没填城市", d.unassigned, f.region == "", "noCity") { city("") }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CityFilter("全部院线", null, f.chain == null, "allChains") { places.filter = f.copy(chain = null) }
                    for (c in d.chains) CityFilter(c.label, c.count, f.chain == c.label, "chain-${c.label}") {
                        manager.clearFocus(); places.filter = f.copy(chain = c.label.takeUnless { it == f.chain })
                    }
                }
            }
        }
        if (d.groups.isEmpty()) item("empty") {
            Text(if (d.venues.isEmpty()) "记下看电影的地方，就能按城市或院线筛选。" else "没有符合条件的影院",
                Modifier.padding(vertical = 32.dp), color = colors.muted)
            if (d.venues.isNotEmpty()) JournalTextButton({ places.filter = VenueFilter() }) { Text("显示全部影院") }
        }
        for (group in d.groups) {
            item("label-${group.label}") {
                Row(Modifier.fillMaxWidth().padding(top = if (colors.isCinema) 22.dp else 20.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.Bottom) {
                    Text(group.label, Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("${group.visits} 场", fontSize = 12.sp, color = colors.muted)
                }
            }
            itemsIndexed(group.keys, key = { _, key -> key }) { i, key ->
                val v = d.byKey.getValue(key)
                val top = if (i == 0) colors.card else 0.dp
                val bottom = if (i == group.keys.lastIndex) colors.card else 0.dp
                Column(Modifier.journalGroupRow(top, bottom)) {
                    VenueLine(v, "${v.region.ifEmpty { "没填城市" }} · 最近 ${v.lastDate}",
                        Modifier.testTag("venue-${v.ids.first()}").clip(rowShape).clickable { model.cinema(key) }) {
                        TinyStat(v.ids.size.toString(), "场")
                    }
                    if (bottom == 0.dp) EmbossedDivider(Modifier
                        .padding(if (colors.isCinema) cinemaVenueDivider else PaddingValues(start = 67.dp)), color = colors.line)
                }
            }
        }
    }
}

@Composable
private fun Merges(proposals: List<Proposal>, desk: VenueDesk, model: JournalModel, ignored: Boolean) {
    ToolHeader("影院合并与纠错", model)
    LazyColumn(contentPadding = PaddingValues(20.dp, 20.dp, 20.dp, 20.dp + bottomInset), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("这些影院名可能是同一家。选一个要保留的名字合并，其余名字的记录都会改成它，并同步到其他设备。",
                fontSize = 14.sp, lineHeight = 21.sp, color = colors.muted)
            if (proposals.isEmpty()) EmptyState("没有待确认的影院", "如需改名或并入，请在影院详情页打开右上角菜单。")
        }
        items(proposals, key = { it.id }) { p ->
            val rows = p.names.mapNotNull { desk.byKey["${p.region}\n$it"] }
            var keepName by rememberSaveable { mutableStateOf(p.names.first()) }
            Column(Modifier.fillMaxWidth().proposalCard().padding(if (colors.isCinema) cinemaCardPadding else PaddingValues(16.dp))) {
                Text(if (p.reason == "sameName") "只有全半角或标点不同" else "同一院线，店名相近",
                    fontSize = 14.sp, color = colors.accent, fontWeight = FontWeight.Bold)
                for ((index, v) in rows.withIndex()) {
                    if (index > 0) EmbossedDivider(color = colors.line)
                    Row(Modifier.fillMaxWidth().clip(rowShape).clickable { keepName = v.name }
                        .semantics { selected = keepName == v.name }
                        .padding(vertical = if (colors.isCinema) 12.dp else 11.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(keepName == v.name, null)
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(v.name, fontWeight = FontWeight.SemiBold)
                            Text("${p.region.ifEmpty { "没填城市" }} · ${v.ids.size} 场 · ${v.firstDate.take(7)} – ${v.lastDate.take(7)}",
                                fontSize = 12.sp, color = colors.muted)
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().padding(top = if (colors.isCinema) 12.dp else 10.dp)) {
                    @Composable fun Actions(modifier: Modifier) {
                        JournalButton({ model.reviseCinema(VenueTask(Change.Suggestion, rows.first { it.name == keepName }, p.names)) },
                            modifier.heightIn(min = 48.dp).testTag("propose-${rows.first().ids.first()}")) { Text("合并为所选") }
                        JournalButton({ model.ignoreCinema(p.id) },
                            modifier.heightIn(min = 48.dp).testTag("ignore-${rows.first().ids.first()}"), secondary = true) { Text("不是同一家") }
                    }
                    if (maxWidth < 258.dp * LocalDensity.current.fontScale) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Actions(Modifier.fillMaxWidth()) }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Actions(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (ignored) item { JournalTextButton({ model.ignoreCinema(null) }, Modifier.testTag("restoreMerges")) { Text("恢复忽略的建议") } }
    }
}

@Composable
private fun brandTint(tint: String?): Color {
    if (tint == null) return colors.muted
    val color = hex(tint)
    return if (colors.dark) color else color.copy(
        red = color.red * .62f, green = color.green * .62f, blue = color.blue * .62f)
}

@Composable
private fun Breakdown(title: String, values: List<Frequency>) {
    if (values.isEmpty()) return
    Column(Modifier.padding(bottom = 21.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Eyebrow(title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (v in values) {
                val tint = brandTint(v.tint)
                val plain = v.logo == null && v.sounds.isEmpty()
                val caption = v.caption ?: v.label
                Row(Modifier.clearAndSetSemantics { contentDescription = "$title ${v.label}，${v.count} 场" }
                    .cardBackground(colors.cardShape(14.dp)).heightIn(min = 30.dp)
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (plain) Box(Modifier.size(6.dp).background(tint, CircleShape))
                    if (v.logo != null) JournalImage(v.logo, v.label, Modifier.height(12.dp).widthIn(max = 94.dp), tint)
                    if (caption.isNotBlank()) Text(caption, Modifier.weight(1f, fill = false),
                        fontSize = if (plain) 13.sp else 12.5.sp, fontWeight = FontWeight.Medium,
                        color = if (plain) colors.ink else tint)
                    v.sounds.forEach { sound ->
                        JournalImage(sound.logo, v.label, Modifier.height(10.dp).widthIn(max = 86.dp), brandTint(sound.tint))
                    }
                    Text("×${v.count}", fontFamily = mono, color = colors.muted, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun VenueDetail(v: Venue, library: Library, model: JournalModel, columns: PosterColumns) {
    ToolHeader("", model) {
        JournalMenu(anchor = { open ->
            BarButton(BarSymbol.More, "整理影院", open, Modifier.testTag("cinemaMenu"))
        }) { close ->
            for (change in listOf(Change.Rename, Change.Combine, Change.Region)) {
                if (v.unknown && change == Change.Region) continue
                JournalMenuItem({ Text(change.label) }, { close(); model.reviseCinema(VenueTask(change, v)) },
                    Modifier.testTag("change-$change"))
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        VenueRecords(v, library, model, RecordGrid(maxWidth, LocalDensity.current.fontScale, columns))
    }
}

@Composable
private fun VenueRecords(v: Venue, library: Library, model: JournalModel, layout: RecordGrid) {
    val years = remember(v.ids, library) { v.ids.mapNotNull(library.byId::get).groupBy { it.viewingYear } }
    val grid = rememberLazyGridState()
    val destination = LocalTicketMotion.current?.destination?.current
    LaunchedEffect(destination, years) {
        if (destination != null && grid.layoutInfo.visibleItemsInfo.none { it.key == destination }) {
            var offset = 1 // 影院简介
            for (movies in years.values) {
                offset++ // 年份
                val index = movies.indexOfFirst { it.id == destination }
                if (index >= 0) {
                    grid.requestScrollToItem(offset + index)
                    break
                }
                offset += movies.size
            }
        }
    }
    LazyVerticalGrid(GridCells.Fixed(layout.count), Modifier.fillMaxSize().testTag("cinemaRecords"), state = grid,
        contentPadding = PaddingValues(layout.margin, 6.dp, layout.margin, 32.dp + bottomInset),
        horizontalArrangement = Arrangement.spacedBy(layout.gap)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    VenueMark(v, 60.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(v.label, fontSize = 23.sp, fontWeight = FontWeight.Bold, lineHeight = 29.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!v.unknown) Badge(v.chain, tint = colors.accent)
                            Badge(v.region.ifEmpty { "没填城市" })
                        }
                    }
                }
                JournalTextButton({
                    when {
                        v.unknown -> model.reviseCinema(VenueTask(Change.Rename, v))
                        v.region.isBlank() -> model.reviseCinema(VenueTask(Change.Region, v))
                        else -> model.venues(Page.Location)
                    }
                }, Modifier.testTag("locate").padding(vertical = 8.dp)) {
                    JournalImage("action_map", "", Modifier.size(19.dp), colors.accent)
                    Spacer(Modifier.width(5.dp))
                    Text(when {
                        v.unknown -> "补填影院名"
                        v.region.isBlank() -> "补填所在城市"
                        v.correction != null -> "已校正 · 查看或更改位置"
                        else -> "查看或校正影院位置"
                    })
                }
                BoxWithConstraints(Modifier.fillMaxWidth().cardBackground(RoundedCornerShape(colors.card))
                    .padding(if (colors.isCinema) cinemaCardPadding else PaddingValues(horizontal = 10.dp, vertical = 15.dp))) {
                    val minimum = (225 + 13 * v.spend.length + 15 * v.ids.size.toString().length).dp
                    if (maxWidth < minimum * LocalDensity.current.fontScale) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                TinyStat(v.ids.size.toString(), "场", Modifier.weight(1f))
                                if (v.spend.isNotBlank()) TinyStat(v.spend, "花费", Modifier.weight(1f))
                            }
                            EmbossedDivider(color = colors.line)
                            Row(Modifier.fillMaxWidth()) {
                                TinyStat(v.firstDate, "第一次来", Modifier.weight(1f))
                                TinyStat(v.lastDate, "最近一次", Modifier.weight(1f))
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically) {
                            TinyStat(v.ids.size.toString(), "场")
                            EmbossedDivider(Modifier.height(32.dp), vertical = true)
                            TinyStat(v.firstDate, "第一次来")
                            EmbossedDivider(Modifier.height(32.dp), vertical = true)
                            TinyStat(v.lastDate, "最近一次")
                            if (v.spend.isNotBlank()) {
                                EmbossedDivider(Modifier.height(32.dp), vertical = true)
                                TinyStat(v.spend, "花费")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(25.dp))
                Breakdown("特效厅", v.specials)
                Breakdown("制式", v.formats)
                Breakdown("影厅", v.halls)
                Row(Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Eyebrow("在这里看过的电影")
                    Eyebrow("${v.ids.size} 场", colors.accent)
                }
            }
        }
        years.forEach { (year, movies) ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(year.toString(), fontFamily = serif, fontSize = 29.sp)
                    Text("${movies.size} 场", Modifier.padding(bottom = 4.dp), fontSize = 12.sp, color = colors.muted)
                }
            }
            items(movies, key = { it.id }) { film ->
                PosterTile(film, Modifier.fillMaxWidth().padding(bottom = 14.dp).testTag("result-${film.id}")) {
                    model.openResult(film.id, v.ids)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ChangeVenue(task: VenueTask, d: VenueDesk, library: Library, model: JournalModel, busy: Boolean) {
    val v = task.venue
    val city = task.change == Change.Region
    val combine = task.change == Change.Combine
    var region by rememberSaveable { mutableStateOf(v.region) }
    var target by rememberSaveable { mutableStateOf(if (combine || v.unknown) "" else v.name) }
    var query by rememberSaveable { mutableStateOf("") }
    var previewing by rememberSaveable { mutableStateOf(false) }
    val edit = CinemaEdit(v.region, task.names, region, target)
    val preview by produceState<CinemaPreview?>(null, edit, library) {
        value = null
        if (target.isNotBlank()) {
            delay(80)
            value = model.venuePreview(edit)
        }
    }
    val manager = LocalFocusManager.current
    ToolHeader(if (previewing) "确认变更" else task.change.label, model)
    Column(Modifier.weight(1f)) {
        if (!previewing) {
            Text(task.names.joinToString("  ·  ") { it.ifBlank { "没填影院" } }, Modifier.padding(20.dp, 12.dp),
                fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (combine) {
                QueryField(query, "在同城影院中查找", "chooseVenue", { query = it })
                val others = d.venues.filter { !it.unknown && it.region == v.region && it.key != v.key && it.name.contains(query.trim(), true) }
                LazyColumn(contentPadding = PaddingValues(16.dp)) {
                    if (others.isEmpty()) item { Text("没有找到同城影院", color = colors.muted) }
                    items(others, key = { it.key }) { other ->
                        VenueLine(other, "${other.region} · ${other.ids.size} 场",
                            Modifier.testTag("mergeInto-${other.ids.first()}").clip(rowShape).clickable { manager.clearFocus(); target = other.name }) {
                            RadioButton(other.name == target, null)
                        }
                    }
                }
            } else Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                JournalTextField(if (city) region else target, { if (city) region = it else target = it },
                    Modifier.fillMaxWidth().testTag("newVenueValue"), singleLine = true,
                    label = { Text(if (city) "所在城市" else "保留的影院名称") })
                val options = if (city) (d.cities.map { it.name } - v.region) else task.names.filter { it.isNotBlank() && it != "?" }
                FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (option in options) CityFilter(option, null, (if (city) region else target) == option,
                        "use-$option") { if (city) region = option else target = option }
                }
                if (city && region.isBlank() && v.region.isNotBlank())
                    Text("留空将移出观影地图。", Modifier.padding(top = 14.dp), color = colors.muted)
            }
        } else preview?.let { p ->
            LazyColumn(Modifier.testTag("affected"), contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(p.target, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("${p.region.ifEmpty { "没填城市" }} · 共 ${p.total} 场", color = colors.accent)
                    if (p.existing > 0) Text("目标影院已有 ${p.existing} 场，原记录保留。", fontSize = 14.sp)
                    if (p.movesLocation) Text(if (p.keepsLocation) "两边都已校正，将保留目标影院的位置。" else "校正位置将一同迁移。",
                        color = colors.accent, fontSize = 14.sp)
                    Spacer(Modifier.height(20.dp))
                    Eyebrow("将修改 ${p.ids.size} 场")
                }
                items(p.ids, key = { it }) { id ->
                    library.byId[id]?.let { film ->
                        Row(Modifier.fillMaxWidth().cardBackground(colors.cardShape(14.dp))
                            .padding(if (colors.isCinema) cinemaRowPadding else PaddingValues(12.dp)),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Poster(film, Modifier.width(36.dp).aspectRatio(2f / 3f), radius = 5.dp)
                            Column {
                                Text(film.record.title, fontWeight = FontWeight.Bold)
                                Text("${film.record.date} · ${film.record.cinema}", fontSize = 12.sp, color = colors.muted)
                            }
                        }
                    }
                }
            }
        }
    }
    Row(Modifier.navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (previewing) JournalTextButton({ previewing = false }) { Text("再修改") }
        JournalButton({
            manager.clearFocus()
            if (previewing) preview?.let { model.changeCinema(edit, it) } else previewing = true
        }, Modifier.weight(1f).testTag(if (previewing) "commitCinema" else "previewCinema").heightIn(min = 48.dp),
            enabled = !busy && !preview?.ids.isNullOrEmpty()) {
            Text(if (previewing) "确认修改 ${preview?.ids?.size ?: 0} 场" else "查看受影响的场次")
        }
    }
}
