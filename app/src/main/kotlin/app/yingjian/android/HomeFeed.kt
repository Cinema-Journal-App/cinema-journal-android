package app.yingjian.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal class RecordGrid(width: Dp, fontScale: Float, columns: PosterColumns, tickets: Boolean = false) {
    val wide = width >= 600.dp
    val narrow = width < 320.dp
    val margin = if (narrow) 10.dp else 16.dp
    val gap = if (narrow) 10.dp else if (tickets || wide) 18.dp else 14.dp
    private val content = width - margin * 2
    private val scale = fontScale.coerceAtLeast(1f)
    private fun capacity(min: Dp) = ((content + gap) / (min * scale + gap)).toInt().coerceAtLeast(1)

    // 自动列数按字号调整断点，避免跨过断点时因边距或间距增大反而少排一列。
    val automatic = when {
        width < 200.dp * scale -> 1
        width < 320.dp * scale -> 2
        width < 600.dp * scale -> 3
        else -> maxOf(4, capacity(150.dp))
    }
    val preferred = if (wide) columns.wide else columns.compact
    val limit = capacity(if (wide) 84.dp else 70.dp)
    val count = when {
        tickets -> ticketColumns(content, gap, scale)
        preferred == 0 -> automatic
        else -> minOf(preferred, limit)
    }
    val tileWidth = (content + gap) / count - gap
}

data class FeedRow(val key: String, val year: YearBlock, val films: List<Film>)
data class MonthMark(val year: Int, val month: Int, val row: Int, val target: Int)

class HomeFeed(library: Library, columns: Int) {
    val rows = mutableListOf<FeedRow>()
    val marks = mutableListOf<MonthMark>()
    val index = mutableMapOf<String, Int>()
    val headers = mutableMapOf<Int, Int>()

    init {
        // 刊头和轮播各占一行。一个月的第一场可能和上个月共用一行。
        for (section in library.sections) {
            val header = rows.size + 2
            headers[section.year] = header
            rows += FeedRow("year-${section.year}", section, emptyList())
            val months = mutableSetOf<Int>()
            val block = library.items.subList(section.start, section.start + section.count)
            for (films in block.chunked(columns)) {
                val row = rows.size + 2
                rows += FeedRow("row-${films.first().id}", section, films)
                for (film in films) {
                    index[film.id] = row
                    if (film.month in 1..12 && months.add(film.month)) {
                        val target = when {
                            marks.isEmpty() -> 0
                            months.size == 1 -> header
                            else -> row
                        }
                        marks += MonthMark(section.year, film.month, row, target)
                    }
                }
            }
        }
    }

    fun target(fraction: Float): MonthMark {
        if (fraction <= 0f) return marks.first()
        if (fraction >= 1f) return marks.last()
        val row = 2f + (rows.size - 1) * fraction
        return marks.minBy { abs(it.row - row) }
    }
}

@Composable
fun Timeline(feed: HomeFeed, list: LazyListState, modifier: Modifier) {
    if (feed.rows.size <= 12 || feed.marks.isEmpty()) return
    val scope = rememberCoroutineScope()
    val isScrolling = list.isScrollInProgress
    var shown by remember { mutableStateOf(false) }
    var dragging by remember(feed) { mutableStateOf<Float?>(null) }
    var jump by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(isScrolling, dragging != null) {
        if (isScrolling || dragging != null) shown = true
        else { delay(1600); shown = false }
    }
    val atTop by remember(list) { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    if (!shown || (atTop && dragging == null)) return
    BoxWithConstraints(modifier) {
        val travel = (maxHeight - 32.dp).coerceAtLeast(1.dp)
        val distance = with(androidx.compose.ui.platform.LocalDensity.current) { travel.toPx() }
        val idx by remember(feed, list) {
            derivedStateOf {
                if (!list.canScrollForward) feed.rows.lastIndex else (list.firstVisibleItemIndex - 2).coerceIn(0, feed.rows.lastIndex)
            }
        }
        val current = dragging?.let { feed.target(it) }
        val year by remember(feed, list) { derivedStateOf { feed.rows[idx].year.year } }
        val tint = colors.accent
        if (current != null) {
            Canvas(Modifier.fillMaxSize()) {
                for (pos in feed.headers.values) {
                    val y = 16.dp.toPx() + (pos - 2) * distance / feed.rows.lastIndex
                    drawLine(tint, androidx.compose.ui.geometry.Offset(size.width - 9.dp.toPx(), y),
                        androidx.compose.ui.geometry.Offset(size.width, y), 1.5.dp.toPx())
                }
            }
            Text("${current.year} 年 ${current.month} 月",
                Modifier.align(Alignment.TopEnd).offset { IntOffset((-60).dp.roundToPx(), (distance * (dragging ?: 0f)).roundToInt()) }
                    .frostedSurface(FrostKind.PaperTint, rowShape).padding(horizontal = 12.dp, vertical = 7.dp),
                fontSize = 13.sp, color = colors.ink)
        }
        val isDragging = dragging != null
        Box(Modifier.align(Alignment.TopEnd).offset {
                val position = dragging ?: (idx / feed.rows.lastIndex.toFloat())
                IntOffset(0, (distance * position).roundToInt())
            }
            .size(56.dp, 32.dp)
            .frostedSurface(FrostKind.PaperTint, if (colors.isCinema) rowShape else CircleShape, dragging = isDragging).testTag("timeline")
            .pointerInput(feed, distance) {
                detectVerticalDragGestures(onDragStart = {
                    dragging = if (!list.canScrollForward) 1f else
                        ((list.firstVisibleItemIndex - 2) / feed.rows.lastIndex.toFloat()).coerceIn(0f, 1f)
                }, onDragEnd = { dragging = null }, onDragCancel = { dragging = null }) { change, amount ->
                    change.consume()
                    val progress = ((dragging ?: 0f) + amount / distance).coerceIn(0f, 1f)
                    val mark = feed.target(progress)
                    dragging = progress
                    jump?.cancel()
                    jump = scope.launch { list.scrollToItem(mark.target) }
                }
            }, contentAlignment = Alignment.Center) {
            Text((current?.year ?: year).toString(), color = if (isDragging) Color.White else colors.ink,
                fontFamily = mono, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
    }
}
