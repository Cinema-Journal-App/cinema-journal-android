package app.yingjian.android

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch

@Composable
fun Hero(shelf: Shelf, wide: Boolean, mutedMotion: Boolean, model: JournalModel, narrow: Boolean) {
    val library = shelf.library
    // Pager 的总页数和布局阶段的 key 必须读取同一份片单。
    val slides by rememberUpdatedState(library.featured)
    if (slides.isEmpty()) return
    val pager = rememberPagerState { slides.size }
    var progress by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    val press = remember { MutableInteractionSource() }
    val holding by press.collectIsPressedAsState()
    val dragging by pager.interactionSource.collectIsDraggedAsState()
    val shape = colors.cardShape(if (wide) 24.dp else 22.dp)
    val h = (if (wide) 320.dp else if (narrow) 150.dp else 214.dp) + 110.dp * (LocalDensity.current.fontScale - 1).coerceAtLeast(0f)
    LaunchedEffect(shelf.seed) {
        if (shelf.seed != 0L) pager.scrollToPage(0)
    }
    LaunchedEffect(owner, pager.settledPage, slides, mutedMotion, holding, dragging, shelf.seed) {
        if (mutedMotion || dragging || holding || slides.size <= 1) {
            progress = 1f
            return@LaunchedEffect
        }
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // 轮播是持续动画，进度条与翻页共用前台帧时钟。
            progress = 0f
            val start = withInfiniteAnimationFrameNanos { it }
            while (progress < 1f) {
                progress = withInfiniteAnimationFrameNanos { now ->
                    ((now - start) / 7_000_000_000f).coerceAtMost(1f)
                }
            }
            val next = (pager.currentPage + 1) % slides.size
            if (next == 0) pager.scrollToPage(next) else pager.animateScrollToPage(next)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = if (narrow) 10.dp else 16.dp)
        .then(if (colors.isCinema) Modifier.journalCard(shape) else Modifier.shadow(18.dp, shape).clip(shape)).height(h)) {
        val compact = !wide && maxWidth < 332.dp * LocalDensity.current.fontScale
        HorizontalPager(state = pager, key = { slides[it].id }, modifier = Modifier.fillMaxSize()) { page ->
            val slide = slides[page]
            val film = library.byId.getValue(slide.id)
            Box(Modifier.fillMaxSize().clipToBounds().background(Brush.linearGradient(listOf(hex(film.topColor), hex(film.bottomColor))))
                .clickable(press, indication = ripple(color = Color.White), onClickLabel = "查看场次") { model.open(film.id, featured = true) }
                .testTag("featured-${film.id}")
                .clearAndSetSemantics { contentDescription = "${slide.caption}，${film.spokenSummary}" }) {
                CoverImage(film.poster?.poster, 342, Modifier.matchParentSize().scale(1.25f).blur(42.dp), backdrop = true)
                Box(Modifier.matchParentSize().background(Brush.linearGradient(
                    listOf(Color(0xCC000000), Color(0x87000000), Color(0x66000000))))
                    .background(Brush.verticalGradient(0.42f to Color.Transparent, 1f to Color(0x77000000))))
                Row(Modifier.fillMaxSize().padding(when {
                    wide -> PaddingValues(28.dp)
                    narrow -> PaddingValues(10.dp, 10.dp, 10.dp, 40.dp)
                    else -> PaddingValues(16.dp, 16.dp, 16.dp, 42.dp)
                }),
                    verticalAlignment = if (wide) Alignment.Bottom else Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (wide) 28.dp else if (narrow) 9.dp else 14.dp)) {
                    Poster(film, Modifier.width(if (wide) 176.dp else if (narrow) minOf(65.dp, this@BoxWithConstraints.maxWidth * .3f) else 100.dp).aspectRatio(2f/3).posterFlight(film.id, featured = true),
                        shadow = 14.dp, size = if (wide) 500 else 342)
                    Column(Modifier.weight(1f).padding(bottom = if (wide) 19.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!narrow) TicketMark(Modifier.size(15.dp), colors.amber)
                            Text(slide.caption, Modifier.weight(1f), fontSize = if (wide) 13.sp else 11.sp,
                                color = colors.amber, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!wide && !compact) Text("第 ${film.ordinal} 部", fontSize = 10.sp, fontFamily = mono, color = Color.White.copy(alpha = .64f))
                        }
                        Text(film.record.title, fontSize = if (wide) 30.sp else if (narrow) 16.sp else 20.sp,
                            lineHeight = if (wide) 35.sp else if (narrow) 19.sp else 24.sp, letterSpacing = 0.sp, color = Color.White, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (narrow) film.record.date else listOf(film.fullDate, film.record.cinema).filter { it.isNotBlank() }.joinToString(" · "),
                            fontSize = if (wide) 14.sp else 11.5.sp, lineHeight = 16.sp, color = Color.White.copy(alpha = .84f), letterSpacing = 0.sp,
                            maxLines = if (wide || compact) 2 else 1, overflow = TextOverflow.Ellipsis)
                        if (!narrow && slide.label == "观影随笔" && film.record.note != null) {
                            Text("“${film.record.note}”", fontSize = if (wide) 13.sp else 11.sp, lineHeight = 15.sp,
                                maxLines = if (wide) 2 else 1, overflow = TextOverflow.Ellipsis, color = Color.White.copy(alpha = .8f))
                        }
                        if (!narrow) CompactTags(film, true)
                    }
                }
                if (wide) {
                    Column(Modifier.align(Alignment.TopEnd).padding(24.dp), horizontalAlignment = Alignment.End) {
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("第", Modifier.padding(bottom = 8.dp), fontSize = 11.sp, color = Color.White.copy(.72f))
                            Text(film.ordinal.toString(), fontSize = 52.sp, lineHeight = 54.sp, fontFamily = serif,
                                color = Color.White.copy(.9f))
                            Text("部", Modifier.padding(bottom = 8.dp), fontSize = 11.sp, color = Color.White.copy(.72f))
                        }
                        Text("${film.viewingYear} 年第 ${film.yearOrdinal} 部", color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
                    }
                }
            }
        }
        if (slides.size > 1 || library.canShuffle) {
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)
                .then(if (colors.isCinema) Modifier else Modifier.clip(CircleShape).background(Color.Black.copy(alpha = .32f))).height(28.dp).padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                slides.forEachIndexed { i, slide ->
                    val current = pager.currentPage == i
                    val interaction = remember { MutableInteractionSource() }
                    Box(Modifier.width(if (current) 33.dp else 15.dp).fillMaxHeight()
                        .semantics { contentDescription = "推荐 ${i+1}，${slide.caption}"; selected = current }
                        .clickable(interaction, indication = null) {
                            scope.launch { if (mutedMotion) pager.scrollToPage(i) else pager.animateScrollToPage(i) }
                        },
                        contentAlignment = Alignment.Center) {
                        Spacer(Modifier.size(if (current) 33.dp else 15.dp, 15.dp).clip(chipShape)
                            .indication(interaction, ripple(bounded = false, color = Color.White)))
                        if (colors.isCinema) {
                            val orange = colors.amber
                            Spacer(Modifier.size(if (current) 29.dp else 11.dp, 2.5.dp)
                                .background(Color.White.copy(.56f)).drawBehind {
                                    if (current) drawRect(orange, size = size.copy(width = size.width * progress))
                                })
                        } else Box(Modifier.size(if (current) 27.dp else 6.dp, 6.dp).clip(CircleShape)
                            .background(Color.White.copy(alpha = if (current) .3f else .45f))
                            .drawBehind {
                                if (current) drawRoundRect(Color.White, size = size.copy(width = size.width * progress),
                                    cornerRadius = CornerRadius(size.height / 2))
                            })
                    }
                }
                if (library.canShuffle) {
                    Spacer(Modifier.padding(start = 4.dp).width(1.dp).height(11.dp).background(Color.White.copy(alpha = .28f)))
                    Box(Modifier.fillMaxHeight().padding(start = 4.dp).width(25.dp).clip(chipShape)
                        .clickable(interactionSource = null, indication = ripple(color = Color.White)) { model.refresh(true) },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Refresh, "换一批推荐", tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun TicketMark(modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cut = Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(Offset(0f, h*.5f), w*.12f))
            addOval(androidx.compose.ui.geometry.Rect(Offset(w, h*.5f), w*.12f))
        }
        val ticket = Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(0f,h*.17f,w,h*.83f,androidx.compose.ui.geometry.CornerRadius(w*.1f)))
        }
        drawPath(Path.combine(PathOperation.Difference,ticket,cut),color,
            style = androidx.compose.ui.graphics.drawscope.Stroke(w*.08f))
        drawLine(color,Offset(w*.66f,h*.19f), Offset(w*.66f,h*.81f),w*.07f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(w*.10f,w*.07f)))
    }
}
