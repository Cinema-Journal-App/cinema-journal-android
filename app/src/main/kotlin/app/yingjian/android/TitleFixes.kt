package app.yingjian.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

@Serializable
data class TitleSummary(val title: String, val count: Int, val id: String)
@Serializable
data class TitleFix(val id: String, val reason: String, val titles: List<String>, val suggested: String)
@Serializable
data class Review(val id: String, val title: String, val match: PosterMatch)
@Serializable
data class TitleDesk(val titles: List<TitleSummary>, val fixes: List<TitleFix>, val reviews: List<Review>) {
    val byTitle by lazy { titles.associateBy { it.title } }
}
@Serializable
data class TitleChange(val target: String, val affected: Int, val existing: Int, val total: Int)
private data class Rename(val titles: List<String>, val target: String)

@Composable
private fun ConfirmTitle(rename: Rename, shelf: Shelf, model: JournalModel, close: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(rename.target) }
    var preview by remember { mutableStateOf<TitleChange?>(null) }
    val suggested = remember(rename, shelf) {
        rename.titles.mapNotNull { name ->
            shelf.library.items.lastOrNull { it.record.title == name }?.poster?.title
        }.distinct()
    }
    LaunchedEffect(text, shelf) {
        preview = null
        if (text.isNotBlank()) preview = model.preview(rename.titles, text)
    }
    val change = preview
    JournalAlert(onDismissRequest = close,
        title = { Text(if (rename.titles.size == 1) "改片名" else "统一片名") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(rename.titles.joinToString("、") { "《$it》" }, color = colors.muted, fontSize = 14.sp)
                JournalTextField(text, { preview = null; text = it }, Modifier.fillMaxWidth().testTag("newTitle"),
                    label = { Text("片名") }, maxLines = 3)
                for (other in suggested) if (other != text) JournalTextButton({ preview = null; text = other }) {
                    Text("采用 TMDB 片名「$other」")
                }
                if (change != null && change.affected > 0) {
                    Text("将改动 ${change.affected} 场，目标片名已有 ${change.existing} 场，合并后共 ${change.total} 场。",
                        Modifier.testTag("titlePreview"), fontSize = 15.sp, color = colors.ink, lineHeight = 23.sp)
                    Text("保留全部场次。目标片名没有海报时带入原海报，改名会随片库同步。", fontSize = 13.sp,
                        lineHeight = 20.sp, color = colors.muted)
                }
            }
        },
        confirmButton = {
            JournalTextButton({
                change?.let { model.rename(rename.titles, it.target); close() }
            }, Modifier.testTag("confirmRename"), enabled = (change?.affected ?: 0) > 0) { Text("确认改名") }
        },
        dismissButton = { JournalTextButton(close) { Text("取消") } })
}

@Composable
private fun FixGroup(fix: TitleFix, desk: TitleDesk, library: Library, model: JournalModel, rename: (Rename) -> Unit) {
    var selected by rememberSaveable(fix.id) { mutableStateOf(fix.suggested) }
    val source = desk.byTitle[fix.titles.first()]?.id?.let { library.byId[it] }
    Column(Modifier.fillMaxWidth().journalCard(RoundedCornerShape(colors.card))
        .padding(if (colors.isCinema) cinemaCardPadding else PaddingValues(16.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            if (source != null) Poster(source, Modifier.width(58.dp).aspectRatio(2f/3), radius = 7.dp, size = 154)
            Column(Modifier.weight(1f)) {
                Text(if (fix.reason == "typo") "疑似错别字（读音相同）" else "同一部片有几种写法",
                    fontWeight = FontWeight.SemiBold, color = colors.accent, fontSize = 13.sp)
                for (title in (fix.titles + fix.suggested).distinct()) {
                    Row(Modifier.fillMaxWidth().clip(rowShape).clickable { selected = title }.heightIn(min = 45.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected == title, null, Modifier.size(18.dp))
                        Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
                            Text(title, color = colors.ink, fontSize = 15.sp,
                                fontWeight = if (selected == title) FontWeight.SemiBold else FontWeight.Normal)
                            Text(desk.byTitle[title]?.let { "${it.count} 场" } ?: "TMDB 上的片名",
                                color = colors.muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            JournalButton({ rename(Rename(fix.titles, selected)) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("unify"),
                enabled = fix.titles != listOf(selected)) { Text("统一为所选") }
            JournalTextButton({ model.ignoreTitle(fix.id) }, Modifier.testTag("ignoreFix")) { Text("忽略") }
            JournalMenu(anchor = { open ->
                IconButton(open, shape = iconButtonShape) { Icon(Icons.Default.MoreVert, "更多") }
            }) { close ->
                for (title in fix.titles) JournalMenuItem(text = { Text("把「$title」改成…") },
                    onClick = { close(); rename(Rename(listOf(title), title)) })
            }
        }
    }
}

@Composable
private fun ReportHeading(label: String, note: String) {
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.ink)
        Text(note, fontSize = 13.sp, color = colors.muted, lineHeight = 18.sp)
    }
}

@Composable
fun TitlesScreen(ui: JournalState, model: JournalModel) {
    val shelf = ui.shelf ?: return
    val library = shelf.library
    var query by rememberSaveable { mutableStateOf("") }
    var loaded by remember { mutableStateOf<TitleDesk?>(null) }
    var rename by remember { mutableStateOf<Rename?>(null) }
    LaunchedEffect(query, library) {
        if (query.isNotEmpty()) delay(90)
        loaded = model.titleReport(query)
    }
    val ignored = ui.ignoredTitles
    Column(Modifier.fillMaxSize().cinemaCanvas(), horizontalAlignment = Alignment.CenterHorizontally) {
        ToolHeader("片名纠错", model)
        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            QueryField(query, "搜索片名，手动改名", "titleQuery", { query = it; loaded = null })
            val desk = loaded
            if (desk == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else {
                val fixes = desk.fixes.filterNot { it.id in ignored }
                val reviews = desk.reviews.filterNot { it.id in ignored }
                LazyColumn(Modifier.fillMaxSize().testTag("titleList"),
                    contentPadding = PaddingValues(17.dp, 17.dp, 17.dp, 60.dp + bottomInset),
                    verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    if (query.isNotBlank()) {
                        if (desk.titles.isEmpty()) item { Text("没有片名包含「$query」", color = colors.muted) }
                        items(desk.titles, key = { it.title }) { result ->
                            val film = library.byId[result.id]
                            Row(Modifier.fillMaxWidth().journalCard(colors.cardShape(15.dp))
                                .testTag("title-${result.title}").clickable { rename = Rename(listOf(result.title), result.title) }
                                .padding(if (colors.isCinema) cinemaRowPadding
                                    else PaddingValues(12.dp)), horizontalArrangement = Arrangement.spacedBy(13.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (film != null) Poster(film, Modifier.width(38.dp).aspectRatio(2f/3), 6.dp, size = 154)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(result.title, fontWeight = FontWeight.Medium, fontSize = 15.sp, color = colors.ink)
                                    Text("${result.count} 场", color = colors.muted, fontSize = 13.sp)
                                }
                                JournalTextButton({ model.pickPoster(result.title) }) { Text("换海报") }
                                Icon(Icons.Default.Edit, "改片名", Modifier.size(18.dp), tint = colors.muted)
                            }
                        }
                    } else {
                        if (fixes.isNotEmpty()) item { ReportHeading("建议改正", "同一部片统一成一种写法，海报跟着走。") }
                        items(fixes, key = { it.id }) { fix ->
                            FixGroup(fix, desk, library, model) { rename = it }
                        }
                        if (reviews.isNotEmpty()) item { ReportHeading("核对海报", "这些片名和匹配到的影片差别较大，可能是译名不同，也可能配错了海报。") }
                        items(reviews, key = { it.id }) { review ->
                            val film = desk.byTitle[review.title]?.let { library.byId[it.id] }
                            Column(Modifier.fillMaxWidth().journalCard(RoundedCornerShape(colors.card))
                                .padding(if (colors.isCinema) cinemaCardPadding
                                    else PaddingValues(16.dp)), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (film != null) Poster(film, Modifier.width(66.dp).aspectRatio(2f/3), 7.dp, size = 154)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("你的片名 · ${desk.byTitle[review.title]?.count ?: 1} 场", color = colors.muted, fontSize = 11.sp)
                                        Text(review.title, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = colors.ink)
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("匹配到《${review.match.title}》", Modifier.weight(1f, false), color = colors.muted, fontSize = 14.sp)
                                            review.match.year?.let { Text(" · $it 年", color = colors.muted, fontSize = 12.sp) }
                                        }
                                    }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    JournalButton({ model.pickPoster(review.title) }) { Text("换海报") }
                                    JournalTextButton({ rename = Rename(listOf(review.title), review.match.title) }) { Text("采用片名") }
                                    JournalTextButton({ model.ignoreTitle(review.id) }) { Text("忽略") }
                                }
                            }
                        }
                        if (fixes.isEmpty() && reviews.isEmpty()) item {
                            EmptyState("没发现问题", "可搜索片名手动修改")
                        }
                        if (ignored.isNotEmpty()) item {
                            JournalTextButton({ model.ignoreTitle(null) }, Modifier.testTag("restoreIgnored")) {
                                Text("恢复已忽略的 ${ignored.size} 条")
                            }
                        }
                    }
                }
            }
        }
    }
    rename?.let { ConfirmTitle(it, shelf, model) { rename = null } }
}
