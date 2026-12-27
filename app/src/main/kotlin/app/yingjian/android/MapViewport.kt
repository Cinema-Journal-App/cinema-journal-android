package app.yingjian.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.*

internal data class MapPin(val key: String, val label: String, val count: Int, val point: CinemaPoint,
                           val venue: Venue? = null)

// earth.json 的世界宽度为 65536，MapLibre 的 0 级世界宽度为 512 dp。
internal const val world = 65536f

internal fun CinemaPoint.project(): Offset {
    val y = asinh(tan(Math.toRadians(latitude.coerceIn(-85.051128, 85.051128)))) / PI
    return Offset(((longitude + 180) / 360 * world).toFloat(), ((1 - y) * world / 2).toFloat())
}

internal fun Offset.geographic() = CinemaPoint(
    Math.toDegrees(atan(sinh(PI * (1 - 2 * y / world)))), x / world * 360.0 - 180
)

internal data class MapViewport(val target: CinemaPoint, val zoom: Double) {
    fun scale(density: Float) = (density * 512 * 2.0.pow(zoom) / world).toFloat()
}

internal class MapCamera {
    // 手势接管后，定位结果只更新标记。点击「显示全部」再按所有坐标取景。
    var manual by mutableStateOf<MapViewport?>(null)
}

internal fun fitMap(points: List<CinemaPoint>, center: CinemaPoint?, area: Rect, density: Float,
                    selected: CinemaPoint?): MapViewport {
    if (selected != null) return MapViewport(selected, 15.0)
    if (points.isEmpty()) return if (center != null) MapViewport(center, 10.5)
        else MapViewport(CinemaPoint(31.0, 107.0), 2.0)
    val projected = points.map { it.project() }
    val x0 = projected.minOf { it.x }
    val x1 = projected.maxOf { it.x }
    val y0 = projected.minOf { it.y }
    val y1 = projected.maxOf { it.y }
    val bounds = if (center == null) 116f else 76f
    val width = max(area.width / density - bounds, area.width / density * .45f)
    val height = max(area.height / density - bounds, area.height / density * .32f)
    val scale = min(width / max(1f, x1 - x0), height / max(1f, y1 - y0))
    val zoom = log2(scale * world / 512.0).coerceIn(0.0, if (center == null) 5.0 else 12.5)
    return MapViewport(Offset((x0 + x1) / 2, (y0 + y1) / 2).geographic(), zoom)
}
