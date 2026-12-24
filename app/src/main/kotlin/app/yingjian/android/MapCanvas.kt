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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.tile.TileOperation
import kotlin.math.*
import java.util.Locale

internal data class MapPin(val key: String, val label: String, val count: Int, val point: CinemaPoint)
private data class Placed(val pin: MapPin, val source: Offset, val position: Offset)

private const val world = 65536f
private fun CinemaPoint.project(): Offset {
    val y = asinh(tan(Math.toRadians(latitude.coerceIn(-85.051128, 85.051128)))) / PI
    return Offset(((longitude + 180) / 360 * world).toFloat(), ((1 - y) * world / 2).toFloat())
}

private fun Offset.geographic() = CinemaPoint(
    Math.toDegrees(atan(sinh(PI * (1 - 2 * y / world)))), x / world * 360.0 - 180
)

private data class Viewport(val center: Offset, val scale: Float)
private fun fit(points: List<CinemaPoint>, size: Size, density: Float, markerArea: Rect?): Viewport {
    if (points.isEmpty()) return Viewport(CinemaPoint(31.0, 107.0).project(), density * .027f)
    val projected = points.map { it.project() }
    val x0 = projected.minOf { it.x }
    val x1 = projected.maxOf { it.x }
    val y0 = projected.minOf { it.y }
    val y1 = projected.maxOf { it.y }
    val area = markerArea ?: Rect(Offset.Zero, size)
    val inner = Rect(area.left + 48 * density, area.top + 28 * density,
        area.right - 48 * density, area.bottom - 48 * density)
    val scale = min(inner.width / max(1f, x1 - x0), inner.height / max(1f, y1 - y0))
        .coerceIn(.003f * density, 2.5f * density)
    val midpoint = Offset((x0 + x1) / 2, (y0 + y1) / 2)
    val shift = if (markerArea == null) Offset.Zero else Offset(size.width / 2, size.height / 2) - inner.center
    return Viewport(midpoint + shift / scale, scale)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.grid(view: Viewport, dark: Boolean) {
    val mid = view.center.geographic()
    val step = 2.0.pow(round(log2(120.0 * density * 360 / (world * view.scale))))
    val km = cos(Math.toRadians(mid.latitude)) * 40075 / (world * view.scale)
    val ink = if (dark) hex("#ABC3B6") else hex("#63745D")
    val rule = if (dark) hex("#465C51") else hex("#D1DEC6")
    val font = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10 * density
        color = ink.toArgb()
    }
    val canvas = drawContext.canvas.nativeCanvas
    for (n in -12..12) {
        val lon = step * (round(mid.longitude / step) + n)
        val lat = step * (round(mid.latitude / step) + n)
        val pixel = center + (CinemaPoint(lat, lon).project() - view.center) * view.scale
        if (pixel.x in 0f..size.width) {
            drawLine(rule, Offset(pixel.x, 0f), Offset(pixel.x, size.height), density)
            canvas.drawText(String.format(Locale.ROOT, "%.2f°", lon), pixel.x + 4 * density, size.height - 28 * density, font)
        }
        if (pixel.y in 0f..size.height) {
            drawLine(rule, Offset(0f, pixel.y), Offset(size.width, pixel.y), density)
            canvas.drawText(String.format(Locale.ROOT, "%.2f°", lat), 5 * density, pixel.y - 4 * density, font)
        }
    }
    val scale = 2.0.pow(floor(log2(90 * density * km)))
    val start = Offset(12 * density, size.height - 44 * density)
    drawLine(ink, start, start + Offset((scale / km).toFloat(), 0f), density * 2)
    canvas.drawText("${scale.toInt()} km", start.x, start.y - 5 * density, font)
}

@Serializable
private data class Earth(val land: List<FloatArray>, val lakes: List<FloatArray>, val rivers: List<FloatArray>)
private data class Outlines(val land: Path, val lakes: Path, val rivers: Path)
private fun List<FloatArray>.outline(closed: Boolean) = Path().apply {
    for (line in this@outline) {
        moveTo(line[0], line[1])
        for (i in 2 until line.size step 2) lineTo(line[i], line[i + 1])
        if (closed) close()
    }
}

@Composable
private fun PaperMap(pins: List<MapPin>, focus: CinemaPoint?, selected: String?, reset: Int, markerArea: Rect?,
                     onTap: ((CinemaPoint) -> Unit)?, pick: (MapPin) -> Unit) {
    val assets = LocalContext.current.assets
    val drawing by produceState<Outlines?>(null) {
        value = withContext(Dispatchers.Default) {
            val raw = assets.open("maps/earth.json").bufferedReader().use { it.readText() }
            val earth = dataJson.decodeFromString<Earth>(raw)
            Outlines(earth.land.outline(true), earth.lakes.outline(true), earth.rivers.outline(false))
        }
    }
    val dark = colors.dark
    val water = if (dark) hex("#152737") else hex("#B9DAE9")
    val ground = if (colors.dark) hex("#374438") else hex("#E6ECD7")
    val edge = if (colors.dark) hex("#4D6354") else hex("#BBCDAA")
    val db = LocalDensity.current.density
    val tap by rememberUpdatedState(onTap)
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(water)) {
        val pixels = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val half = Offset(pixels.width / 2, pixels.height / 2)
        val coords = pins.map { it.point }
        var view by remember(coords, pixels, focus, reset, markerArea) {
            mutableStateOf(fit(focus?.let { listOf(it) } ?: coords, pixels, db, markerArea))
        }
        val path = drawing
        Canvas(Modifier.fillMaxSize().pointerInput(pixels, coords, focus, reset) {
            detectTransformGestures { centroid, pan, zoom, _ ->
                val old = view
                val scale = (old.scale * zoom).coerceIn(.004f * db, 6f * db)
                val c = old.center + (centroid - half) / old.scale - (centroid - half + pan) / scale
                view = Viewport(Offset(c.x.coerceIn(0f, world), c.y.coerceIn(0f, world)), scale)
            }
        }.pointerInput(pixels, coords, focus, reset) {
            detectTapGestures(onDoubleTap = {
                view = Viewport(view.center + (it - half) / view.scale, min(6f * db, view.scale * 2f))
            }, onTap = {
                val p = view.center + (it - half) / view.scale
                if (p.x in 0f..world && p.y in 0f..world) tap?.invoke(p.geographic())
            })
        }) {
            if (path != null) withTransform({
                translate(half.x - view.center.x * view.scale, half.y - view.center.y * view.scale)
                scale(view.scale, view.scale, Offset.Zero)
            }) {
                drawPath(path.land, ground)
                drawPath(path.land, edge, style = Stroke(.8f * db / view.scale))
                drawPath(path.lakes, water)
                drawPath(path.rivers, water, style = Stroke(.85f * db / view.scale))
            }
            if (view.scale / db >= .4f) grid(view, dark)
        }
        MapMarkers(pins, selected, markerArea, focus != null, 84.dp, { half + (it.project() - view.center) * view.scale }, pick)
        Text("Natural Earth", Modifier.align(Alignment.BottomEnd).windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(5.dp)
            .background(colors.surface.copy(.76f), CircleShape).padding(horizontal = 6.dp, vertical = 2.dp),
            color = colors.muted, fontSize = 10.sp)
    }
}

@Composable
private fun MapMarkers(pins: List<MapPin>, selected: String?, markerArea: Rect?, hasSwitch: Boolean,
                       creditWidth: Dp, project: (CinemaPoint) -> Offset, pick: (MapPin) -> Unit) {
    val density = LocalDensity.current.density
    val labelLine = 14.sp
    val labelHeight = with(LocalDensity.current) { labelLine.toPx() } + 4 * density
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val placed = ArrayList<Placed>()
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val area = markerArea ?: Rect(0f, 0f, width.toFloat(), height.toFloat())
        val left = area.left + 38 * density
        val right = area.right - 38 * density
        val top = area.top + 22 * density
        val bottom = area.bottom - 24 * density - labelHeight
        val rowHeight = 42 * density + labelHeight
        if (right < left || bottom < top) return@BoxWithConstraints
        // 右下角为底图署名预留一行，其他区域仍可贴近底边。
        val creditStart = area.right - (creditWidth.value + 38) * density
        fun anchor(point: Offset): Offset {
            val x = point.x.coerceIn(left, right)
            val limit = if (x > creditStart) bottom - 34 * density else bottom
            return Offset(x, point.y.coerceIn(top, max(top, limit)))
        }
        for (pin in pins.sortedByDescending { it.key == selected }) {
            val source = project(pin.point)
            if (source.x !in 0f..width.toFloat() || source.y !in 0f..height.toFloat()) continue
            val base = anchor(source)
            var result = base
            for (i in 0 until 96) {
                val r = density * sqrt(i.toFloat()) * 21f
                val candidate = anchor(base + Offset(cos(i * 2.4f), sin(i * 2.4f)) * r)
                if (hasSwitch && candidate.x > right - 94 * density && candidate.y < top + 52 * density) continue
                if (placed.none { abs(it.position.x - candidate.x) < 47 * density && abs(it.position.y - candidate.y) < rowHeight }) {
                    result = candidate
                    break
                }
            }
            placed.add(Placed(pin, source, result))
        }
        val accent = colors.accent
        Canvas(Modifier.fillMaxSize()) {
            for (p in placed) if (p.source != p.position) {
                drawLine(accent.copy(.7f), p.source, p.position, density * 1.25f)
                drawCircle(accent, density * 2.4f, p.source)
            }
        }
        for ((pin, _, position) in placed.asReversed()) key(pin.key) {
            val active = selected == pin.key
            Column(Modifier.offset { IntOffset((position.x - 38 * density).roundToInt(), (position.y - 20 * density).roundToInt()) }
                .width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(40.dp).testTag("pin-${pin.key}").shadow(4.dp, CircleShape)
                    .background(if (active) colors.amber else hex("#9A440B"), CircleShape)
                    .border(2.dp, Color.White, CircleShape).clickable(onClickLabel = pin.label) { pick(pin) },
                    contentAlignment = Alignment.Center) {
                    if (pin.count > 0) Text(pin.count.toString(), color = if (active) Color.Black else Color.White,
                        fontWeight = FontWeight.Bold, fontSize = if (pin.count > 99) 12.sp else 15.sp)
                    else Icon(Icons.Default.LocationOn, pin.label, tint = Color.Black)
                }
                if (pin.label.isNotEmpty()) Text(pin.label, Modifier.padding(top = 2.dp)
                    .background(colors.surface.copy(.90f), CircleShape).padding(horizontal = 5.dp, vertical = 1.dp),
                    fontSize = 11.sp, lineHeight = labelLine, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private const val osmStyle = """{"version":8,"sources":{"osm":{"type":"raster","tileSize":256,"maxzoom":19,
    "tiles":["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],"attribution":"© OpenStreetMap contributors"}},
    "layers":[{"id":"streets","type":"raster","source":"osm"}]}"""

@Composable
private fun StreetMap(pins: List<MapPin>, focus: CinemaPoint, selected: String?, reset: Int, markerArea: Rect?,
                      onTap: ((CinemaPoint) -> Unit)?, pick: (MapPin) -> Unit, failed: () -> Unit) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val tap by rememberUpdatedState(onTap)
    val onError by rememberUpdatedState(failed)
    val target = LatLng(focus.latitude, focus.longitude)
    val camera = CameraPosition.Builder().target(target).zoom(if (selected != null) 15.0 else 10.5).build()
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val view = remember {
        MapLibre.getInstance(ctx)
        HttpRequestUtil.setOkHttpClient(mapClient)
        MapView(ctx, MapLibreMapOptions.createFromAttributes(ctx).textureMode(true).setPrefetchZoomDelta(0)
            .camera(camera).minZoomPreference(2.0).maxZoomPreference(18.0)).apply {
            onCreate(null)
            addOnDidFailLoadingMapListener { onError() }
            addOnTileActionListener { op, _, _, _, _, _, _ ->
                if (op == TileOperation.Error) post { onError() }
            }
            getMapAsync { m ->
                m.uiSettings.apply {
                    isAttributionEnabled = false
                    isRotateGesturesEnabled = false
                    isTiltGesturesEnabled = false
                }
                m.setStyle(Style.Builder().fromJson(osmStyle))
                m.addOnMapClickListener { location ->
                    tap?.invoke(CinemaPoint(location.latitude, location.longitude))
                    tap != null
                }
                m.addOnCameraMoveListener { revision++ }
                map = m
            }
        }
    }
    DisposableEffect(view, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        }
    }
    LaunchedEffect(map, focus, selected, reset) { map?.cameraPosition = camera }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize().testTag("streetMap"))
        map?.let { m ->
            val project: (CinemaPoint) -> Offset = remember(m, revision) {
                { p -> m.projection.toScreenLocation(LatLng(p.latitude, p.longitude)).let { Offset(it.x, it.y) } }
            }
            MapMarkers(pins, selected, markerArea, true, 180.dp, project, pick)
        }
        val uri = LocalUriHandler.current
        Text("© OpenStreetMap contributors", Modifier.align(Alignment.BottomEnd).windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .background(Color.White.copy(.90f)).clickable { uri.openUri("https://www.openstreetmap.org/copyright") }
            .padding(horizontal = 6.dp, vertical = 4.dp), fontSize = 11.sp, color = Color.Black)
    }
}

@Composable
internal fun MapCanvas(pins: List<MapPin>, focus: CinemaPoint?, selected: String?,
                       modifier: Modifier, streets: Boolean, reset: Int = 0, markerArea: Rect? = null,
                       onTap: ((CinemaPoint) -> Unit)? = null, pick: (MapPin) -> Unit) {
    var street by rememberSaveable(streets) { mutableStateOf(streets) }
    var failed by remember { mutableStateOf(false) }
    Box(modifier.clipToBounds().testTag("mapCanvas")) {
        if (street && focus != null) StreetMap(pins, focus, selected, reset, markerArea, onTap, pick) {
            street = false; failed = true
        } else PaperMap(pins, focus, selected, reset, markerArea, onTap, pick)
        if (focus != null) {
            // 原生 MapView 的 TextureView 由独立 GL 线程渲染，不纳入 Compose 内容层取样，改用高对比着色底。
            Box(Modifier.align(Alignment.TopEnd).windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(8.dp)
                .shadow(2.dp, CircleShape)
                .frostedSurface(FrostKind.PaperTint, CircleShape, forceTintOnly = true)
                .testTag("switchMap").clickable {
                    street = !street; failed = false
                }) {
                Text(when { street -> "轮廓图"; failed -> "重试街道图"; else -> "街道图" },
                    Modifier.padding(13.dp, 10.dp), fontSize = 13.sp, color = colors.accent)
            }
            if (failed) Text("街道图暂不可用", Modifier.align(Alignment.BottomStart).windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(6.dp)
                .background(colors.surface.copy(.94f), CircleShape).padding(7.dp, 3.dp), fontSize = 12.sp)
        }
    }
}
