package app.yingjian.android

import android.content.*
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException

internal fun shareImage(context: Context, card: File): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.shares", card)
    return Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newUri(context.contentResolver, "影见", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

internal fun saveImage(resolver: ContentResolver, card: File, destination: Uri? = null) {
    val modern = Build.VERSION.SDK_INT >= 29 && destination == null
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, card.name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/影见")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val uri = destination ?: resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: throw IOException("无法创建图片")
    try {
        resolver.openOutputStream(uri)?.use { output -> card.inputStream().use { it.copyTo(output) } }
            ?: throw IOException("无法写入图片")
        if (modern) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) > 0)
        }
    } catch (e: Exception) {
        if (modern) resolver.delete(uri, null, null)
        throw e
    }
}

private data class Preview(val file: File, val image: Bitmap)

@Composable
fun SharePreview(ui: JournalState, model: JournalModel) {
    val target = remember { ui.sharing } ?: return
    val shelf = ui.shelf ?: return
    val context = LocalContext.current
    val logos = LocalLogos.current
    val scope = rememberCoroutineScope()
    val annual = target.year != null
    var year by rememberSaveable { mutableStateOf(target.year) }
    var chosenDark by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val dark = chosenDark ?: colors.dark
    var layout by rememberSaveable { mutableStateOf(if (annual) CardLayout.Annual else CardLayout.Portrait) }
    var menu by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var source by remember(shelf, year, retry) { mutableStateOf<CardSource?>(null) }
    val fields = shelf.library.byId[target.record]?.record?.customFields.orEmpty()
    var shared by remember(target.record, fields) { mutableStateOf(emptySet<Int>()) }
    val shown = fields.filterIndexed { i, _ -> i in shared }
    var failed by remember(shelf, year, retry, layout, dark, shown) { mutableStateOf(false) }
    var preview by remember(source, layout, dark, shown) { mutableStateOf<Preview?>(null) }
    fun message(text: String) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    fun save(file: File, uri: Uri? = null) {
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { saveImage(context.contentResolver, file, uri) } }
            saving = false
            message(if (result.isFailure) "保存未完成，请检查可用空间" else if (uri != null) "图片已保存" else "已保存到相册")
        }
    }
    val pick = rememberLauncherForActivityResult(CreateDocument("image/png")) { uri ->
        pending?.let { if (uri != null) save(File(it), uri) }
        pending = null
    }
    LaunchedEffect(shelf, year, retry) {
        try {
            source = cardSource(shelf, target.record, year, model.catalog)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { failed = true }
    }
    val selected = source
    LaunchedEffect(selected, layout, dark, shown) {
        if (selected == null) return@LaunchedEffect
        try {
            preview = withContext(Dispatchers.IO) {
                val directory = File(context.cacheDir, "cards")
                directory.mkdirs()
                val now = System.currentTimeMillis()
                directory.listFiles()?.filter { it.lastModified() < now - 86400000L }?.forEach { it.delete() }
                val name = if (annual) "影见-${year}年度报告" else "影见-${selected.film?.ticketNumber}"
                val file = File(directory, "$name-$now.png")
                ShareArt(selected, dark, logos, shown).render(layout, file)
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, options)
                options.inJustDecodeBounds = false
                while (options.outHeight / options.inSampleSize.coerceAtLeast(1) > 4096) {
                    options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
                }
                Preview(file, checkNotNull(BitmapFactory.decodeFile(file.path, options)))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { failed = true }
    }
    val card = preview
    Column(Modifier.fillMaxSize().background(colors.paper).testTag("preview"), horizontalAlignment = Alignment.CenterHorizontally) {
        JournalBar(title = if (annual) "$year 年度报告" else "分享票根") {
            BarAction("完成", Modifier.align(Alignment.CenterEnd).testTag("shareDone"), onClick = model::back)
        }
        FlowRow(Modifier.widthIn(max = 650.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 11.dp),
            horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(listOf("深色", "纸质"), if (dark) 0 else 1, "style") { chosenDark = it == 0 }
            if (!annual) Switch(listOf("竖版", "横版"), layout.ordinal, "layout") { layout = CardLayout.entries[it] }
            else Box {
                Row(Modifier.testTag("pickYear").background(colors.surface, RoundedCornerShape(24.dp))
                    .clickable { menu = true }.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("$year 年", fontSize = 13.sp, lineHeight = 16.sp, color = colors.ink, fontWeight = FontWeight.SemiBold)
                    Chevron(colors.ink, Modifier.size(10.dp).rotate(90f))
                }
                JournalMenu(menu, { menu = false }) {
                    shelf.library.sections.forEach { section ->
                        DropdownMenuItem(text = { Text("${section.year} 年") }, modifier = Modifier.testTag("share-${section.year}"),
                            onClick = { menu = false; year = section.year })
                    }
                }
            }
        }
        if (!annual && fields.isNotEmpty()) {
            Box(Modifier.widthIn(max = 650.dp).fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().testTag("shareFields").clickable { menu = true }
                    .padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("显示自定义栏", Modifier.weight(1f), fontSize = 14.sp, color = colors.ink)
                    Text(if (shared.isEmpty()) "全部隐藏" else "已选 ${shared.size} 项", fontSize = 14.sp, color = colors.muted)
                    Spacer(Modifier.width(8.dp))
                    Chevron(colors.muted, Modifier.size(10.dp).rotate(90f))
                }
                JournalMenu(menu, { menu = false }) {
                    fields.forEachIndexed { i, field ->
                        DropdownMenuItem(
                            text = { Text("${field.name} · ${field.value}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Checkbox(i in shared, onCheckedChange = null) },
                            modifier = Modifier.testTag("shareField-$i"),
                            onClick = { shared = if (i in shared) shared - i else shared + i }
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = colors.line)
        Box(Modifier.fillMaxWidth().weight(1f).background(colors.ink.copy(.05f)), contentAlignment = Alignment.Center) {
            when {
                failed -> TextButton({ retry++ }) { Text("暂时无法生成，点此重试") }
                card == null -> Box(
                    Modifier.size(96.dp).frostedSurface(FrostKind.ThinPaper, androidx.compose.foundation.shape.CircleShape, forceTintOnly = true),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator(color = colors.accent, strokeWidth = 3.dp) }
                else -> key(layout, year) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(card.image.asImageBitmap(), if (annual) "$year 年度观影报告" else "${selected?.film?.record?.title} 票根",
                            Modifier.widthIn(max = if (layout == CardLayout.Landscape) 720.dp else 460.dp)
                                .fillMaxWidth().aspectRatio(card.image.width.toFloat() / card.image.height)
                                .shadow(11.dp, RoundedCornerShape(16.dp)).testTag("rendered"), contentScale = ContentScale.FillWidth)
                    }
                }
            }
        }
        HorizontalDivider(color = colors.line)
        Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().navigationBarsPadding().padding(16.dp, 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val modern = Build.VERSION.SDK_INT >= 29
            FilledTonalButton({
                if (card != null) {
                    if (modern) save(card.file) else {
                        pending = card.file.path
                        pick.launch(card.file.name)
                    }
                }
            }, Modifier.weight(1f).heightIn(min = 50.dp).testTag("saveImage"), enabled = card != null && !saving,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = colors.surface, contentColor = colors.ink),
                contentPadding = PaddingValues(6.dp), shape = RoundedCornerShape(15.dp)) {
                JournalImage("action_save", "", Modifier.size(18.dp), LocalContentColor.current)
                Spacer(Modifier.width(6.dp))
                Text(if (saving) "正在保存…" else if (modern) "保存到相册" else "另存为图片",
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Button({
                if (card != null) runCatching {
                    context.startActivity(Intent.createChooser(shareImage(context, card.file), "分享图片"))
                }.onFailure { message("未找到分享应用") }
            }, Modifier.weight(1f).heightIn(min = 50.dp).testTag("sendImage"), enabled = card != null,
                contentPadding = PaddingValues(6.dp), shape = RoundedCornerShape(15.dp)) {
                JournalImage("action_share", "", Modifier.size(18.dp), LocalContentColor.current)
                Spacer(Modifier.width(6.dp))
                Text("分享图片", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}
