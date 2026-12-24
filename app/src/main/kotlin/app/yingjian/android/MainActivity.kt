package app.yingjian.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.DialogSceneStrategy
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val model by viewModels<JournalModel>()

    private var refreshedWindow = false

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // ColorOS 17 首次获焦后需要重新提交窗口参数，才能收到连续的返回进度。
        if (hasFocus && !refreshedWindow && android.os.Build.MANUFACTURER.equals("OPPO", ignoreCase = true)) {
            refreshedWindow = true
            window.attributes = window.attributes
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        acceptTicket(intent)
    }

    private fun acceptTicket(input: Intent) {
        if (input.action != Intent.ACTION_SEND || input.type?.startsWith("image/") != true) return
        val uri = IntentCompat.getParcelableExtra(input, Intent.EXTRA_STREAM, Uri::class.java)
            ?: input.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        if (uri?.scheme == "content") model.receivePhoto(uri) else model.shareUnavailable()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) acceptTicket(intent)
        setContent {
            val ui by model.state.collectAsStateWithLifecycle()
            ReportDrawnWhen { ui.shelf != null || ui.error != null }
            val dark = when (ui.appearance) {
                Appearance.System -> isSystemInDarkTheme()
                Appearance.Light -> false
                Appearance.Dark -> true
            }
            var reduced by remember { mutableStateOf(false) }
            val accessibility = remember { getSystemService(AccessibilityManager::class.java)!! }
            var reading by remember { mutableStateOf(accessibility.isTouchExplorationEnabled) }
            DisposableEffect(accessibility) {
                val listener = AccessibilityManager.TouchExplorationStateChangeListener { reading = it }
                accessibility.addTouchExplorationStateChangeListener(listener)
                onDispose { accessibility.removeTouchExplorationStateChangeListener(listener) }
            }
            LifecycleResumeEffect(Unit) {
                model.onActive()
                // 回到应用才唤起放映控制栏。取消返回也会恢复单个页面的生命周期。
                ui.screening?.reveal()
                reduced = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
                onPauseOrDispose { }
            }
            LaunchedEffect(model) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    while (true) {
                        model.refresh()
                        delay(60_000)
                    }
                }
            }
            val projecting = ui.screening != null
            JournalSystemBars(window, dark || projecting, projecting)
            JournalTheme(dark) {
                Box(Modifier.fillMaxSize().background(if (projecting) androidx.compose.ui.graphics.Color.Black else colors.paper)) {
                    CompositionLocalProvider(LocalFilms provides model.catalog, LocalReducedMotion provides (reduced || reading)) {
                        if (ui.shelf == null) Launch(ui, model) else Journal(ui, model, reduced || reading, reading)
                    }
                }
            }
        }
    }
}

@Composable
private fun Launch(ui: JournalState, model: JournalModel) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
        if (ui.error == null) {
            CircularProgressIndicator()
        } else {
            Text("暂时无法读取片库", color = colors.ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text(ui.error, color = colors.muted)
            Button(model::load, Modifier.testTag("retry")) { Text("重新读取") }
        }
    }
}

private val menuPages = setOf(Page.Search, Page.Editor, Page.Cinema, Page.Cinemas, Page.Titles, Page.Share, Page.Vision)

private val formPages = setOf(Page.Editor, Page.Settings, Page.Sync, Page.Keys, Page.Vision, Page.Privacy, Page.Share, Page.Poster)

// 导航被连续点击打断时，旧场景可能早于新页面离开。保留首页图层作为底图。
private class HomeLayer {
    private val idle = TicketMotion(Page.Home, null, null, null)
    private var x by mutableFloatStateOf(0f)
    private var motion by mutableStateOf(idle)
    private var preview by mutableStateOf(false)

    @Composable
    fun Scene(ticket: TicketMotion?, interactive: Boolean) {
        SideEffect {
            motion = ticket ?: idle
            preview = interactive
        }
        DisposableEffect(this) {
            onDispose {
                motion = idle
                preview = false
                x = 0f
            }
        }
        Spacer(Modifier.fillMaxSize().onGloballyPositioned { x = it.positionInRoot().x })
    }

    @Composable
    fun Content(
        ui: JournalState, model: JournalModel, bar: BarSlot, active: Boolean, reduced: Boolean,
        request: (Film) -> Unit
    ) {
        val shelf = ui.shelf ?: return
        CompositionLocalProvider(
            LocalTicketMotion provides if (reduced) null else motion,
            LocalBarSlot provides if (preview) null else bar
        ) {
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = x }
                .then(if (active || preview) Modifier else Modifier.clearAndSetSemantics {})
                .pageInput(Page.Home, model)) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                    Home(model, shelf, ui.sync, ui.appearance, ui.tickets, ui.returnTo, reduced || !active, request)
                }
                NavigationShade()
            }
        }
    }
}

@Composable
private fun Journal(ui: JournalState, model: JournalModel, reduced: Boolean, reading: Boolean) {
    var removing by remember { mutableStateOf<Film?>(null) }
    val request: (Film) -> Unit = { removing = it }
    // Navigation 3 会复用同一页面的 NavEntry，状态在页面执行时读取。
    val latest by rememberUpdatedState(ui)
    val dispatcher = checkNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher
    val gestures = dispatcher.transitionState.collectAsState()
    val size = LocalWindowInfo.current.containerSize
    val useSheet = with(LocalDensity.current) { size.width >= 720.dp.roundToPx() && size.height >= 540.dp.roundToPx() }
    val strategy = remember { DialogSceneStrategy<Page>() }
    val dialog = remember {
        DialogSceneStrategy.dialog(DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false))
    }
    val screens = ui.screens
    val detailExit = remember { DetailExitRegistry() }
    val bars = remember { Page.entries.associateWith { BarSlot() } }
    val home = remember { HomeLayer() }

    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalDetailExit provides detailExit) {
            home.Content(ui, model, bars.getValue(Page.Home), screens.last() == Page.Home, reduced, request)
            NavDisplay(backStack = screens, onBack = model::back, sceneStrategy = strategy,
                transitionSpec = {
                    val toDetail = targetState.entries.last().contentKey == Page.Detail.name
                    if (toDetail && !reduced) detailClickEnterTransition()
                    else pageTransition(toDetail, reduced)
                },
                popTransitionSpec = {
                    val exitingDetail = initialState.entries.lastOrNull()?.contentKey == Page.Detail.name
                    if (exitingDetail && detailExit.gestureExit) detailBackTransition()
                    else if (exitingDetail && !reduced) detailClickPopTransition()
                    else pageTransition(exitingDetail, reduced, returning = true)
                },
                predictivePopTransitionSpec = { edge ->
                    detailExit.edgeSign = if (edge == androidx.navigationevent.NavigationEvent.EDGE_RIGHT) -1f else 1f
                    val exiting = initialState.entries.lastOrNull()?.contentKey
                    // 地图先收面板/城市层，放映先翻回正面：页内返回时不叠加外层路由水平滑出。
                    val internalMap = exiting == Page.Map.name && (model.places.city != null || model.places.panel == -1)
                    val internalReel = exiting == Page.Screening.name && latest.screening?.back == true
                    detailExit.gestureExit = exiting == Page.Detail.name && !reduced
                    when {
                        internalMap || internalReel -> EnterTransition.None togetherWith ExitTransition.None
                        exiting == Page.Detail.name && !reduced -> detailBackTransition()
                        else -> pageTransition(exiting == Page.Detail.name, reduced, returning = true, edge = edge)
                    }
                },
                entryProvider = { page ->
                    val sheet = useSheet && page in formPages
                    NavEntry(page, contentKey = page.name, metadata = if (sheet) dialog else emptyMap()) {
                        val preview = !sheet && !reduced && isBackPreview(gestures)
                        val motion = if (reduced) null else ticketMotion(page, latest.detail, latest.tickets, preview)
                        if (page == Page.Home) {
                            home.Scene(motion, preview)
                            return@NavEntry
                        }
                        val bar = if (sheet || preview) null else bars.getValue(page)
                        CompositionLocalProvider(LocalTicketMotion provides motion, LocalBarSlot provides bar) {
                            val content: @Composable () -> Unit = {
                                when (page) {
                                    Page.Home -> Unit
                                    Page.Stats -> StatsScreen(latest, model, reduced)
                                    Page.Visits -> VisitsScreen(latest, model)
                                    Page.Share -> SharePreview(latest, model)
                                    Page.Screening -> ScreeningScreen(latest, model, reduced, reading)
                                    Page.Search -> SearchScreen(latest, model)
                                    Page.Cinemas, Page.Merges, Page.Cinema, Page.ChangeCinema, Page.Map, Page.Location ->
                                        VenueScreen(page, latest, model)
                                    Page.Titles -> TitlesScreen(latest, model)
                                    Page.Poster -> PosterChooser(latest, model, if (sheet) 0.dp else bottomInset)
                                    Page.Detail -> Detail(latest, model, reduced, request)
                                    Page.Editor -> Editor(latest, model)
                                    Page.Settings -> SettingsPanel(latest, model)
                                    Page.Privacy -> PrivacyPanel(latest, model)
                                    Page.Sync -> SyncPanel(latest, model)
                                    Page.Keys -> KeysPanel(latest, model)
                                    Page.Vision -> VisionPanel(latest, model)
                                }
                            }
                            val body: @Composable () -> Unit = {
                                if (page in menuPages) {
                                    val source = rememberHazeState()
                                    CompositionLocalProvider(LocalContentBackdrop provides source) {
                                        Box(Modifier.fillMaxSize().hazeSource(source).background(colors.paper)) { content() }
                                    }
                                } else content()
                            }
                            if (sheet) {
                                DialogSystemBars()
                                val back = backProgress(enabled = !latest.busy, onBack = model::back)
                                val sideBySide = page == Page.Editor && latest.editing?.ticket?.image != null
                                Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 28.dp),
                                    contentAlignment = Alignment.Center) {
                                    Box(Modifier.sizeIn(maxWidth = if (sideBySide) 1200.dp else 580.dp,
                                        maxHeight = if (sideBySide || page == Page.Share) 880.dp else 680.dp)
                                        .fillMaxSize().slideDownOnBack(back).clip(RoundedCornerShape(30.dp)).testTag("formSheet")) { body() }
                                }
                            } else {
                                val stage = page == Page.Screening
                                // 详情根容器自行绘制纸面底色并随整页图层裁切；外层不再铺不透明底色，以便手势期间透出底层列表。
                                val backdropColor = when {
                                    stage -> Modifier.background(androidx.compose.ui.graphics.Color.Black)
                                    page == Page.Detail -> Modifier
                                    else -> Modifier.background(colors.paper)
                                }
                                Box(Modifier.fillMaxSize().then(backdropColor)
                                    .then(if (page == Page.Detail) Modifier else Modifier.pageInput(page, model))
                                    .then(if (stage) Modifier else Modifier.imePadding())) {
                                    if (page == Page.Detail || page == Page.Map || stage) {
                                        body()
                                    } else {
                                        val sides = WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                                        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(sides))) {
                                            body()
                                        }
                                    }
                                    if (!stage) NavigationShade()
                                }
                            }
                        }
                    }
                })
            val active = screens.last { !useSheet || it !in formPages }
            WindowBar(active, bars, model)
        }
        // 写入时 JournalModel 不允许离开当前页，不预览无法提交的返回。
        BackHandler(enabled = ui.busy && ui.screens.size > 1) {}
        if (ui.undo != null && ui.sharing == null && ui.screening == null && ui.editing == null && ui.detail == null && ui.panel == null && ui.posterFor == null) {
            Surface(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp).widthIn(max = 560.dp),
                color = colors.ink, contentColor = colors.paper, shape = RoundedCornerShape(18.dp),
                shadowElevation = 5.dp) {
                Row(Modifier.padding(start = 18.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("已删除《${ui.undo.record.title}》", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                    TextButton(model::undo, Modifier.testTag("undo"), enabled = !ui.busy) {
                        Text("撤销", color = if (colors.dark) colors.accent else colors.amber, fontWeight = FontWeight.Bold)
                    }
                    IconButton(model::dismissUndo) { Icon(Icons.Default.Close, "关闭") }
                }
            }
        }
    }
    removing?.let { film ->
        JournalAlert(onDismissRequest = { removing = null }, title = { Text("删除这条记录？") },
            text = { Text("将从片库删除《${film.record.title}》在 ${film.record.date} 的观影记录。") },
            confirmButton = { TextButton({ removing = null; model.delete(film.id) }, Modifier.testTag("confirmDelete")) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { TextButton({ removing = null }) { Text("取消") } })
    }
    ui.error?.let { message ->
        JournalAlert(onDismissRequest = model::clearError, title = { Text("操作未完成") },
            text = { Text(message) }, confirmButton = { TextButton(model::clearError) { Text("返回") } })
    }
}
