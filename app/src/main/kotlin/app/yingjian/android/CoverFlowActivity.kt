package app.yingjian.android

import android.app.ActivityOptions
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

internal const val COVER_HOME = "app.yingjian.android.COVER_HOME"
internal const val COVER_FILM = "app.yingjian.android.coverFilm"

internal enum class CoverMode(val pref: String) { Flow("flow"), Wall("wall") }
internal enum class CoverHandoff { Home, Detail }

internal fun coverHandoffTarget(mode: CoverMode, flowFilmId: String?, wallBackId: String?): Pair<CoverHandoff, String?> {
    val id = if (mode == CoverMode.Flow) flowFilmId else wallBackId
    return (if (id == null) CoverHandoff.Home else CoverHandoff.Detail) to id
}

// 小米内外屏轮流成为默认显示器。用当前面板的比例区分两面，分屏和浮窗不改变面板。
private val xiaomiFlip by lazy {
    Build.MANUFACTURER.equals("Xiaomi", true) && (Build.DEVICE in setOf("bixi", "ruyi") ||
        runCatching { Class.forName("miui.util.MiuiMultiDisplayTypeInfo")
            .getMethod("isFlipDevice").invoke(null) == true }.getOrDefault(false))
}

internal fun JournalActivity.onFlipCover(): Boolean {
    if (!xiaomiFlip || Build.VERSION.SDK_INT < 30) return false
    val mode = display?.mode ?: return false
    return maxOf(mode.physicalWidth, mode.physicalHeight) < minOf(mode.physicalWidth, mode.physicalHeight) * 1.5f
}

class CoverFlowActivity : JournalActivity() {
    private val prefs by lazy { getSharedPreferences("journal", MODE_PRIVATE) }
    private val photos by lazy { TicketPhotos(applicationContext) }
    private var photoRevision by mutableIntStateOf(0)
    private var reel by mutableStateOf<Screening?>(null)
    private var mode by mutableStateOf(CoverMode.Flow)
    private var wallFocusId: String? = null
    private var wallBackId by mutableStateOf<String?>(null)
    private val Screening.activeId get() = if (mode == CoverMode.Wall) wallBackId ?: wallFocusId else order[center].id
    private val Screening.flipped get() = if (mode == CoverMode.Wall) wallBackId != null else back
    private var loading by mutableStateOf(true)
    private var failed by mutableStateOf(false)
    private var loadJob: Job? = null
    private var folded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = CoverMode.entries.firstOrNull { it.pref == prefs.getString("coverMode", null) } ?: CoverMode.Flow
        folded = savedInstanceState?.getBoolean("folded") == true || onFlipCover()
        if (Build.VERSION.SDK_INT >= 30) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        setContent {
            val current = reel
            JournalSystemBars(window, dark = true, projecting = true)
            JournalTheme(true) {
                BackHandler { finish() }
                CompositionLocalProvider(LocalFilms provides FilmCatalog.shared(application.cacheDir),
                    LocalReducedMotion provides (reduced || reading)) {
                    if (current != null) {
                        key(current) {
                            val instant = reduced || reading
                            val pickups = rememberUpcomingPickups(current.films, photos, photoRevision)
                            var pickupId by remember { mutableStateOf<String?>(null) }
                            val openPickup: (String?) -> Unit = { preferred ->
                                val target = preferred?.takeIf { id -> pickups.any { it.film.id == id } }
                                    ?: pickups.firstOrNull()?.film?.id
                                if (target != null) pickupId = target
                            }
                            val hasPickup = pickups.isNotEmpty()
                            AnimatedContent(mode, transitionSpec = {
                                if (instant) EnterTransition.None togetherWith ExitTransition.None
                                else {
                                    val wall = targetState == CoverMode.Wall
                                    ((fadeIn(tween(240)) + scaleIn(tween(240), initialScale = if (wall) 1.15f else .85f))
                                        togetherWith (fadeOut(tween(180)) + scaleOut(tween(180), targetScale = if (wall) .85f else 1.15f))).using(null)
                                }
                            }, label = "外屏放映") { page ->
                                if (page == CoverMode.Flow) {
                                    ScreeningScreen(current, instant, reading, ::finish, activePage = mode == page,
                                        onDetail = ::openDetail, onHome = ::openHome, onSwitchWall = {
                                            wallFocusId = current.order[current.center].id
                                            wallBackId = null
                                            mode = CoverMode.Wall
                                        }, onPickup = if (hasPickup) ({ openPickup(current.order[current.center].id) }) else null)
                                } else {
                                    CoverWall(current.order, wallFocusId, wallBackId, instant, mode == page,
                                        ::finish, ::openDetail, ::openHome, { wallFocusId = it }, { wallBackId = it },
                                        onPickup = if (hasPickup) ({ openPickup(wallBackId ?: wallFocusId) }) else null) {
                                        current.centerOn(wallBackId ?: wallFocusId)
                                        mode = CoverMode.Flow
                                    }
                                }
                            }
                            pickupId?.let { id ->
                                PickupDialog(
                                    pickups = pickups,
                                    initialId = id,
                                    photos = photos,
                                    revision = photoRevision,
                                    compact = true,
                                    onDismiss = { pickupId = null }
                                )
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            if (loading) CircularProgressIndicator(color = colors.amber)
                            else {
                                Text(if (failed) "暂时无法读取片库" else "票夹还是空的\n在影见里添加一场观影记录吧",
                                    Modifier.testTag("coverMessage"), color = Color.White, textAlign = TextAlign.Center)
                                TextButton(::openHome, Modifier.testTag("coverHome")) { Text("打开影见") }
                                if (failed) TextButton(::load) { Text("重新读取") }
                                TextButton(::finish) { Text("关闭") }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        photoRevision++
        load()
    }

    private fun load() {
        loadJob?.cancel()
        loading = true
        loadJob = lifecycleScope.launch {
            try {
                val films = withContext(Dispatchers.IO) { loadCoverFilms(filesDir.path) }
                failed = false
                if (films.isEmpty()) reel = null
                else if (reel?.films != films) {
                    val old = reel
                    val id = old?.activeId ?: prefs.getString("coverId", null)
                    val selected = films.firstOrNull { it.id == id } ?: films.firstOrNull { !it.upcoming } ?: films.first()
                    val flipped = selected.id == id && (old?.flipped ?: prefs.getBoolean("coverBack", false))
                    wallFocusId = selected.id
                    wallBackId = selected.id.takeIf { mode == CoverMode.Wall && flipped }
                    reel = Screening(films, selected.id, random = false).apply {
                        playing = false
                        visible = false
                        back = mode == CoverMode.Flow && flipped
                    }
                }
                handOffIfUnfolded()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
                reel = null
            } finally {
                loading = false
            }
        }
    }

    override fun onPause() {
        reel?.let { current ->
            prefs.edit {
                putString("coverMode", mode.pref)
                putString("coverId", current.activeId)
                putBoolean("coverBack", current.flipped)
            }
        }
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("folded", folded)
        super.onSaveInstanceState(outState)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        handOffIfUnfolded()
    }

    private fun handOffIfUnfolded() {
        if (onFlipCover()) folded = true
        else if (folded && !isFinishing) reel?.let {
            val (target, id) = coverHandoffTarget(mode, it.order[it.center].id, wallBackId)
            when (target) {
                CoverHandoff.Home -> launchMain(Intent(COVER_HOME))
                CoverHandoff.Detail -> openDetail(requireNotNull(id))
            }
        }
    }

    private fun openHome() {
        folded = false
        startActivity(Intent(this, MainActivity::class.java).setAction(COVER_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun openDetail(id: String) = launchMain(Intent().putExtra(COVER_FILM, id))

    private fun launchMain(intent: Intent) {
        val outside = onFlipCover()
        folded = false
        val options = if (!outside && Build.VERSION.SDK_INT >= 26)
            ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle() else null
        startActivity(intent.setClass(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options)
        if (!outside) finish()
    }
}
