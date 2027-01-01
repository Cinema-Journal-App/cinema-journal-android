package app.yingjian.android

import android.Manifest
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat

@Composable
private fun RowScope.PhotoAction(label: String, icon: String, click: () -> Unit) {
    Row(Modifier.weight(1f).heightIn(min = 42.dp).then(if (colors.isCinema) Modifier.cinemaKey(false, rowShape)
        else Modifier.clip(RoundedCornerShape(11.dp)).background(colors.accent.copy(alpha = .10f))
            .border(.8.dp, colors.accent.copy(.24f), RoundedCornerShape(11.dp)))
        .testTag("scan-$icon").clickable(onClick = click),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        JournalImage("action_$icon", "", Modifier.size(17.dp), colors.accent)
        Spacer(Modifier.width(5.dp))
        Text(label, color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ScanNote(message: String, label: String = "", tag: String = "", tap: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f).padding(vertical = 3.dp), fontSize = 13.sp, lineHeight = 19.sp, color = colors.ink)
        if (label.isNotEmpty()) JournalTextButton(tap, Modifier.testTag(tag)) { Text(label, fontSize = 13.sp) }
    }
}

@Composable
internal fun TicketScanner(ui: JournalState, model: JournalModel, editor: Editing, image: Bitmap?,
                           marked: Map<String, Boolean>, adding: Boolean) {
    val context = LocalContext.current
    val ticket = editor.ticket
    val reading = ticket.progress.isNotEmpty()
    var showCamera by remember { mutableStateOf(false) }
    var showPhoto by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    fun stopTyping() { focus.clearFocus(); keyboard?.hide() }
    fun warn(text: String) = model.updateTicket { it.copy(notice = text) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) model.readTicket(uri)
    }
    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (granted) showCamera = true else warn("未获得相机权限，可以从相册选择或手动填写。")
    }
    fun start(action: TicketAction) {
        stopTyping()
        when (action) {
            TicketAction.Pick -> try { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
                catch (_: Exception) { warn("无法打开相册，请换一种方式或手动填写。") }
            TicketAction.Capture -> {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                    showCamera = true
                else permission.launch(Manifest.permission.CAMERA)
            }
        }
    }
    LaunchedEffect(ticket.action) {
        ticket.action?.let { action ->
            model.updateTicket { it.copy(action = null) }
            start(action)
        }
    }
    if (showCamera) TicketCamera({ showCamera = false }, { file ->
        showCamera = false
        model.readTicket(file = file)
    }, { showCamera = false; warn("暂时无法拍摄，请从相册选择或手动填写。") })
    if (image != null && showPhoto) TicketViewer(image) { showPhoto = false }

    if (!adding && image == null && !reading) {
        Text("票根原图", Modifier
            .padding(if (colors.isCinema) cinemaSectionPadding else PaddingValues(start = 20.dp, top = 16.dp, bottom = 8.dp)).testTag("scanTitle"),
            color = colors.muted, fontWeight = FontWeight.Medium, fontSize = 15.sp)
        Row(Modifier.fillMaxWidth().journalCard(colors.cardShape(24.dp))
            .clickable { start(TicketAction.Pick) }.testTag("scan-album").heightIn(min = 52.dp)
            .padding(if (colors.isCinema) cinemaRowPadding
                else PaddingValues(horizontal = 20.dp, vertical = 10.dp)), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            JournalImage("action_album", "", Modifier.size(21.dp), colors.accent)
            Text(if (ticket.remove) "已标记移除，点此重新添加" else "添加票根原图", color = colors.accent, fontSize = 16.sp)
        }
        Text("保存后生效。原图仅存本机，不随同步或备份导出。", Modifier
            .padding(if (colors.isCinema) cinemaNotePadding else PaddingValues(start = 20.dp, end = 16.dp, top = 7.dp)),
            color = colors.muted, fontSize = 12.sp, lineHeight = 17.sp)
        if (ticket.notice.isNotEmpty()) Text(ticket.notice, Modifier.padding(top = 8.dp).testTag("scanNotice"),
            fontSize = 13.sp, color = colors.accent)
        return
    }

    val engine = if (model.settings.visionMode != "cloud") "本机识别" else
        ui.shelf?.options?.providers?.find { it.id == model.settings.visionProvider }?.shortName ?: "云端 AI"
    Column(Modifier.fillMaxWidth().padding(top = 18.dp).journalCard(colors.cardShape(24.dp))
        .padding(if (colors.isCinema) cinemaCardPadding else PaddingValues(horizontal = 19.dp, vertical = 17.dp))) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val box = Modifier.size(52.dp, 66.dp).clip(RoundedCornerShape(8.dp))
            if (image != null) {
                Image(image.asImageBitmap(), "查看票根原图", box.border(1.dp, colors.line, RoundedCornerShape(8.dp))
                    .clickable { showPhoto = true }.testTag("original"), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    JournalImage(if (adding) "action_scan" else "action_album", "", Modifier.size(28.dp), colors.accent)
                }
            }
            if (adding && image == null && !reading && ticket.engine.isEmpty()) {
                Column(Modifier.weight(1f).testTag("scanSettings")
                    .labelClick { stopTyping(); model.panel(Page.Vision) },
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("识票自动填写", fontSize = 15.sp, color = colors.ink,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("scanTitle"))
                        Row(Modifier.clip(chipShape).background(colors.accent.copy(.10f))
                            .padding(horizontal = 6.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(engine, color = colors.accent, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
                            Chevron(colors.accent, Modifier.size(9.dp))
                        }
                    }
                    Text("支持淘票票、猫眼截图和纸质票", fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted)
                }
            } else Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val headline = when {
                    reading -> ticket.progress
                    !adding -> if (ticket.image == null) "已留档票根原图" else "已选择新原图"
                    ticket.review != null -> if (ticket.review.source == "cloud") "AI 识别完成" else "本机识别完成"
                    ticket.engine.isNotEmpty() -> "没认出来"
                    else -> "识票自动填写"
                }
                Text(headline, fontSize = 15.sp, color = colors.ink, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("scanTitle"))
                when {
                    reading -> LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
                    adding -> Text(engine + "  ›", Modifier.clip(chipShape).background(colors.accent.copy(.12f))
                        .clickable { stopTyping(); model.panel(Page.Vision) }.testTag("scanSettings")
                        .padding(horizontal = 10.dp, vertical = 5.dp), color = colors.accent, fontSize = 12.sp,
                        fontWeight = FontWeight.Medium)
                    else -> Text("保存后生效，仅在本机留档",
                        fontSize = 12.sp, color = colors.muted)
                }
            }
            if (reading) JournalTextButton(model::cancelScan, Modifier.testTag("cancelScan")) { Text("取消") }
            else if (adding && image != null) JournalTextButton({ stopTyping(); model.readTicket() }, Modifier.testTag("rescan")) { Text("重识") }
        }
        if (!reading) {
            if (ticket.notice.isNotEmpty()) Text(ticket.notice, Modifier.padding(top = 8.dp).testTag("scanNotice"),
                color = colors.accent, fontSize = 13.sp, lineHeight = 19.sp)
            if (adding && ticket.engine.isNotEmpty()) {
                Text(if (ticket.review == null) "换一张清晰的票，或直接手动填写。"
                    else "${ticket.engine} · 已填${fieldList(ticket.review.fields.keys)}",
                    Modifier.padding(top = 8.dp), color = colors.muted, fontSize = 12.sp, lineHeight = 18.sp)
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                PhotoAction(if (adding) "相册" else "更换", "album") { start(TicketAction.Pick) }
                if (adding) {
                    PhotoAction("拍照", "camera") { start(TicketAction.Capture) }
                    PhotoAction("粘贴", "paste") {
                        stopTyping()
                        val uri = runCatching {
                            val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                            clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                        }.getOrNull()
                        if (uri?.scheme == "content") model.readTicket(uri) else warn("剪贴板里没有可读取的图片。")
                    }
                } else if (image != null) {
                    JournalTextButton({ model.updateTicket { TicketEntry(remove = true) } }, Modifier.testTag("removePhoto")) {
                        Text("移除", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        if (image != null && adding && !reading) {
            EmbossedDivider(Modifier.padding(top = 12.dp), color = colors.line)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("留档票根原图", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                    Text("只存本机，不随同步或备份导出", fontSize = 12.sp, color = colors.muted)
                }
                Switch(ticket.archive, { value -> model.updateTicket { it.copy(archive = value) } }, Modifier.testTag("archive"))
            }
            ticket.review?.let { review ->
                val match = review.completion
                when {
                    editor.before != null -> ScanNote("正在补全《${match?.original?.title}》，仅填入原有记录的空项。", "改成新增", "undoComplete", model::completeTicket)
                    match != null && match.fields.isNotEmpty() ->
                        ScanNote("记过 ${match.original.date} 的《${match.original.title}》，可补${fieldList(match.fields.keys)}。",
                            "补全那条", "complete", model::completeTicket)
                    match != null -> ScanNote("这场已经记过。同日又看了一场可继续添加。")
                    review.rewatch > 0 -> ScanNote("第 ${review.rewatch + 1} 次看《${review.fields["title"]}》")
                }
                if ("cinema" in marked) review.cinemaNote?.let { note ->
                    val suggestion = note.kind == "suggestion"
                    ScanNote(when (note.kind) {
                        "suggestion" -> "是不是你去过的「${note.name}」？"
                        "remembered" -> "按上次的改法填写影院，票上是「${note.name}」。"
                        else -> "已采用历史影院名称，票上是「${note.name}」。"
                    }, if (suggestion) "是这家" else "用票上的", "cinemaChoice") {
                        val region = editor.draft.region.ifBlank { ui.shelf?.library?.regionByCinema?.get(note.name).orEmpty() }
                        model.revise(editor.draft.copy(cinema = note.name, region = region))
                    }
                }
                if (review.rememberedSpecial && "special" in marked)
                    ScanNote("票上没写特效厅，按以前在${editor.draft.hall}的记录填了「${editor.draft.special}」。")
                val uncertain = fieldList(marked.filterValues { it }.keys)
                if (uncertain.isNotEmpty()) ScanNote("请对照原图核对带问号的$uncertain。", "看原图", "inspect") { showPhoto = true }
            }
        }
        if (ui.waiting > 0) Text("另有 ${ui.waiting} 张分享图片，完成或取消后继续。", Modifier.padding(top = 8.dp).testTag("waiting"),
            fontSize = 13.sp, color = colors.accent)
    }
}

internal val LocalMarks = compositionLocalOf<Map<String, Boolean>> { emptyMap() }

@Composable
internal fun TicketMarkFor(tag: String) {
    val doubtful = LocalMarks.current[if (tag == "price") "priceText" else tag] ?: return
    val label = if (doubtful) "待核对" else "自动填写"
    Text(if (doubtful) "?" else "✓", Modifier.padding(start = 5.dp).clip(CircleShape)
        .background(colors.accent.copy(.12f)).testTag("mark-$tag").semantics { contentDescription = label }
        .padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 12.sp, color = colors.accent, fontWeight = FontWeight.Bold)
}
