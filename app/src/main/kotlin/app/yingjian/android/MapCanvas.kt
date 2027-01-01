package app.yingjian.android

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.tile.TileOperation
import kotlin.math.*
import java.util.Locale

private fun DrawScope.grid(view: MapViewport, area: Rect, dark: Boolean) {
    val mid = view.target
    val scale = view.scale(density)
    val step = 2.0.pow(round(log2(120.0 * density * 360 / (world * scale))))
    val km = cos(Math.toRadians(mid.latitude)) * 40075 / (world * scale)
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
        val pixel = area.center + (CinemaPoint(lat, lon).project() - mid.project()) * scale
        if (pixel.x in 0f..size.width) {
            drawLine(rule, Offset(pixel.x, 0f), Offset(pixel.x, size.height), density)
            if (pixel.x > area.left + 115 * density && pixel.x < area.right - 47 * density)
                canvas.drawText(String.format(Locale.ROOT, "%.3f°", lon), pixel.x + 4 * density, area.bottom - 4 * density, font)
        }
        if (pixel.y in 0f..area.bottom) {
            drawLine(rule, Offset(0f, pixel.y), Offset(size.width, pixel.y), density)
            if (pixel.y in (area.top + 14 * density)..(area.bottom - 28 * density))
                canvas.drawText(String.format(Locale.ROOT, "%.3f°", lat), area.left + 5 * density, pixel.y - 4 * density, font)
        }
    }
    val length = 2.0.pow(floor(log2(90 * density * km)))
    val start = Offset(area.left + 12 * density, area.bottom - 10 * density)
    drawLine(ink, start, start + Offset((length / km).toFloat(), 0f), density * 2)
    canvas.drawText(if (length >= 1) "${length.toInt()} km" else "${(length * 1000).roundToInt()} m", start.x, start.y - 5 * density, font)
}

@Serializable
private data class Earth(val land: List<FloatArray>, val lakes: List<FloatArray>, val rivers: List<FloatArray>)
@Serializable
private data class PlaceLabel(val name: String, val x: Float, val y: Float, val zoom: Float)
private data class Outlines(val land: Path, val lakes: Path, val rivers: Path, val labels: List<PlaceLabel>)
private var outlines: Outlines? = null

private fun DrawScope.placeNames(labels: List<PlaceLabel>, view: MapViewport, area: Rect,
                                pins: List<MapPin>, occupied: List<Rect>, dark: Boolean) {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = if (dark) 0xffafc2b0.toInt() else 0xff697e6c.toInt()
        textSize = 10.5.dp.toPx()
    }
    val mid = view.target.project()
    val scale = view.scale(density)
    val boxes = occupied.mapTo(mutableListOf()) { it.inflate(4 * density) }
    val canvas = drawContext.canvas.nativeCanvas
    for (label in labels) {
        if (label.zoom > view.zoom + 1.75) break
        val p = area.center + (Offset(label.x, label.y) - mid) * scale
        if (!area.contains(p) || pins.any { it.label.removeSuffix("市") == label.name }) continue
        val width = paint.measureText(label.name)
        val x = if (p.x + width + 12 * density < area.right) p.x + 5 * density else p.x - width - 5 * density
        val b = Rect(minOf(p.x, x) - 5 * density, p.y - 9 * density,
            maxOf(p.x, x + width) + 5 * density, p.y + 9 * density)
        if (!area.contains(b.topLeft) || !area.contains(b.bottomRight) || boxes.any { it.overlaps(b) }) continue
        canvas.drawCircle(p.x, p.y, 1.8f * density, paint)
        canvas.drawText(label.name, x, p.y + 3.8f * density, paint)
        boxes += b.inflate(14 * density)
    }
}

private fun List<FloatArray>.outline(closed: Boolean) = Path().apply {
    for (line in this@outline) {
        moveTo(line[0], line[1])
        for (i in 2 until line.size step 2) lineTo(line[i], line[i + 1])
        if (closed) close()
    }
}

@Composable
private fun PaperMap(pins: List<MapPin>, selected: String?, area: Rect, pixels: IntSize,
                     camera: MapCamera, viewport: MapViewport, onTap: ((CinemaPoint) -> Unit)?, pick: (MapPin) -> Unit) {
    val assets = LocalContext.current.assets
    val drawing by produceState(outlines) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.Default) {
            val raw = assets.open("maps/earth.json").bufferedReader().use { it.readText() }
            val earth = dataJson.decodeFromString<Earth>(raw)
            val labels = assets.open("maps/labels.json").bufferedReader().use { it.readText() }
            Outlines(earth.land.outline(true), earth.lakes.outline(true), earth.rivers.outline(false),
                dataJson.decodeFromString(labels))
        }
        outlines = value
    }
    val dark = colors.dark
    val water = if (dark) hex("#152737") else hex("#B9DAE9")
    val ground = if (dark) hex("#374438") else hex("#E6ECD7")
    val edge = if (dark) hex("#4D6354") else hex("#BBCDAA")
    val db = LocalDensity.current.density
    val tap by rememberUpdatedState(onTap)
    val current by rememberUpdatedState(viewport)
    val center = area.center
    fun move(centroid: Offset, pan: Offset, zoom: Float) {
        val old = camera.manual ?: current
        val next = old.copy(zoom = (old.zoom + log2(zoom.toDouble())).coerceIn(0.0, 15.0))
        val c = old.target.project() + (centroid - center) / old.scale(db) - (centroid - center + pan) / next.scale(db)
        camera.manual = next.copy(target = Offset(c.x.coerceIn(0f, world), c.y.coerceIn(0f, world)).geographic())
    }
    val target = viewport.target.project()
    val scale = viewport.scale(db)
    val path = drawing
    MapMarkers(pins, selected, area, pixels, { center + (it.project() - target) * scale }, pick) { hit, occupied ->
        Canvas(Modifier.fillMaxSize().background(if (path == null) colors.paper else water).pointerInput(area, camera) {
            detectTransformGestures { centroid, pan, zoom, _ -> move(centroid, pan, zoom) }
        }.pointerInput(area, camera) {
            detectTapGestures(onDoubleTap = { move(it, Offset.Zero, 2f) }, onTap = {
                if (hit(it)) return@detectTapGestures
                val p = current.target.project() + (it - center) / current.scale(db)
                if (p.x in 0f..world && p.y in 0f..world) tap?.invoke(p.geographic())
            })
        }) {
            if (path != null) withTransform({
                translate(center.x - target.x * scale, center.y - target.y * scale)
                scale(scale, scale, Offset.Zero)
            }) {
                drawPath(path.land, ground)
                drawPath(path.land, edge, style = Stroke(.8f * db / scale))
                drawPath(path.lakes, water)
                drawPath(path.rivers, water, style = Stroke(.85f * db / scale))
            }
            if (viewport.zoom >= 8.0) grid(viewport, area, dark)
            else if (path != null) placeNames(path.labels, viewport, area, pins, occupied, dark)
        }
    }
}

private fun osmStyle(dark: Boolean) = """{"version":8,"sources":{"osm":{"type":"raster","tileSize":256,"maxzoom":19,
    "tiles":["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],"attribution":"© OpenStreetMap contributors"}},
    "layers":[{"id":"paper","type":"background","paint":{"background-color":"${if (dark) "#182329" else "#F3EEE5"}"}},
    {"id":"streets","type":"raster","source":"osm","paint":{"raster-saturation":${if (dark) -0.8 else -0.6},
    "raster-brightness-min":${if (dark) 0.94 else 0},"raster-brightness-max":${if (dark) 0.07 else 1},
    "raster-contrast":-0.08,"raster-opacity":0.78}}]}"""

@Composable
private fun StreetMap(pins: List<MapPin>, selected: String?, area: Rect, pixels: IntSize,
                      camera: MapCamera, viewport: MapViewport, onTap: ((CinemaPoint) -> Unit)?,
                      pick: (MapPin) -> Unit, failed: () -> Unit) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val tap by rememberUpdatedState(onTap)
    val onError by rememberUpdatedState(failed)
    val currentCamera by rememberUpdatedState(camera)
    val reduced = LocalReducedMotion.current
    val dark = colors.dark
    val paper = colors.paper.toArgb()
    val position = remember(viewport, area, pixels) {
        CameraPosition.Builder().target(LatLng(viewport.target.latitude, viewport.target.longitude))
            .zoom(viewport.zoom).padding(area.left.toDouble(), area.top.toDouble(),
                (pixels.width - area.right).toDouble(), (pixels.height - area.bottom).toDouble()).build()
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var tileError by remember { mutableStateOf(false) }
    var hasTiles by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    val view = remember {
        MapLibre.getInstance(ctx)
        HttpRequestUtil.setOkHttpClient(mapClient)
        MapView(ctx, MapLibreMapOptions.createFromAttributes(ctx).textureMode(true).setPrefetchZoomDelta(0)
            .foregroundLoadColor(paper)
            .logoEnabled(false).attributionEnabled(false).rotateGesturesEnabled(false).tiltGesturesEnabled(false)
            .camera(position).minZoomPreference(0.0).maxZoomPreference(18.0)).apply {
            onCreate(null)
            addOnDidFailLoadingMapListener { post { onError() } }
            addOnTileActionListener { op, _, _, _, _, _, _ ->
                when (op) {
                    TileOperation.Error -> post { tileError = true }
                    TileOperation.LoadFromNetwork, TileOperation.LoadFromCache -> post { hasTiles = true }
                    else -> Unit
                }
            }
            getMapAsync { m ->
                m.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) moving = true
                }
                m.addOnCameraMoveListener { revision++ }
                m.addOnCameraIdleListener {
                    if (moving) {
                        val actual = m.cameraPosition
                        actual.target?.let { currentCamera.manual = MapViewport(CinemaPoint(it.latitude, it.longitude), actual.zoom) }
                        moving = false
                    }
                    revision++
                }
                map = m
            }
        }
    }
    // 断网时 MapLibre 可能只等待连接。留出读取缓存的时间，已有街道时保留可见瓦片。
    LaunchedEffect(map, tileError, hasTiles) {
        if (map == null || hasTiles) return@LaunchedEffect
        delay(if (tileError || !MapLibre.isConnected()) 900L else mapClient.callTimeoutMillis.toLong())
        onError()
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
    LaunchedEffect(map, dark) { map?.setStyle(Style.Builder().fromJson(osmStyle(dark))) }
    var previousSize by remember { mutableStateOf<IntSize?>(null) }
    LaunchedEffect(map, position) {
        val m = map ?: return@LaunchedEffect
        val resize = previousSize != pixels
        previousSize = pixels
        if (moving || (!resize && camera.manual != null)) return@LaunchedEffect
        if (resize || reduced || onTap != null) m.cameraPosition = position
        else m.easeCamera(CameraUpdateFactory.newCameraPosition(position), 320)
    }
    val m = map
    val project: (CinemaPoint) -> Offset = remember(m, revision) {
        { p -> m?.projection?.toScreenLocation(LatLng(p.latitude, p.longitude))?.let { Offset(it.x, it.y) }
            ?: Offset.Unspecified }
    }
    MapMarkers(if (m == null) emptyList() else pins, selected, area, pixels, project, pick) { hit, _ ->
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize().testTag("streetMap"))
        DisposableEffect(m) {
            val click = MapLibreMap.OnMapClickListener { location ->
                val point = CinemaPoint(location.latitude, location.longitude)
                if (hit(project(point))) true else {
                    tap?.invoke(point)
                    tap != null
                }
            }
            m?.addOnMapClickListener(click)
            onDispose { m?.removeOnMapClickListener(click) }
        }
    }
}

@Composable
internal fun MapCanvas(pins: List<MapPin>, focus: CinemaPoint?, selected: String?, modifier: Modifier,
                       streets: Boolean, camera: MapCamera = remember { MapCamera() },
                       insets: PaddingValues = PaddingValues(), backdrop: HazeState = rememberHazeState(),
                       onTap: ((CinemaPoint) -> Unit)? = null, pick: (MapPin) -> Unit) {
    var street by rememberSaveable(streets) { mutableStateOf(streets) }
    var failed by remember { mutableStateOf(false) }
    val canSwitch = streets && (focus != null || pins.isNotEmpty())
    val online = canSwitch && street
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    val footer = if (canSwitch) 46.dp else 32.dp
    BoxWithConstraints(modifier.clipToBounds().testTag("mapCanvas")) {
        val pixels = IntSize(constraints.maxWidth, constraints.maxHeight)
        val area = with(density) {
            Rect(insets.calculateLeftPadding(dir).toPx(), insets.calculateTopPadding().toPx(),
                pixels.width - insets.calculateRightPadding(dir).toPx(),
                pixels.height - (insets.calculateBottomPadding() + footer).toPx())
        }
        val active = pins.firstOrNull { it.key == selected }?.point
        val fit = remember(pins, focus, active, area) {
            fitMap(pins.map { it.point }, focus, area, density.density, active)
        }
        val viewport = camera.manual ?: fit
        Box(Modifier.fillMaxSize().hazeSource(backdrop).cinemaCanvas()) {
            if (online) StreetMap(pins, selected, area, pixels, camera, viewport, onTap, pick) {
                street = false
                failed = true
            } else PaperMap(pins, selected, area, pixels, camera, viewport, onTap, pick)
        }
        val uri = LocalUriHandler.current
        val credit = if (maxWidth < 310.dp * density.fontScale) "© OpenStreetMap" else "© OpenStreetMap contributors"
        Row(Modifier.align(Alignment.BottomCenter).padding(insets).fillMaxWidth().height(footer)
            .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (canSwitch) CompositionLocalProvider(LocalContentBackdrop provides backdrop) {
                val action = when { online -> "轮廓图"; failed -> "重试街道图"; else -> "街道图" }
                val interaction = remember { MutableInteractionSource() }
                Box(Modifier.fillMaxHeight().testTag("switchMap").clickable(interaction, indication = null, onClickLabel = "切换到$action") {
                    street = !street
                    failed = false
                }, contentAlignment = Alignment.Center) {
                    Text(action, Modifier.then(if (colors.isCinema) Modifier.cinemaKey(false)
                        else Modifier.shadow(2.dp, CircleShape).frostedSurface(FrostKind.Toolbar, CircleShape))
                        .indication(interaction, ripple(bounded = false))
                        .padding(horizontal = 13.dp, vertical = 7.dp), fontSize = 13.sp, lineHeight = 17.sp, color = colors.ink,
                        fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            Text(if (online) credit else "Natural Earth",
                Modifier.clip(chipShape).background(colors.surface.copy(.9f)).testTag("mapCredit")
                    .then(if (online) Modifier.clickable { uri.openUri("https://www.openstreetmap.org/copyright") } else Modifier)
                    .padding(horizontal = 7.dp, vertical = 3.dp), fontSize = 10.sp, lineHeight = 13.sp,
                letterSpacing = 0.sp, color = colors.ink, maxLines = 2)
        }
    }
}
