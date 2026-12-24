package app.yingjian.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private fun Footprint.anchor(d: VenueDesk): CinemaPoint? =
    center ?: keys.firstNotNullOfOrNull { d.byKey[it]?.correction }

@Composable
fun FootprintMap(d: VenueDesk, model: JournalModel, active: Boolean) {
    val places = model.places
    val city = d.cities.find { it.name == places.city }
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
                MapLayer(d, model, null, if (city == null) places.panel else 1, back, ::enter, exit)
            }
        }
        if (city != null) {
            MapLayer(d, model, city, places.panel, back, ::enter, exit,
                Modifier.graphicsLayer {
                    val p = if (full) 0f else back.value
                    translationX = size.width * p
                    scaleX = 1f - .08f * abs(p)
                    scaleY = scaleX
                    backEdge(p)
                }.background(colors.paper))
        }
    }
}

@Composable
private fun MapLayer(d: VenueDesk, model: JournalModel, city: Footprint?, panelIndex: Int,
                     back: State<Float>, enter: (String?) -> Unit, exit: () -> Unit, modifier: Modifier = Modifier) {
    val places = model.places
    val full = panelIndex == -1
    val rows = city?.keys?.mapNotNull { d.byKey[it] }.orEmpty()
    val found = remember(city?.name) { mutableStateMapOf<String, CinemaPoint>() }
    val status = remember(city?.name) { mutableStateMapOf<String, String>() }
    var retry by remember { mutableIntStateOf(0) }
    var reset by remember { mutableIntStateOf(0) }
    var center by remember(city?.name) { mutableStateOf<CinemaPoint?>(null) }
    val list = key(city?.name) { rememberLazyListState() }
    val scope = rememberCoroutineScope()
    val selected = rows.find { it.key == places.selected }
    fun point(v: Venue) = v.correction ?: found[v.key] ?: model.locator.cached(v.key)
    fun select(v: Venue) {
        places.selected = v.key
        reset++
        if (places.panel != 1) places.panel = 1
        scope.launch { list.animateScrollToItem(rows.indexOf(v)) }
    }
    LaunchedEffect(city, rows, retry) {
        if (city == null) return@LaunchedEffect
        if (city.anchor(d) == null) {
            try {
                center = model.locator.query(city.name, city = true)
                    .singleOrNull { it.name.removeSuffix("市").equals(city.name.removeSuffix("市"), true) }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { center = null }
        }
        for (v in rows) {
            if (point(v) != null) continue
            status[v.key] = "正在查找…"
            try {
                val hit = model.locator.resolve(v, city.center ?: center)
                if (hit != null) found[v.key] = hit else status[v.key] = "需要确认位置"
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                status[v.key] = "地点服务暂不可用"
            }
        }
    }
    val pins = if (city == null) d.cities.mapNotNull { c ->
        c.anchor(d)?.let { MapPin(c.name, c.name, c.visits, it) }
    } else rows.mapNotNull { v -> point(v)?.let { MapPin(v.key, v.chain.ifEmpty { v.name }, v.ids.size, it) } }
    val focus = selected?.let { point(it) } ?: city?.anchor(d) ?: center ?: rows.firstNotNullOfOrNull { point(it) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val top = topInset
        val bottom = bottomInset
        val panel = when (panelIndex) {
            0 -> 68.dp + bottom
            2 -> maxHeight - top - 80.dp
            else -> maxHeight * .46f
        }
        val mapHeight = maxHeight - when (panelIndex) {
            -1 -> 0.dp
            2 -> maxHeight * .46f
            else -> panel
        }
        // 底图延伸到系统栏，标记和地名留在可以点按的范围。
        val edges = WindowInsets.safeDrawing.asPaddingValues()
        val direction = LocalLayoutDirection.current
        val markerArea = with(LocalDensity.current) {
            Rect(edges.calculateLeftPadding(direction).toPx(), (top + 62.dp).toPx(),
                (maxWidth - edges.calculateRightPadding(direction)).toPx(),
                (mapHeight - if (full) bottom else 0.dp).toPx())
        }
        // 只平移全屏底图，不在拖动中反复调整地图尺寸，取消时保留缩放和平移。
        val mapInsets = if (full) Modifier.graphicsLayer {
            translationY = -(panel - bottom).toPx() * abs(back.value) / 2f
        } else Modifier.consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
        MapCanvas(pins, focus, selected?.key, Modifier.fillMaxWidth().height(mapHeight).then(mapInsets),
            streets = city != null, reset = reset, markerArea = markerArea) { pin ->
            if (city == null) enter(pin.key) else d.byKey[pin.key]?.let { select(it) }
        }
        Box(Modifier.fillMaxWidth().height(top + 16.dp).background(Brush.verticalGradient(
            listOf(colors.paper.copy(.76f), colors.paper.copy(0f)))))
        JournalBar(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            BarButton(BarSymbol.Back, if (city == null) "返回" else "全部城市", exit,
                Modifier.align(Alignment.CenterStart).testTag("mapBack"))
            if (city != null) Box(Modifier.align(Alignment.Center)
                .testTag("cityCaption").clickable { places.selected = null; reset++ }
                .frostedSurface(FrostKind.PaperTint, CircleShape)) {
                Text(city.name, Modifier.widthIn(max = 170.dp).padding(16.dp, 9.dp), fontSize = 15.sp,
                    color = colors.ink, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val symbol = if (full) BarSymbol.Collapse else BarSymbol.Expand
            val label = if (full) "退出全屏" else "全屏地图"
            val toggle = { places.panel = if (full) 1 else -1 }
            val end = Modifier.align(Alignment.CenterEnd)
            if (city == null) BarGroup(end) {
                BarButton(BarSymbol.Fit, "显示全部城市", { reset++ }, Modifier.testTag("fitMap"), grouped = true)
                BarButton(symbol, label, toggle, Modifier.testTag("fullMap"), grouped = true)
            } else BarButton(symbol, label, toggle, end.testTag("fullMap"))
        }
        val revealing by remember { derivedStateOf { back.value != 0f } }
        if (!full || revealing) Surface(Modifier.align(Alignment.BottomCenter).height(panel).fillMaxWidth()
            .offset { IntOffset(0, if (full) (panel.toPx() * (1f - abs(back.value))).roundToInt() else 0) },
            color = colors.paper, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), shadowElevation = 9.dp) {
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                var dy by remember { mutableFloatStateOf(0f) }
                Column(Modifier.fillMaxWidth().height(68.dp).testTag("mapPanel")
                    .pointerInput(places) {
                        detectVerticalDragGestures(onDragStart = { dy = 0f }, onDragEnd = {
                            if (abs(dy) > 18.dp.toPx()) places.panel = (places.panel + if (dy < 0) 1 else -1).coerceIn(0, 2)
                        }) { event, delta -> event.consume(); dy += delta }
                    }.clickable { places.panel = (places.panel + 1) % 3 }.padding(horizontal = 20.dp)) {
                    Box(Modifier.padding(top = 9.dp).align(Alignment.CenterHorizontally)
                        .size(39.dp, 5.dp).background(colors.muted.copy(.42f), CircleShape))
                    Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (city == null) "${d.cities.size} 座城市" else "${city.keys.size} 家影院",
                            Modifier.weight(1f), color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        if (city != null && rows.any { point(it) == null }) TextButton({ retry++ }, Modifier.testTag("retryPlaces")) {
                            Text("重试定位")
                        }
                        Text("${city?.visits ?: d.cities.sumOf { it.visits }} 场", fontSize = 15.sp, color = colors.ink)
                    }
                }
                if (panelIndex != 0) LazyColumn(Modifier.fillMaxWidth().testTag("mapList"), state = list,
                    contentPadding = PaddingValues(18.dp, 3.dp, 18.dp, 3.dp + bottom)) {
                    if (city == null) {
                        if (d.cities.isEmpty()) item {
                            Text("为影院填上所在城市，就能在地图上看到足迹。", Modifier.padding(vertical = 20.dp), color = colors.muted)
                        }
                        items(d.cities, key = { it.name }) { c ->
                            Row(Modifier.fillMaxWidth().testTag("map-${c.name}").clickable { enter(c.name) }
                                .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                JournalImage("action_pin", "", Modifier.background(colors.accent, CircleShape)
                                    .padding(4.dp).size(15.dp), colors.paper)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(c.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                    Text("${c.keys.size} 家影院" + if (c.anchor(d) == null) " · 待定位" else "",
                                        fontSize = 12.sp, color = colors.muted)
                                }
                                Text(c.visits.toString(), fontFamily = serif, fontSize = 25.sp)
                                Text("场", color = colors.muted, fontSize = 13.sp)
                                Chevron(colors.muted.copy(.65f))
                            }
                            HorizontalDivider(color = colors.line)
                        }
                        if (d.unassigned > 0) item { Text("另有 ${d.unassigned} 家影院没填城市", Modifier.padding(16.dp), color = colors.muted) }
                    } else {
                        items(rows, key = { it.key }) { v ->
                            val active = selected?.key == v.key
                            val p = point(v)
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(
                                if (active) colors.accent.copy(.1f) else Color.Transparent)
                                .testTag("mapVenue-${v.ids.first()}").clickable { select(v) }
                                .padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                VenueMark(v)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(v.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                    Text("${v.ids.size} 场 · " + when {
                                        v.correction != null -> "已校正"
                                        p != null -> "自动匹配"
                                        else -> status[v.key] ?: "等待定位"
                                    }, fontSize = 12.sp, color = if (active) colors.accent else colors.muted)
                                    if (active && p != null) Text(p.address.ifBlank { p.name }, fontSize = 12.sp, color = colors.muted)
                                }
                                TextButton({ model.cinema(v.key) }, Modifier.testTag("visit-${v.ids.first()}")) {
                                    Text("详情")
                                    Chevron(colors.accent, Modifier.padding(start = 5.dp).size(11.dp))
                                }
                            }
                            HorizontalDivider(color = colors.line)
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
    Text("地点搜索  Photon · © OpenStreetMap contributors", Modifier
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
    LaunchedEffect(request) {
        if (request == 0 && original != null) return@LaunchedEffect
        hint = "查找中…"
        options = emptyList()
        try {
            options = model.locator.query(query, city)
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
                .consumeWindowInsets(WindowInsets.navigationBars), streets = true,
            onTap = { choose(it, tapped = true) }) {}
        Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("点按地图落点，或输入 WGS‑84 坐标。轮廓图只显示大致位置。", color = colors.muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(lat, { lat = it }, Modifier.weight(1f).testTag("latitude"), label = { Text("纬度") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), singleLine = true)
                OutlinedTextField(lon, { lon = it }, Modifier.weight(1f).testTag("longitude"), label = { Text("经度") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), singleLine = true)
            }
            if (raw != null && raw != adjusted) {
                Row(Modifier.fillMaxWidth().testTag("gcj").clickable { source = !source }.heightIn(min = 42.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(source, null)
                    Text("坐标来自大陆地图（GCJ-02）", Modifier.padding(start = 9.dp), fontSize = 14.sp)
                }
                if (source && point != null) Text("将保存至 ${coordinate(point.latitude)}, ${coordinate(point.longitude)}", fontSize = 12.sp, color = colors.accent)
            }
            OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth().testTag("venueAddress"),
                label = { Text("地址（可选）") }, singleLine = true)
        }
        QueryField(query, "搜索影院或街道", "placeQuery", { query = it }, submit = { request++ })
        if (hint.isNotBlank()) Text(hint, Modifier.padding(18.dp, 10.dp), fontSize = 14.sp, color = colors.muted)
        for ((index, p) in options.withIndex()) {
            Column(Modifier.fillMaxWidth().testTag("pickPlace-$index").clickable { choose(p) }.padding(18.dp, 10.dp)) {
                Text(p.name, fontWeight = FontWeight.Bold)
                Text(p.address, color = colors.muted, fontSize = 13.sp)
            }
        }
        SourceLink()
    }
    Row(Modifier.navigationBarsPadding().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (v.correction != null) TextButton({ confirm = true }, Modifier.testTag("resetPlace")) { Text("恢复自动") }
        Button({ model.correctLocation(v, point) }, Modifier.weight(1f).testTag("savePlace").heightIn(min = 46.dp),
            enabled = !busy && point != null && point != v.correction) { Text("保存位置") }
    }
    if (confirm) JournalAlert(onDismissRequest = { confirm = false }, title = { Text("恢复自动匹配？") },
        text = { Text("将清除这家影院的手动校正，并同步到其他设备。") },
        confirmButton = { TextButton({ confirm = false; model.correctLocation(v, null) },
            Modifier.testTag("confirmReset")) { Text("恢复自动") } },
        dismissButton = { TextButton({ confirm = false }) { Text("取消") } })
}
