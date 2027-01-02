package app.yingjian.android

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.view.WindowManager
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil

internal data class PickupBox(
    val left: Int, val top: Int, val right: Int, val bottom: Int,
    val twoD: Boolean, val displayText: String? = null
) {
    val width get() = (right - left).coerceAtLeast(0)
    val height get() = (bottom - top).coerceAtLeast(0)
    val area get() = width.toLong() * height.toLong()
}

internal data class PickupReady(val film: Film, val codes: List<PickupBox>)

internal val twoDFormats = setOf(
    Barcode.FORMAT_QR_CODE,
    Barcode.FORMAT_AZTEC,
    Barcode.FORMAT_DATA_MATRIX,
    Barcode.FORMAT_PDF417
)

internal val oneDFormats = setOf(
    Barcode.FORMAT_CODE_128,
    Barcode.FORMAT_CODE_39,
    Barcode.FORMAT_CODE_93,
    Barcode.FORMAT_CODABAR,
    Barcode.FORMAT_ITF,
    Barcode.FORMAT_EAN_13,
    Barcode.FORMAT_EAN_8,
    Barcode.FORMAT_UPC_A,
    Barcode.FORMAT_UPC_E
)

// 仅在解码内容像人类可读的纯取票码时回显文字，避免把长链接或加密载荷直接印出来。
internal fun readablePickupText(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.length !in 4..24) return null
    if (trimmed.contains("://") || trimmed.startsWith("http", true)) return null
    if (!trimmed.all { it.isLetterOrDigit() || it == '-' || it == ' ' }) return null
    return trimmed
}

internal fun rankPickupCodes(candidates: List<PickupBox>, imageWidth: Int, imageHeight: Int): List<PickupBox> {
    val minSide = minOf(32, minOf(imageWidth, imageHeight) / 8).coerceAtLeast(12)
    val valid = candidates.mapNotNull { box ->
        val l = box.left.coerceIn(0, imageWidth)
        val t = box.top.coerceIn(0, imageHeight)
        val r = box.right.coerceIn(0, imageWidth)
        val b = box.bottom.coerceIn(0, imageHeight)
        val clamped = box.copy(left = l, top = t, right = r, bottom = b)
        if (clamped.width >= minSide && clamped.height >= minSide) clamped else null
    }
    if (valid.isEmpty()) return emptyList()
    // 优先展示二维码等二维取票码；同类型下把尺寸更大的主取票码排在最前（过滤页脚极小推广码时也能保持主码优先）。
    val primary = valid.filter { it.twoD }.ifEmpty { valid }
    val biggest = primary.maxOf { it.area }
    val kept = primary.filter { it.area * 5 >= biggest }
    return kept.sortedWith(compareByDescending<PickupBox> { it.area }.thenBy { it.top }.thenBy { it.left })
}

internal fun detectPickupCodes(bitmap: Bitmap): List<PickupBox> = BarcodeScanning.getClient().use { scanner ->
    val found = Tasks.await(scanner.process(InputImage.fromBitmap(bitmap, 0)))
    val candidates = found.mapNotNull { barcode ->
        val box = barcode.boundingBox ?: return@mapNotNull null
        val format = barcode.format
        val isTwoD = format in twoDFormats
        if (!isTwoD && format !in oneDFormats) return@mapNotNull null
        PickupBox(box.left, box.top, box.right, box.bottom, isTwoD, readablePickupText(barcode.rawValue))
    }
    rankPickupCodes(candidates, bitmap.width, bitmap.height)
}

internal fun cropPickupCode(source: Bitmap, box: PickupBox): Bitmap {
    val pad = ceil(maxOf(box.width, box.height) * .06f).toInt().coerceAtLeast(4)
    val l = (box.left - pad).coerceIn(0, source.width - 1)
    val t = (box.top - pad).coerceIn(0, source.height - 1)
    val r = (box.right + pad).coerceIn(l + 1, source.width)
    val b = (box.bottom + pad).coerceIn(t + 1, source.height)
    return Bitmap.createBitmap(source, l, t, r - l, b - t)
}

internal fun TicketPhotos.pickupCodes(
    id: String, detect: (Bitmap) -> List<PickupBox> = ::detectPickupCodes
): List<PickupBox> {
    if (id.isEmpty()) return emptyList()
    val photo = file(id)
    if (!photo.isFile) return emptyList()
    val length = photo.length()
    val modified = photo.lastModified()
    val cache = pickupCache(id)
    if (cache.isFile) {
        runCatching {
            val json = JSONObject(cache.readText())
            if (json.optLong("length") == length && json.optLong("modified") == modified) {
                val array = json.optJSONArray("codes") ?: JSONArray()
                return List(array.length()) { i ->
                    val item = array.getJSONObject(i)
                    PickupBox(
                        item.getInt("l"), item.getInt("t"), item.getInt("r"), item.getInt("b"),
                        item.optBoolean("twoD", true),
                        item.optString("text", "").takeIf { it.isNotEmpty() }
                    )
                }
            }
        }
    }
    val bitmap = BitmapFactory.decodeFile(photo.path) ?: return emptyList()
    val detected = try {
        runCatching { detect(bitmap) }.getOrDefault(emptyList())
    } finally {
        bitmap.recycle()
    }
    runCatching {
        val array = JSONArray()
        for (item in detected) {
            array.put(JSONObject().put("l", item.left).put("t", item.top).put("r", item.right).put("b", item.bottom)
                .put("twoD", item.twoD).put("text", item.displayText.orEmpty()))
        }
        val payload = JSONObject().put("length", length).put("modified", modified).put("codes", array).toString()
        cache.writeText(payload)
    }
    return detected
}

// 仅扫描待看且本机有原图留档的场次，按观影日期由近到远排序。
internal fun upcomingPickupFilms(
    films: List<Film>, photos: TicketPhotos, detect: (Bitmap) -> List<PickupBox> = ::detectPickupCodes
): List<PickupReady> {
    val upcoming = films.filter { it.upcoming }
        .sortedWith(compareBy<Film>({ it.record.date }, { it.ordinal }))
    if (upcoming.isEmpty()) return emptyList()
    return upcoming.mapNotNull { film ->
        val codes = photos.pickupCodes(film.id, detect)
        if (codes.isEmpty()) null else PickupReady(film, codes)
    }
}

@Composable
internal fun rememberUpcomingPickups(
    films: List<Film>, photos: TicketPhotos, revision: Int = 0
): List<PickupReady> {
    val upcoming = remember(films) { films.filter { it.upcoming } }
    val ready by produceState(emptyList<PickupReady>(), upcoming, photos, revision) {
        value = if (upcoming.isEmpty()) emptyList()
            else withContext(Dispatchers.IO) { upcomingPickupFilms(upcoming, photos) }
    }
    return ready
}

@Composable
internal fun rememberFilmPickupCodes(
    film: Film, photos: TicketPhotos, revision: Int
): List<PickupBox> {
    if (!film.upcoming) return emptyList()
    val codes by produceState(emptyList<PickupBox>(), film.id, film.upcoming, photos, revision) {
        value = withContext(Dispatchers.IO) { photos.pickupCodes(film.id) }
    }
    return codes
}

@Composable
internal fun QrGlyph(modifier: Modifier = Modifier, color: Color = colors.ink) {
    Canvas(modifier.size(20.dp)) {
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(1.9f)
            // 三个定位角框
            for ((x, y) in listOf(3f to 3f, 14f to 3f, 3f to 14f)) {
                drawRoundRect(color, Offset(x, y), Size(7f, 7f), CornerRadius(1.2f), style = stroke)
                drawRect(color, Offset(x + 2.3f, y + 2.3f), Size(2.4f, 2.4f))
            }
            // 右下码点
            drawRect(color, Offset(14f, 14f), Size(2.5f, 2.5f))
            drawRect(color, Offset(18.5f, 14f), Size(2.5f, 2.5f))
            drawRect(color, Offset(14f, 18.5f), Size(2.5f, 2.5f))
            drawRect(color, Offset(18.5f, 18.5f), Size(2.5f, 2.5f))
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// 亮码期间临时将窗口亮度拉到最高并保持常亮，退出后恢复原设置。
@Composable
private fun BoostPickupBrightness() {
    val view = LocalView.current
    val activity = LocalContext.current.findActivity()
    DisposableEffect(view, activity) {
        val windows = listOfNotNull((view.parent as? DialogWindowProvider)?.window, activity?.window).distinct()
        val saved = windows.map { window ->
            val attrs = window.attributes
            val prevBrightness = attrs.screenBrightness
            val prevKeepOn = (attrs.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
            attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
            window.attributes = attrs
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            Triple(window, prevBrightness, prevKeepOn)
        }
        onDispose {
            for ((window, prevBrightness, prevKeepOn) in saved) {
                val attrs = window.attributes
                attrs.screenBrightness = prevBrightness
                window.attributes = attrs
                if (!prevKeepOn) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
}

private fun Film.pickupPlaceSummary(): String =
    listOf(record.cinema, record.hall, record.seat)
        .filter { it.isNotBlank() && it != "?" && it != "？" }
        .joinToString(" · ")

@Composable
internal fun HomePickupBanner(
    pickups: List<PickupReady>, wide: Boolean, narrow: Boolean,
    onOpenPickup: (PickupReady) -> Unit
) {
    if (pickups.isEmpty()) return
    val primary = pickups.first()
    val shape = RoundedCornerShape(if (wide) 20.dp else 18.dp)
    val horizontal = if (narrow) 10.dp else 16.dp
    Column(Modifier.fillMaxWidth().padding(horizontal = horizontal).padding(top = 6.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val interaction = remember { MutableInteractionSource() }
        Row(Modifier.fillMaxWidth().clip(shape).background(colors.surface)
            .border(1.dp, colors.accent.copy(.34f), shape)
            .clickable(interaction, indication = ripple(color = colors.accent), onClickLabel = "出示取票码") {
                onOpenPickup(primary)
            }
            .padding(horizontal = if (narrow) 12.dp else 14.dp, vertical = if (narrow) 10.dp else 12.dp)
            .testTag("homePickup"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(if (narrow) 36.dp else 42.dp).clip(RoundedCornerShape(12.dp))
                .background(colors.accent.copy(if (colors.dark) .18f else .12f)),
                contentAlignment = Alignment.Center) {
                QrGlyph(Modifier.size(if (narrow) 20.dp else 22.dp), colors.accent)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val badge = listOfNotNull("待看取票", primary.film.relativeDate).joinToString(" · ")
                Text(badge, color = colors.accent, fontSize = 11.sp, lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(primary.film.record.title, color = colors.ink, fontSize = if (narrow) 14.sp else 15.sp,
                    lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val place = primary.film.pickupPlaceSummary().ifBlank { primary.film.fullDate }
                Text(place, color = colors.muted, fontSize = 12.sp, lineHeight = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.clip(CircleShape).background(colors.accent)
                .padding(horizontal = if (narrow) 10.dp else 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("亮码", color = if (colors.dark) colors.paper else Color.White,
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        if (pickups.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (item in pickups.drop(1)) {
                    val label = listOfNotNull(item.film.record.title, item.film.relativeDate).joinToString(" · ")
                    Row(Modifier.clip(CircleShape).background(colors.surface)
                        .border(.8.dp, colors.line, CircleShape)
                        .clickable(onClickLabel = "出示${item.film.record.title}取票码") { onOpenPickup(item) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("homePickup-${item.film.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        QrGlyph(Modifier.size(13.dp), colors.accent)
                        Text(label, color = colors.ink, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DetailPickupCard(
    film: Film, photos: TicketPhotos, revision: Int, codes: List<PickupBox>
) {
    if (!film.upcoming || codes.isEmpty()) return
    var show by remember(film.id) { mutableStateOf(false) }
    val shape = RoundedCornerShape(colors.card)
    Row(Modifier.padding(bottom = 16.dp).fillMaxWidth().clip(shape)
        .background(colors.accent.copy(if (colors.dark) .16f else .10f))
        .border(1.dp, colors.accent.copy(.38f), shape)
        .clickable(onClickLabel = "出示取票码") { show = true }
        .padding(horizontal = 14.dp, vertical = 12.dp)
        .testTag("detailPickup"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(colors.accent),
            contentAlignment = Alignment.Center) {
            QrGlyph(Modifier.size(21.dp), if (colors.dark) colors.paper else Color.White)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("出示取票码", color = colors.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            val subtitle = if (codes.size > 1) "已识别 ${codes.size} 个取票码 · 点击自动高亮屏幕"
                else "已识别取票二维码 · 点击自动高亮屏幕"
            Text(subtitle, color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Chevron(colors.accent, Modifier.size(12.dp))
    }
    if (show) {
        PickupDialog(
            pickups = listOf(PickupReady(film, codes)),
            initialId = film.id,
            photos = photos,
            revision = revision,
            compact = false,
            onDismiss = { show = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PickupDialog(
    pickups: List<PickupReady>,
    initialId: String,
    photos: TicketPhotos,
    revision: Int = 0,
    compact: Boolean = false,
    onDetail: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    if (pickups.isEmpty()) return
    var filmIndex by remember(pickups, initialId) {
        mutableIntStateOf(pickups.indexOfFirst { it.film.id == initialId }.coerceAtLeast(0))
    }
    val current = pickups[filmIndex.coerceIn(pickups.indices)]
    var codeIndex by remember(current.film.id) { mutableIntStateOf(0) }
    var showOriginal by remember(current.film.id) { mutableStateOf(false) }
    val fullBitmap = archivedTicket(photos, current.film.id, revision)
    val box = current.codes[codeIndex.coerceIn(current.codes.indices)]
    val cropped = remember(fullBitmap, box) {
        fullBitmap?.let { runCatching { cropPickupCode(it, box) }.getOrNull() }
    }

    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogSystemBars()
        BoostPickupBrightness()
        val back = backProgress(onBack = onDismiss)
        if (compact) {
            val insets = WindowInsets.displayCutout.union(WindowInsets.captionBar).union(WindowInsets.navigationBarsIgnoringVisibility)
            BoxWithConstraints(Modifier.fillMaxSize().slideDownOnBack(back).background(Color(0xFF0E0D0C))
                .windowInsetsPadding(insets).testTag("pickupDialog")) {
                if (showOriginal && fullBitmap != null) {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            CoverLink("取票码", "pickupBackToCode", frosted = true) { showOriginal = false }
                            Spacer(Modifier.weight(1f))
                            CoverButton("closePickup", "关闭取票码", onDismiss) {
                                BarSymbol.Close.Draw(Modifier.size(20.dp), Color.White)
                            }
                        }
                        ZoomTicket(fullBitmap, Modifier.weight(1f).fillMaxWidth().testTag("pickupOriginalImage"))
                    }
                } else {
                    val qrSize = minOf(maxWidth - 36.dp, maxHeight - 108.dp, 220.dp).coerceAtLeast(110.dp)
                    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                Text(current.film.record.title, color = Color.White, fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sub = current.film.pickupPlaceSummary().ifBlank { current.film.fullDate }
                                Text(sub, color = colors.amber, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            CoverButton("closePickup", "关闭取票码", onDismiss) {
                                BarSymbol.Close.Draw(Modifier.size(20.dp), Color.White)
                            }
                        }
                        Box(Modifier.size(qrSize).clip(RoundedCornerShape(16.dp)).background(Color.White)
                            .padding(10.dp).testTag("pickupQrCard"),
                            contentAlignment = Alignment.Center) {
                            if (cropped != null) {
                                Image(cropped.asImageBitmap(), "取票二维码", Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit, filterQuality = FilterQuality.None)
                            } else {
                                CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(24.dp))
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (current.codes.size > 1) {
                                CoverLink("${codeIndex + 1}/${current.codes.size} 换码", "pickupNextCode", frosted = true) {
                                    codeIndex = (codeIndex + 1) % current.codes.size
                                }
                            }
                            if (pickups.size > 1) {
                                CoverLink("下一场", "pickupNextFilm", frosted = true) {
                                    filmIndex = (filmIndex + 1) % pickups.size
                                }
                            }
                            if (fullBitmap != null) {
                                CoverLink("原图", "pickupOriginal", frosted = true) { showOriginal = true }
                            }
                        }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().slideDownOnBack(back).background(Color(0xFF121110))
                .safeDrawingPadding().testTag("pickupDialog"),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(barHeight).padding(horizontal = 14.dp)) {
                    Text(if (showOriginal) "票根原图" else "取票码", color = Color.White,
                        fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
                    if (showOriginal) {
                        TextButton({ showOriginal = false }, Modifier.align(Alignment.CenterStart).testTag("pickupBackToCode")) {
                            Text("返回取票码", color = colors.amber, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    BarButton(BarSymbol.Close, "关闭取票码", onDismiss,
                        Modifier.align(Alignment.CenterEnd).testTag("closePickup"), kind = FrostKind.DarkStage)
                }
                if (showOriginal && fullBitmap != null) {
                    ZoomTicket(fullBitmap, Modifier.weight(1f).fillMaxWidth().testTag("pickupOriginalImage"))
                    Text("双击或双指缩放 · 拖动查看", color = Color.White.copy(.7f), fontSize = 13.sp,
                        modifier = Modifier.padding(22.dp))
                } else {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        if (pickups.size > 1) {
                            Row(Modifier.padding(bottom = 18.dp).horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pickups.forEachIndexed { i, item ->
                                    val selected = i == filmIndex
                                    Text(item.film.record.title,
                                        Modifier.clip(CircleShape)
                                            .background(if (selected) colors.amber else Color.White.copy(.12f))
                                            .clickable { filmIndex = i }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        color = if (selected) Color.Black else Color.White,
                                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }
                            }
                        }
                        Column(Modifier.widthIn(max = 310.dp).fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp)).background(Color.White)
                            .padding(22.dp).testTag("pickupQrCard"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(if (box.twoD) 1f else 2.2f),
                                contentAlignment = Alignment.Center) {
                                if (cropped != null) {
                                    Image(cropped.asImageBitmap(), "取票二维码", Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Fit, filterQuality = FilterQuality.None)
                                } else {
                                    CircularProgressIndicator(color = colors.accent)
                                }
                            }
                            box.displayText?.let { text ->
                                Text(text, Modifier.testTag("pickupCodeText"), color = Color(0xFF1C1917),
                                    fontFamily = mono, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.5.sp, textAlign = TextAlign.Center)
                            }
                        }
                        if (current.codes.size > 1) {
                            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                current.codes.indices.forEach { i ->
                                    val selected = i == codeIndex
                                    Text("取票码 ${i + 1}",
                                        Modifier.clip(CircleShape)
                                            .background(if (selected) colors.amber else Color.White.copy(.12f))
                                            .clickable { codeIndex = i }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                            .testTag("pickupCodeTab-$i"),
                                        color = if (selected) Color.Black else Color.White,
                                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        Spacer(Modifier.height(22.dp))
                        Text(current.film.record.title, color = Color.White, fontFamily = serif,
                            fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val dateLine = listOfNotNull(current.film.relativeDate, current.film.fullDate).joinToString(" · ")
                        Text(dateLine, color = colors.amber, fontFamily = mono, fontSize = 13.sp,
                            modifier = Modifier.padding(top = 6.dp), textAlign = TextAlign.Center)
                        val place = current.film.pickupPlaceSummary()
                        if (place.isNotBlank()) {
                            Text(place, color = Color.White.copy(.78f), fontSize = 14.sp,
                                modifier = Modifier.padding(top = 4.dp), textAlign = TextAlign.Center)
                        }
                        Spacer(Modifier.height(24.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (fullBitmap != null) {
                                OutlinedButton({ showOriginal = true }, Modifier.testTag("pickupOriginal"),
                                    border = BorderStroke(1.dp, Color.White.copy(.28f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                                    Text("查看原图")
                                }
                            }
                            if (onDetail != null) {
                                TextButton({ onDismiss(); onDetail(current.film.id) }, Modifier.testTag("pickupDetail")) {
                                    Text("场次详情", color = colors.amber, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    Text("已自动调高屏幕亮度 · 请将二维码对准取票机扫描区", color = Color.White.copy(.55f),
                        fontSize = 12.sp, modifier = Modifier.padding(bottom = 18.dp, start = 16.dp, end = 16.dp),
                        textAlign = TextAlign.Center)
                }
            }
        }
    }
}
