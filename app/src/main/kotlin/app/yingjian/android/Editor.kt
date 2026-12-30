package app.yingjian.android

import android.app.DatePickerDialog
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.util.Locale

@Composable
private fun FieldGroup(title: String, body: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(start = 20.dp, top = 26.dp, bottom = 8.dp), color = colors.muted,
        fontWeight = FontWeight.Medium, fontSize = 15.sp)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(colors.surface)
        .padding(horizontal = 19.dp), content = body)
}

@Composable
private fun Entry(
    tag: String, label: String, text: String, prompt: String, modifier: Modifier = Modifier,
    singleLine: Boolean = true, amount: Boolean = false, suggestions: List<String> = emptyList(),
    change: (String) -> Unit
) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            if (label.isNotEmpty()) Text(label, Modifier.width(68.dp), color = colors.muted, fontSize = 16.sp)
            BasicTextField(text, onValueChange = change, modifier = Modifier.weight(1f).padding(vertical = 11.dp)
                .semantics { contentDescription = label.ifEmpty { "片名" } }.testTag(tag),
                singleLine = singleLine, minLines = 1,
                textStyle = TextStyle(fontSize = if (tag == "title") 20.sp else 16.sp, color = colors.ink,
                    fontWeight = if (tag == "title") FontWeight.SemiBold else FontWeight.Normal),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (amount) KeyboardType.Decimal else KeyboardType.Text,
                    imeAction = if (!singleLine) ImeAction.Default else ImeAction.Next
                ), decorationBox = { field ->
                    Box {
                        if (text.isEmpty()) Text(prompt, color = colors.muted.copy(alpha = .7f), fontSize = if (tag == "title") 20.sp else 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                })
            TicketMarkFor(tag)
        }
        if (suggestions.isNotEmpty()) {
            val query = text.trim()
            val choices = remember(suggestions,query) {
                if (query.isNotEmpty() && query in suggestions) emptyList()
                else suggestions.filter { it.contains(query, ignoreCase = true) }.take(8)
            }
            if (choices.isNotEmpty()) key(choices) {
                Row(Modifier.padding(start = 68.dp, bottom = 12.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    for (choice in choices) {
                        Text(choice, Modifier.clip(CircleShape).background(colors.ink.copy(.06f)).clickable { change(choice) }
                            .padding(horizontal = 11.dp, vertical = 6.dp), color = colors.ink, fontSize = colors.chip, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun Choices(items: List<String>, current: String, choose: (String) -> Unit) {
    Row(Modifier.padding(start = 68.dp, bottom = 12.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        for (choice in items) {
            val active = choice == current.trim()
            val label = when (choice) {
                "IMAX Xenon" -> "IMAX 氙灯"
                "IMAX COLA" -> "IMAX 商业激光"
                "IMAX XT" -> "IMAX XT 激光"
                "IMAX GT" -> "IMAX GT 激光"
                else -> choice
            }
            Text(label, Modifier.clip(CircleShape).semantics { selected = active }
                .background(if (active) colors.accent.copy(alpha = .13f) else colors.ink.copy(.06f))
                .clickable { choose(choice) }.padding(horizontal = 10.dp, vertical = 6.dp),
                color = if (active) colors.accent else colors.ink, fontSize = colors.chip)
        }
    }
}

@Composable
private fun CustomFields(fields: List<RecordCustomField>, history: List<String>, change: (List<RecordCustomField>) -> Unit) {
    var focus by remember { mutableStateOf<String?>(null) }
    fun add(name: String) {
        val empty = if (name.isEmpty()) -1 else fields.indexOfLast { it.name.isBlank() }
        if (empty >= 0) {
            change(fields.mapIndexed { i, field -> if (i == empty) field.copy(name = name) else field })
        } else {
            change(fields + RecordCustomField(name, ""))
        }
        val index = if (empty >= 0) empty else fields.size
        focus = if (name.isEmpty()) "customName-$index" else "customValue-$index"
    }
    FieldGroup("自定义栏") {
        key(fields.size) {
            fields.forEachIndexed { index, field ->
                val name = "customName-$index"
                val value = "customValue-$index"
                val (nameFocus, valueFocus) = remember { FocusRequester.createRefs() }
                if (focus == name || focus == value) {
                    LaunchedEffect(focus) {
                        if (focus == name) nameFocus.requestFocus() else valueFocus.requestFocus()
                        focus = null
                    }
                }
                fun replace(updated: RecordCustomField) = change(fields.toMutableList().apply { set(index, updated) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Entry(name, "栏名", field.name, "如同行人", Modifier.weight(1f)
                        .focusRequester(nameFocus).focusProperties { next = valueFocus }) {
                        replace(field.copy(name = it))
                    }
                    IconButton({ change(fields.filterIndexed { i, _ -> i != index }) }, Modifier.testTag("removeCustom-$index")) {
                        Icon(Icons.Default.Delete, "删除自定义栏 ${field.name}", tint = colors.muted)
                    }
                }
                Entry(value, "内容", field.value, "填写内容", Modifier.focusRequester(valueFocus), singleLine = false) {
                    replace(field.copy(value = it))
                }
                if (field.name.isBlank() != field.value.isBlank()) {
                    Text("请补全栏名和内容，或删除这一栏", Modifier.padding(bottom = 10.dp), color = colors.accent, fontSize = 12.sp)
                }
                HorizontalDivider(color = colors.line)
            }
        }
        TextButton({ add("") }, Modifier.testTag("addCustomField"), contentPadding = PaddingValues(0.dp)) {
            Icon(Icons.Default.Add, null)
            Text("添加自定义栏")
        }
        val used = fields.map { it.name.trim() }
        val options = (history + listOf("同行人", "票类", "购票平台", "电影节")).distinct().filterNot { it in used }.take(8)
        if (options.isNotEmpty()) {
            Row(Modifier.padding(bottom = 14.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                options.forEach { name ->
                    Text(name, Modifier.clip(CircleShape).background(colors.ink.copy(.06f)).clickable { add(name) }
                        .padding(horizontal = 11.dp, vertical = 6.dp), color = colors.ink, fontSize = colors.chip, maxLines = 1)
                }
            }
        }
    }
    Text("只记在这次观影里。分享票根时，可单独选择要显示的栏。", Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
        color = colors.muted, fontSize = 12.sp, lineHeight = 18.sp)
}

@Composable
private fun DateFields(date: String, onChange: (String) -> Unit) {
    val context = LocalContext.current
    val reduced = LocalReducedMotion.current
    val theme = if (colors.dark) R.style.YingjianDateDark else R.style.YingjianDateLight
    val parts = date.split(".")
    val year = parts.getOrNull(0)?.toIntOrNull() ?: localDay().take(4).toInt()
    val month = parts.getOrNull(1)?.toIntOrNull() ?: 1
    val unknown = date.endsWith("?") || date.endsWith("？")
    var lastDay by remember { mutableIntStateOf(parts.getOrNull(2)?.toIntOrNull() ?: 1) }
    val currentDay = parts.getOrNull(2)?.toIntOrNull() ?: lastDay
    fun update(y: Int, m: Int, d: Int, onlyMonth: Boolean) {
        lastDay = d
        val day = if (onlyMonth) "?" else d.toString().padStart(2, '0')
        onChange(String.format(Locale.ROOT,"%04d.%02d.%s",y,m,day))
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 55.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("日期", fontSize = 16.sp, color = colors.ink)
            TicketMarkFor("date")
        }
        Text(if (unknown) "${year}年${month}月" else "${year}年${month}月${currentDay}日",
            Modifier.clip(CircleShape).background(colors.ink.copy(.06f)).clickable {
                DatePickerDialog(context, theme, { _, y, m, d -> update(y,m+1,d,unknown) }, year, month-1, currentDay)
                    .showWithBackPreview(reduced)
            }.padding(horizontal = 12.dp, vertical = 6.dp).testTag("date"),
            fontSize = 16.sp, color = colors.ink)
    }
    HorizontalDivider(color = colors.line)
    Row(Modifier.heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("只记得是哪个月", Modifier.weight(1f), fontSize = 16.sp, color = colors.ink)
        Switch(unknown, onCheckedChange = { update(year,month,currentDay,it) }, modifier = Modifier.testTag("monthOnly"))
    }
}

@Composable
private fun DateHint(date: String) {
    val hint = when {
        date.endsWith("?") || date.endsWith("？") -> "记作 $date，海报墙上只显示月份"
        date > localDay() -> "未来的场次会标为「待看」"
        else -> null
    }
    if (hint != null) Text(hint, Modifier.padding(start = 19.dp, end = 19.dp, top = 7.dp), fontSize = 13.sp, color = colors.muted)
}

@Composable
fun Editor(ui: JournalState, model: JournalModel) {
    var last by remember { mutableStateOf(ui.editing) }
    SideEffect { if (ui.editing != null) last = ui.editing }
    val editor = ui.editing ?: last ?: return
    val shelf = ui.shelf ?: return
    val data = shelf.library
    val options = shelf.options
    val draft = editor.draft
    val adding = editor.id.isEmpty() || editor.before != null
    val enabled = draft.title.isNotBlank() && !ui.busy && editor.ticket.progress.isEmpty() && editor.ticket.pendingId == null &&
        draft.customFields.none { it.name.isBlank() != it.value.isBlank() }
    val image = editor.ticket.image ?: if (!adding && !editor.ticket.remove)
        archivedTicket(model.photos, editor.id, ui.photoRevision) else null
    val marks = editor.marked()
    val scroll = rememberScrollState()
    val (title, cinema, hall, seat, region, format, price, note) = remember { FocusRequester.createRefs() }
    fun Modifier.field(here: FocusRequester, following: FocusRequester) =
        focusRequester(here).focusProperties { next = following }
    val keyboard = LocalSoftwareKeyboardController.current
    fun save(next: Boolean) {
        keyboard?.hide()
        model.save(next)
    }
    LaunchedEffect(image) { if (image != null) scroll.scrollTo(0) }
    LaunchedEffect(editor.lastAdded, draft.title.isEmpty()) {
        if (editor.lastAdded != null && draft.title.isEmpty() && editor.ticket.image == null) {
            scroll.scrollTo(0)
            title.requestFocus()
        }
    }
    Column(Modifier.fillMaxSize().background(colors.paper), horizontalAlignment = Alignment.CenterHorizontally) {
        JournalBar(title = if (editor.before != null) "补全记录" else if (adding) "新增记录" else "编辑记录") {
            BarAction("取消", Modifier.align(Alignment.CenterStart).testTag("cancel"), !ui.busy, model::back)
            BarAction(if (editor.id.isEmpty()) "添加" else "保存",
                Modifier.align(Alignment.CenterEnd).testTag("save"), enabled) { save(false) }
        }
        if (editor.removedElsewhere) {
            Text("这场记录已在其他设备删除。草稿已保留，点「添加」可另存为新场次。", color = colors.accent,
                modifier = Modifier.widthIn(max = 720.dp).padding(horizontal = 20.dp, vertical = 6.dp), fontSize = 14.sp)
        }
        if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        TicketColumns(image, scroll, marks) {
            if (editor.lastAdded != null) {
                Text("已${if (editor.lastCompleted) "补全" else "添加"}《${editor.lastAdded}》，接着记下一张", color = colors.accent,
                    modifier = Modifier.padding(top = 12.dp, start = 12.dp), fontSize = 14.sp)
            }
            TicketScanner(ui, model, editor, image, marks, adding)
            FieldGroup("影片") {
                Entry("title", "", draft.title, "片名", Modifier.field(title, cinema)) { model.revise(draft.copy(title = it)) }
            }
            FieldGroup("场次") {
                key(editor.lastAdded) { DateFields(draft.date) { model.revise(draft.copy(date = it)) } }
            }
            DateHint(draft.date)
            FieldGroup("影院") {
                Entry("cinema","影院",draft.cinema,"输入时会联想去过的影院", Modifier.field(cinema, hall), suggestions = data.cinemaNames) { name ->
                    val auto = draft.region.isBlank() || (adding && draft.region == data.regionByCinema[draft.cinema.trim()])
                    val region = if (auto) data.regionByCinema[name.trim()].orEmpty() else draft.region
                    model.revise(draft.copy(cinema = name, region = region))
                }
                HorizontalDivider(color = colors.line)
                Entry("hall","影厅",draft.hall,"杜比视界·全景声厅", Modifier.field(hall, seat), suggestions = data.halls(draft)) {
                    model.revise(draft.copy(hall = it))
                }
                HorizontalDivider(color = colors.line)
                Entry("seat","座位",draft.seat,"5排13座", Modifier.field(seat, region)) { model.revise(draft.copy(seat = it)) }
                HorizontalDivider(color = colors.line)
                Entry("region","地区",draft.region,"去过的影院会自动带出", Modifier.field(region, price), suggestions = data.regions) { model.revise(draft.copy(region = it)) }
            }
            FieldGroup("特效厅与制式") {
                Entry("special","特效厅",draft.special,"普通厅留空", Modifier.focusProperties { next = format }) { model.revise(draft.copy(special = it)) }
                Choices(listOf("普通厅") + options.specialHalls, draft.special.ifEmpty { "普通厅" }) {
                    model.revise(draft.copy(special = if (it == "普通厅") "" else it))
                }
                HorizontalDivider(color = colors.line)
                Entry("format","制式",draft.format,"选择或手动输入", Modifier.field(format, price)) { model.revise(draft.copy(format = it)) }
                Choices(options.formats, draft.format) { model.revise(draft.copy(format = it)) }
            }
            Text("特效厅填影厅类型，制式填放映拷贝的版本。普通拷贝可填 2D。", Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                color = colors.muted, fontSize = 12.sp, lineHeight = 18.sp)
            FieldGroup("票价与备注") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Entry("price","票价",draft.priceText,"留空表示未知", Modifier.weight(1f).field(price, note), amount = true) { model.revise(draft.copy(priceText = it)) }
                    var currencyMenu by remember { mutableStateOf(false) }
                    Box {
                        TextButton({ currencyMenu = true }, Modifier.testTag("currency")) {
                            Text(draft.currency)
                            Icon(Icons.Default.ArrowDropDown, "选择币种")
                        }
                        JournalMenu(currencyMenu, { currencyMenu = false }) {
                            for ((i,code) in options.currencies.withIndex()) {
                                DropdownMenuItem(text = { Text(options.currencyNames[i]) }, onClick = {
                                    model.revise(draft.copy(currency = code))
                                    currencyMenu = false
                                })
                            }
                        }
                    }
                }
                HorizontalDivider(color = colors.line)
                Entry("note","备注",draft.note,"点映 / 路演 / 配音版本…", Modifier.focusRequester(note), singleLine = false) { model.revise(draft.copy(note = it)) }
            }
            CustomFields(draft.customFields, data.customFieldNames) { model.revise(draft.copy(customFields = it)) }
            if (adding) {
                Spacer(Modifier.height(22.dp))
                OutlinedButton({ save(true) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("saveNext"), enabled = enabled) {
                    Icon(Icons.Default.Add, null)
                    Text("保存并记下一张")
                }
            }
        }
    }
    editor.ticket.upload?.let { request ->
        JournalAlert(
            onDismissRequest = { request.decision.complete(false) },
            title = { Text("用云端识别这张票？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("影见将把本张票的图片副本和识别出的文字发送给 ${request.recipient}，用于填写观影记录。")
                    Text("已检测到的票码会被遮住。漏检的票码、订单号和个人信息仍可能被看到。")
                }
            },
            confirmButton = {
                TextButton({ request.decision.complete(true) }, Modifier.testTag("sendTicket")) { Text("同意并发送") }
            },
            dismissButton = {
                TextButton({ request.decision.complete(false) }, Modifier.testTag("localTicket")) { Text("仅本机识别") }
            }
        )
    }
    if (editor.ticket.pendingId != null) {
        AlertDialog(onDismissRequest = {}, title = { Text("记录已保存") },
            text = { Text("票根原图未能${if (editor.ticket.remove) "移除" else "写入"}。请检查可用空间，重试只处理原图。") },
            confirmButton = { TextButton({ model.retryPhoto(false) }, Modifier.testTag("retryPhoto"), enabled = !ui.busy) { Text("重试原图") } },
            dismissButton = { TextButton({ model.retryPhoto(true) }, Modifier.testTag("skipPhoto"), enabled = !ui.busy) { Text("跳过") } })
    }
    editor.duplicate?.let { existing ->
        JournalAlert(onDismissRequest = model::dismissDuplicate, title = { Text("同一天看过这部电影") },
            text = { Text("已有《${existing.title}》在 ${existing.date}（${existing.cinema.ifBlank { "未填写影院" }}）的记录。如果是同一天又看了一场，可以继续添加。") },
            confirmButton = { TextButton({ model.save(editor.keepOpen,true) },Modifier.testTag("addAnyway")) { Text("仍要添加") } },
            dismissButton = { TextButton(model::dismissDuplicate) { Text("返回修改") } })
    }
}

@Composable
private fun TicketColumns(image: android.graphics.Bitmap?, scroll: ScrollState, marks: Map<String, Boolean>,
                          body: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val side = maxWidth >= 680.dp && image != null
        Row(Modifier.widthIn(max = if (side) 1240.dp else 720.dp).fillMaxSize()) {
            CompositionLocalProvider(LocalMarks provides marks) {
                Column(Modifier.weight(1f).verticalScroll(scroll).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 48.dp),
                    content = body)
            }
            if (side) {
                Column(Modifier.weight(.87f).padding(top = 14.dp, end = 20.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    ZoomTicket(image, Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(colors.card)).background(colors.surface))
                    Text("票根原图 · 双击或双指缩放", color = colors.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                }
            }
        }
    }
}
