package app.yingjian.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*

private class Marker(val pin: MapPin, val origin: Offset, val bounds: Rect) {
    val members = mutableListOf(pin)
}

private fun placeMarkers(pins: List<MapPin>, selected: String?, area: Rect, size: IntSize,
                         density: Float, dimensions: Map<String, Size>, project: (CinemaPoint) -> Offset): List<Marker> {
    val placed = mutableListOf<Marker>()
    val visible = pins.sortedByDescending { it.key == selected }.mapNotNull { pin ->
        val p = project(pin.point)
        if (p.x in 0f..size.width.toFloat() && p.y in 0f..size.height.toFloat()) pin to p else null
    }
    val icon = Size(46 * density, 46 * density)
    for ((pin, origin) in visible) {
        val city = pin.key in dimensions
        val (w, h) = dimensions[pin.key] ?: icon
        if (area.width < w || area.height < h) continue
        fun box(x: Float, y: Float): Rect {
            val left = (x - w / 2).coerceIn(area.left, area.right - w)
            val top = (y - h / 2).coerceIn(area.top, area.bottom - h)
            return Rect(left, top, left + w, top + h)
        }
        val base = box(origin.x, origin.y)
        val neighbor = placed.firstOrNull { it.bounds.overlaps(base) }
        if (!city && neighbor == null) {
            placed += Marker(pin, origin, base)
            continue
        }
        // 城市名称给真实落点让位。影院按街区聚合，选中的分店始终独立显示。
        if (!city && pins.size > 2) {
            val nearby = if (neighbor?.pin?.key == selected) placed.firstOrNull {
                it.pin.key != selected && box(it.origin.x, it.origin.y).overlaps(base)
            } else neighbor
            if (nearby != null) {
                nearby.members += pin
                continue
            }
        }
        val dx = if (city) w / 2 + 10 * density else w + 2 * density
        val dy = if (city) h / 2 + 10 * density else h + 2 * density
        val (x, y) = origin
        val candidates = mutableListOf(box(x, y - dy), box(x, y + dy), box(x - dx, y), box(x + dx, y),
            box(x - dx, y - dy), box(x + dx, y - dy), box(x - dx, y + dy), box(x + dx, y + dy))
        if (city && neighbor != null) {
            candidates += box(neighbor.bounds.left - w / 2, y)
            candidates += box(neighbor.bounds.right + w / 2, y)
        }
        fun free(b: Rect) = placed.none { it.bounds.overlaps(b) }
        val bounds = candidates.firstOrNull { b ->
            val clear = b.inflate(4 * density)
            // 拖到边缘时，标签可以贴住自己的落点，避免翻到另一侧挤走相邻标签。
            free(b) && visible.none { (other, point) -> other.key != pin.key && clear.contains(point) }
        } ?: candidates.firstOrNull(::free)
        if (bounds != null) placed += Marker(pin, origin, bounds)
        else {
            val closest = placed.filter { it.pin.key != selected }.minByOrNull {
                (it.bounds.center - origin).getDistanceSquared()
            }
            closest?.members?.add(pin)
        }
    }
    return placed
}

@Composable
private fun citySizes(pins: List<MapPin>): Map<String, Size> {
    val density = LocalDensity.current
    val measure = rememberTextMeasurer()
    return remember(pins, density, measure) {
        with(density) {
            pins.filter { it.venue == null && it.count > 0 }.associate { pin ->
                val name = measure.measure(pin.label, TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)).size
                val count = measure.measure(pin.count.toString(), TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold)).size
                val badge = max(28.dp.toPx(), count.width + 10.dp.toPx())
                pin.key to Size(min(name.width.toFloat(), 110.dp.toPx()) + badge + 27.dp.toPx(),
                    max(42.dp.toPx(), name.height + 14.dp.toPx()))
            }
        }
    }
}

@Composable
private fun CityLabel(pin: MapPin) {
    Row(Modifier.fillMaxSize().padding(3.dp).shadow(4.dp, chipShape)
        .background(colors.surface, chipShape).padding(start = 4.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.defaultMinSize(minWidth = 28.dp, minHeight = 28.dp).background(if (colors.isCinema) colors.accent else hex("#9A440B"), chipShape)
            .padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
            Text(pin.count.toString(), color = Color.White, fontSize = 12.sp, lineHeight = 15.sp, letterSpacing = 0.sp,
                maxLines = 1, fontWeight = FontWeight.Bold)
        }
        Text(pin.label, fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.sp, color = colors.ink,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun MapMarkers(pins: List<MapPin>, selected: String?, area: Rect, size: IntSize,
                        project: (CinemaPoint) -> Offset, pick: (MapPin) -> Unit,
                        map: @Composable ((Offset) -> Boolean, List<Rect>) -> Unit) {
    val density = LocalDensity.current
    val sizes = citySizes(pins)
    val safe = area.copy(left = area.left + 6 * density.density, right = area.right - 6 * density.density)
    val markers = placeMarkers(pins, selected, safe, size, density.density, sizes, project)
    var expanded by remember { mutableStateOf<String?>(null) }
    fun open(marker: Marker) {
        if (marker.members.size > 1) expanded = marker.pin.key else pick(marker.pin)
    }
    fun markerAt(point: Offset) = markers.find { it.pin.count > 0 && it.bounds.contains(point) }
        ?: markers.minByOrNull { (it.origin - point).getDistanceSquared() }
            ?.takeIf { it.pin.count > 0 && (it.origin - point).getDistance() < 12 * density.density }
    val hit by rememberUpdatedState { point: Offset ->
        val marker = markerAt(point)
        if (marker != null) open(marker)
        marker != null
    }
    // 从气泡起手也能平移和缩放，只有按住聚合点后才接管手势。
    val slide = remember { MenuSlide() }
    val close = { expanded = null }
    Box(Modifier.fillMaxSize().menuPress(slide, close) { point ->
        val group = markerAt(point)?.takeIf { it.members.size > 1 }
        if (group != null) open(group)
        group != null
    }) {
        map({ hit(it) }, markers.map { it.bounds })
    }
    val accent = colors.accent
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        for (m in markers) if (m.origin != m.bounds.center) {
            drawLine(accent.copy(.75f), m.origin, m.bounds.center, 1.25.dp.toPx())
            drawCircle(Color.White, 3.5.dp.toPx(), m.origin)
            drawCircle(accent, 2.5.dp.toPx(), m.origin)
        }
    }
    for (marker in markers.asReversed()) key(marker.pin.key) {
        val pin = marker.pin
        val active = pin.key == selected
        val group = marker.members.size > 1
        val cinema = pin.venue
        val title = when {
            group -> "${marker.members.size} " + if (cinema != null) "家影院" else "座城市"
            pin.count == 0 -> "影院位置"
            else -> "${pin.label}，${pin.count} 场"
        }
        Column(Modifier.offset { IntOffset(marker.bounds.left.roundToInt(), marker.bounds.top.roundToInt()) }
            .size(with(density) { marker.bounds.width.toDp() }, with(density) { marker.bounds.height.toDp() })
            .testTag(if (group) "cluster-${pin.key}" else "pin-${pin.key}")
            .semantics(mergeDescendants = true) {
                contentDescription = title
                if (pin.count > 0) {
                    role = Role.Button
                    onClick { open(marker); true }
                }
            }, horizontalAlignment = Alignment.CenterHorizontally) {
            if (pin.key in sizes && !group) CityLabel(pin)
            else Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                if (cinema != null && !group) {
                    val shape = if (colors.isCinema) rowShape else RoundedCornerShape(12.dp)
                    Box(Modifier.size(if (active) 44.dp else 38.dp).shadow(4.dp, shape)
                        .background(Color.White, shape)
                        .border(if (active) 3.dp else 1.dp, if (active) accent else Color.Black.copy(.12f), shape),
                        contentAlignment = Alignment.Center) {
                        VenueMark(cinema, if (active) 34.dp else 30.dp)
                    }
                } else {
                    Box(Modifier.size(40.dp).shadow(4.dp, chipShape)
                        .background(if (group) hex("#354E48") else if (colors.isCinema) colors.accent else hex("#9A440B"), chipShape)
                        .border(2.dp, Color.White, chipShape).padding(6.dp), contentAlignment = Alignment.Center) {
                        if (pin.count == 0) Icon(Icons.Default.LocationOn, null, tint = Color.White)
                        else Text("${marker.members.size}${if (cinema != null) "家" else "城"}",
                            color = Color.White, fontWeight = FontWeight.Bold, letterSpacing = 0.sp,
                            lineHeight = 1.15.em, maxLines = 1,
                            autoSize = TextAutoSize.StepBased(8.sp / density.fontScale, 14.sp))
                    }
                }
            }
            if (group) JournalMenuPopup(expanded == pin.key, close, slide, Modifier.heightIn(max = 340.dp), marker.bounds) {
                for (member in marker.members) JournalMenuItem(
                    text = { Text(member.label, Modifier.padding(vertical = 8.dp), fontSize = 14.sp, lineHeight = 19.sp) },
                    onClick = { close(); pick(member) },
                    modifier = Modifier.testTag("pin-${member.key}"),
                    leadingIcon = member.venue?.let { { VenueMark(it, 30.dp) } },
                    trailingIcon = { Text("${member.count} 场", color = colors.muted, fontSize = 12.sp) })
            }
        }
    }
}
