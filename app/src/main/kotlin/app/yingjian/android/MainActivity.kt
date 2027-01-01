package app.yingjian.android

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.window.OnBackInvokedDispatcher
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import kotlinx.coroutines.CancellationException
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.core.content.IntentCompat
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

abstract class JournalActivity : ComponentActivity() {
    private var refreshedWindow = false
    private var xiaomiBack: OnBackInvokedDispatcher? = null

    @RequiresApi(33)
    override fun getOnBackInvokedDispatcher(): OnBackInvokedDispatcher =
        xiaomiBack ?: super.getOnBackInvokedDispatcher()

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // ColorOS 17 首次获焦后需要重新提交窗口参数，才能收到连续的返回进度。
        if (hasFocus && !refreshedWindow && Build.MANUFACTURER.equals("OPPO", ignoreCase = true)) {
            refreshedWindow = true
            window.attributes = window.attributes
        }
    }

    protected var reduced by mutableStateOf(false)
        private set
    protected var reading by mutableStateOf(false)
        private set
    private val accessibility by lazy { getSystemService(AccessibilityManager::class.java)!! }
    private val listener = AccessibilityManager.TouchExplorationStateChangeListener { reading = it }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Activity.onCreate 先在原始窗口注册返回桌面的系统回调。AndroidX 随后的 ON_CREATE 才接入进度修正。
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 34 && isXiaomiDevice()) {
            xiaomiBack = XiaomiBackDispatcher(super.getOnBackInvokedDispatcher(), this)
        }
        enableEdgeToEdge()
        reading = accessibility.isTouchExplorationEnabled
        accessibility.addTouchExplorationStateChangeListener(listener)
    }

    override fun onResume() {
        super.onResume()
        reduced = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }

    override fun onDestroy() {
        accessibility.removeTouchExplorationStateChangeListener(listener)
        super.onDestroy()
    }
}

class MainActivity : JournalActivity() {
    private val model by viewModels<JournalModel>()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!routeCover(intent)) acceptIntent(intent)
    }

    // 外屏桌面未启用第二入口时，普通桌面图标也直达票夹。
    private fun routeCover(input: Intent): Boolean {
        if (input.action != Intent.ACTION_MAIN || !onFlipCover()) return false
        openCover()
        return true
    }

    private fun openCover() {
        startActivity(Intent(this, CoverFlowActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun acceptIntent(input: Intent) {
        if (input.action == COVER_HOME) {
            model.homeFromCover()
            return
        }
        input.getStringExtra(COVER_FILM)?.let { model.openFromCover(it); return }
        if (input.action != Intent.ACTION_SEND || input.type?.startsWith("image/") != true) return
        val uri = IntentCompat.getParcelableExtra(input, Intent.EXTRA_STREAM, Uri::class.java)
            ?: input.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        if (uri?.scheme == "content") model.receivePhoto(uri) else model.shareUnavailable()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 切屏重建沿用当前页面，只有新启动才处理桌面入口。
        if (savedInstanceState == null) {
            if (routeCover(intent)) {
                finish()
                return
            }
            acceptIntent(intent)
        }
        setContent {
            val ui by model.state.collectAsStateWithLifecycle()
            ReportDrawnWhen { ui.shelf != null || ui.error != null }
            val dark = when (ui.appearance) {
                Appearance.System -> isSystemInDarkTheme()
                Appearance.Light -> false
                Appearance.Dark -> true
            }
            LifecycleResumeEffect(Unit) {
                model.onActive()
                // 回到应用才唤起放映控制栏。取消返回也会恢复单个页面的生命周期。
                ui.screening?.reveal()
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
            val outside = onFlipCover()
            CompositionLocalProvider(LocalFilms provides model.catalog, LocalReducedMotion provides (reduced || reading)) {
                ThemeTransitionHost(transitionKey = ui.themeStyle to dark) {
                    JournalSystemBars(window, colors.dark || projecting, projecting || outside)
                    Box(Modifier.fillMaxSize().background(if (projecting) Color.Black else colors.paper)) {
                        if (ui.shelf == null) Launch(ui, model) else {
                            Journal(ui, model, reduced || reading, reading)
                            if (outside) CoverJournalTools(ui, model, ::openCover)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeTransitionHost(transitionKey: Pair<ThemeStyle, Boolean>, content: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    val layer = rememberGraphicsLayer()
    var displayed by remember { mutableStateOf(transitionKey) }
    var snapshot by remember { mutableStateOf<ImageBitmap?>(null) }
    val progress = remember { Animatable(0f) }

    // 子 RenderNode 会随重组更新，先把旧主题展平，再让同一棵导航树换色。
    LaunchedEffect(transitionKey, reduced) {
        if (reduced || displayed == transitionKey || layer.size.width == 0 || layer.size.height == 0) {
            displayed = transitionKey
            snapshot = null
            return@LaunchedEffect
        }
        val old = try {
            layer.toImageBitmap()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            null
        }
        progress.snapTo(0f)
        displayed = transitionKey
        snapshot = old
        if (old != null) progress.animateTo(1f, tween(420, easing = LinearEasing))
        snapshot = null
    }
    // 连续切换时，下一次从屏幕上尚未揭完的合成画面开始。
    val capture = if (reduced) Modifier else Modifier.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }
    val (style, dark) = if (reduced) transitionKey else displayed
    Box(Modifier.fillMaxSize().then(capture)) {
        JournalTheme(dark, style, content)
        if (!reduced) snapshot?.let { image ->
            val aperture = remember { Path() }
            val density = LocalDensity.current
            val glow = remember(density) {
                with(density) { listOf(10.dp, 6.dp, 3.dp, 1.5.dp).map { Stroke(it.toPx()) } }
            }
            Canvas(Modifier.matchParentSize().graphicsLayer()) {
                if (image.width != size.width.toInt() || image.height != size.height.toInt()) return@Canvas
                val elapsed = progress.value
                val t = FastOutSlowInEasing.transform(elapsed)
                val origin = Offset(size.width * .5f, size.height * .28f)
                val radius = ((Offset(size.width, size.height) - origin).getDistance() + glow.first().width) * t
                val alpha = FastOutSlowInEasing.transform(((1f - elapsed) * 4f).coerceIn(0f, 1f))
                aperture.rewind()
                aperture.addOval(Rect(origin, radius))
                clipPath(aperture, ClipOp.Difference) { drawImage(image, alpha = alpha) }
                val light = Color(0xffff8429)
                val strength = alpha * (t * 12f).coerceAtMost(1f)
                drawCircle(light, radius, origin, alpha = strength * .035f, style = glow[0])
                drawCircle(light, radius, origin, alpha = strength * .065f, style = glow[1])
                drawCircle(light, radius, origin, alpha = strength * .12f, style = glow[2])
                drawCircle(Color.White, radius, origin, alpha = strength * .42f, style = glow[3])
            }
        }
    }
}

@Composable
private fun CoverJournalTools(ui: JournalState, model: JournalModel, openCover: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val area = coverStubBounds() ?: return@BoxWithConstraints
        when (ui.screens.last()) {
            Page.Home -> Column(Modifier.absoluteOffset(area.left, area.top).size(area.width, area.height).padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                Text("影见", fontWeight = FontWeight.Black, fontSize = 24.sp, color = colors.ink)
                JournalButton(openCover, Modifier.testTag("returnCover"), secondary = true) { Text("票夹") }
                JournalTextButton({ model.edit() }, Modifier.testTag("addCover")) { Text("＋ 新增") }
            }
            Page.Detail -> ui.shelf?.library?.byId?.get(ui.detail?.current)?.let { CoverStub(it, area, null, dark = colors.dark) }
            else -> Unit
        }
    }
}

@Composable
private fun Launch(ui: JournalState, model: JournalModel) {
    if (colors.isCinema) Spacer(Modifier.fillMaxWidth().height(topInset + barHeight).cinemaChromeBar())
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
        if (ui.error == null) {
            CircularProgressIndicator()
        } else {
            Text("暂时无法读取片库", color = colors.ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text(ui.error, color = colors.muted)
            JournalButton(model::load, Modifier.testTag("retry")) { Text("重新读取") }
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
        featured: String?, request: (Film) -> Unit, aboveFeed: @Composable BoxScope.() -> Unit
    ) {
        CompositionLocalProvider(
            LocalTicketMotion provides if (reduced) null else motion,
            LocalBarSlot provides bar
        ) {
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = x }
                .then(if (active || preview) Modifier else Modifier.clearAndSetSemantics {})
                .pageInput(Page.Home, model)) {
                Home(model, ui, featured, reduced || !active, request, aboveFeed)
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
    val animation by rememberUpdatedState(rememberDetailMotion(ui.detail, reduced, model))
    val bars = remember { Page.entries.associateWith { BarSlot(it) } }
    val home = remember { HomeLayer() }

    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalDetailExit provides detailExit) {
            // 海报从首页渐变下方起飞，返回时沿同一路径落下。只有提交后才把触摸交还首页。
            val homeActive = screens.last() == Page.Home
            val transfer = animation?.takeIf {
                it.last.origin == Page.Home && (homeActive ||
                    screens.last() == Page.Detail && (it.opening || (it.gesture?.edge ?: 0f) != 0f))
            }
            val shared = if (transfer != null) rememberGraphicsLayer() else null
            fun reveal() = transfer?.controlsReveal() ?: 0f
            home.Content(ui, model, bars.getValue(Page.Home), homeActive, reduced, animation?.last?.featured, request) {
                if (shared != null) {
                    val left = WindowInsets.safeDrawing.getLeft(LocalDensity.current, LocalLayoutDirection.current)
                    Spacer(Modifier.matchParentSize().drawBehind {
                        if (reveal() > 0f) translate(left = -left.toFloat()) { drawLayer(shared) }
                    })
                }
            }
            val navigation = if (shared == null) Modifier else Modifier.zIndex(if (homeActive) -1f else 0f).drawWithContent {
                shared.record { this@drawWithContent.drawContent() }
            }
            // 影片与来源列表共用场景，收回海报时列表仍然在原位。
            NavDisplay(backStack = screens - Page.Detail, modifier = navigation, onBack = model::back, sceneStrategy = strategy,
                transitionSpec = {
                    pageTransition(reduced, fixedDetail = initialState.entries.lastOrNull()?.contentKey == latest.detail?.origin?.name)
                },
                popTransitionSpec = {
                    pageTransition(reduced, returning = true,
                        fixedDetail = targetState.entries.lastOrNull()?.contentKey == latest.detail?.origin?.name)
                },
                predictivePopTransitionSpec = { edge ->
                    val exiting = initialState.entries.lastOrNull()?.contentKey
                    // 地图先收面板/城市层，放映先翻回正面：页内返回时不叠加外层路由水平滑出。
                    val internalMap = exiting == Page.Map.name && (model.places.city != null || model.places.panel == -1)
                    val internalReel = exiting == Page.Screening.name && latest.screening?.back == true
                    if (internalMap || internalReel) EnterTransition.None togetherWith ExitTransition.None
                    else pageTransition(reduced, returning = true, edge = edge,
                        fixedDetail = targetState.entries.lastOrNull()?.contentKey == latest.detail?.origin?.name)
                },
                entryProvider = { page ->
                    val sheet = useSheet && page in formPages
                    NavEntry(page, contentKey = page.name, metadata = if (sheet) dialog else emptyMap()) {
                        val detail = animation?.takeIf { it.last.origin == page }
                        val preview = !sheet && !reduced && (isBackPreview(gestures) || detail?.gesture != null)
                        val motion = if (reduced) null else ticketMotion(page, detail, latest.detail, latest.tickets)
                        val bar = if (sheet) null else bars.getValue(page)
                        if (preview) bar?.FollowPage()
                        if (page == Page.Home) {
                            home.Scene(motion, preview)
                        } else CompositionLocalProvider(LocalTicketMotion provides motion, LocalBarSlot provides bar) {
                            val content: @Composable () -> Unit = {
                                when (page) {
                                    Page.Home, Page.Detail -> Unit
                                    Page.Stats -> StatsScreen(latest, model, reduced)
                                    Page.StatsYear -> StatsScreen(latest, model, reduced, initialYear = latest.statsYear)
                                    Page.Visits -> VisitsScreen(latest, model)
                                    Page.Share -> SharePreview(latest, model)
                                    Page.Screening -> remember { latest.screening }?.let { reel ->
                                        ScreeningScreen(reel, reduced, reading, model::back, activePage = latest.screening === reel)
                                    }
                                    Page.Search -> SearchScreen(latest, model)
                                    Page.Cinemas, Page.Merges, Page.Cinema, Page.ChangeCinema, Page.Map, Page.Location ->
                                        VenueScreen(page, latest, model)
                                    Page.Titles -> TitlesScreen(latest, model)
                                    Page.Poster -> PosterChooser(latest, model, if (sheet) 0.dp else bottomInset)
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
                                        .fillMaxSize().slideDownOnBack(back).clip(colors.cardShape(30.dp)).testTag("formSheet")) { body() }
                                }
                            } else {
                                val stage = page == Page.Screening
                                val background = if (stage) androidx.compose.ui.graphics.Color.Black else colors.paper
                                Box(Modifier.fillMaxSize().pageShadow().background(background)
                                    .then(if (detail != null && latest.detail != null && !preview) Modifier.clearAndSetSemantics {} else Modifier)
                                    .pageInput(page, model)
                                    .then(if (stage) Modifier else Modifier.imePadding())) {
                                    if (page == Page.Map || stage) {
                                        body()
                                    } else {
                                        val sides = WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                                        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(sides))) {
                                            body()
                                        }
                                        if (preview && colors.isCinema) {
                                            Spacer(Modifier.fillMaxWidth().height(topInset).background(colors.cinema.chromeBar.top))
                                        }
                                    }
                                }
                            }
                        }
                        if (detail != null) key(detail) {
                            val detailBar = bars.getValue(Page.Detail)
                            if (preview && (!detail.opening || latest.detail != null)) detailBar.FollowPage()
                            CompositionLocalProvider(LocalTicketMotion provides motion, LocalBarSlot provides detailBar) {
                                Box(Modifier.fillMaxSize().imePadding()) {
                                    Detail(latest, model, reduced, detail, request)
                                }
                            }
                        }
                    }
                })
            // 两处使用同一帧的绘制结果。海报落在顶栏下方时，按钮和取样背景一同显现。
            if (shared != null) Spacer(Modifier.matchParentSize().graphicsLayer {
                alpha = 1f - reveal()
            }.drawBehind { drawLayer(shared) })
            if (screens.last() == Page.Detail && !ui.busy) {
                animation?.let { DetailBackHandler(it, reduced, model) }
            }
            val active = screens.last { !useSheet || it !in formPages }
            // 系统导航区固定在窗口边缘，页面重叠时也只绘制一次。
            if (active != Page.Screening) NavigationShade()
            WindowBar(active, bars, model)
        }
        // 写入时 JournalModel 不允许离开当前页，不预览无法提交的返回。
        BackHandler(enabled = ui.busy && ui.screens.size > 1) {}
        if (ui.undo != null && ui.sharing == null && ui.screening == null && ui.editing == null && ui.detail == null && ui.panel == null && ui.posterFor == null) {
            Surface(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp).widthIn(max = 560.dp),
                color = colors.ink, contentColor = colors.paper, shape = colors.cardShape(18.dp),
                shadowElevation = 5.dp) {
                Row(Modifier.padding(start = 18.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("已删除《${ui.undo.record.title}》", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                    JournalTextButton(model::undo, Modifier.testTag("undo"), enabled = !ui.busy) {
                        Text("撤销", color = if (colors.dark) colors.accent else colors.amber, fontWeight = FontWeight.Bold)
                    }
                    IconButton(model::dismissUndo, shape = iconButtonShape) { Icon(Icons.Default.Close, "关闭") }
                }
            }
        }
    }
    removing?.let { film ->
        JournalAlert(onDismissRequest = { removing = null }, title = { Text("删除这条记录？") },
            text = { Text("将从片库删除《${film.record.title}》在 ${film.record.date} 的观影记录。") },
            confirmButton = { JournalTextButton({ removing = null; model.delete(film.id) }, Modifier.testTag("confirmDelete")) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { JournalTextButton({ removing = null }) { Text("取消") } })
    }
    ui.error?.let { message ->
        JournalAlert(onDismissRequest = model::clearError, title = { Text("操作未完成") },
            text = { Text(message) }, confirmButton = { JournalTextButton(model::clearError) { Text("返回") } })
    }
}
