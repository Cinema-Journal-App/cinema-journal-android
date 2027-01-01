package app.yingjian.android

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import dev.chrisbanes.haze.rememberHazeState
import kotlin.math.abs
import kotlin.math.roundToInt

private fun Footprint.anchor(d: VenueDesk, model: JournalModel): CinemaPoint? =
    center ?: model.places.cityCenters[name] ?: keys.firstNotNullOfOrNull { d.byKey[it]?.correction }
        ?: keys.firstNotNullOfOrNull { model.locator.cached(it) }

@Composable
fun FootprintMap(d: VenueDesk, model: JournalModel, active: Boolean) {
    val places = model.places
    val city = d.cities.find { it.name == places.city }
    val overviewList = rememberLazyListState()
    val full = places.panel == -1
    fun enter(name: String?) {
        places.city = name
        places.selected = null
        places.panel = 1
    }
    val exit: () -> Unit = {
        when {
            places.panel == -1 -> places.panel = 1
            city != null -> enter(null)
            else -> model.back()
        }
    }
    val back = backProgress(active && (city != null || full), exit)
    val moving by remember { derivedStateOf { back.value != 0f } }
    if (moving && !full) LocalBarSlot.current?.FollowPage()
    Box(Modifier.fillMaxSize()) {
        // 预览总览时保留城市底图、选中影院和列表位置。全屏返回只拉起下方列表。
        if (city == null || !full && moving) {
            CompositionLocalProvider(LocalBarSlot provides if (city == null) LocalBarSlot.current else null) {
                MapLayer(d, model, null, if (city == null) places.panel else 1, overviewList, back, ::enter, exit)
            }
        }
        if (city != null) {
            MapLayer(d, model, city, places.panel, key(city.name) { rememberLazyListState() }, back, ::enter, exit,
                Modifier.graphicsLayer {
                    val p = if (full) 0f else back.value
                    translationX = size.width * p
                    scaleX = 1f - .08f * abs(p)
                    scaleY = scaleX
                    backEdge(p)
                }.cinemaCanvas())
        }
    }
}

@Composable
private fun MapLayer(d: VenueDesk, model: JournalModel, city: Footprint?, panelIndex: Int,
                     list: LazyListState, back: State<Float>, enter: (String?) -> Unit, exit: () -> Unit,
                     modifier: Modifier = Modifier) {
    val places = model.places
    val full = panelIndex == -1
    val rows = remember(d, city) { city?.keys?.mapNotNull { d.byKey[it] }.orEmpty() }
    val found = remember(rows) {
        mutableStateMapOf<String, CinemaPoint>().apply {
            for (v in rows) (v.correction ?: model.locator.cached(v.key))?.let { put(v.key, it) }
        }
    }
    var searching by remember(city) { mutableStateOf<String?>(null) }
    var unavailable by remember(city) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val selected = rows.find { it.key == places.selected }
    val camera = if (city == null) places.overviewCamera else remember(city.name) { MapCamera() }
    fun select(v: Venue) {
        places.selected = v.key
        if (found[v.key] != null) camera.manual = null
        if (places.panel != 1) places.panel = 1
        scope.launch { list.animateScrollToItem(rows.indexOf(v)) }
    }
    LaunchedEffect(city, rows, retry) {
        if (city == null) return@LaunchedEffect
        unavailable = false
        try {
            if (city.anchor(d, model) == null) {
                model.locator.query(city.name, city = true)
                    .singleOrNull { it.name.removeSuffix("市").equals(city.name.removeSuffix("市"), true) }
                    ?.let { places.cityCenters[city.name] = it }
            }
            val center = city.center ?: places.cityCenters[city.name]
            for (v in rows) {
                if (v.key in found || v.key in places.candidates) continue
                searching = v.key
                val options = model.locator.query("${v.region} ${v.name}", center)
                val hit = model.locator.match(v, options)
                if (hit != null) found[v.key] = hit else places.candidates[v.key] = options
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            unavailable = true
        } finally {
            searching = null
        }
    }
    val pins = if (city == null) d.cities.mapNotNull { c ->
        c.anchor(d, model)?.let { MapPin(c.name, c.name, c.visits, it) }
    } else rows.mapNotNull { v -> found[v.key]?.let { MapPin(v.key, v.name, v.ids.size, it, v) } }
    val focus = city?.anchor(d, model)
    val backdrop = rememberHazeState()
    Box(modifier.fillMaxSize()) {
        val top = topInset
        val bottom = bottomInset
        val radius = if (colors.isCinema) colors.card else 24.dp
        val density = LocalDensity.current
        val window = LocalWindowInfo.current.containerSize
        val maxWidth = with(density) { window.width.toDp() }
        val maxHeight = with(density) { window.height.toDp() }
        val edges = WindowInsets.safeDrawing.asPaddingValues()
        val direction = LocalLayoutDirection.current
        val start = edges.calculateStartPadding(direction)
        val end = edges.calculateEndPadding(direction)
        val available = maxWidth - start - end
        val frosted = available >= 600.dp
        val surface = if (frosted) FrostKind.HeaderControl else FrostKind.Toolbar
        val barBottom = top + barHeight + if (frosted && !colors.isCinema) 20.dp else 0.dp
        val wide = available >= 640.dp && maxWidth > maxHeight
        val side = wide && !full
        val listWidth = if (wide) (available * .42f).coerceIn(312.dp, 420.dp) else available
        val compact = listWidth < 284.dp * density.fontScale
        val header = if (compact && city != null && pins.size < rows.size) 86.dp else 68.dp
        val collapsed = header + bottom
        val expanded = maxOf(collapsed, maxHeight - top - barHeight - 12.dp)
        val content = if (city != null) 54.dp + rows.size * 108.dp
            else maxOf(1, d.cities.size) * 80.dp + if (d.unassigned > 0) 54.dp else 0.dp
        val medium = minOf(maxHeight * .46f, maxHeight - top - barHeight - 140.dp,
            collapsed + content * density.fontScale).coerceIn(collapsed, expanded)
        val stops = listOf(collapsed, medium, expanded)
        val resting = stops[if (full) 1 else panelIndex]
        var dragging by remember(maxHeight, full, wide) { mutableStateOf<Dp?>(null) }
        val panel by animateDpAsState(dragging ?: resting,
            if (LocalReducedMotion.current || dragging != null) snap() else tween(220), label = "地图列表高度")
        // 先按面板的实际像素尺寸分割窗口，只让底图延伸到面板圆角下方。
        val mapWidth = if (!side) maxWidth else with(density) {
            (window.width - (listWidth + end).roundToPx() + radius.roundToPx()).toDp()
        }
        val mapHeight = if (full || wide) maxHeight else with(density) {
            (window.height - minOf(panel, medium).roundToPx() + radius.roundToPx()).toDp()
        }
        val mapPadding = PaddingValues(start = start, top = barBottom, end = if (side) radius else end,
            bottom = if (full || wide) bottom else radius)
        val mapInsets = if (full) Modifier.graphicsLayer {
            val progress = abs(back.value) / 2f
            if (wide) translationX = -listWidth.toPx() * progress
            else translationY = -(panel - bottom).toPx() * progress
        } else Modifier
        MapCanvas(pins, focus, selected?.key, Modifier.size(mapWidth, mapHeight).then(mapInsets),
            streets = city != null, camera = camera, insets = mapPadding, backdrop = backdrop) { pin ->
            if (city == null) enter(pin.key) else pin.venue?.let(::select)
        }
        if (colors.isCinema) {
            if (LocalBarSlot.current?.inPage == true) Spacer(Modifier.fillMaxWidth().height(barBottom).cinemaChromeBar())
        } else if (frosted) Spacer(Modifier.size(mapWidth, barBottom).frostedHeader(backdrop))
        else Spacer(Modifier.fillMaxWidth().height(top + 16.dp).background(Brush.verticalGradient(
            listOf(colors.paper.copy(.76f), colors.paper.copy(0f)))))
        val moved by remember(camera) { derivedStateOf { camera.manual != null } }
        val canFit = moved || (selected != null && selected.key in found)
        JournalBar(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(end = if (side) listWidth else 0.dp)) {
            CompositionLocalProvider(LocalContentBackdrop provides backdrop) {
                BarButton(BarSymbol.Back, if (!full && city != null) "全部城市" else "返回",
                    exit, Modifier.align(Alignment.CenterStart).testTag("mapBack"), kind = surface)
                if (city != null || canFit) Row(Modifier.align(Alignment.Center).padding(horizontal = 54.dp).barSurface(surface),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (city != null) Text(city.name, Modifier.weight(1f, fill = false).testTag("cityCaption")
                        .padding(horizontal = 16.dp, vertical = 10.dp), fontSize = 15.sp, style = barTextStyle, color = if (colors.isCinema) colors.cinema.chromeBar.content else colors.ink,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (canFit) {
                        if (city != null) EmbossedDivider(Modifier.height(16.dp), vertical = true)
                        Box(Modifier.testTag("fitMap").heightIn(min = 42.dp).clip(chipShape).clickable {
                            camera.manual = null
                            places.selected = null
                        }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                            Text(if (city == null) "显示全部城市" else "显示全部", fontSize = 14.sp,
                                color = if (colors.isCinema) colors.cinema.chromeIcon else colors.accent, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
                BarButton(if (full) BarSymbol.Collapse else BarSymbol.Expand, if (full) "退出全屏" else "全屏地图",
                    { places.panel = if (full) 1 else -1 }, Modifier.align(Alignment.CenterEnd).testTag("fullMap"), kind = surface)
            }
        }
        val revealing by remember { derivedStateOf { back.value != 0f } }
        val sheet = if (wide) Modifier.align(Alignment.CenterEnd).padding(top = if (colors.isCinema) barBottom else 0.dp).width(listWidth + end).fillMaxHeight()
            else Modifier.align(Alignment.BottomCenter).height(panel).fillMaxWidth()
        val shape = if (wide) RoundedCornerShape(topStart = radius, bottomStart = radius)
            else RoundedCornerShape(topStart = radius, topEnd = radius)
        if (!full || revealing) Surface(sheet.offset {
            val progress = if (full) 1f - abs(back.value) else 0f
            if (wide) IntOffset(((listWidth + end).toPx() * progress).roundToInt(), 0)
            else IntOffset(0, (panel.toPx() * progress).roundToInt())
        }, color = colors.paper, shape = shape, shadowElevation = if (colors.isCinema) 2.dp else 9.dp) {
            Column(Modifier.tactileSurface(colors.cinema.surface, shape, elevation = 0.dp)
                .padding(start = if (wide) 0.dp else start, top = if (wide && !colors.isCinema) top else 0.dp, end = end)) {
                val drag = rememberDraggableState { delta ->
                    dragging = ((dragging ?: panel) - with(density) { delta.toDp() }).coerceIn(collapsed, expanded)
                }
                val handle = if (wide) Modifier else Modifier
                    .draggable(drag, Orientation.Vertical, enabled = !full, onDragStopped = { velocity ->
                        val height = dragging ?: panel
                        val delta = height - resting
                        val step = when {
                            abs(velocity) > 450 * density.density -> if (velocity < 0) 1 else -1
                            delta > 22.dp -> 1
                            delta < (-22).dp -> -1
                            else -> 0
                        }
                        val nearest = stops.indices.minBy { abs((height - stops[it]).value) }
                        places.panel = if (abs(nearest - panelIndex) == 2) nearest
                            else (panelIndex + step).coerceIn(0, 2)
                        dragging = null
                    }).clip(RoundedCornerShape(radius)).clickable { places.panel = (places.panel + 1) % 3 }
                Column(Modifier.fillMaxWidth().height(if (wide) header - 12.dp else header)
                    .testTag("mapPanel").then(handle).padding(horizontal = if (colors.isCinema) 16.dp else 20.dp)) {
                    if (!wide) Box(Modifier.padding(top = 9.dp).align(Alignment.CenterHorizontally)
                        .size(39.dp, 5.dp).background(colors.muted.copy(.42f), CircleShape))
                    Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp),
                            itemVerticalAlignment = Alignment.CenterVertically) {
                            Text(if (city == null) "${d.cities.size} 座城市" else "${city.keys.size} 家影院",
                                color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 19.sp,
                                lineHeight = 23.sp, maxLines = 1)
                            if (city != null && pins.size < rows.size) {
                                if (unavailable) Text("重试定位", Modifier.testTag("retryPlaces").labelClick { retry++ }
                                    .padding(vertical = 4.dp), fontSize = 13.sp, lineHeight = 17.sp,
                                    fontWeight = FontWeight.Medium, color = colors.accent, maxLines = 1)
                                else Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text("已定位 ${pins.size} 家", fontSize = 12.sp, lineHeight = 16.sp,
                                        color = colors.muted, maxLines = 1)
                                    if (searching != null) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
                                }
                            }
                        }
                        Text("${city?.visits ?: d.cities.sumOf { it.visits }} 场", fontSize = 15.sp,
                            color = colors.ink, maxLines = 1)
                    }
                }
                if (wide || panel > collapsed) LazyColumn(Modifier.fillMaxWidth().testTag("mapList"), state = list,
                    contentPadding = if (colors.isCinema) PaddingValues(bottom = bottom)
                        else PaddingValues(18.dp, 3.dp, 18.dp, 3.dp + bottom)) {
                    if (city == null) {
                        if (d.cities.isEmpty()) item {
                            Text("为影院填上所在城市，就能在地图上看到足迹。", Modifier
                                .padding(if (colors.isCinema) cinemaCardPadding else PaddingValues(vertical = 20.dp)), color = colors.muted)
                        }
                        items(d.cities, key = { it.name }) { c ->
                            Row(Modifier.fillMaxWidth().testTag("map-${c.name}").clip(rowShape).clickable { enter(c.name) }
                                .padding(if (colors.isCinema) cinemaRowPadding
                                    else PaddingValues(vertical = 12.dp)), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JournalImage("action_pin", "", Modifier.background(colors.accent, CircleShape)
                                    .padding(4.dp).size(15.dp), colors.paper)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(c.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                    Text("${c.keys.size} 家影院" + if (c.anchor(d, model) == null) " · 待定位" else "",
                                        fontSize = 12.sp, color = colors.muted)
                                }
                                Text(c.visits.toString(), fontFamily = serif, fontSize = 25.sp)
                                Text("场", color = colors.muted, fontSize = 13.sp)
                                Chevron(colors.muted.copy(.65f))
                            }
                            EmbossedDivider(if (colors.isCinema) Modifier.padding(horizontal = 16.dp) else Modifier, color = colors.line)
                        }
                        if (d.unassigned > 0) item { Text("另有 ${d.unassigned} 家影院没填城市", Modifier.padding(16.dp), color = colors.muted) }
                    } else {
                        items(rows, key = { it.key }) { v ->
                            val active = selected?.key == v.key
                            val p = found[v.key]
                            val caption = when {
                                v.correction != null -> "已校正"
                                p != null -> "自动匹配"
                                v.key in places.candidates -> "需要确认位置"
                                unavailable -> "地点服务暂不可用"
                                searching == v.key -> "正在查找…"
                                else -> "等待定位"
                            }
                            Row(Modifier.fillMaxWidth().clip(colors.cardShape(14.dp)).background(
                                if (active) colors.accent.copy(.1f) else Color.Transparent)
                                .testTag("mapVenue-${v.ids.first()}").clickable { select(v) }
                                .padding(if (colors.isCinema) cinemaRowPadding
                                    else PaddingValues(start = 4.dp, top = 10.dp, bottom = 7.dp)),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (colors.isCinema) 12.dp else 10.dp)) {
                                VenueMark(v, if (colors.isCinema) 42.dp else 38.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(v.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                                        maxLines = if (active) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                                    val mark = p == null || active
                                    Row(Modifier.heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("${v.ids.size} 场 · ", fontSize = 12.sp, color = colors.muted)
                                        if (mark) Row(Modifier.testTag("mark-${v.ids.first()}").labelClick(
                                            onClickLabel = "校正${v.name}位置") { model.cinema(v.key, location = true) }
                                            .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.LocationOn, null, Modifier.size(14.dp), tint = colors.accent)
                                            Text(if (active && p != null) "校正位置" else caption, fontSize = 12.sp,
                                                lineHeight = 16.sp, color = colors.accent)
                                        } else Text(caption, fontSize = 12.sp, color = colors.muted)
                                    }
                                    if (active && p != null && p.address.isNotBlank())
                                        Text(p.address, fontSize = 12.sp, color = colors.muted)
                                }
                                IconButton({ model.cinema(v.key) }, Modifier.testTag("visit-${v.ids.first()}")
                                    .semantics { contentDescription = "${v.name}详情" }, shape = iconButtonShape) {
                                    Chevron(colors.muted, Modifier.size(12.dp))
                                }
                            }
                            EmbossedDivider(if (colors.isCinema) Modifier.padding(cinemaVenueDivider) else Modifier, color = colors.line)
                        }
                        item { SourceLink() }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceLink() {
    val uri = LocalUriHandler.current
    Text("地点搜索  Photon · © OpenStreetMap contributors", Modifier.clip(rowShape)
        .clickable { uri.openUri("https://www.openstreetmap.org/copyright") }.padding(12.dp),
        color = colors.muted, fontSize = 11.sp)
}

@Composable
fun ColumnScope.LocationPage(v: Venue, city: CinemaPoint?, model: JournalModel, busy: Boolean) {
    val original = v.correction ?: model.locator.cached(v.key)
    var lat by rememberSaveable { mutableStateOf(original?.latitude?.toString().orEmpty()) }
    var lon by rememberSaveable { mutableStateOf(original?.longitude?.toString().orEmpty()) }
    var address by rememberSaveable { mutableStateOf(original?.address.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(original?.name ?: v.name) }
    var source by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("${v.region} ${v.name}") }
    var request by remember { mutableIntStateOf(0) }
    var options by remember { mutableStateOf<List<CinemaPoint>>(emptyList()) }
    var hint by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    fun coordinate(value: Double) = "%.7f".format(java.util.Locale.ROOT, value)
    fun choose(p: CinemaPoint, tapped: Boolean = false) {
        focus.clearFocus()
        lat = if (tapped) coordinate(p.latitude) else p.latitude.toString()
        lon = if (tapped) coordinate(p.longitude) else p.longitude.toString()
        address = p.address
        name = p.name.ifBlank { v.name }
        source = false
        scope.launch { scroll.animateScrollTo(0) }
    }
    val y = lat.trim().toDoubleOrNull()
    val x = lon.trim().toDoubleOrNull()
    val raw = if (y != null && x != null && y in -90.0..90.0 && x in -180.0..180.0)
        CinemaPoint(y, x, name, address.trim()) else null
    val adjusted = remember(raw) { raw?.fromGCJ() }
    val point = if (source) adjusted else raw
    val center = point ?: city ?: original
    val camera = remember(y, x, source) { MapCamera() }
    LaunchedEffect(request) {
        if (request == 0 && original != null) return@LaunchedEffect
        hint = "查找中…"
        options = emptyList()
        try {
            options = if (request == 0) model.places.candidates[v.key] ?: model.locator.query(query, city)
                else model.locator.query(query, city)
            hint = if (options.isEmpty()) "没有找到地址，可修改关键词或手动落点。" else "选择地址"
        } catch (e: CancellationException) { throw e } catch (_: Exception) {
            hint = "地点服务暂不可用，可重试或手动落点。"
        }
    }
    ToolHeader("校正影院位置", model)
    Column(Modifier.weight(1f).verticalScroll(scroll).testTag("locationForm")) {
        Text(v.name, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp), fontSize = 19.sp,
            fontWeight = FontWeight.Bold)
        MapCanvas(point?.let { listOf(MapPin(v.key, "", 0, it)) }.orEmpty(), center,
            if (point != null) v.key else null, Modifier.fillMaxWidth().height(248.dp)
                .consumeWindowInsets(WindowInsets.navigationBars), streets = true, camera = camera,
            onTap = { choose(it, tapped = true) }) {}
        Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("点按地图落点，或输入 WGS‑84 坐标。轮廓图只显示大致位置。", color = colors.muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                JournalTextField(lat, { lat = it }, Modifier.weight(1f).testTag("latitude"), label = { Text("纬度") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), singleLine = true)
                JournalTextField(lon, { lon = it }, Modifier.weight(1f).testTag("longitude"), label = { Text("经度") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), singleLine = true)
            }
            if (raw != null && raw != adjusted) {
                Row(Modifier.fillMaxWidth().testTag("gcj").clip(rowShape).clickable { source = !source }.heightIn(min = 42.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(source, null)
                    Text("坐标来自大陆地图（GCJ-02）", Modifier.padding(start = 9.dp), fontSize = 14.sp)
                }
                if (source && point != null) Text("将保存至 ${coordinate(point.latitude)}, ${coordinate(point.longitude)}", fontSize = 12.sp, color = colors.accent)
            }
            JournalTextField(address, { address = it }, Modifier.fillMaxWidth().testTag("venueAddress"),
                label = { Text("地址（可选）") }, singleLine = true)
        }
        QueryField(query, "搜索影院或街道", "placeQuery", { query = it }, submit = { request++ })
        if (hint.isNotBlank()) Text(hint, Modifier.padding(18.dp, 10.dp), fontSize = 14.sp, color = colors.muted)
        for ((index, p) in options.withIndex()) {
            Column(Modifier.fillMaxWidth().testTag("pickPlace-$index").clip(rowShape).clickable { choose(p) }.padding(18.dp, 10.dp)) {
                Text(p.name, fontWeight = FontWeight.Bold)
                Text(p.address, color = colors.muted, fontSize = 13.sp)
            }
        }
        SourceLink()
    }
    Row(Modifier.navigationBarsPadding().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (v.correction != null) JournalTextButton({ confirm = true }, Modifier.testTag("resetPlace")) { Text("恢复自动") }
        JournalButton({ model.correctLocation(v, point) }, Modifier.weight(1f).testTag("savePlace").heightIn(min = 46.dp),
            enabled = !busy && point != null && point != v.correction) { Text("保存位置") }
    }
    if (confirm) JournalAlert(onDismissRequest = { confirm = false }, title = { Text("恢复自动匹配？") },
        text = { Text("将清除这家影院的手动校正，并同步到其他设备。") },
        confirmButton = { JournalTextButton({ confirm = false; model.correctLocation(v, null) },
            Modifier.testTag("confirmReset")) { Text("恢复自动") } },
        dismissButton = { JournalTextButton({ confirm = false }) { Text("取消") } })
}
