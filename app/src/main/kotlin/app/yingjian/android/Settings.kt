package app.yingjian.android

import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// 草稿只由 ViewModel 持有，离开页面即释放，凭据不进入保存的导航状态。
class SettingsForms {
    var config by mutableStateOf(DavConfig())
    var tmdb by mutableStateOf<String?>(null)
    var omdb by mutableStateOf<String?>(null)
    var vision by mutableStateOf(Preferences())
    var providerKeys by mutableStateOf(emptyMap<String, String>())

    fun clear() {
        config = DavConfig()
        tmdb = null
        omdb = null
        vision = Preferences()
        providerKeys = emptyMap()
    }

    fun load(page: Page, keys: Credentials, preferences: Preferences) {
        clear()
        if (page == Page.Sync) config = keys.sync ?: DavConfig()
        if (page == Page.Vision) {
            vision = preferences
            providerKeys = keys.vision
        }
    }
}

@Composable
private fun Panel(
    title: String, ui: JournalState, model: JournalModel, canSave: Boolean = true, save: (() -> Unit)? = null,
    feedback: @Composable ColumnScope.() -> Unit = {}, body: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxSize().background(colors.paper), horizontalAlignment = Alignment.CenterHorizontally) {
        JournalBar(title = title) {
            if (save != null) BarButton(BarSymbol.Back, "返回", model::back, Modifier.align(Alignment.CenterStart))
            BarAction(if (save == null) "完成" else "保存", Modifier.align(Alignment.CenterEnd).testTag("panelDone"),
                canSave && !ui.busy, save ?: model::back)
        }
        if (ui.busy) LinearProgressIndicator(Modifier.widthIn(max = 700.dp).fillMaxWidth().height(2.dp))
        feedback()
        Column(Modifier.widthIn(max = 700.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 48.dp).testTag("panelScroll"), content = body)
    }
}

@Composable
private fun Group(name: String = "", foot: String = "", body: @Composable ColumnScope.() -> Unit) {
    if (name.isNotEmpty()) Text(name, Modifier.padding(start = 20.dp, top = 16.dp, bottom = 8.dp),
        color = colors.muted, fontWeight = FontWeight.Medium, fontSize = 15.sp)
    else Spacer(Modifier.height(18.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(colors.surface), content = body)
    if (foot.isNotEmpty()) Note(foot)
}

@Composable
private fun Note(message: String, error: Boolean = false, tag: String = "note") {
    Text(message, Modifier.padding(start = 20.dp, end = 17.dp, top = 7.dp).testTag(tag),
        color = if (error) MaterialTheme.colorScheme.error else colors.muted, fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
private fun Line() = HorizontalDivider(Modifier.padding(start = 20.dp), thickness = .7.dp, color = colors.line)

@Composable
private fun Item(label: String, tag: String, detail: String = "", icon: ImageVector? = null,
                 enabled: Boolean = true, arrow: Boolean = false, action: String = "", onTap: (() -> Unit)? = null) {
    val tint = if (!enabled) colors.muted.copy(alpha = .55f) else if (icon == null && action.isEmpty()) colors.ink else colors.accent
    Row(Modifier.fillMaxWidth().then(if (onTap != null) Modifier.clickable(enabled = enabled, onClick = onTap) else Modifier)
        .testTag(tag).heightIn(min = 51.dp)
        .padding(start = 20.dp, end = if (arrow || detail.isNotEmpty()) 20.dp else 12.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(21.dp), tint)
        if (action.isNotEmpty()) JournalImage("action_$action", "", Modifier.size(21.dp), tint)
        Text(label, Modifier.weight(1f), fontSize = 16.sp, color = tint, letterSpacing = 0.sp,
            style = LocalTextStyle.current.copy(lineBreak = LineBreak.Heading))
        if (detail.isNotEmpty()) Text(detail, color = colors.muted, fontSize = 14.sp, modifier = Modifier.widthIn(max = 140.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End)
        if (arrow) Chevron(colors.muted.copy(.6f))
    }
}

@Composable
private fun Selection(choices: List<String>, selected: Int, tag: String, choose: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(8.dp).clip(CircleShape).background(colors.line).padding(3.dp)) {
        choices.forEachIndexed { i, label ->
            val active = i == selected
            Text(label, Modifier.weight(1f).clip(CircleShape).background(if (active) colors.surface else Color.Transparent)
                .clickable { choose(i) }.semantics { this.selected = active }.testTag(tag + i).padding(vertical = 10.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 14.sp, color = colors.ink,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

@Composable
private fun SettingField(label: String, tag: String, content: String, secret: Boolean = false,
                         url: Boolean = false, onEdit: (String) -> Unit) {
    BasicTextField(content, onValueChange = onEdit, singleLine = true, textStyle = TextStyle(color = colors.ink, fontSize = 16.sp),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        cursorBrush = SolidColor(colors.accent), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false,
            keyboardType = if (secret) KeyboardType.Password else if (url) KeyboardType.Uri else KeyboardType.Text,
            imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth().testTag(tag).semantics { contentDescription = label },
        decorationBox = { inside ->
            Column(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.Center) {
                if (content.isNotEmpty()) Text(label, color = colors.muted, fontSize = 12.sp)
                Box {
                    if (content.isEmpty()) Text(label, color = colors.muted.copy(alpha = .77f), fontSize = 16.sp)
                    inside()
                }
            }
        })
}

@Composable
private fun SyncFeedback(status: SyncStatus) {
    if (status.error != null) Note(status.error, true, "syncError")
    if (status.lastSuccess > 0) {
        val whenText = SimpleDateFormat("yyyy.MM.dd  HH:mm:ss", Locale.ROOT).format(Date(status.lastSuccess))
        Note("上次同步　$whenText", tag = "syncSuccess")
    }
    if (status.pending && !status.running) Note("有本机更改待同步", tag = "syncPending")
}

@Composable
fun SettingsPanel(ui: JournalState, model: JournalModel) {
    var warning by rememberSaveable { mutableStateOf(false) }
    val backup = rememberLauncherForActivityResult(CreateDocument("application/json")) { it?.let { uri -> model.export(uri, ExportKind.Backup) } }
    val json = rememberLauncherForActivityResult(CreateDocument("application/json")) { it?.let { uri -> model.export(uri, ExportKind.Json) } }
    val csv = rememberLauncherForActivityResult(CreateDocument("text/csv")) { it?.let { uri -> model.export(uri, ExportKind.Csv) } }
    val open = rememberLauncherForActivityResult(OpenDocument()) { it?.let(model::readFile) }
    val count = ui.shelf?.library?.items?.size ?: 0
    val status = ui.sync
    val photos by produceState("暂无", ui.photoRevision) { value = withContext(Dispatchers.IO) { model.photos.summary() } }
    Panel("设置", ui, model) {
        Group("同步") {
            Item("WebDAV 同步", "webdav", if (!status.configured) "未设置" else
                if (model.keys.sync?.autoSync == true) "自动同步" else "手动同步", arrow = true) { model.panel(Page.Sync) }
            if (status.configured) {
                Line()
                Item(if (status.running) "正在同步…" else "立即同步", "quickSync", icon = Icons.Default.Refresh,
                    enabled = !status.running && !ui.busy, onTap = model::syncNow)
            }
        }
        SyncFeedback(status)
        Note("与 iOS、鸿蒙和网页版共用一份数据，端到端加密。")
        Group("数据备份与导入") {
            Item("导出完整备份（含海报与设置）", "backup", action = "archive", enabled = !ui.busy) { warning = true }
            Line()
            Item("导出 JSON（仅记录）", "exportJson", action = "document", enabled = count > 0 && !ui.busy) {
                json.launch(ExportKind.Json.filename())
            }
            Line()
            Item("导出 CSV（表格）", "exportCsv", action = "table", enabled = count > 0 && !ui.busy) {
                csv.launch(ExportKind.Csv.filename())
            }
            Line()
            Item("导入备份 / JSON / CSV", "import", action = "inbox", enabled = !ui.busy) {
                open.launch(arrayOf("*/*"))
            }
            Line()
            Item("票根原图留档", "photos", photos)
        }
        ui.notice?.let { Note(it, tag = "transferNotice") }
        Note("完整备份含删除标记、影院校正、海报匹配、偏好与明文 TMDB / OMDb Key。同步密码、口令、识票 Key 和票根原图留在本机。")
        Group("识别电影票") {
            Item("识别方式", "vision", if (model.settings.visionMode == "cloud")
                ui.shelf?.options?.providers?.find { it.id == model.settings.visionProvider }?.shortName ?: "云端 AI"
                else "本机 · 离线规则", arrow = true) { model.panel(Page.Vision) }
        }
        Note("新增记录时可从取票截图或纸质票自动填写，支持本机识别和云端视觉模型。")
        Group("海报与评分") {
            val services = listOfNotNull("TMDB".takeIf { model.keys.tmdb.isNotBlank() }, "OMDb".takeIf { model.keys.omdb.isNotBlank() })
            Item("影片服务 Key", "movieKeys", services.joinToString(" / ").ifEmpty { "未设置" }, arrow = true) { model.panel(Page.Keys) }
        }
        Group("外观") {
            Selection(Appearance.entries.map { it.caption }, ui.appearance.ordinal, "theme") { model.changeTheme(Appearance.entries[it]) }
        }
        Group("外屏票夹") {
            val context = LocalContext.current
            val launcher = remember { ComponentName(context, "app.yingjian.android.CoverLauncher") }
            val manager = context.packageManager
            var enabled by remember {
                mutableStateOf(manager.getComponentEnabledSetting(launcher) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            }
            Toggle("显示独立桌面图标", "coverLauncher", enabled) { show ->
                manager.setComponentEnabledSetting(launcher, if (show) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
                enabled = show
            }
        }
        Note("开启后，可从桌面直接打开「影见票夹」。支持自选应用的外屏可尝试添加这个图标。")
        Group("关于") {
            Item("观影记录", "recordCount", "$count 场")
            Line()
            Item("隐私政策", "privacy", arrow = true) { model.panel(Page.Privacy) }
            Line()
            Item("影见 · Android", "version", BuildConfig.VERSION_NAME)
            Line()
            Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp).testTag("filmCredits"),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    JournalImage("tmdb", "TMDB", Modifier.background(hex("#032541"), RoundedCornerShape(6.dp))
                        .padding(9.dp, 7.dp).size(86.dp, 12.dp))
                    Text("影片资料与海报", fontSize = 14.sp, color = colors.ink)
                }
                Text("This product uses the TMDB API but is not endorsed or certified by TMDB.",
                    fontSize = 13.sp, lineHeight = 19.sp, color = colors.muted)
            }
        }
    }
    if (warning) {
        JournalAlert(onDismissRequest = { warning = false }, title = { Text("导出完整备份？") },
            text = { Text("备份文件未加密，包含已配置的明文 TMDB / OMDb Key。请保存在可信位置。同步口令、识票 Key 和票根原图不会导出。") },
            confirmButton = { TextButton({ warning = false; backup.launch(ExportKind.Backup.filename()) }, Modifier.testTag("confirmBackup")) { Text("选择位置") } },
            dismissButton = { TextButton({ warning = false }) { Text("取消") } })
    }
    ui.preview?.let { preview ->
        var replacing by remember(preview) { mutableStateOf(false) }
        JournalAlert(onDismissRequest = { if (replacing) replacing = false else model.back() },
            title = { Text(if (replacing) "替换全部 $count 场记录？" else "导入${preview.type}") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(preview.summary(model.keys.syncKeys), Modifier.testTag("importSummary"))
                if (replacing) Text("\n将保留并合并海报与影院校正。被移除的场次会产生删除标记，下次同步也会从其他设备删除。")
                else {
                    Text("\n合并会保留本机记录，按片名、日期、影院、座位去重。")
                    TextButton({ replacing = true }, Modifier.testTag("replace"), enabled = !ui.busy) {
                        Text("替换全部记录…", color = MaterialTheme.colorScheme.error)
                    }
                }
            } },
            confirmButton = {
                TextButton({ model.applyImport(replacing) }, Modifier.testTag(if (replacing) "confirmReplace" else "merge"),
                    enabled = !ui.busy) {
                    Text(if (replacing) "确认替换" else "合并导入", color = if (replacing) MaterialTheme.colorScheme.error else colors.accent)
                }
            },
            dismissButton = { TextButton({ if (replacing) replacing = false else model.back() }, enabled = !ui.busy) {
                Text(if (replacing) "返回" else "取消")
            } })
    }
}

@Composable
fun PrivacyPanel(ui: JournalState, model: JournalModel) {
    val assets = LocalContext.current.assets
    val policy = remember { assets.open("privacy.json").bufferedReader().use { JSONObject(it.readText()) } }
    var language by rememberSaveable { mutableIntStateOf(0) }
    val copy = policy.getJSONObject(if (language == 0) "zh" else "en")
    val sections = copy.getJSONArray("sections")
    val uri = LocalUriHandler.current
    var failedLink by rememberSaveable { mutableStateOf("") }
    fun open(url: String) {
        failedLink = ""
        try { uri.openUri(url) } catch (_: IllegalArgumentException) { failedLink = url }
    }
    Panel(copy.getString("title"), ui, model) {
        Group {
            Selection(listOf("中文", "English"), language, "privacyLanguage") { language = it }
        }
        key(language) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(copy.getString("date"), color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(copy.getString("summary"), Modifier.testTag("privacySummary"), color = colors.ink,
                    fontSize = 19.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)
                Text(copy.getString("scope"), color = colors.muted, fontSize = 14.sp, lineHeight = 21.sp)
                Text("app.yingjian.android", color = colors.muted, fontFamily = mono, fontSize = 12.sp)
            }
            SelectionContainer {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(colors.surface)
                    .padding(horizontal = 19.dp)) {
                    repeat(sections.length()) { index ->
                        val section = sections.getJSONObject(index)
                        val paragraphs = section.getJSONArray("paragraphs")
                        if (index > 0) HorizontalDivider(thickness = .7.dp, color = colors.line)
                        Column(Modifier.fillMaxWidth().padding(vertical = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(section.getString("heading"), Modifier.semantics { heading() },
                                color = colors.accent, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
                            repeat(paragraphs.length()) { i ->
                                Text(paragraphs.getString(i), color = colors.ink, fontSize = 15.sp, lineHeight = 24.sp)
                            }
                        }
                    }
                }
            }
            Group {
                listOf("contact", "mlKit", "web").forEachIndexed { index, link ->
                    if (index > 0) Line()
                    val url = policy.getString(if (link == "web") "url" else link)
                    Item(copy.getString(link) + " ↗", "privacy-" + link) { open(url) }
                    if (url == failedLink) SelectionContainer { Note(url) }
                }
            }
        }
    }
}

@Composable
private fun Toggle(label: String, tag: String, active: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = colors.ink, fontSize = 16.sp)
        Switch(active, change, Modifier.testTag(tag).semantics { contentDescription = label })
    }
}

@Composable
fun SyncPanel(ui: JournalState, model: JournalModel) {
    val draft = model.forms.config
    val ready = draft.filled
    Panel("WebDAV 同步", ui, model, ready, { model.configure(false) }, feedback = {
        Column(Modifier.widthIn(max = 700.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
            SyncFeedback(ui.sync)
        }
    }) {
        Group("WebDAV 服务器", "使用 HTTPS 目录地址。坚果云等请在网页端生成应用密码。切换账号会保留本机片库。") {
            SettingField("WebDAV 地址", "davUrl", draft.url, url = true) { model.forms.config = draft.copy(url = it) }
            Line()
            SettingField("用户名", "davUser", draft.username) { model.forms.config = draft.copy(username = it) }
            Line()
            SettingField("应用密码", "davPassword", draft.password, true) { model.forms.config = draft.copy(password = it) }
        }
        Group("端到端加密", "所有设备使用同一口令。口令只在本地加解密，遗失后无法恢复网盘数据。") {
            SettingField("同步口令", "davPhrase", draft.passphrase, true) { model.forms.config = draft.copy(passphrase = it) }
        }
        Group(foot = "自动同步会在打开应用、回到前台或修改记录后运行。开启 Key 同步后，修改和清空会同步到其他设备。关闭后保留网盘已有的 Key。") {
            Toggle("自动同步", "autoSync", draft.autoSync) { model.forms.config = draft.copy(autoSync = it) }
            Line()
            Toggle("同步 TMDB / OMDb Key", "syncKeys", draft.syncAPIKeys) { model.forms.config = draft.copy(syncAPIKeys = it) }
        }
        Group {
            Item(if (ui.sync.running) "正在同步…" else "立即同步", "syncNow", icon = Icons.Default.Refresh,
                enabled = ready && !ui.busy && !ui.sync.running) { model.configure(true) }
        }
    }
}

@Composable
private fun CheckButton(kind: String, key: String, provider: Provider? = null, base: String = "",
                        model: String = "", choose: (String) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<CheckResult?>(null) }
    var loading by remember { mutableStateOf(false) }
    var expand by remember { mutableStateOf(false) }
    val ready = key.isNotBlank() && (provider?.isCustom != true || allowedEndpoint(base))
    Line()
    Item(if (loading) "正在检查…" else "检查 Key", kind, action = "verified", enabled = ready && !loading) {
        loading = true
        scope.launch {
            try {
                result = withContext(Dispatchers.IO) { checkService(kind, key, provider, base, model) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                result = CheckResult("未能连接服务，请检查网络后重试。", true)
            } finally { loading = false }
        }
    }
    result?.let { checked ->
        Note(checked.message, checked.failed, kind + "Result")
        Spacer(Modifier.height(9.dp))
        if (checked.models.isNotEmpty()) {
            Box {
                TextButton({ expand = true }) { Text("从 ${checked.models.size} 个可用模型中选择") }
                JournalMenu(expand, { expand = false }, Modifier.heightIn(max = 390.dp)) {
                    checked.models.forEach { name ->
                        DropdownMenuItem(text = { Text(name) }, onClick = { expand = false; choose(name) })
                    }
                }
            }
        }
    }
}

@Composable
fun KeysPanel(ui: JournalState, model: JournalModel) {
    val form = model.forms
    val tmdb = form.tmdb ?: model.keys.tmdb
    val omdb = form.omdb ?: model.keys.omdb
    Panel("海报与评分", ui, model, save = model::saveKeys) {
        Group("海报 · TMDB", "可在 themoviedb.org 申请 v3 API Key。") {
            SettingField("TMDB API Key（v3）", "tmdb", tmdb, true) { form.tmdb = it }
            key(tmdb) { CheckButton("checkTmdb", tmdb) }
        }
        Group("IMDb 评分 · OMDb", "可在 omdbapi.com 申请，用于 IMDb、烂番茄和 Metacritic 评分。") {
            SettingField("OMDb API Key（可不填）", "omdb", omdb, true) { form.omdb = it }
            key(omdb) { CheckButton("checkOmdb", omdb) }
        }
        Note(if (model.keys.syncKeys) "已开启 Key 同步。清空后保存，也会在其他设备清空。" else "Key 仅保存在本机安全存储中。")
    }
}

@Composable
fun VisionPanel(ui: JournalState, model: JournalModel) {
    val forms = model.forms
    val settings = forms.vision
    val providers = ui.shelf?.options?.providers.orEmpty()
    val provider = providers.firstOrNull { it.id == settings.visionProvider } ?: providers.firstOrNull() ?: return
    val active = settings.visionMode == "cloud"
    val name = settings.visionModels[provider.id].orEmpty()
    val keyText = forms.providerKeys[provider.id].orEmpty()
    val base = settings.visionCustomBaseURL
    val valid = !active || !provider.isCustom || base.isBlank() || allowedEndpoint(base)
    val setModel: (String) -> Unit = {
        forms.vision = settings.copy(visionModels = settings.visionModels + (provider.id to it))
    }
    var menu by remember { mutableStateOf(false) }
    Panel("识别电影票", ui, model, valid, save = model::saveVision) {
        Group("识别方式", if (active) "每张票发送前都会请你确认。服务商会收到遮住已检测票码的图片和票面文字。遮盖失败时只在本机识别。检查 Key 仅向所选服务查询模型。" else "票面图片和文字在本机识别，可离线使用。Google ML Kit 会收集安装标识、设备和诊断信息，详见「设置 → 隐私政策」。") {
            Selection(listOf("本机识别", "云端 AI"), if (active) 1 else 0, "visionMode") {
                forms.vision = settings.copy(visionMode = if (it == 1) "cloud" else "local")
            }
        }
        if (!active) {
            Group("当前本机引擎", "从票面提取片名、日期、影院、座位和票价。带问号的内容请对照原图核对后再保存。") {
                Item("本机规则解析", "localEngine", "ML Kit 中文识别", action = "scan")
            }
        } else {
            Group("云端视觉模型") {
                Box {
                    Item("服务商", "provider", provider.shortName, arrow = true) { menu = true }
                    JournalMenu(menu, { menu = false }) {
                        providers.forEach { service ->
                            DropdownMenuItem(text = { Text(service.name) }, modifier = Modifier.testTag("provider-" + service.id),
                                onClick = { menu = false; forms.vision = settings.copy(visionProvider = service.id) })
                        }
                    }
                }
                if (provider.isCustom) {
                    Line()
                    SettingField("OpenAI 兼容地址（含 /v1）", "baseURL", base, url = true) {
                        forms.vision = settings.copy(visionCustomBaseURL = it)
                    }
                }
                Line()
                SettingField("${provider.shortName} API Key", "visionKey", keyText, true) {
                    forms.providerKeys = forms.providerKeys + (provider.id to it)
                }
                Line()
                SettingField(if (provider.defaultModel.isNotEmpty()) "模型 · 默认 ${provider.defaultModel}" else "模型名称",
                    "visionModel", name, onEdit = setModel)
                key(provider.id, keyText, base, name) { CheckButton("checkVision", keyText, provider, base, name, setModel) }
            }
            if (provider.models.isNotEmpty()) {
                Note("推荐模型")
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    provider.models.forEach { choice ->
                        FilterChip((name.ifBlank { provider.defaultModel }) == choice, { setModel(choice) }, label = { Text(choice) })
                    }
                }
            }
        }
        if (!valid) Note("请填写有效的自定义 HTTPS 地址，或清空地址。", true)
    }
}
