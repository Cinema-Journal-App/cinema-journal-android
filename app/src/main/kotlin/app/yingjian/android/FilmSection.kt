package app.yingjian.android

import android.content.Intent
import android.graphics.Bitmap
import androidx.core.graphics.scale
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import java.util.Locale

internal data class CoverLoad(val bitmap: Bitmap?, val fallback: Boolean)

@Composable
internal fun rememberCoverLoad(path: String?, width: Int): CoverLoad {
    if (path.isNullOrBlank()) return CoverLoad(null, true)
    val catalog = LocalFilms.current
    // 切换目标清晰度时保留当前已显示的位图，不回退到空白或文字占位。
    var photo by remember(path) { mutableStateOf(catalog.thumbnail(path, width)) }
    var localMiss by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path, width) {
        catalog.image(path, width, onLocalMiss = { localMiss = true }) {
            photo = it
            localMiss = false
        }
    }
    return CoverLoad(photo, photo == null && localMiss)
}

@Composable
internal fun rememberCover(path: String?, width: Int): Bitmap? =
    rememberCoverLoad(path, width).bitmap

@Composable
internal fun CoverBitmap(picture: Bitmap, path: String, width: Int, modifier: Modifier, backdrop: Boolean = false) {
    val bitmap = remember(picture, backdrop) {
        if (backdrop) picture.scale(6, 9) else picture
    }
    Image(bitmap.asImageBitmap(), null, if (backdrop) modifier else modifier.testTag("poster-$width$path"),
        contentScale = ContentScale.Crop)
}

@Composable
fun CoverImage(path: String?, width: Int, modifier: Modifier, backdrop: Boolean = false) {
    rememberCover(path, width)?.let { picture ->
        CoverBitmap(picture, path.orEmpty(), width, modifier, backdrop)
    }
}

@Composable
private fun FilmLink(label: String, url: String, background: Color, foreground: Color) {
    val context = LocalContext.current
    Text("$label ↗", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = foreground,
        modifier = Modifier.clip(CircleShape).testTag("link-$label").clickable(onClickLabel = "在${label}打开") {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }.onFailure {
                Toast.makeText(context, "未找到可打开链接的应用", Toast.LENGTH_SHORT).show()
            }
        }.background(background).padding(horizontal = 13.dp, vertical = 9.dp))
}

@Composable
private fun Scores(values: List<Rating>) {
    val size = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val capacity = (maxWidth / (70.dp * size)).toInt().coerceAtLeast(1)
        val columns = if (values.size == 4 && capacity == 3) 2 else minOf(values.size, capacity)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            values.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    row.forEachIndexed { i, rating ->
                        if (i != 0) VerticalDivider(Modifier.height(45.dp), color = colors.line)
                        val tint = when (rating.source) {
                            "TMDB" -> if (colors.dark) Color(0xFF22D3EE) else Color(0xFF0E7490)
                            "IMDb" -> if (colors.dark) Color(0xFFF5C518) else Color(0xFFA16207)
                            "烂番茄" -> if (colors.dark) Color(0xFFF87171) else Color(0xFFB91C1C)
                            else -> if (colors.dark) Color(0xFF4ADE80) else Color(0xFF15803D)
                        }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(rating.source, color = tint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(rating.value, color = colors.ink, fontSize = 25.sp, fontFamily = serif)
                            if (rating.detail.isNotEmpty()) Text(rating.detail, color = colors.muted, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
    }
}

private fun countryName(code: String) = when (code) {
    "HK" -> "中国香港"
    "TW" -> "中国台湾"
    "MO" -> "中国澳门"
    else -> Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.SIMPLIFIED_CHINESE)
}

@Composable
private fun FilmFacts(card: FilmCard) {
    if (card.ratings.isNotEmpty()) Scores(card.ratings)
    val facts = listOf(card.facts, card.countries.joinToString("、", transform = ::countryName))
        .filter { it.isNotEmpty() }.joinToString(" · ")
    if (facts.isNotEmpty()) Text(facts, fontWeight = FontWeight.Medium, color = colors.ink,
        fontSize = 14.sp, lineHeight = 22.sp)
    val rows = listOf("导演" to card.directors, "主演" to card.cast, "原名" to card.originalTitle)
    if (rows.any { it.second.isNotBlank() }) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, names) in rows) {
            if (names.isNotBlank()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(label, Modifier.widthIn(min = 30.dp).alignByBaseline(), fontSize = 12.sp,
                    color = colors.muted, lineHeight = 20.sp)
                Text(names, Modifier.weight(1f).alignByBaseline(), fontSize = 13.sp, color = colors.ink.copy(alpha = .9f),
                    lineHeight = 20.sp)
            }
        }
    }
    if (card.overview.isNotEmpty()) {
        var expanded by rememberSaveable(card.tmdb) { mutableStateOf(false) }
        var more by remember(card.overview) { mutableStateOf(false) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (card.tagline.isNotBlank()) Text(card.tagline, fontWeight = FontWeight.SemiBold,
                fontFamily = serif, fontStyle = FontStyle.Italic, color = colors.ink, fontSize = 14.sp, lineHeight = 21.sp)
            Text(card.overview, fontSize = 14.sp, color = colors.ink.copy(alpha = .85f), lineHeight = 22.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) more = it.hasVisualOverflow })
            if (more || expanded) TextButton({ expanded = !expanded }) { Text(if (expanded) "收起" else "展开全部") }
        }
    }
}

@Composable
fun FilmSection(film: Film, model: JournalModel) {
    val match = film.poster
    val key = model.keys.tmdb
    val omdb = model.keys.omdb
    val title = film.record.title
    val id = match?.id ?: 0L
    var retry by remember { mutableIntStateOf(0) }
    var state by remember(id, title) { mutableStateOf<DetailsState?>(null) }
    LaunchedEffect(id, title, key, omdb, retry) {
        model.catalog.details(title, id, key, omdb) { state = it }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surface)
        .border(1.dp, colors.line, RoundedCornerShape(20.dp)).padding(17.dp).testTag("filmInfo"),
        verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Eyebrow("影片资料")
            TextButton({ model.pickPoster(title) }, Modifier.testTag("changePoster")) {
                Icon(Icons.Default.Search, null, Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (match == null) "手动匹配" else "换海报")
            }
        }
        val data = state
        if (data?.loaded == true) FilmFacts(data.card)
        val note = when {
            data?.error != null -> data.error
            data?.loaded == true -> null
            match == null && (film.posterUpdatedAt ?: 0) > 0 -> "已选择文字海报。点「手动匹配」可重新选择影片。"
            key.isBlank() -> "在设置中填写 TMDB Key，查看海报、评分和影片资料。"
            match == null && film.posterUpdatedAt == null && model.matcher.invalid -> "TMDB Key 无效，请到设置中检查。"
            match == null -> "尚未匹配到影片，可以按原名或英文名手动搜索。"
            else -> null
        }
        if (data?.refreshing == true) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent)
        if (note != null) {
            Text(note, color = colors.muted, fontSize = 14.sp, lineHeight = 21.sp)
            Row {
                if (data?.error != null || (film.posterUpdatedAt == null && key.isNotBlank())) TextButton({
                    if (match == null) model.retryMatch() else retry++
                }, Modifier.testTag("retryFilm")) { Text(if (match == null) "重新匹配" else "重试") }
                TextButton({ model.panel(Page.Keys) }, Modifier.testTag("filmKeys")) { Text("海报与评分设置") }
            }
        }
        data?.card?.let { card ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilmLink("豆瓣", card.douban, Color(0xFF2E963D), Color.White)
                card.imdb?.let { FilmLink("IMDb", it, Color(0xFFF5C518), Color.Black) }
                card.tmdb?.let { FilmLink("TMDB", it, Color(0xFF0D253F), Color(0xFF01B4E4)) }
            }
        }
    }
}

@Composable
fun PosterChooser(ui: JournalState, model: JournalModel, navigationInset: Dp) {
    val title = remember { ui.posterFor } ?: return
    val film = ui.shelf?.library?.items?.lastOrNull { it.record.title == title }
    val key = model.keys.tmdb
    var query by rememberSaveable { mutableStateOf(title) }
    var submitted by rememberSaveable { mutableStateOf(title) }
    var attempt by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<Candidate>>(emptyList()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    val submit = { submitted = query.trim(); attempt++; Unit }
    LaunchedEffect(submitted, key, attempt) {
        problem = null
        items = emptyList()
        if (key.isBlank() || submitted.isBlank()) return@LaunchedEffect
        searching = true
        try {
            items = candidates(submitted, key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = filmProblem(e, "TMDB")
        } finally {
            searching = false
        }
    }
    Column(Modifier.fillMaxSize().background(colors.paper), horizontalAlignment = Alignment.CenterHorizontally) {
        ToolHeader("换海报", model)
        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            QueryField(query, "片名、原名或英文名", "posterQuery", { query = it }, submit = submit)
            val list = rememberLazyListState()
            LaunchedEffect(attempt) { list.scrollToItem(0) }
            LazyColumn(Modifier.fillMaxWidth().testTag("posterResults"), state = list,
                contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 40.dp + navigationInset), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                item {
                    when {
                        film == null -> Text("这部影片已不在片库中", color = colors.ink)
                        key.isBlank() -> {
                            EmptyState("还没填 TMDB Key", "填写后即可搜索影片，为同名场次换海报。", "action_key")
                            Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 26.dp), contentAlignment = Alignment.Center) {
                                Button({ model.panel(Page.Keys) }, Modifier.testTag("posterKeys")) {
                                    Text("海报与评分设置")
                                }
                            }
                        }
                        problem != null -> {
                            Text(problem.orEmpty(), color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                            FlowRow {
                                TextButton(submit) { Text("重试") }
                                TextButton({ model.panel(Page.Keys) }, Modifier.testTag("posterKeys")) { Text("海报与评分设置") }
                            }
                        }
                        searching -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        items.isEmpty() -> Text("没有找到，试试原名或英文名。", color = colors.muted, fontSize = 14.sp)
                        else -> Text("《$title》的所有场次使用同一张海报", color = colors.muted, fontSize = 13.sp)
                    }
                }
                if (film != null) items(items, key = { it.match.id }) { result ->
                    val match = result.match
                    val active = match.id == film.poster?.id
                    val shape = RoundedCornerShape(14.dp)
                    Row(Modifier.fillMaxWidth().clip(shape).background(colors.surface)
                        .border(1.dp, if (active) colors.accent else colors.line, shape).testTag("candidate-${match.id}")
                        .clickable(enabled = !ui.busy) { model.choosePoster(title, match) }.padding(13.dp),
                        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.width(56.dp).aspectRatio(2f/3).clip(RoundedCornerShape(7.dp))
                            .background(hex(film.topColor)), contentAlignment = Alignment.Center) {
                            Text(match.title, Modifier.padding(7.dp), color = Color.White, fontSize = 12.sp, maxLines = 5)
                            CoverImage(match.poster, 154, Modifier.matchParentSize())
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val yearStyle = SpanStyle(color = colors.muted, fontSize = 12.sp, fontFamily = mono,
                                fontWeight = FontWeight.Normal)
                            Text(buildAnnotatedString {
                                append(match.title)
                                match.year?.let { withStyle(yearStyle) { append("  $it") } }
                            }, color = colors.ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            if (result.originalTitle.isNotBlank() && result.originalTitle != match.title)
                                Text(result.originalTitle, color = colors.muted, fontSize = 12.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            if (result.overview.isNotBlank()) Text(result.overview, fontSize = 12.sp,
                                color = colors.muted, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (active) Icon(Icons.Default.CheckCircle, "当前", Modifier.size(20.dp), tint = colors.accent)
                    }
                }
                if (film?.poster != null) item {
                    TextButton({ model.choosePoster(title, null) }, Modifier.fillMaxWidth().testTag("textOnly"),
                        shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.textButtonColors(containerColor = colors.surface),
                        enabled = !ui.busy) {
                        Text("不匹配任何影片（用文字海报）", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
