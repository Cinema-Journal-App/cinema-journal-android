package app.yingjian.android

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.shadow.Shadow as DropShadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.material3.pulltorefresh.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch

@Composable
private fun Masthead(library: Library, wide: Boolean, model: JournalModel) {
    val pad = Modifier.fillMaxWidth().padding(horizontal = if (wide) 24.dp else 20.dp)
        .padding(top = 7.dp, bottom = 12.dp)
    if (wide) {
        Row(pad, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Wordmark()
            Counts(library, Modifier.width(300.dp), model)
        }
    } else {
        Column(pad, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Wordmark()
            Counts(library, Modifier.fillMaxWidth(), model)
        }
    }
}

@Composable
private fun Counts(library: Library, modifier: Modifier, model: JournalModel) {
    val cinema = colors.isCinema
    val panel = if (cinema) modifier.journalCard(RoundedCornerShape(colors.card)) else modifier
    Row(panel, horizontalArrangement = Arrangement.spacedBy(if (cinema) 0.dp else 8.dp)) {
        for ((count,label) in listOf(library.items.size to "部电影", library.cinemaCount to "家影院", library.regionCount to "座城市")) {
            if (colors.isCinema && label != "部电影") {
                EmbossedDivider(Modifier.height(36.dp).align(Alignment.CenterVertically), vertical = true)
            }
            val action = when (label) {
                "部电影" -> Modifier.testTag("titles").labelClick(onClickLabel = "片名纠错", onClick = model::titles)
                "家影院" -> Modifier.testTag("cinemas").labelClick(onClickLabel = "影院总览") { model.venues(Page.Cinemas) }
                else -> Modifier.testTag("cities").labelClick(onClickLabel = "观影地图") { model.venues(Page.Map) }
            }
            Column(Modifier.weight(1f).then(action).semantics(mergeDescendants = true) { contentDescription = "$count$label" }
                .then(if (cinema) Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp) else Modifier),
                horizontalAlignment = if (cinema) Alignment.CenterHorizontally else Alignment.Start) {
                Text(count.toString(), color = colors.ink, autoSize = TextAutoSize.StepBased(18.sp, if (cinema) 25.sp else 30.sp),
                    maxLines = 1, lineHeight = if (cinema) 29.sp else 35.sp, fontFamily = if (cinema) FontFamily.Default else serif)
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(label, color = colors.muted, fontSize = 11.sp, lineHeight = 15.sp)
                    Chevron(colors.accent, Modifier.size(8.dp))
                }
            }
        }
    }
}

@Composable
private fun SyncAction(status: SyncStatus, model: JournalModel) {
    val label = when {
        !status.configured -> "设置同步"
        status.running -> "正在同步"
        status.error != null -> "同步未完成，查看原因"
        status.pending -> "本机更改待同步"
        else -> "立即同步"
    }
    val pulse = if (status.running && !LocalReducedMotion.current) {
        val opacity by rememberInfiniteTransition(label = "同步").animateFloat(.45f, 1f,
            infiniteRepeatable(tween(620), RepeatMode.Reverse), label = "同步亮度")
        Modifier.graphicsLayer { alpha = opacity }
    } else Modifier
    BarButton(BarSymbol.Sync, label, {
        if (!status.configured || status.error != null || status.running) model.panel(Page.Sync)
        else model.syncNow()
    }, pulse.testTag("homeSync"), grouped = true,
        tint = if (colors.isCinema) colors.cinema.chromeIcon else if (status.error != null) colors.accent else colors.ink,
        longLabel = "查看同步状态和设置", onLongClick = { model.panel(Page.Sync) },
        badge = status.pending || status.error != null)
}

@Composable
private fun AppearancePicker(current: Appearance, choose: (Appearance) -> Unit) {
    if (LocalDensity.current.fontScale > 1.2f) {
        for (theme in Appearance.entries) {
            val selected = theme == current
            JournalMenuItem(text = { Text(theme.caption) }, onClick = { choose(theme) },
                modifier = Modifier.semantics { this.selected = selected },
                trailingIcon = { if (selected) Icon(Icons.Default.Check, null, tint = colors.accent) })
        }
        return
    }
    MenuSegmentedPicker(Appearance.entries, current, { it.caption }, choose,
        weight = { if (it == Appearance.System) 1.45f else 1f })
}

private enum class HomeSubmenu { Years, Columns }

@Composable
private fun ColumnPicker(grid: RecordGrid, back: () -> Unit, choose: (Int) -> Unit) {
    JournalMenuItem({ Text(if (grid.wide) "宽屏海报列数" else "窄屏海报列数") }, back,
        leadingIcon = { BarSymbol.Back.Draw(Modifier.size(20.dp).semantics { contentDescription = "返回" }) })
    EmbossedDivider(Modifier.padding(horizontal = 13.dp, vertical = 4.dp), color = colors.line)
    val choices = if (grid.wide) 3..8 else 2..4
    for (count in listOf(0) + choices) {
        val selected = grid.preferred == count
        if (count > grid.limit && !selected) continue
        val label = when {
            count == 0 -> "自动 · ${grid.automatic} 列"
            count > grid.limit -> "$count 列 · 当前 ${grid.limit} 列"
            else -> "$count 列"
        }
        JournalMenuItem({ Text(label) }, { choose(count) },
            Modifier.testTag("posterColumns-$count").semantics { this.selected = selected },
            trailingIcon = { if (selected) Icon(Icons.Default.Check, "已选", tint = colors.accent) })
    }
    Text("窄屏和宽屏分别设置", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        fontSize = 12.sp, color = colors.ink.copy(.85f))
}

@Composable
private fun TopControls(
    model: JournalModel, state: State<JournalState>, grid: RecordGrid,
    showTitle: Boolean, surface: FrostKind, onBarTap: () -> Unit, jumpTo: (Int) -> Unit
) {
    val context = LocalContext.current
    JournalBar(wordmark = !colors.isCinema && showTitle, onBarTap = onBarTap) {
        val ui = state.value
        val library = ui.shelf?.library ?: return@JournalBar
        val filled = library.items.isNotEmpty()
        if (colors.isCinema) {
            Box(Modifier.align(Alignment.CenterStart).padding(start = if (filled) 50.dp else 10.dp,
                end = if (filled) 144.dp else 96.dp)) {
                Wordmark(compact = true)
            }
        }
        if (filled) {
            BarButton(BarSymbol.Stats, "观影统计", model::stats, Modifier.align(Alignment.CenterStart).testTag("stats"),
                kind = surface)
        }
        BarGroup(Modifier.align(Alignment.CenterEnd), kind = surface) {
            if (filled) BarButton(BarSymbol.Search, "搜索与筛选", model::find, Modifier.testTag("search"), grouped = true)
            SyncAction(ui.sync, model)
            JournalMenu(Modifier.widthIn(min = 228.dp), anchor = { open ->
                BarButton(BarSymbol.More, "更多", open, Modifier.testTag("more"), grouped = true)
            }) { close ->
                var submenu by remember { mutableStateOf<HomeSubmenu?>(null) }
                if (submenu == HomeSubmenu.Columns) {
                    ColumnPicker(grid, { submenu = null }) { count ->
                        model.changePosterColumns(grid.wide, count)
                        close()
                    }
                    return@JournalMenu
                }
                if (submenu == HomeSubmenu.Years) {
                    JournalMenuItem({ Text("返回") }, { submenu = null },
                        leadingIcon = { BarSymbol.Back.Draw(Modifier.size(20.dp)) })
                    JournalMenuItem({ Text("回到顶部") }, { close(); jumpTo(0) })
                    for (section in library.sections) {
                        JournalMenuItem({ Text("${section.year} 年   ·   ${section.count} 部", fontSize = 14.sp) },
                            { close(); jumpTo(section.year) })
                    }
                    return@JournalMenu
                }
                if (filled) {
                    for (tickets in listOf(false, true)) {
                        val selected = tickets == ui.tickets
                        val name = if (tickets) "票根卡片" else "海报墙"
                        JournalMenuItem({ Text(name) }, {
                            close()
                            if (!selected) model.toggleLayout()
                        }, Modifier.testTag(if (tickets) "layout-tickets" else "layout-wall")
                            .semantics { this.selected = selected },
                            leadingIcon = { (if (tickets) BarSymbol.Ticket else BarSymbol.Grid).Draw(Modifier.size(20.dp)) },
                            trailingIcon = { if (selected) Icon(Icons.Default.Check, "已选", tint = colors.accent) })
                    }
                    if (!ui.tickets) {
                        JournalMenuItem({ Text("海报列数") }, { submenu = HomeSubmenu.Columns },
                            Modifier.testTag("posterColumns"), opensSubmenu = true,
                            leadingIcon = { BarSymbol.Columns.Draw(Modifier.size(20.dp)) },
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(if (grid.preferred == 0) "自动" else "${grid.count} 列", color = colors.ink.copy(.85f), fontSize = 13.sp)
                                    Chevron(colors.ink.copy(.75f), Modifier.size(10.dp))
                                }
                            })
                    }
                    JournalMenuItem({ Text("跳转年份") }, { submenu = HomeSubmenu.Years },
                        Modifier.testTag("jumpYear"), opensSubmenu = true,
                        leadingIcon = { BarSymbol.Calendar.Draw(Modifier.size(20.dp)) },
                        trailingIcon = { Chevron(colors.muted, Modifier.size(10.dp)) })
                    EmbossedDivider(Modifier.padding(horizontal = 13.dp, vertical = 4.dp), color = colors.line)
                    JournalMenuItem(text = { Text("放映全部") }, modifier = Modifier.testTag("playAll"),
                        leadingIcon = { BarSymbol.Play.Draw(Modifier.size(20.dp)) },
                        onClick = { close(); model.play() })
                    JournalMenuItem(text = { Text("随机放映") }, modifier = Modifier.testTag("playRandom"),
                        leadingIcon = { ShuffleGlyph(Modifier.size(20.dp), colors.ink) },
                        onClick = { close(); model.play(random = true) })
                    JournalMenuItem(text = { Text("外屏票夹") }, modifier = Modifier.testTag("coverFlow"),
                        leadingIcon = { TicketMark(Modifier.size(20.dp), colors.ink) },
                        onClick = {
                            close()
                            context.startActivity(android.content.Intent(context, CoverFlowActivity::class.java)
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        })
                    JournalMenuItem(text = { Text("观影统计") }, leadingIcon = { BarSymbol.Stats.Draw(Modifier.size(20.dp)) },
                        onClick = { close(); model.stats() })
                    EmbossedDivider(Modifier.padding(horizontal = 13.dp, vertical = 4.dp), color = colors.line)
                }
                JournalMenuItem(text = { Text("设置") }, modifier = Modifier.testTag("settings"),
                    leadingIcon = { Icon(Icons.Default.Settings, null, Modifier.size(21.dp), tint = colors.ink) },
                    onClick = { close(); model.panel(Page.Settings) })
                ThemeStylePicker(ui.themeStyle) { close(); model.changeThemeStyle(it) }
                AppearancePicker(ui.appearance) { close(); model.changeTheme(it) }
                EmbossedDivider(Modifier.padding(horizontal = 13.dp, vertical = 4.dp), color = colors.line)
                JournalMenuItem(text = { Text("新增记录") }, leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(21.dp), tint = colors.ink) },
                    onClick = { close(); model.edit() })
            }
        }
    }
}

@Composable
private fun AddRecordButton(onClick: () -> Unit, shortcuts: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val down by interaction.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val press by animateFloatAsState(if (down) 1f else 0f,
        if (reduced) snap() else tween(180), label = "新增按压")
    val dark = colors.dark
    val gradient = remember(dark) {
        Brush.linearGradient(if (dark) listOf(Color(0xFFFBBF24), Color(0xFFD97706))
            else listOf(Color(0xFFC8610B), Color(0xFF9A4407)))
    }
    val haptic = LocalHapticFeedback.current
    val ink = if (dark) Color.Black.copy(.88f) else Color.White
    Box(Modifier.size(56.dp).testTag("add").semantics { contentDescription = "新增记录" }
        .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClick = { haptic.performHapticFeedback(HapticFeedbackType.Confirm); onClick() },
            onLongClickLabel = "识票快捷菜单", onLongClick = shortcuts)) {
        Canvas(Modifier.fillMaxSize().graphicsLayer {
            scaleX = if (reduced) 1f else 1f - press * .09f
            scaleY = scaleX
        }.dropShadow(CircleShape, DropShadow(14.dp, colors.accent.copy(if (dark) .38f else .32f), offset = DpOffset(0.dp, 7.dp)))
            .dropShadow(CircleShape, DropShadow(6.dp, Color.Black.copy(.18f), offset = DpOffset(0.dp, 3.dp)))
            .background(gradient, CircleShape)
            .border(1.dp, Color.White.copy(if (dark) .28f else .22f), CircleShape)) {
            val arm = 11.dp.toPx()
            val width = 2.8.dp.toPx()
            drawLine(ink, center - Offset(arm, 0f), center + Offset(arm, 0f), width, StrokeCap.Round)
            drawLine(ink, center - Offset(0f, arm), center + Offset(0f, arm), width, StrokeCap.Round)
            if (press > 0f) drawCircle(Color.Black.copy(.04f * press))
        }
    }
}

@Composable
private fun EmptyLibrary(model: JournalModel, configured: Boolean, scroll: ScrollState) {
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val muted = colors.muted
        Canvas(Modifier.size(55.dp)) {
            val u = size.width / 24f
            for (n in 0..1) drawLine(muted, Offset((4+n)*u,(3-n*2.4f)*u), Offset((20-n)*u,(3-n*2.4f)*u), 1.4f*u, StrokeCap.Round)
            drawRoundRect(muted, Offset(u,u*6), Size(22*u,16*u), CornerRadius(2*u),style = Stroke(1.7f*u))
            for (x in listOf(5,19)) drawLine(muted,Offset(x*u,6*u), Offset(x*u,22*u),1.5f*u)
            for (y in listOf(10,14,18)) {
                drawLine(muted,Offset(u,y*u), Offset((if(y==14)23 else 5)*u,y*u),1.35f*u)
                drawLine(muted,Offset(19*u,y*u), Offset(23*u,y*u),1.35f*u)
            }
        }
        Spacer(Modifier.height(19.dp))
        Text("还没有观影记录", fontWeight = FontWeight.Bold, fontSize = 22.sp, color = colors.ink)
        Spacer(Modifier.height(7.dp))
        Text("记下第一场电影，或设置同步，取回其他设备上的记录", textAlign = TextAlign.Center, fontSize = 14.sp, color = colors.muted)
        Spacer(Modifier.height(18.dp))
        JournalButton({ model.edit() }, Modifier.testTag("add")) { Text("新增记录", fontSize = 16.sp) }
        JournalTextButton({ model.panel(Page.Sync) }, Modifier.testTag("emptySync")) {
            Text(if (configured) "同步设置" else "设置同步", color = colors.accent)
        }
        Spacer(Modifier.height(68.dp))
    }
}

@Composable
private fun YearHeading(section: YearBlock, wide: Boolean, narrow: Boolean, model: JournalModel, feed: HomeFeed, jump: (Int) -> Unit) {
    val months = remember(feed, section.year) { feed.marks.filter { it.year == section.year } }
    val cinema = colors.isCinema
    val margin = if (narrow) 10.dp else if (cinema) 16.dp else if (wide) 24.dp else 20.dp
    val sectionBar = if (cinema) Modifier.fillMaxWidth().padding(horizontal = margin).padding(top = 22.dp, bottom = 10.dp)
    else Modifier.padding(horizontal = margin)
        .padding(top = if (narrow) 10.dp else 31.dp, bottom = if (narrow) 8.dp else 16.dp)
    Column(sectionBar) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            JournalMenu(Modifier.heightIn(max = 410.dp), enabled = months.isNotEmpty(), anchor = { open ->
                Row(Modifier.testTag("months-${section.year}")
                    .labelClick(enabled = months.isNotEmpty(), onClickLabel = "跳转月份", onClick = open)
                    .semantics { heading(); contentDescription = "${section.year}年，跳转月份" },
                    verticalAlignment = Alignment.CenterVertically) {
                    val yearSize = with(LocalDensity.current) { if (narrow) 30.dp.toSp() else 52.dp.toSp().value.coerceAtMost(47f).sp }
                    Text(section.year.toString(), fontFamily = if (cinema) FontFamily.Default else serif,
                        fontWeight = if (cinema) FontWeight.Bold else null, fontSize = if (cinema) 26.sp else yearSize, color = colors.ink, maxLines = 1)
                    if (months.isNotEmpty()) Icon(Icons.Default.ArrowDropDown, null, Modifier.size(16.dp), colors.muted)
                }
            }) { close ->
                months.forEach { mark ->
                    JournalMenuItem(text = { Text("${mark.year} 年 ${mark.month} 月") },
                        modifier = Modifier.testTag("month-${mark.year}-${mark.month}"),
                        onClick = { close(); jump(mark.row) })
                }
            }
            Row(Modifier.testTag("play-${section.year}")
                .pillClick(PaddingValues(start = 4.dp, end = 8.dp, top = if (cinema || narrow) 6.dp else 15.dp, bottom = 5.dp)) {
                    model.play(year = section.year)
                }.clearAndSetSemantics { contentDescription = "放映 ${section.year} 年" }
                .then(if (cinema) Modifier.tactileSurface(colors.cinema.control.copy(border = colors.accent), rowShape, elevation = 0.dp)
                    else Modifier.border(1.dp, colors.accent.copy(alpha = .45f), CircleShape))
                .padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(15.dp), tint = colors.accent)
                Text("放映", fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
            }
            if (cinema) {
                val summary = listOf("${section.count} 部", section.spendLabel).filter { it.isNotEmpty() }
                Text(summary.joinToString(" · "), Modifier.weight(1f), fontFamily = mono, color = colors.ink,
                    textAlign = TextAlign.End, maxLines = 1, autoSize = TextAutoSize.StepBased(8.sp, 12.sp))
            } else Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text("${section.count} 部", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.ink)
                if (section.spendLabel.isNotEmpty()) Text(section.spendLabel, fontFamily = mono, color = colors.muted,
                    maxLines = 1, autoSize = TextAutoSize.StepBased(8.sp, 11.sp))
            }
        }
        EmbossedDivider(Modifier.padding(top = 8.dp), color = colors.line)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Home(
    model: JournalModel, ui: JournalState, featured: String?, reducedMotion: Boolean, confirmDelete: (Film) -> Unit,
    aboveFeed: @Composable BoxScope.() -> Unit
) {
    val shelf = ui.shelf ?: return
    val library = shelf.library
    val tickets = ui.tickets
    val sync = ui.sync
    val returnTo = ui.returnTo
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val showTitle by remember { derivedStateOf { list.firstVisibleItemIndex >= 2 } }
    var anchor by rememberSaveable { mutableStateOf<String?>(null) }
    var previousColumns by rememberSaveable { mutableIntStateOf(0) }
    var actions by remember { mutableStateOf<Film?>(null) }
    // 窗口顶栏在首页测量前就会显示，返回时直接读取最新的片库和同步配置。
    val latest = rememberUpdatedState(ui)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val window = LocalWindowInfo.current.containerSize
        val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        val direction = LocalLayoutDirection.current
        val density = LocalDensity.current
        val fontScale = density.fontScale
        val width = maxWidth - with(density) {
            (sides.getLeft(this, direction) + sides.getRight(this, direction)).toDp()
        }
        val grid = RecordGrid(width, fontScale, ui.posterColumns, tickets)
        val wide = grid.wide
        val inlineTotals = width >= 600.dp * fontScale
        val narrow = grid.narrow
        val margin = grid.margin
        val count = grid.count
        val feed = remember(shelf, count) { HomeFeed(library, count) }
        // 预览期间列表保持原位，提交返回后才滚动到当前场次。
        val motion = LocalTicketMotion.current
        val destination = motion?.destination
        val registry = LocalDetailExit.current
        LaunchedEffect(feed, returnTo) {
            val saved = returnTo ?: anchor
            val row = feed.index[saved]
            val regroup = previousColumns != count && returnTo == null
            previousColumns = count
            // 同一场次既可能出现在轮播，也可能在几屏外的列表里。保留仍在屏幕上的入口。
            val visible = list.layoutInfo.visibleItemsInfo
            val keepHero = returnTo != null && returnTo == featured && visible.any { it.key == "hero" } &&
                (motion == null || registry?.sources?.get(sourcePosterWindowKey(Page.Home, returnTo, true))
                    ?.rect?.overlaps(Rect(Offset.Zero, window.toSize())) == true)
            if (!keepHero && row != null && (regroup || visible.none { it.index == row })) {
                // 换列发生在测量期间，让新行在本次排版时直接定位到原场次。
                list.requestScrollToItem(row)
            }
            returnTo?.let(model::returned)
            snapshotFlow { list.firstVisibleItemIndex }.collect { top ->
                // 展开后原场次可能移到行中，再次合上时仍以它为准。
                if (feed.index[anchor] != top) {
                    anchor = if (top < 2) null else feed.rows.getOrNull(top - 2)?.films?.firstOrNull()?.id
                        ?: feed.rows.getOrNull(top - 1)?.films?.firstOrNull()?.id
                }
            }
        }
        val header = topInset + barHeight
        val emptyScroll = if (library.items.isEmpty()) rememberScrollState() else null
        val backdrop = rememberHazeState()
        CompositionLocalProvider(LocalContentBackdrop provides backdrop) {
            // 取样层覆盖整个窗口，横屏挖孔只影响内容和按钮的布局。
            Box(Modifier.fillMaxSize().hazeSource(backdrop).cinemaCanvas().windowInsetsPadding(sides)) {
                if (emptyScroll != null) {
                    Box(Modifier.fillMaxSize().padding(top = header, bottom = bottomInset)) {
                        EmptyLibrary(model, sync.configured, emptyScroll)
                    }
                } else {
                    val refresh = rememberPullToRefreshState()
                    Box(Modifier.fillMaxSize().pullToRefresh(sync.running, refresh, sync.configured,
                        onRefresh = model::syncNow)) {
                        key(tickets) {
                            LazyColumn(Modifier.fillMaxSize().testTag("feed"), state = list, contentPadding = PaddingValues(top = header, bottom = (if (narrow) 26.dp else 112.dp) + bottomInset)) {
                                item("masthead") {
                                    if (colors.isCinema) Counts(library, Modifier.fillMaxWidth().padding(horizontal = margin).padding(top = 14.dp), model)
                                    else if (narrow) Counts(library, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), model)
                                    else Masthead(library, inlineTotals, model)
                                }
                                item("hero") { Box(Modifier.padding(top = if (colors.isCinema) 12.dp else 6.dp)) { Hero(shelf, wide, reducedMotion || destination != null, model, narrow) } }
                                items(feed.rows, key = { it.key }, contentType = { it.films.isEmpty() }) { row ->
                                    if (row.films.isEmpty()) {
                                        YearHeading(row.year, wide, narrow, model, feed) { index ->
                                            scope.launch { list.scrollToItem(index) }
                                        }
                                    } else {
                                        val first = row.films.first().id == library.items[row.year.start].id
                                        Row(Modifier.fillMaxWidth().padding(horizontal = margin).padding(top = if (first) 0.dp else if (narrow) 12.dp else if (colors.isCinema) 14.dp else if (tickets) 18.dp else 22.dp),
                                            horizontalArrangement = Arrangement.spacedBy(grid.gap)) {
                                            row.films.forEach { film ->
                                                val tile = Modifier.weight(1f).testTag("film-${film.id}")
                                                val open = { model.open(film.id) }
                                                val manage = { actions = film }
                                                if (tickets) TicketCard(film, wide, grid.tileWidth, tile, manage, open)
                                                else PosterTile(film, tile, reducedMotion, manage, open)
                                            }
                                            repeat(count - row.films.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    }
                                }
                            }
                        }
                        if (refresh.distanceFraction > 0f && !sync.running) {
                            PullToRefreshDefaults.Indicator(refresh, false, Modifier.align(Alignment.TopCenter).padding(top = header),
                                containerColor = colors.surface, color = colors.accent)
                        }
                    }
                }
                aboveFeed()
            }
            val paper = colors.paper
            val wordmarkFits = width >= 352.dp + 112.dp * fontScale
            val frosted = wide || wordmarkFits
            val returnToTop: () -> Unit = {
                scope.launch {
                    if (emptyScroll != null) {
                        if (reducedMotion) emptyScroll.scrollTo(0) else emptyScroll.animateScrollTo(0)
                    } else if (reducedMotion) list.scrollToItem(0) else list.animateScrollToItem(0)
                }
            }
            if (colors.isCinema) Spacer(Modifier.fillMaxWidth().height(header).cinemaChromeBar()
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "回到顶部", onClick = returnToTop))
            else if (frosted) {
                val fade = 28.dp
                Spacer(Modifier.fillMaxWidth().height(header + fade).graphicsLayer {
                    alpha = if (list.firstVisibleItemIndex > 0) 1f
                        else (list.firstVisibleItemScrollOffset / fade.toPx()).coerceIn(0f, 1f)
                }.frostedHeader(backdrop))
            } else {
                Spacer(Modifier.fillMaxWidth().height(header + 8.dp).background(Brush.verticalGradient(
                    0f to paper.copy(.84f), .53f to paper.copy(.42f), .86f to paper.copy(.19f), 1f to paper.copy(0f)
                )))
            }
            Box(Modifier.fillMaxWidth().windowInsetsPadding(sides).padding(top = topInset)) {
                TopControls(model, latest, grid, showTitle && wordmarkFits,
                    if (frosted) FrostKind.HeaderControl else FrostKind.Toolbar, returnToTop) { year ->
                    scope.launch { list.scrollToItem(feed.headers[year] ?: 0) }
                }
            }
            if (library.items.isNotEmpty() && !narrow) Box(Modifier.fillMaxSize().windowInsetsPadding(sides)) {
                Timeline(feed, list, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(190.dp).padding(top = header + 12.dp, bottom = bottomInset + 100.dp, end = 4.dp))
                val addEnd = if (tickets && count > 1) margin else 20.dp
                if (colors.isCinema) key(ui.screens.last() == Page.Home) {
                    RadialFab(addEnd, bottomInset + 16.dp) { model.edit(action = it) }
                } else Box(Modifier.align(Alignment.BottomEnd).padding(end = addEnd, bottom = bottomInset + 16.dp)) {
                    JournalMenu(anchor = { open -> AddRecordButton({ model.edit() }, open) }) { close ->
                        JournalMenuItem(text = { Text("从相册识票") }, modifier = Modifier.testTag("quickAlbum"),
                            leadingIcon = { JournalImage("action_album", "", Modifier.size(20.dp), colors.accent) },
                            onClick = { close(); model.edit(action = TicketAction.Pick) })
                        JournalMenuItem(text = { Text("扫描纸质票") }, modifier = Modifier.testTag("quickCamera"),
                            leadingIcon = { JournalImage("action_camera", "", Modifier.size(20.dp), colors.accent) },
                            onClick = { close(); model.edit(action = TicketAction.Capture) })
                        JournalMenuItem(text = { Text("手动录入") }, modifier = Modifier.testTag("quickManual"),
                            leadingIcon = { Icon(Icons.Default.Edit, null, tint = colors.accent) },
                            onClick = { close(); model.edit() })
                    }
                }
            }
        }
    }
    actions?.let { film ->
        JournalAlert(onDismissRequest = { actions = null }, title = { Text(film.record.title) },
            text = { Column {
                Text(film.fullDate)
                JournalTextButton({ actions = null; model.play(film.viewingYear, film.id) }, Modifier.testTag("playFrom")) {
                    Icon(Icons.Default.PlayArrow, null)
                    Text("从这场开始放映 ${film.viewingYear} 年")
                }
            } }, confirmButton = {
                JournalTextButton({ actions = null; model.edit(film) }) { Text("编辑") }
            }, dismissButton = {
                Row {
                    JournalTextButton({ actions = null }) { Text("取消") }
                    JournalTextButton({ actions = null; confirmDelete(film) }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                }
            })
    }
}

@Composable
private fun <T> MenuSegmentedPicker(
    options: List<T>, current: T, caption: (T) -> String, choose: (T) -> Unit,
    weight: (T) -> Float = { 1f }, tag: ((T) -> String)? = null
) {
    val cinema = colors.isCinema
    val track = if (cinema) Modifier.height(42.dp).recessedWell(rowShape)
        else Modifier.background(colors.ink.copy(.09f), CircleShape)
    val thumb = segmentThumbShape
    Row(Modifier.fillMaxWidth().padding(7.dp, 4.dp).selectableGroup().then(track).padding(3.dp)) {
        for (option in options) {
            val active = option == current
            val select = { choose(option) }
            val item = Modifier.weight(weight(option))
            val face = when {
                cinema && active -> item.fillMaxHeight().tactileSurface(colors.cinema.control, thumb, elevation = 1.5.dp)
                cinema -> item.fillMaxHeight().clip(thumb)
                else -> item.heightIn(min = if (tag == null) 42.dp else 40.dp).clip(CircleShape)
                    .then(if (active) Modifier.background(colors.surface, CircleShape) else Modifier)
            }
            Row(face.then(if (tag == null) Modifier else Modifier.testTag(tag(option))).menuOption(select)
                .selectable(active, role = Role.RadioButton, onClick = select),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                Text(caption(option), color = if (active) colors.accent else colors.ink, fontSize = 13.sp,
                    maxLines = if (tag == null) 1 else Int.MAX_VALUE,
                    fontWeight = if (!active) FontWeight.Normal else if (tag != null) FontWeight.Bold else FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ThemeStylePicker(current: ThemeStyle, choose: (ThemeStyle) -> Unit) {
    val haptic = LocalHapticFeedback.current
    MenuSegmentedPicker(ThemeStyle.entries, current, { it.caption }, {
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        choose(it)
    }, tag = { "quickStyle-${it.key}" })
}
