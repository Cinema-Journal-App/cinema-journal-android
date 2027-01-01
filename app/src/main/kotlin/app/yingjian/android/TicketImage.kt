package app.yingjian.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun archivedTicket(photos: TicketPhotos, id: String, revision: Int): Bitmap? {
    if (id.isEmpty()) return null
    return key(id, revision) {
        val bitmap by produceState<Bitmap?>(null) {
            value = withContext(Dispatchers.IO) {
                val file = photos.file(id)
                if (file.isFile) BitmapFactory.decodeFile(file.path) else null
            }
        }
        bitmap
    }
}

@Composable
internal fun ZoomTicket(image: Bitmap, modifier: Modifier) {
    var zoom by remember(image) { mutableFloatStateOf(1f) }
    var offset by remember(image) { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val gesture = rememberTransformableState { scale, pan, _ ->
        val next = (zoom * scale).coerceIn(1f, 6f)
        val ratio = minOf(size.width.toFloat() / image.width, size.height.toFloat() / image.height)
        val dx = ((image.width * ratio * next - size.width) / 2).coerceAtLeast(0f)
        val dy = ((image.height * ratio * next - size.height) / 2).coerceAtLeast(0f)
        val point = offset * (next / zoom) + pan
        offset = Offset(point.x.coerceIn(-dx, dx), point.y.coerceIn(-dy, dy))
        zoom = next
    }
    Box(modifier.clipToBounds().onSizeChanged { size = it }.transformable(gesture)
        .pointerInput(image) {
            detectTapGestures(onDoubleTap = {
                zoom = if (zoom > 1f) 1f else 2.5f
                offset = Offset.Zero
            })
        }) {
        Image(image.asImageBitmap(), "票根原图", Modifier.fillMaxSize().graphicsLayer {
            scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y
        }, contentScale = ContentScale.Fit)
    }
}

@Composable
internal fun TicketViewer(image: Bitmap, close: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogSystemBars(dark = !colors.isCinema || colors.dark)
        val back = backProgress(onBack = close)
        Column(Modifier.fillMaxSize().slideDownOnBack(back).background(Color(0xFF121110))
            .then(if (colors.isCinema) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                else Modifier.safeDrawingPadding()),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().cinemaChromeBar()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .height(barHeight).padding(horizontal = 14.dp)) {
                Text("票根原图", color = if (colors.isCinema) colors.cinema.chromeBar.content else Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
                BarButton(BarSymbol.Close, "关闭原图", close, Modifier.align(Alignment.CenterEnd).testTag("closePhoto"), kind = if (colors.isCinema) FrostKind.Toolbar else FrostKind.DarkStage)
            }
            ZoomTicket(image, Modifier.weight(1f).fillMaxWidth().testTag("zoomTicket"))
            Text("双击或双指缩放 · 拖动查看", color = Color.White.copy(.7f), fontSize = 13.sp, modifier = Modifier.padding(22.dp))
        }
    }
}

@Composable
internal fun ArchivedTicketRow(photos: TicketPhotos, id: String, revision: Int) {
    val bitmap = archivedTicket(photos, id, revision) ?: return
    var show by remember { mutableStateOf(false) }
    Row(Modifier.padding(top = if (colors.isCinema) 12.dp else 18.dp).fillMaxWidth().journalCard(RoundedCornerShape(colors.card))
        .clickable { show = true }.padding(if (colors.isCinema) cinemaCardPadding else PaddingValues(14.dp)).testTag("archivedTicket"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Image(bitmap.asImageBitmap(), "查看票根原图", Modifier.size(54.dp, 62.dp).clip(RoundedCornerShape(if (colors.isCinema) colors.posterRadius else 7.dp)),
            contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f)) {
            Text("票根原图", color = colors.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("仅在本机留档", color = colors.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        JournalImage("action_zoom", "放大", Modifier.size(18.dp), colors.accent)
    }
    if (show) TicketViewer(bitmap) { show = false }
}
