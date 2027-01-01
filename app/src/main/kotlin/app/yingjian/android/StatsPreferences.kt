package app.yingjian.android

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

internal fun LazyListScope.preferences(s: Statistics, wide: Boolean, library: Library, model: JournalModel) {
    pairSections(wide, { Formats(s, library, model) }, { FavoriteCinemas(s, library, model) })
    item {
        Column {
            StatHeading((s.selectedYear?.let { "$it 年" } ?: "历年") + "重看收藏") {
                if (s.rewatched.isNotEmpty()) Text("共 ${s.rewatched.size} 部二刷", color = colors.muted, fontSize = 12.sp)
            }
            if (s.rewatched.isEmpty()) StatCard { Text("暂无二刷影片", color = colors.muted) }
            LazyRow(Modifier.testTag("rewatches"), horizontalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(vertical = 6.dp)) {
                itemsIndexed(s.rewatched, key = { _, item -> item.title }) { i, item ->
                    val film = library.byId[item.recordIDs.first()] ?: return@itemsIndexed
                    Column(Modifier.width(106.dp).testTag("rewatch-$i").clickable { model.visits(item.title, item.recordIDs) },
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box {
                            Poster(film, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                            Text("×${item.count}", Modifier.align(Alignment.TopEnd).padding(6.dp)
                                .background(colors.amber, chipShape).padding(7.dp, 3.dp),
                                fontFamily = mono, color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                        Text(item.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("最近 ${item.latestDate}", fontFamily = mono, fontSize = 10.5.sp, color = colors.muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatLabel(category: String, tint: Color) {
    val logo = when (category.substringBefore(' ')) {
        "IMAX" -> "imax"
        "杜比视界" -> "dolby-vision"
        "CINITY" -> "cinity"
        "中国巨幕" -> "cgs"
        "4DX" -> "4dx"
        "MX4D" -> "mx4d"
        "ScreenX" -> "screenx"
        "LUXE" -> "luxe"
        "Onyx" -> "onyx"
        else -> null
    }
    if (logo == null) Text(category, fontSize = 13.sp)
    else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.clearAndSetSemantics { contentDescription = category }) {
        JournalImage("format-$logo", category, Modifier.height(12.dp).widthIn(max = 94.dp), tint)
        if (logo == "imax" || logo == "onyx") Text(category.substringAfter(' ', ""), fontSize = 12.sp)
    }
}

private fun Slice.tone() = Color(colorHex or 0xff000000.toInt())

@Composable
private fun Formats(s: Statistics, library: Library, model: JournalModel) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    val parts = s.formats
    StatHeading("银幕与制式") {
        Text("特效厅占 ${(100.0 * s.specialFormatCount / s.totalScreenings).roundToInt()}%",
            fontSize = 12.sp, color = colors.accent, fontWeight = FontWeight.SemiBold)
    }
    StatCard(Modifier.testTag("formats").animateContentSize(), spacing = 0.dp) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).then(if (colors.isCinema) Modifier.recessedWell(rowShape)
            else Modifier.background(colors.ink.copy(.06f), CircleShape)).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            parts.forEachIndexed { i, part ->
                val active = selectedCategory == part.category
                Box(Modifier.weight(part.share.coerceAtLeast(.025f)).height(15.dp).clip(if (colors.isCinema) segmentThumbShape else RoundedCornerShape(4.dp))
                    .background(part.tone().copy(if (selectedCategory == null || active) 1f else .25f))
                    .testTag("slice-$i").semantics { selected = active; contentDescription = part.category }
                    .clickable {
                        selectedCategory = if (active) null else part.category
                        if (i >= 6) expanded = true
                    })
            }
        }
        parts.take(if (expanded) parts.size else 6).forEachIndexed { i, part ->
            if (i > 0) EmbossedDivider(Modifier.padding(start = if (colors.isCinema) 21.dp else 20.dp), color = colors.line)
            val active = selectedCategory == part.category
            val tone = part.tone()
            Row(Modifier.fillMaxWidth().testTag("format-$i").clip(rowShape).semantics { selected = active }
                .background(if (active) colors.amber.copy(.13f) else Color.Transparent)
                .clickable {
                    val ids = library.items.filter {
                        (s.selectedYear == null || it.viewingYear == s.selectedYear) && it.print.category == part.category
                    }.map { it.id }
                    model.visits((s.selectedYear?.let { "$it 年 · " } ?: "") + part.category, ids)
                }.heightIn(min = 46.dp).padding(horizontal = 4.dp, vertical = if (colors.isCinema) 10.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Box(Modifier.size(8.dp).background(tone, CircleShape))
                Box(Modifier.weight(1f)) {
                    FormatLabel(part.category, if (colors.dark) tone else androidx.compose.ui.graphics.lerp(tone, Color.Black, .28f))
                }
                Text("${part.count} 场", fontFamily = mono, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("${(part.share * 100).roundToInt()}%", fontFamily = mono, fontSize = 11.sp, color = colors.muted)
                Chevron(colors.muted, Modifier.size(10.dp))
            }
        }
        if (parts.size > 6) JournalTextButton({ expanded = !expanded }, Modifier.fillMaxWidth()) {
            Text(if (expanded) "收起制式列表 ⌃" else "展开其余 ${parts.size - 6} 种制式 ⌄", color = colors.accent, fontSize = 12.sp)
        }
    }
}

@Composable
private fun FavoriteCinemas(s: Statistics, library: Library, model: JournalModel) {
    val ranks = s.topCinemas
    var expanded by rememberSaveable { mutableStateOf(false) }
    StatHeading("常去影院") {
        Text("全部 ${s.uniqueCinemas} 家 ›", Modifier.testTag("allVenues").pillClick { model.venues(Page.Cinemas) },
            color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
    val top = ranks.firstOrNull()
    if (top == null) {
        StatCard { Text("暂无影院记录", color = colors.muted) }
        return
    }
    val percent = (100.0 * top.count / s.totalScreenings).roundToInt()
    FavoriteVenue(top.chain, top.name, remember(top, library) { top.logo(library) }, "最常去 · NO.1",
        "${top.region.ifBlank { "没填城市" }} · ${top.count} 场 · 占 $percent%", Modifier.testTag("rank-0")) {
        model.cinema(top.key)
    }
    if (ranks.size == 1) return
    Spacer(Modifier.height(if (colors.isCinema) 12.dp else 10.dp))
    StatCard(Modifier.animateContentSize(), spacing = 0.dp) {
        for (i in 1 until minOf(ranks.size, if (expanded) 10 else 5)) {
            if (i > 1) EmbossedDivider(Modifier.padding(start = if (colors.isCinema) 72.dp else 68.dp), color = colors.line)
            val rank = ranks[i]
            Row(Modifier.fillMaxWidth().testTag("rank-$i").clip(rowShape).clickable { model.cinema(rank.key) }
                .padding(horizontal = if (colors.isCinema) 4.dp else 0.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text((i + 1).toString().padStart(2, '0'), fontSize = 11.sp, fontFamily = mono,
                    color = if (i < 3) colors.accent else colors.muted)
                ChainMark(rank.chain, rank.name, remember(rank, library) { rank.logo(library) }, 32.dp)
                Column(Modifier.weight(1f)) {
                    Text(rank.name, fontWeight = FontWeight.Medium, fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(rank.region.ifBlank { "没填城市" }, color = colors.muted, fontSize = 11.sp)
                }
                Text("${rank.count} 场", fontSize = 14.sp, fontFamily = serif)
                Chevron(colors.muted, Modifier.size(10.dp))
            }
        }
        if (ranks.size > 5) JournalTextButton({ expanded = !expanded }, Modifier.fillMaxWidth()) {
            Text(if (expanded) "收起榜单 ⌃" else "展开前 ${ranks.size} 名 ⌄", color = colors.accent, fontSize = 12.sp)
        }
    }
}
