package app.yingjian.android

import android.provider.Settings
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.navigationevent.OnBackInvokedDefaultInput
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.File
import kotlin.math.roundToInt

class PredictiveBackTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var model: JournalModel
    private lateinit var dispatcher: OnBackPressedDispatcher
    private val motion get() =
        Settings.Global.getFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

    @Before fun launch() {
        check(app.packageName == "app.yingjian.android.uitest")
        // 停在指定手势进度，避免等待首页自动轮播结束。
        compose.mainClock.autoAdvance = false
        app.getSharedPreferences("journal", 0).edit().clear().commit()
        File(app.filesDir, "snapshot.json").writeText(test.context.assets.open("sample.json").bufferedReader().use { it.readText() })
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { model = ViewModelProvider(it)[JournalModel::class.java] }
        node("stats")
        settle()
    }

    @After fun close() {
        if (::scenario.isInitialized) scenario.close()
    }

    private fun has(tag: String) = runCatching {
        compose.onAllNodesWithTag(tag, useUnmergedTree = tag == "ticketBack").fetchSemanticsNodes().isNotEmpty()
    }.getOrDefault(false)
    private fun node(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(12000) {
            compose.mainClock.advanceTimeByFrame()
            has(tag)
        }
        return compose.onNodeWithTag(tag, useUnmergedTree = tag == "ticketBack")
    }
    private fun settle() {
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
    }
    private fun click(tag: String) {
        node(tag).performClick()
        settle()
    }

    // 弹窗有自己的返回分发器。按窗口发送与系统相同的开始、进度、取消或提交事件。
    private fun start(tag: String, edge: Int = BackEventCompat.EDGE_LEFT) {
        val view = (node(tag).fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnIdle {
            dispatcher = checkNotNull(view.findViewTreeOnBackPressedDispatcherOwner()).onBackPressedDispatcher
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 600f, 0f, edge))
        }
        compose.mainClock.advanceTimeBy(64)
    }
    private fun move(progress: Float, edge: Int = BackEventCompat.EDGE_LEFT) {
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(400f, 600f, progress, edge)) }
        compose.mainClock.advanceTimeBy(96)
        compose.waitForIdle()
    }
    private fun finish(cancel: Boolean = false) {
        compose.runOnIdle { if (cancel) dispatcher.dispatchOnBackCancelled() else dispatcher.onBackPressed() }
        settle()
    }

    private fun tilePoster() = compose.onNode(
        hasContentDescription("雾港来信") and hasAnyAncestor(hasTestTag("film-p02")),
        useUnmergedTree = true
    ).fetchSemanticsNode().boundsInRoot

    private fun rootWin() = node("details").fetchSemanticsNode().boundsInWindow
    private fun posterWin() = node("detailPoster").fetchSemanticsNode().boundsInWindow

    private fun pumpUntil(timeoutMs: Long = 4000, cond: () -> Boolean) {
        val start = SystemClock.uptimeMillis()
        while (!cond()) {
            if (SystemClock.uptimeMillis() - start > timeoutMs) fail("pumpUntil 超时")
            compose.mainClock.advanceTimeBy(32)
            compose.waitForIdle()
        }
    }

    private fun predictedPosterBounds(
        p: Float, edgeSign: Float, originWin: Offset, pageSize: IntSize, restPosterWin: Rect, targetWin: Rect
    ): Rect {
        val w = pageSize.width.toFloat()
        val h = pageSize.height.toFloat()
        val local = restPosterWin.translate(-originWin)
        val d = app.resources.displayMetrics.density
        val f = detailPageFrame(
            p, edgeSign, Offset.Zero, pageSize, originWin, local, true,
            SourcePoster(targetWin, 10f * d, Unit), 28f * d, 24f * d, 20f * d
        )
        val px = f.pivotX * w
        val py = f.pivotY * h
        fun mx(x: Float) = originWin.x + px + (x - px) * f.scale + f.translationX
        fun my(y: Float) = originWin.y + py + (y - py) * f.scale + f.translationY
        return Rect(mx(local.left), my(local.top), mx(local.right), my(local.bottom))
    }

    @Test fun detailFollowsEitherEdgeAndCanReverseBeforeRelease() {
        val tileBounds = tilePoster()
        val tileWin = compose.onNode(
            hasContentDescription("雾港来信") and hasAnyAncestor(hasTestTag("film-p02")), useUnmergedTree = true
        ).fetchSemanticsNode().boundsInWindow
        click("film-p02")
        settle()
        val restRoot = rootWin()
        val restPoster = posterWin()
        fun checkPosition(progress: Float, edge: Int = BackEventCompat.EDGE_LEFT) {
            move(progress, edge)
            assertEquals(tileBounds, tilePoster())
            assertEquals("预览期间不写 returnTo", null, model.state.value.returnTo)
            if (!motion) return
            val expected = predictedPosterBounds(
                progress, if (edge == BackEventCompat.EDGE_LEFT) 1f else -1f,
                restRoot.topLeft, IntSize(restRoot.width.roundToInt(), restRoot.height.roundToInt()), restPoster, tileWin
            )
            val actual = posterWin()
            assertEquals(expected.left, actual.left, 3f)
            assertEquals(expected.top, actual.top, 3f)
            assertEquals(expected.width, actual.width, 3f)
            assertEquals(expected.height, actual.height, 3f)
            assertEquals("整页等比缩放，海报宽高比不变", restPoster.width / restPoster.height, actual.width / actual.height, .002f)
        }
        start("details")
        checkPosition(.2f)
        checkPosition(.48f)
        val pausedWin = posterWin()
        repeat(20) { compose.mainClock.advanceTimeBy(30) }
        assertEquals("中途停手画面停住", pausedWin.left, posterWin().left, 1f)
        assertEquals(pausedWin.width, posterWin().width, 1f)
        checkPosition(.12f)
        assertEquals("p02", model.state.value.detail?.current)
        finish(cancel = true)
        assertEquals(restPoster, posterWin())
        node("pageNumber").assertTextEquals("2 / 36")
        start("details", BackEventCompat.EDGE_RIGHT)
        checkPosition(.4f, BackEventCompat.EDGE_RIGHT)
        finish()
        assertEquals(tileBounds, tilePoster())
        assertFalse(has("detailRoot"))
        assertEquals(listOf(Page.Home), model.state.value.screens)
        scenario.onActivity { assertFalse(it.onBackPressedDispatcher.hasEnabledCallbacks()) }
    }

    private fun touchScreen(down: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            assertTrue(test.uiAutomation.injectInputEvent(event, true))
        } finally {
            event.recycle()
        }
    }

    // 从系统边缘注入触摸，直接向 dispatcher 发送进度无法检测窗口回调缺失。
    private fun swipeSystemBack(screen: Rect, beforeRelease: () -> Unit = {}) {
        val down = SystemClock.uptimeMillis()
        fun touch(action: Int, x: Float) {
            touchScreen(down, action, x, screen.center.y)
            compose.mainClock.advanceTimeBy(32)
        }
        touch(MotionEvent.ACTION_DOWN, 1f)
        try {
            for (i in 1..14) touch(MotionEvent.ACTION_MOVE, screen.width * i * .022f)
            beforeRelease()
        } finally {
            touch(MotionEvent.ACTION_UP, screen.width * .31f)
        }
    }

    @Test fun systemEdgeMovesWholeDetailBeforeRelease() {
        Assume.assumeTrue(motion && android.os.Build.VERSION.SDK_INT >= 35 &&
            Settings.Secure.getInt(app.contentResolver, "navigation_mode", -1) == 2)
        click("film-p02")
        settle()
        val restWidth = rootWin().width
        swipeSystemBack(rootWin()) {
            compose.waitUntil(3000) {
                compose.mainClock.advanceTimeByFrame()
                has("detailRoot") && rootWin().width < restWidth - 2f
            }
            assertTrue(rootWin().width < restWidth - 2f)
            assertEquals("p02", model.state.value.detail?.current)
        }
        compose.waitUntil(4000) { model.state.value.detail == null && has("stats") }
        assertEquals(listOf(Page.Home), model.state.value.screens)
    }

    @Test fun systemBackLeavesHomeAfterReturningFromStats() {
        Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 34 &&
            Settings.Secure.getInt(app.contentResolver, "navigation_mode", -1) == 2)
        click("stats")
        swipeSystemBack(node("statsPager").fetchSemanticsNode().boundsInWindow)
        compose.waitUntil(4000) {
            compose.mainClock.advanceTimeByFrame()
            model.state.value.screens == listOf(Page.Home)
        }
        settle()
        scenario.onActivity {
            assertFalse(it.onBackPressedDispatcher.hasEnabledCallbacks())
            assertEquals(Lifecycle.State.RESUMED, it.lifecycle.currentState)
        }
        swipeSystemBack(node("feed").fetchSemanticsNode().boundsInWindow)
        compose.waitUntil(4000) { scenario.state <= Lifecycle.State.CREATED }
    }

    @Test fun outgoingHomeCannotOpenFilmUnderStats() {
        Assume.assumeTrue(motion)
        node("stats").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(64)
        compose.waitForIdle()
        assertTrue(has("statsPager"))
        assertFalse("退出的首页不应继续接受无障碍操作", has("film-p01"))
        compose.onNodeWithTag("film-p01", useUnmergedTree = true).performTouchInput { click() }
        settle()
        assertEquals(listOf(Page.Home, Page.Stats), model.state.value.screens)
        assertFalse(has("stats"))
        node("statsPager").assertIsDisplayed()
    }

    @Test fun toolbarStaysInPlaceDuringPushPopAndRapidTaps() {
        Assume.assumeTrue(motion)
        val left = node("stats").fetchSemanticsNode().boundsInWindow
        val right = node("more").fetchSemanticsNode().boundsInWindow
        val leading = hasTestTag("stats") or hasContentDescription("返回")
        val trailing = hasTestTag("more") or hasTestTag("annual") or hasTestTag("edit")
        fun follow(frames: Int) {
            repeat(frames) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                assertEquals(left, compose.onNode(leading).fetchSemanticsNode().boundsInWindow)
                assertEquals(right, compose.onNode(trailing).fetchSemanticsNode().boundsInWindow)
            }
        }
        node("stats").performTouchInput { click() }
        follow(6)
        compose.onNodeWithContentDescription("返回").performTouchInput { click() }
        follow(9)
        assertEquals(Page.Home, model.state.value.screens.last())
        settle()
        node("film-p02").performTouchInput { click() }
        follow(9)
        compose.onNodeWithTag("back").performTouchInput { click() }
        follow(14)
        settle()
        assertEquals(Page.Home, model.state.value.screens.last())
        assertNavigationIdle()
    }

    @Test fun toolbarRemainsPresentWhenHandingOffAfterBack() {
        Assume.assumeTrue(motion)
        val home = node("stats").fetchSemanticsNode().boundsInWindow
        fun follow(tag: String, resting: Rect) {
            repeat(30) { frame ->
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                val actions = compose.onAllNodesWithTag(tag).fetchSemanticsNodes()
                assertEquals("$tag 第 ${frame + 1} 帧", 1, actions.size)
                if (frame == 29) assertEquals(resting, actions.single().boundsInWindow)
            }
        }
        click("film-p02")
        val back = node("back").fetchSemanticsNode().boundsInWindow
        start("details")
        move(.32f)
        assertNotEquals(back, node("back").fetchSemanticsNode().boundsInWindow)
        compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        follow("back", back)
        start("details", BackEventCompat.EDGE_RIGHT)
        move(.32f, BackEventCompat.EDGE_RIGHT)
        compose.runOnIdle { dispatcher.onBackPressed() }
        follow("stats", home)
        click("film-p02")
        val root = compose.onRoot()
        root.performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(0f, 40.dp.toPx()), 20) }
        }
        compose.mainClock.advanceTimeBy(96)
        root.performTouchInput { up() }
        follow("stats", home)
        click("stats")
        start("statsPager")
        move(.45f)
        compose.runOnIdle { dispatcher.onBackPressed() }
        follow("stats", home)
    }

    @Test fun returningFromToolsKeepsHomeButtonsInPlace() {
        Assume.assumeTrue(motion)
        val buttons = listOf("stats", "more").associateWith { node(it).fetchSemanticsNode().boundsInWindow }
        for (tool in listOf("cinemas", "titles", "search")) {
            click(tool)
            compose.onNodeWithContentDescription("返回").performClick()
            repeat(21) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                for ((tag, bounds) in buttons) {
                    assertEquals("$tool → $tag 第 ${it + 1} 帧", bounds,
                        compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow)
                }
            }
            settle()
        }
    }

    @Test fun editorAndShareRevealTheSameStationaryDetail() {
        Assume.assumeTrue(motion)
        click("more")
        click("layout-tickets")
        click("film-p01")
        val poster = posterWin()
        fun verifyReturn() {
            repeat(12) {
                compose.mainClock.advanceTimeBy(32)
                compose.waitForIdle()
                compose.onNodeWithTag("clickPoster", useUnmergedTree = true).assertDoesNotExist()
                val film = compose.onNodeWithTag("detailPoster").fetchSemanticsNode().boundsInWindow
                assertEquals(poster, film)
            }
            settle()
            node("pageNumber").assertTextEquals("1 / 36")
        }
        click("edit")
        node("cancel").performClick()
        verifyReturn()
        click("share")
        start("preview")
        move(.46f)
        assertEquals(poster, posterWin())
        compose.onNodeWithTag("clickPoster", useUnmergedTree = true).assertDoesNotExist()
        finish(cancel = true)
        node("shareDone").performClick()
        verifyReturn()
        click("edit")
        start("title")
        move(.36f)
        assertEquals(poster, posterWin())
        compose.runOnIdle { dispatcher.onBackPressed() }
        verifyReturn()
    }

    @Test fun detailTextFadesAndRestoresWithTheGesture() {
        Assume.assumeTrue(motion && android.os.Build.VERSION.SDK_INT >= 26)
        click("film-p02")
        fun contrast(): Int {
            val image = node("detailTitle").captureToImage().asAndroidBitmap()
            var low = 255
            var high = 0
            for (y in 0 until image.height step 2) for (x in 0 until image.width step 2) {
                val green = android.graphics.Color.green(image.getPixel(x, y))
                low = minOf(low, green)
                high = maxOf(high, green)
            }
            return high - low
        }
        val rest = contrast()
        start("details")
        move(.33f)
        val mid = contrast()
        assertTrue("片名对比度 $rest → $mid", mid in (rest / 5)..(rest * 4 / 5))
        move(.12f)
        assertTrue(contrast() > mid)
        finish(cancel = true)
        assertEquals(rest.toDouble(), contrast().toDouble(), 3.0)
    }

    @Test fun statsReopensDuringPopAndCanImmediatelyReturn() {
        Assume.assumeTrue(motion)
        click("stats")
        val bounds = node("statsPager").fetchSemanticsNode().boundsInWindow
        for (time in listOf(176L, 240L, 288L, 320L)) {
            compose.onNodeWithContentDescription("返回").performTouchInput { click() }
            compose.mainClock.advanceTimeBy(time)
            compose.waitForIdle()
            assertEquals(listOf(Page.Home), model.state.value.screens)
            compose.onNodeWithTag("stats").performTouchInput { click() }
            compose.mainClock.advanceTimeBy(96)
            compose.waitForIdle()
            assertEquals("返回后 $time ms 重开统计", Page.Stats, model.state.value.screens.last())
            compose.runOnIdle { model.back() }
            compose.mainClock.advanceTimeBy(128)
            compose.runOnIdle { model.stats() }
            settle()
            assertFalse("首页仍在前景 $time", has("stats"))
            assertEquals(bounds, node("statsPager").fetchSemanticsNode().boundsInWindow)
        }
        compose.onNodeWithContentDescription("返回").performTouchInput { click() }
        settle()
        assertFalse(has("statsPager"))
        node("stats").assertIsDisplayed()
    }

    @Test fun interruptedStatsEntryKeepsHomeUnderTheIncomingPage() {
        Assume.assumeTrue(motion && android.os.Build.VERSION.SDK_INT >= 26)
        compose.onNodeWithTag("stats").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(128)
        compose.onNodeWithContentDescription("返回").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(128)
        compose.onNodeWithTag("stats").performTouchInput { click() }
        repeat(12) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            assertBodyHasContent("统计页再次进入，第 ${it + 1} 帧")
        }
        settle()
        assertEquals(Page.Stats, model.state.value.screens.last())
        node("statsPager").assertIsDisplayed()
    }

    private fun assertNavigationIdle() {
        scenario.onActivity {
            val state = it.navigationEventDispatcher.transitionState.value
            assertTrue("松手后仍在预览返回 $state", state is androidx.navigationevent.NavigationEventTransitionState.Idle)
        }
    }

    @Test fun dragOnClosingDetailCannotHoldTheNextScreen() {
        Assume.assumeTrue(motion)
        click("film-p02")
        node("back").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(48)
        compose.waitForIdle()
        assertNull(model.state.value.detail)
        compose.onRoot().performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(0f, 42.dp.toPx()), 12) }
            up()
        }
        settle()
        assertNavigationIdle()
        click("stats")
        assertFalse(has("stats"))
        node("statsPager").assertIsDisplayed()
    }

    @Test fun abandonedPullReleasesNavigation() {
        Assume.assumeTrue(motion)
        click("film-p02")
        val root = compose.onRoot()
        root.performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(0f, 36.dp.toPx()), 16) }
        }
        compose.mainClock.advanceTimeBy(64)
        assertTrue(has("stats"))
        compose.runOnIdle { model.back() }
        compose.mainClock.advanceTimeBy(64)
        root.performTouchInput { up() }
        settle()
        assertNavigationIdle()
        assertFalse(has("detailRoot"))
        click("stats")
        assertFalse(has("stats"))
    }

    @Test fun openingPullWithMovementOnUpCommitsAndListCanOpenAgain() {
        Assume.assumeTrue(motion)
        click("more")
        click("layout-tickets")
        node("feed").performScrollToIndex(2)
        settle()
        val screen = node("feed").fetchSemanticsNode().boundsInWindow
        val x = screen.center.x
        val y = screen.top + screen.height * .3f
        val step = 32f * app.resources.displayMetrics.density
        val card = node("film-p02").fetchSemanticsNode().boundsInRoot.center
        val root = compose.onRoot()
        root.performTouchInput { click(card) }
        compose.mainClock.advanceTimeBy(160)
        compose.waitForIdle()
        assertEquals("p02", model.state.value.detail?.current)
        compose.onNodeWithTag("clickPoster", useUnmergedTree = true).assertExists()
        val down = SystemClock.uptimeMillis()
        touchScreen(down, MotionEvent.ACTION_DOWN, x, y)
        for (i in 1..6) {
            touchScreen(down, MotionEvent.ACTION_MOVE, x, y + step * i)
            compose.mainClock.advanceTimeByFrame()
        }
        assertTrue(has("stats"))
        // 快甩时 ACTION_UP 仍可能携带最后一段位移。
        touchScreen(down, MotionEvent.ACTION_UP, x, y + step * 6.5f)
        compose.mainClock.advanceTimeBy(112)
        compose.waitForIdle()
        assertNull(model.state.value.detail)
        root.performTouchInput { click(card) }
        settle()
        assertEquals("p02", model.state.value.detail?.current)
        node("detailPoster").assertIsDisplayed()
    }

    @Test fun cancelledPullCannotCommit() {
        Assume.assumeTrue(motion)
        click("film-p02")
        val root = compose.onRoot()
        root.performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(0f, 46.dp.toPx()), 16) }
        }
        compose.mainClock.advanceTimeBy(64)
        assertTrue(has("stats"))
        root.performTouchInput { cancel() }
        settle()
        assertNavigationIdle()
        assertEquals("p02", model.state.value.detail?.current)
        assertFalse(has("stats"))
        node("detailPoster").assertIsDisplayed()
    }

    @Test
    @SdkSuppress(minSdkVersion = 34)
    fun xiaomiPreviewFollowsTravelWhenSystemProgressSaturates() {
        Assume.assumeTrue(motion)
        val system = object : OnBackInvokedDispatcher {
            var active: OnBackAnimationCallback? = null
            override fun registerOnBackInvokedCallback(priority: Int, callback: OnBackInvokedCallback) {
                active = callback as OnBackAnimationCallback
            }
            override fun unregisterOnBackInvokedCallback(callback: OnBackInvokedCallback) {
                assertSame(active, callback)
                active = null
            }
        }
        lateinit var input: OnBackInvokedDefaultInput
        scenario.onActivity {
            input = OnBackInvokedDefaultInput(XiaomiBackDispatcher(system, it))
            it.navigationEventDispatcher.addInput(input)
        }
        fun send(action: OnBackAnimationCallback.() -> Unit) {
            compose.runOnIdle { checkNotNull(system.active).action() }
            compose.mainClock.advanceTimeBy(96)
            compose.waitForIdle()
        }
        click("stats")
        fun panel() = node("statsPager").fetchSemanticsNode().boundsInWindow
        val rest = panel()
        val width = rest.width
        val linear = minOf(width, 412f * app.resources.displayMetrics.density)
        val initialRange = linear + .2f * (width - linear)
        val scale = width / initialRange
        fun left(x: Float, p: Float) = BackEvent(x, 600f, p, BackEvent.EDGE_LEFT)
        fun right(x: Float, p: Float) = BackEvent(width - x, 600f, p, BackEvent.EDGE_RIGHT)
        // MIX Flip 2 从 x=38 开始，x=158 时系统进度已经到 1，手指仍在继续移动。
        send { onBackStarted(left(38f, 0f)) }
        send { onBackProgressed(left(158f, 1f)) }
        assertEquals(120f * scale, panel().left - rest.left, 2f)
        send { onBackProgressed(left(258f, 1f)) }
        assertEquals(220f * scale, panel().left - rest.left, 2f)
        send { onBackProgressed(left(98f, 1f)) }
        assertEquals(60f * scale, panel().left - rest.left, 2f)
        send { onBackCancelled() }
        settle()
        assertEquals(rest, panel())
        send { onBackStarted(right(96f, 0f)) }
        send { onBackProgressed(right(112f, .19f)) }
        assertEquals(16f * scale, rest.right - panel().right, 2f)
        send { onBackProgressed(right(306f, 1f)) }
        assertEquals(210f * scale, rest.right - panel().right, 2f)
        send { onBackInvoked() }
        settle()
        assertEquals(listOf(Page.Home), model.state.value.screens)
        assertNull(system.active)

        click("film-p02")
        val poster = posterWin()
        send { onBackStarted(right(50f, 0f)) }
        send { onBackProgressed(right(50f + initialRange * .2f, 1f)) }
        assertEquals(poster.width * (1f - .24f * .2f), posterWin().width, 2f)
        send { onBackCancelled() }
        settle()
        assertEquals(poster, posterWin())
        scenario.onActivity { it.navigationEventDispatcher.removeInput(input) }
        assertNull(system.active)
    }

    @Test fun statsPushAndBothBackEdgesMoveThePage() {
        Assume.assumeTrue(motion)
        node("stats").performClick()
        compose.mainClock.advanceTimeBy(120)
        fun center() = node("statsPager").fetchSemanticsNode().boundsInRoot.center.x
        val entering = center()
        settle()
        val resting = center()
        assertTrue(entering > resting)
        start("statsPager", BackEventCompat.EDGE_RIGHT)
        move(.42f, BackEventCompat.EDGE_RIGHT)
        assertTrue(center() < resting)
        finish(cancel = true)
        assertEquals(resting, center(), 1f)
        start("statsPager")
        move(.42f)
        assertTrue(center() > resting)
        finish()
        node("stats").assertIsDisplayed()
    }

    @Test fun cancelledEditorKeepsDraftAndCommitOnlyClosesEditor() {
        click("film-p02")
        click("edit")
        node("title")
        compose.runOnIdle { model.revise(model.state.value.editing!!.draft.copy(title = "还没保存")) }
        start("title")
        move(.6f)
        finish(cancel = true)
        node("title").assertTextContains("还没保存")
        start("title")
        move(.5f)
        finish()
        node("pageNumber").assertTextEquals("2 / 36")
        assertEquals(listOf(Page.Home, Page.Detail), model.state.value.screens)
        assertEquals("雾港来信", model.state.value.shelf!!.library.byId.getValue("p02").record.title)
        compose.onNodeWithContentDescription("返回").performClick()
        settle()
        node("film-p02").assertIsDisplayed()
    }

    @Test fun offscreenTargetKeepsListStillDuringPreviewAndReturnsRowOnCommit() {
        compose.runOnIdle { model.open("p29", featured = true) }
        settle()
        compose.onNodeWithTag("film-p29", useUnmergedTree = true).assertIsNotDisplayed()
        val restW = rootWin().width
        start("details")
        move(.55f)
        compose.onNodeWithTag("film-p29", useUnmergedTree = true).assertIsNotDisplayed()
        if (motion) assertTrue("无可见落点时整页跟手缩小退出", rootWin().width < restW - 1f)
        assertNull(model.state.value.returnTo)
        finish()
        node("film-p29").assertIsDisplayed()
        assertEquals(listOf(Page.Home), model.state.value.screens)
    }

    @Test fun featuredReturnKeepsCarouselWhenTicketIsFarAway() {
        click("more")
        click("layout-tickets")
        val slides = model.state.value.shelf!!.library.featured
        val index = slides.indexOfFirst { !has("film-${it.id}") }
        assertTrue("样本中需要一张不在首屏的轮播票根", index >= 0)
        repeat(index) { i ->
            node("featured-${slides[i].id}").performTouchInput { swipeLeft() }
            settle()
        }
        val id = slides[index].id
        val hero = node("featured-$id")
        val before = hero.fetchSemanticsNode().boundsInRoot
        hero.performTouchInput { click() }
        settle()
        assertEquals(id, model.state.value.detail?.featured)
        node("back").performClick()
        compose.mainClock.advanceTimeBy(192)
        assertEquals(before, hero.fetchSemanticsNode().boundsInRoot)
        settle()
        assertEquals(before, hero.fetchSemanticsNode().boundsInRoot)
        assertNull(model.state.value.returnTo)
        click("featured-$id")
        val next = if (id == "p28") 26 else 27
        node("details").performScrollToIndex(next)
        settle()
        click("back")
        compose.onNodeWithTag("film-p${next + 1}").assertIsDisplayed()
    }

    @Test fun absentCarouselCoverReturnsToTheTicket() {
        val id = model.state.value.shelf!!.library.featured.last().id
        node("feed").performScrollToIndex(8)
        settle()
        compose.onNodeWithTag("featured-$id").assertIsNotDisplayed()
        compose.runOnIdle { model.open(id, featured = true) }
        settle()
        click("back")
        compose.onNodeWithTag("film-$id").assertIsDisplayed()
    }

    private fun pageBeyondHome(tickets: Boolean) {
        if (tickets) {
            click("more")
            click("layout-tickets")
        }
        click("film-p01")
        node("details").performScrollToIndex(27)
        settle()
        node("pageNumber").assertTextEquals("28 / 36")
        compose.onNodeWithTag("film-p28", useUnmergedTree = true).assertIsNotDisplayed()
    }

    @Test fun rapidPagingDoesNotExtendEntryOrBlankEdgeReturn() {
        Assume.assumeTrue(motion)
        click("more")
        click("layout-tickets")
        node("film-p01").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(390)
        repeat(8) {
            node("details").performTouchInput { swipeLeft(durationMillis = 86) }
            compose.mainClock.advanceTimeBy(112)
        }
        val current = model.state.value.detail!!.current
        assertTrue(model.state.value.detail!!.ids.indexOf(current) >= 6)
        val before = rootWin()
        start("details", BackEventCompat.EDGE_RIGHT)
        move(.12f, BackEventCompat.EDGE_RIGHT)
        assertTrue("连翻后整页应能立即跟手", rootWin().width < before.width - 1f)
        compose.runOnIdle { dispatcher.onBackPressed() }
        assertExitHasContent()
        assertFalse(has("detailRoot"))
        compose.onNodeWithTag("film-$current").assertIsDisplayed()
        assertNavigationIdle()
    }

    @Test fun backWhileLastSwipeSettlesReturnsVisibleTicket() {
        Assume.assumeTrue(motion)
        pageBeyondHome(tickets = true)
        node("details").performTouchInput {
            down(Offset(width * .1f, center.y))
            repeat(4) { moveBy(Offset(width * .16f, 0f), 48) }
        }
        pumpUntil { compose.onAllNodesWithText("27 / 36").fetchSemanticsNodes().isNotEmpty() }
        compose.onRoot().performTouchInput { up() }
        compose.runOnIdle { model.back() }
        assertExitHasContent()
        assertNavigationIdle()
        assertEquals(listOf(Page.Home), model.state.value.screens)
        compose.onNodeWithTag("film-p27").assertIsDisplayed()
        click("film-p27")
        node("pageNumber").assertTextEquals("27 / 36")
    }

    @Test fun scrolledOffPosterKeepsContentUntilHomeAppears() {
        Assume.assumeTrue(motion)
        pageBeyondHome(tickets = true)
        node("details").performTouchInput { swipeUp(durationMillis = 290) }
        settle()
        node("back").performTouchInput { click() }
        assertExitHasContent()
        compose.onNodeWithTag("film-p28").assertIsDisplayed()
    }

    private fun assertExitHasContent() {
        compose.mainClock.advanceTimeBy(96)
        compose.waitForIdle()
        if (android.os.Build.VERSION.SDK_INT >= 26) assertBodyHasContent("详情退场")
        settle()
    }

    private fun assertBodyHasContent(scene: String) {
        // 跳过顶栏和手势条，只检查页面主体。
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val values = (image.height / 6 until image.height * 5 / 6 step 20).flatMap { y ->
            (image.width / 10 until image.width * 9 / 10 step 20).map { x ->
                image.getPixel(x, y) shr 8 and 255
            }
        }
        assertTrue("${scene}只剩纸面", values.max() - values.min() > 20)
    }

    @Test fun farPageCanCancelEdgeThenPullBackToWall() {
        pageBeyondHome(tickets = false)
        start("details")
        move(.54f)
        finish(cancel = true)
        node("pageNumber").assertTextEquals("28 / 36")
        node("detailPoster").performTouchInput {
            down(center)
            repeat(6) { moveBy(Offset(0f, 28.dp.toPx()), 80) }
            up()
        }
        settle()
        assertNavigationIdle()
        compose.onNodeWithTag("film-p28").assertIsDisplayed()
    }

    @Test fun visitsPreviewKeepsListStillAndCancelKeepsCurrentFilm() {
        val ids = model.state.value.shelf!!.library.items.map { it.id }
        compose.runOnIdle { model.visits("放映记录", ids) }
        settle()
        compose.runOnIdle { model.openResult("p29", ids) }
        settle()
        val initiallyVisible = has("result-p29")
        start("details")
        move(.6f)
        assertEquals("预览期间结果列表不强制滚动", initiallyVisible, has("result-p29"))
        finish(cancel = true)
        assertEquals("p29", model.state.value.detail?.current)
        assertTrue(has("detailRoot"))
        start("details")
        move(.55f)
        assertEquals(initiallyVisible, has("result-p29"))
        finish()
        assertNull(model.state.value.detail)
        assertEquals(Page.Visits, model.state.value.screens.last())
    }

    @Test fun pullWhileOpeningWall() = interruptOpening(false)
    @Test fun pullWhileOpeningTicket() = interruptOpening(true)

    private fun interruptOpening(ticket: Boolean) {
        Assume.assumeTrue(motion)
        if (ticket) {
            click("more")
            click("layout-tickets")
            node("feed").performTouchInput { swipe(center, center.copy(y = height * .19f), durationMillis = 900) }
            settle()
        }
        val tile = node("film-p02").fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot()
        val cover = compose.onNodeWithTag("clickPoster", useUnmergedTree = true)
        fun begin() {
            node("film-p02").performTouchInput { click() }
            compose.mainClock.advanceTimeBy(176)
            compose.waitForIdle()
            val center = cover.fetchSemanticsNode().boundsInRoot.center
            root.performTouchInput {
                down(center)
                moveBy(Offset(0f, 32.dp.toPx()), 16)
            }
            compose.mainClock.advanceTimeBy(32)
            val before = cover.fetchSemanticsNode().boundsInRoot
            root.performTouchInput { repeat(3) { moveBy(Offset(0f, 16.dp.toPx()), 16) } }
            compose.mainClock.advanceTimeBy(32)
            compose.waitForIdle()
            val dragged = cover.fetchSemanticsNode().boundsInRoot
            assertTrue("封面未跟随下拉 $before -> $dragged", dragged.center.y > before.center.y + 10f)
        }
        begin()
        root.performTouchInput {
            repeat(4) { moveBy(Offset(0f, 24.dp.toPx()), 16) }
            up()
        }
        compose.mainClock.advanceTimeBy(48)
        compose.waitForIdle()
        assertTrue("松手后详情应保留收束动画", has("detailRoot"))
        cover.assertExists()
        settle()
        assertNull(model.state.value.detail)
        assertEquals(tile, node("film-p02").fetchSemanticsNode().boundsInRoot)

        begin()
        root.performTouchInput { moveBy(Offset(0f, -42.dp.toPx()), 80); up() }
        settle()
        assertEquals("p02", model.state.value.detail?.current)
        node("detailPoster").assertIsDisplayed()
        node("back").performClick()
        settle()

        begin()
        compose.mainClock.advanceTimeBy(450)
        compose.waitForIdle()
        val underlay = compose.onNodeWithTag("film-p02", useUnmergedTree = true)
        assertEquals("长按时列表应留在下层", tile, underlay.fetchSemanticsNode().boundsInRoot)
        val held = cover.fetchSemanticsNode().boundsInRoot
        root.performTouchInput { moveBy(Offset(0f, 100.dp.toPx()), 90) }
        compose.mainClock.advanceTimeBy(64)
        assertTrue("跨过进场结束后仍应跟手", cover.fetchSemanticsNode().boundsInRoot.center.y > held.center.y)
        root.performTouchInput { up() }
        settle()
        assertNull(model.state.value.detail)
        assertEquals(tile, node("film-p02").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun detailPullDownCancelsBelowThresholdAndCommitsAboveThreshold() {
        Assume.assumeTrue(motion)
        val tileBefore = tilePoster()
        click("film-p02")
        settle()
        val restPoster = posterWin()
        // 小幅慢速下拉后松手回弹：详情保留，页码与场次不变，海报回到原位。
        node("detailPoster").performTouchInput {
            down(center)
            repeat(5) {
                advanceEventTime(110)
                moveBy(Offset(0f, 12.dp.toPx()))
            }
            advanceEventTime(90)
            up()
        }
        pumpUntil(5000) { model.state.value.detail?.current == "p02" && kotlin.math.abs(posterWin().top - restPoster.top) < 0.5f }
        pumpUntil(3000) { kotlin.math.abs(posterWin().left - restPoster.left) < 0.5f }
        assertEquals(restPoster, posterWin())
        assertEquals("p02", model.state.value.detail?.current)
        node("pageNumber").assertTextEquals("2 / 36")
        // 超过阈值下拉松手：整页继续沿轨迹收束到来源缩略图并返回列表。
        node("detailPoster").performTouchInput {
            down(center)
            repeat(6) {
                advanceEventTime(100)
                moveBy(Offset(0f, 28.dp.toPx()))
            }
            advanceEventTime(80)
            up()
        }
        pumpUntil(6000) { model.state.value.detail == null && !has("detailRoot") }
        assertEquals(listOf(Page.Home), model.state.value.screens)
        assertEquals(tileBefore, tilePoster())
    }

    @Test fun pagedDetailUsesCurrentSessionTargetOnGesture() {
        Assume.assumeTrue(motion)
        click("film-p02")
        settle()
        val restRoot = rootWin()
        node("details").performTouchInput { swipeLeft(durationMillis = 320) }
        compose.waitUntil(4000) { model.state.value.detail?.current != "p02" }
        settle()
        val currentId = model.state.value.detail!!.current
        assertEquals("p03", currentId)
        start("details")
        compose.mainClock.advanceTimeBy(120)
        move(.35f)
        if (motion) assertTrue(rootWin().width < restRoot.width - 2f)
        finish(cancel = true)
        assertEquals("p03", model.state.value.detail?.current)
        assertEquals(Page.Detail, model.state.value.screens.last())
    }

    @Test fun backdropBlendsInPlaceAndCanReverse() {
        Assume.assumeTrue(motion && android.os.Build.VERSION.SDK_INT >= 26)
        click("film-p02")
        val backdrop = node("detailBackdrop")
        val bounds = backdrop.fetchSemanticsNode().boundsInRoot
        // 在工具栏与海报之间取色，避开翻页中的文字、海报及其阴影。
        val y = (posterWin().top - backdrop.fetchSemanticsNode().boundsInWindow.top -
            8 * app.resources.displayMetrics.density).roundToInt()
        fun sample(): Int {
            compose.waitForIdle()
            assertEquals(bounds, backdrop.fetchSemanticsNode().boundsInRoot)
            val image = backdrop.captureToImage().asAndroidBitmap()
            return image.getPixel(image.width / 16, y)
        }
        val start = sample()
        node("details").performTouchInput { swipeLeft(durationMillis = 230) }
        pumpUntil { compose.onAllNodesWithText("3 / 36").fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(192)
        val halfway = sample()
        settle()
        val end = sample()
        val channels = listOf(16, 8, 0)
        fun channel(rgb: Int, shift: Int) = rgb shr shift and 255
        val shift = channels.maxBy { kotlin.math.abs(channel(start, it) - channel(end, it)) }
        val a = channel(start, shift)
        val b = channel(end, shift)
        val mid = channel(halfway, shift)
        assertTrue("背景色 $a → $mid → $b", mid > minOf(a, b) && mid < maxOf(a, b))
        node("details").performTouchInput { swipeRight(durationMillis = 190) }
        compose.mainClock.advanceTimeBy(128)
        node("details").performTouchInput { swipeLeft(durationMillis = 180) }
        settle()
        node("pageNumber").assertTextEquals("3 / 36")
        val again = sample()
        for (c in channels) assertEquals(channel(end, c).toDouble(), channel(again, c).toDouble(), 2.0)
    }

    @Test fun ticketPressEndsOnCancelAndLongPressStillManages() {
        Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 26)
        click("more")
        click("layout-tickets")
        val ticket = node("film-p01")
        fun sample(): Int {
            compose.waitForIdle()
            val image = ticket.captureToImage().asAndroidBitmap()
            return image.getPixel(image.width * 3 / 4, image.height / 2)
        }
        val resting = sample()
        ticket.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(180)
        assertNotEquals(resting, sample())
        ticket.performTouchInput { cancel() }
        compose.mainClock.advanceTimeBy(32)
        assertEquals(resting, sample())
        assertNull(model.state.value.detail)
        ticket.performTouchInput { longClick() }
        settle()
        node("playFrom").assertIsDisplayed()
    }

    @Test fun tapAnotherFilmWhileReturning() {
        Assume.assumeTrue(motion)
        click("film-p02")
        node("back").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(144)
        compose.waitForIdle()
        assertNull(model.state.value.detail)
        assertTrue(has("detailRoot"))
        compose.onNodeWithTag("film-p03").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(32)
        compose.waitForIdle()
        assertEquals("p03", model.state.value.detail?.current)
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithTag("clickPoster", useUnmergedTree = true).assertExists()
        settle()
        node("pageNumber").assertTextEquals("3 / 36")
        assertEquals("p03", model.state.value.detail?.current)
    }

    @Test fun interruptedTicketFliesStraightBackToItsSlot() {
        Assume.assumeTrue(motion)
        click("more")
        click("layout-tickets")
        node("feed").performScrollToIndex(2)
        settle()
        val tile = tilePoster()
        val root = compose.onRoot()
        val cover = compose.onNodeWithTag("clickPoster", useUnmergedTree = true)
        for (opening in listOf(96L, 192L, 352L)) {
            compose.onNodeWithTag("film-p02").performTouchInput { click() }
            compose.mainClock.advanceTimeBy(opening)
            root.performTouchInput {
                down(Offset(center.x, height * .34f))
                repeat(6) { moveBy(Offset(0f, 34.dp.toPx()), 12) }
                up()
            }
            var previous = Float.POSITIVE_INFINITY
            var last: Rect? = null
            repeat(24) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                val rect = compose.onAllNodesWithTag("clickPoster", useUnmergedTree = true)
                    .fetchSemanticsNodes().firstOrNull()?.boundsInRoot ?: return@repeat
                val distance = kotlin.math.abs(rect.top - tile.top)
                assertTrue("展开 ${opening}ms 后下拉，海报越过票根 $rect → $tile", distance <= previous + 2f)
                previous = distance
                last = rect
            }
            assertEquals(tile, last)
            assertNull(model.state.value.detail)
            cover.assertDoesNotExist()
            assertEquals(tile, tilePoster())
        }
    }

    @Test fun repeatedTicketInterruptionsKeepListInteractive() = repeatOpenAndClose(tickets = true)

    @Test fun repeatedWallInterruptionsKeepListInteractive() = repeatOpenAndClose(tickets = false)

    private fun repeatOpenAndClose(tickets: Boolean) {
        Assume.assumeTrue(motion)
        if (tickets) {
            click("more")
            click("layout-tickets")
        }
        node("feed").performScrollToIndex(2)
        settle()
        scenario.onActivity { dispatcher = it.onBackPressedDispatcher }
        val root = compose.onRoot()
        val points = listOf("p01", "p02").associateWith {
            compose.onNodeWithTag("film-$it").fetchSemanticsNode().boundsInRoot.center
        }
        // 从窗口坐标发触摸，语义 performClick 会绕过上层残留的点击区域。
        repeat(16) { i ->
            val id = if (i < 4 || i % 2 == 0) "p02" else "p01"
            root.performTouchInput { click(points.getValue(id)) }
            compose.mainClock.advanceTimeBy(listOf(560L, 192L, 370L, 225L, 350L, 470L)[i % 6])
            compose.waitForIdle()
            assertEquals("第 ${i + 1} 次打开", id, model.state.value.detail?.current)
            compose.onNodeWithTag("details").assertExists()
            when (i % 4) {
                0, 1 -> root.performTouchInput {
                    down(Offset(center.x, height * .34f))
                    repeat(6) { moveBy(Offset(0f, 34.dp.toPx()), 12) }
                    up()
                }
                2 -> {
                    val edge = if (i % 8 == 2) BackEventCompat.EDGE_RIGHT else BackEventCompat.EDGE_LEFT
                    compose.runOnIdle {
                        dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 600f, 0f, edge))
                        dispatcher.dispatchOnBackProgressed(BackEventCompat(80f, 600f, .12f, edge))
                    }
                    compose.mainClock.advanceTimeByFrame()
                    compose.runOnIdle { dispatcher.onBackPressed() }
                }
                else -> compose.onNodeWithTag("back").performTouchInput { click() }
            }
            compose.mainClock.advanceTimeBy(listOf(228L, 160L, 328L, 176L)[i % 4])
            compose.waitForIdle()
            assertEquals("第 ${i + 1} 次返回", listOf(Page.Home), model.state.value.screens)
        }
        settle()
        assertNavigationIdle()
        assertFalse(has("detailRoot"))
        root.performTouchInput { click(points.getValue("p02")) }
        settle()
        node("pageNumber").assertTextEquals("2 / 36")
    }

    @Test fun backDuringOpening() {
        Assume.assumeTrue(motion)
        node("film-p02").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(208)
        compose.waitForIdle()
        assertEquals("p02", model.state.value.detail?.current)
        val poster = compose.onNodeWithTag("clickPoster", useUnmergedTree = true)
        compose.onNodeWithTag("back").performTouchInput { click() }
        val width = poster.fetchSemanticsNode().boundsInRoot.width
        compose.mainClock.advanceTimeBy(32)
        compose.waitForIdle()
        assertNull(model.state.value.detail)
        assertTrue("返回时海报不能先放大到详情尺寸 $width -> ${poster.fetchSemanticsNode().boundsInRoot.width}", poster.fetchSemanticsNode().boundsInRoot.width <= width + 2f)
        compose.mainClock.advanceTimeBy(80)
        assertTrue(poster.fetchSemanticsNode().boundsInRoot.width < width)
        settle()
        assertFalse(has("detailRoot"))
    }

    @Test fun restartEdgeDuringCancel() {
        Assume.assumeTrue(motion)
        click("film-p02")
        start("details")
        move(.48f)
        compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        compose.mainClock.advanceTimeBy(48)
        start("details", BackEventCompat.EDGE_RIGHT)
        move(.32f, BackEventCompat.EDGE_RIGHT)
        assertEquals("p02", model.state.value.detail?.current)
        finish()
        assertNull(model.state.value.detail)
        assertFalse(has("detailRoot"))
    }

    @Test fun clickEntryExpandsPaperFromPosterWithoutSlideOrFade() {
        Assume.assumeTrue(motion)
        val tile = compose.onNode(
            hasContentDescription("雾港来信") and hasAnyAncestor(hasTestTag("film-p02")), useUnmergedTree = true
        ).fetchSemanticsNode().boundsInWindow
        node("film-p02").performClick()
        compose.mainClock.advanceTimeBy(90)
        compose.waitForIdle()
        // 详情容器原地不透明展开，不横向推入、整层 alpha 保持 1；海报从来源格位放大飞出。
        val rootNode = node("detailRoot")
        assertEquals(0f, rootNode.fetchSemanticsNode().boundsInWindow.left, 2f)
        val paperMid = detailEntryPaperFrame(0.3f, Rect(tile.left, tile.top, tile.right, tile.bottom), 10f, IntSize(1440, 3168))
        assertEquals(1f, paperMid.scale, 0.001f)
        assertEquals(0f, paperMid.translationX, 0.001f)
        val flying = compose.onNodeWithTag("clickPoster", useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        assertTrue("进场海报正在放大", flying.width > tile.width * 1.05f)
        settle()
        assertTrue(has("detailRoot"))
        assertTrue(flying.width < posterWin().width)
        assertFalse(has("clickPoster"))
        node("pageNumber").assertTextEquals("2 / 36")
    }

    @Test fun ticketEntryKeepsPosterVisibleThroughHandoff() {
        Assume.assumeTrue(motion && android.os.Build.VERSION.SDK_INT >= 26)
        click("more")
        click("layout-tickets")
        node("feed").performScrollToIndex(2)
        settle()
        node("film-p02").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(detailEntryMillis - 56L)
        val overlay = compose.onNodeWithTag("clickPoster", useUnmergedTree = true)
        overlay.assertExists()
        val poster = compose.onNodeWithTag("detailPoster")
        // 从窗口取海报右侧的纯色区域，包括飞行封面撤下的那一帧。
        fun sample(): Int {
            val pixels = poster.captureToImage().asAndroidBitmap()
            return pixels.getPixel(pixels.width * 3 / 4, pixels.height / 2)
        }
        val samples = List(9) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            sample()
        }
        overlay.assertDoesNotExist()
        val resting = samples.last()
        samples.forEachIndexed { i, color ->
            for (shift in listOf(16, 8, 0)) {
                assertEquals("票根进场交接第 ${i + 1} 帧", (resting shr shift and 255).toDouble(),
                    (color shr shift and 255).toDouble(), 12.0)
            }
        }
    }

    @Test fun ordinaryBackFliesPosterHomeWhileDetailFades() {
        Assume.assumeTrue(motion)
        val tile = tilePoster()
        click("film-p02")
        val detailPageLeft = node("detailRoot").fetchSemanticsNode().boundsInWindow.left
        val detailPosterW = posterWin().width
        compose.onNodeWithContentDescription("返回").performClick()
        compose.mainClock.advanceTimeBy(150)
        compose.waitForIdle()
        val returning = compose.onNodeWithTag("clickPoster", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(tile, tilePoster())
        assertTrue("returning=${returning.width} tile=${tile.width} detailW=$detailPosterW", returning.width > tile.width && returning.width < detailPosterW)
        // 普通点击返回不横向滑出整页，纸面原地淡出、海报飞回原格。
        assertEquals(detailPageLeft, node("detailRoot").fetchSemanticsNode().boundsInWindow.left, 2f)
        settle()
        assertEquals(tile, tilePoster())
        assertFalse(has("detailRoot"))
    }

    @Test fun ticketClickReturnsToSameCover() = checkTicketLanding()

    @Test fun recycledTicketKeepsItsRowSpacingOnReturn() {
        Assume.assumeTrue(motion)
        click("more")
        click("layout-tickets")
        val feed = node("feed")
        val root = compose.onRoot()
        val library = model.state.value.shelf!!.library
        // 年度首张票根没有上间距，后续行复用同一布局后要保留自己的间距。
        for ((index, pause) in listOf(16L, 48L, 96L, 144L, 192L).withIndex()) {
            feed.performScrollToIndex(3 + index)
            settle()
            root.performTouchInput {
                down(Offset(center.x, height * .73f))
                repeat(6) { moveBy(Offset(0f, -height * .055f), 38) }
                up()
            }
            compose.mainClock.advanceTimeBy(pause)
            root.performTouchInput { click(center) }
            compose.mainClock.advanceTimeBy(32)
            if (model.state.value.detail == null) {
                val cards = compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("feed")))
                    .fetchSemanticsNodes().filter { it.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith("film-") }
                val middle = root.fetchSemanticsNode().boundsInRoot.center
                val closest = cards.minBy { (it.boundsInRoot.center - middle).getDistance() }
                root.performTouchInput { click(closest.boundsInRoot.center) }
                compose.mainClock.advanceTimeBy(32)
            }
            val film = library.byId.getValue(checkNotNull(model.state.value.detail).current)
            val slot = compose.onNode(hasContentDescription(film.record.title) and
                hasAnyAncestor(hasTestTag("film-${film.id}")), useUnmergedTree = true)
            val position = slot.fetchSemanticsNode().boundsInRoot
            compose.mainClock.advanceTimeBy(650)
            compose.onNodeWithTag("back").performTouchInput { click() }
            compose.mainClock.advanceTimeBy(352)
            val poster = compose.onNodeWithTag("clickPoster", useUnmergedTree = true)
            assertEquals(film.id, position, poster.fetchSemanticsNode().boundsInRoot)
            settle()
            assertEquals(film.id, position, slot.fetchSemanticsNode().boundsInRoot)
        }
    }

    @Test fun returningWallCoverTracksScrollingFeed() {
        Assume.assumeTrue(motion)
        checkScrollingLanding("clickPoster") { node("back").performTouchInput { click() } }
    }

    @Test fun returningTicketTracksScrollingFeed() {
        Assume.assumeTrue(motion)
        click("more")
        click("layout-tickets")
        checkScrollingLanding("clickPoster") { node("back").performTouchInput { click() } }
        checkScrollingLanding("gesturePoster") {
            start("details")
            move(.12f)
            compose.runOnIdle { dispatcher.onBackPressed() }
        }
        checkScrollingLanding("gesturePoster") {
            compose.onRoot().performTouchInput {
                down(Offset(center.x, height * .28f))
                repeat(5) { moveBy(Offset(0f, 26.dp.toPx()), 16) }
                up()
            }
        }
    }

    private fun checkScrollingLanding(tag: String, leave: () -> Unit) {
        node("feed").performScrollToIndex(2)
        settle()
        val root = compose.onRoot()
        val initial = tilePoster()
        click("film-p02")
        leave()
        compose.mainClock.advanceTimeBy(192)
        root.performTouchInput { down(Offset(center.x, height * .75f)) }
        var last: Pair<Rect, Rect>? = null
        for (frame in 1..10) {
            root.performTouchInput { moveBy(Offset(0f, -10.dp.toPx()), 16) }
            // 在这次滑动的布局完成后立即取样，多等一帧会掩盖落点滞后。
            compose.waitForIdle()
            val cover = compose.onAllNodesWithTag(tag, useUnmergedTree = true)
                .fetchSemanticsNodes().firstOrNull()?.boundsInRoot ?: break
            last = tilePoster() to cover
            compose.mainClock.advanceTimeByFrame()
        }
        root.performTouchInput { cancel() }
        val (tile, cover) = checkNotNull(last) { "返回时未看到 $tag" }
        assertTrue("列表没有响应滑动", tile.top < initial.top)
        assertEquals("返回时海报落后于列表", tile, cover)
        settle()
        assertFalse(has("detailRoot"))
    }

    @Test fun scrollingTicketOffscreenDoesNotBringBackDismissedPage() {
        Assume.assumeTrue(motion)
        click("more")
        click("layout-tickets")
        node("feed").performScrollToIndex(3)
        settle()
        click("film-p01")
        node("back").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(176)
        val body = compose.onNodeWithTag("details", useUnmergedTree = true)
        body.assertDoesNotExist()
        compose.onRoot().performTouchInput {
            down(Offset(center.x, height * .84f))
            repeat(5) { moveBy(Offset(0f, -height * .13f), 14) }
            up()
        }
        repeat(10) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            body.assertDoesNotExist()
        }
        settle()
        compose.onNodeWithTag("film-p01").assertIsNotDisplayed()
        assertNull(model.state.value.detail)
    }

    @Test fun ticketTransitionKeepsStatusShade() = checkTicketShade(top = true)

    @Test fun ticketTransitionKeepsNavigationShade() = checkTicketShade(top = false)

    private fun checkTicketShade(top: Boolean) {
        Assume.assumeTrue(motion && android.os.Build.VERSION.SDK_INT >= 26)
        click("more")
        click("layout-tickets")
        val feed = node("feed")
        val width = feed.getUnclippedBoundsInRoot().run { right - left }
        val columns = ticketColumns(width - 32.dp, 18.dp, app.resources.configuration.fontScale.coerceAtLeast(1f))
        val rows = HomeFeed(model.state.value.shelf!!.library, columns)
        feed.performScrollToIndex(rows.index.getValue("p04"))
        settle()
        val root = compose.onRoot()
        val size = root.fetchSemanticsNode().size
        val view = (root.fetchSemanticsNode().root as ViewRootForTest).view
        val bars = checkNotNull(ViewCompat.getRootWindowInsets(view)).getInsets(WindowInsetsCompat.Type.systemBars())
        Assume.assumeTrue(size.height > size.width && (if (top) bars.top else bars.bottom) > 0)
        val ticket = node("film-p04")
        val rect = ticket.fetchSemanticsNode().boundsInRoot
        // 让同一张暗色封面跨过系统栏，展开前几帧该处仍应保持首页的渐变。
        val target = (if (top) 0f else size.height.toFloat()) - rect.height / 2f
        feed.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, rect.top - target) }
        settle()
        val x = (rect.left + rect.width * .22f).roundToInt()
        val y = if (top) bars.top / 2 else size.height - bars.bottom / 3
        fun sample() = root.captureToImage().asAndroidBitmap().getPixel(x, y)
        val before = sample()
        compose.onNodeWithTag(if (top) "film-p04" else "film-p03").performClick()
        compose.mainClock.advanceTimeBy(48)
        compose.waitForIdle()
        fun checkShade(tolerance: Double = 8.0) {
            val after = sample()
            for (shift in 0..16 step 8) assertEquals("系统栏遮罩跳变", (before shr shift and 255).toDouble(),
                (after shr shift and 255).toDouble(), tolerance)
        }
        checkShade()
        settle()
        node("back").performClick()
        compose.mainClock.advanceTimeBy(288)
        repeat(6) {
            compose.waitForIdle()
            checkShade()
            compose.mainClock.advanceTimeByFrame()
        }
        if (top) {
            settle()
            click("film-p04")
            start("details")
            move(.12f)
            compose.runOnIdle { dispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(208)
            compose.waitForIdle()
            // 松手早时封面会提前经过状态栏。此时海报本身仍在缩放，允许底图有少量色差。
            val poster = compose.onNodeWithTag("gesturePoster", useUnmergedTree = true).fetchSemanticsNode()
            assertTrue(poster.boundsInRoot.contains(Offset(x.toFloat(), y.toFloat())))
            checkShade(20.0)
        }
    }

    @Test fun wideHeaderKeepsButtonsAboveTheFrostedFeed() {
        Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 31)
        val feed = node("feed")
        Assume.assumeTrue(feed.getUnclippedBoundsInRoot().run { right - left } >= 600.dp)
        compose.runOnIdle { model.changeTheme(Appearance.Light) }
        settle()
        val id = model.state.value.shelf!!.library.featured.first().id
        val hero = node("featured-$id")
        val stats = node("stats").fetchSemanticsNode().boundsInRoot
        val search = node("search").fetchSemanticsNode().boundsInRoot
        val dy = hero.fetchSemanticsNode().boundsInRoot.top + stats.height / 2
        feed.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) }
        settle()
        val card = hero.fetchSemanticsNode().boundsInRoot
        assertTrue(card.contains(stats.center) && card.contains(search.center))
        // 深色轮播滑到顶栏下方时，浅色按钮应比旁边的磨砂底更亮。取图标上方的空白处。
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val y = (stats.top + stats.height * .20f).roundToInt()
        fun light(x: Float) = android.graphics.Color.luminance(image.getPixel(x.roundToInt(), y))
        assertTrue("统计按钮被深色轮播染暗", light(stats.center.x) > light(stats.right + stats.width * .4f))
        assertTrue("右侧按钮组被深色轮播染暗", light(search.center.x) > light(search.left - search.width * .4f))
    }

    @Test fun returningCoverPassesUnderHomeToolbar() {
        Assume.assumeTrue(motion && android.os.Build.VERSION.SDK_INT >= 26)
        click("more")
        click("layout-tickets")
        val feed = node("feed")
        feed.performScrollToIndex(2)
        settle()
        val stats = node("stats")
        val icon = stats.fetchSemanticsNode().boundsInRoot
        val ticket = node("film-p01")
        val dy = ticket.fetchSemanticsNode().boundsInRoot.top - icon.top + icon.height / 3f
        feed.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) }
        settle()
        assertTrue(ticket.fetchSemanticsNode().boundsInRoot.contains(icon.center))
        val expected = stats.captureToImage().asAndroidBitmap()
        click("film-p01")
        start("details")
        move(.95f)
        assertButtonVisible(expected, stats)
        move(.84f)
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(48)
        compose.waitForIdle()
        compose.onNodeWithTag("gesturePoster", useUnmergedTree = true).assertExists()
        assertButtonVisible(expected, stats)
        settle()
    }

    // 按钮在语义树中存在时仍可能被海报盖住。比较按钮中央区域与首页静止时的画面。
    private fun assertButtonVisible(expected: android.graphics.Bitmap, stats: SemanticsNodeInteraction) {
        val actual = stats.captureToImage().asAndroidBitmap()
        var error = 0L
        var count = 0
        for (y in expected.height / 4 until expected.height * 3 / 4) {
            for (x in expected.width / 4 until expected.width * 3 / 4) {
                val a = expected.getPixel(x, y)
                val b = actual.getPixel(x, y)
                for (shift in 0..16 step 8) {
                    error += kotlin.math.abs((a shr shift and 255) - (b shr shift and 255))
                    count++
                }
            }
        }
        assertTrue("统计按钮被遮挡，平均色差 ${error / count}", error < count * 10L)
    }

    @Test fun ticketPhotoKeepsItsCropOnReturn() {
        scenario.close()
        val file = File(app.filesDir, "snapshot.json")
        val sample = JSONObject(file.readText())
        val match = JSONObject().put("id", 7401).put("title", "银河漫游")
            .put("poster", "/dawn.png").put("year", 2026)
        sample.put("posters", JSONObject().put("银河漫游|2026",
            JSONObject().put("match", match).put("updatedAt", 1)))
        file.writeText(sample.toString())
        scenario = ActivityScenario.launch(MainActivity::class.java)
        node("stats")
        settle()
        checkTicketLanding(photo = true)
    }

    private fun checkTicketLanding(photo: Boolean = false) {
        Assume.assumeTrue(motion)
        click("more")
        click("layout-tickets")
        node("feed").performTouchInput { swipe(center, center.copy(y = height * .19f), durationMillis = 900) }
        settle()
        if (photo) pumpUntil { compose.onAllNodesWithTag("poster-342/dawn.png", useUnmergedTree = true)
            .fetchSemanticsNodes().isNotEmpty() }
        val id = if (photo) "film-p01" else "film-p02"
        val label = if (photo) "银河漫游" else "雾港来信"
        val slot = compose.onNode(hasContentDescription(label) and hasAnyAncestor(hasTestTag(id)), useUnmergedTree = true)
        val tile = slot.fetchSemanticsNode().boundsInRoot
        click(id)
        val detail = posterWin()
        node("back").performClick()
        compose.mainClock.advanceTimeBy(150)
        compose.waitForIdle()
        val returning = compose.onNodeWithTag("clickPoster", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("returning=$returning tile=$tile detail=$detail", returning.width > tile.width && returning.width < detail.width)
        // 归位后、覆盖层退出前，封面内容应与静止票根一致。
        compose.mainClock.advanceTimeBy(192)
        compose.waitForIdle()
        val cover = compose.onNodeWithTag("clickPoster", useUnmergedTree = true)
        assertEquals(tile, cover.fetchSemanticsNode().boundsInRoot)
        val before = if (android.os.Build.VERSION.SDK_INT >= 26) cover.captureToImage().asAndroidBitmap() else null
        fun assertCover() {
            if (before == null || android.os.Build.VERSION.SDK_INT < 26) return
            val after = slot.captureToImage().asAndroidBitmap()
            val inset = before.width / 14
            var changed = 0
            var count = 0
            for (y in inset until before.height - inset step 3) {
                for (x in inset until before.width - inset step 3) {
                    val a = before.getPixel(x, y)
                    val b = after.getPixel(x, y)
                    if (kotlin.math.abs((a shr 16 and 255) - (b shr 16 and 255)) > 8 ||
                        kotlin.math.abs((a shr 8 and 255) - (b shr 8 and 255)) > 8 ||
                        kotlin.math.abs((a and 255) - (b and 255)) > 8) changed++
                    count++
                }
            }
            assertTrue("封面交接变色像素 $changed / $count", changed * 100 < count)
        }
        fun checkHandoff() {
            repeat(6) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                assertCover()
            }
            settle()
            assertEquals(tile, slot.fetchSemanticsNode().boundsInRoot)
            assertCover()
            assertFalse(has("detailRoot"))
        }
        checkHandoff()

        click(id)
        start("details")
        move(.96f)
        val preview = compose.onNodeWithTag("gesturePoster", useUnmergedTree = true)
        assertEquals(tile, preview.fetchSemanticsNode().boundsInRoot)
        assertCover()
        move(.35f)
        finish(cancel = true)
        assertEquals(detail, posterWin())
        start("details", BackEventCompat.EDGE_RIGHT)
        move(.96f, BackEventCompat.EDGE_RIGHT)
        assertEquals(tile, preview.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { dispatcher.onBackPressed() }
        checkHandoff()

        // 短侧滑只收到一帧进度。跟踪飞行封面的四边，不能先越过票根再折回。
        click(id)
        start("details")
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(65f, 600f, .09f, BackEventCompat.EDGE_LEFT)) }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { dispatcher.onBackPressed() }
        var previous: Rect? = null
        repeat(26) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            val bounds = compose.onAllNodesWithTag("gesturePoster", useUnmergedTree = true)
                .fetchSemanticsNodes().firstOrNull()?.boundsInRoot ?: return@repeat
            previous?.let { assertCloserToSlot(it, bounds, tile) }
            previous = bounds
        }
        assertEquals(tile, previous)
        checkHandoff()
    }

    private fun assertCloserToSlot(before: Rect, after: Rect, tile: Rect) {
        fun closer(a: Float, b: Float, end: Float) = kotlin.math.abs(b - end) <= kotlin.math.abs(a - end) + 2f
        assertTrue("海报折返 $before → $after，票根 $tile",
            closer(before.left, after.left, tile.left) && closer(before.top, after.top, tile.top) &&
                closer(before.right, after.right, tile.right) && closer(before.bottom, after.bottom, tile.bottom))
    }

    @Test fun mapRestoresPanelThenSelectionThenOverview() {
        click("cities")
        click("map-北京")
        click("mapVenue-p01")
        val selected = checkNotNull(model.places.selected)
        click("fullMap")
        start("fullMap")
        move(.5f)
        if (motion) node("mapPanel").assertIsDisplayed()
        finish(cancel = true)
        assertFalse(has("mapPanel"))
        start("fullMap")
        move(.45f)
        finish()
        node("mapPanel").assertIsDisplayed()
        assertEquals("北京", model.places.city)
        start("cityCaption")
        move(.48f)
        if (motion) node("map-北京").assertExists()
        finish(cancel = true)
        assertEquals(selected, model.places.selected)
        start("cityCaption")
        move(.5f)
        finish()
        node("map-北京").assertIsDisplayed()
        assertNull(model.places.selected)
        assertEquals(Page.Map, model.state.value.screens.last())
        finish()
        node("stats").assertIsDisplayed()
    }

    @Test fun screeningSwipesKeepTheOriginalControlsDeadline() {
        click("play-2026")
        val reel = checkNotNull(model.state.value.screening)
        compose.runOnIdle { reel.reveal() }
        repeat(2) {
            compose.mainClock.advanceTimeBy(1400)
            compose.runOnIdle { reel.startDrag(); reel.dragBy(1f) }
            compose.mainClock.advanceTimeBy(120)
            compose.runOnIdle { reel.release(0f) }
        }
        assertTrue(has("pause"))
        compose.mainClock.advanceTimeBy(1100)
        assertFalse(has("pause"))
        assertFalse(has("closePlay"))
        assertFalse(has("scrubber"))
        assertEquals(2, reel.index)
    }

    @Test fun flipIsReversibleBeforeLeavingScreening() {
        click("play-2026")
        click("pause")
        click("flip")
        start("ticketBack")
        move(.78f)
        if (motion) assertFalse(has("ticketBack"))
        assertTrue(model.state.value.screening!!.back)
        finish(cancel = true)
        node("ticketBack").assertIsDisplayed()
        start("ticketBack")
        move(.58f)
        finish()
        node("playTitle").assertTextEquals("银河漫游")
        assertFalse(has("ticketBack"))
        val reel = checkNotNull(model.state.value.screening)
        compose.runOnIdle { reel.visible = false }
        settle()
        start("screening")
        move(.4f)
        finish(cancel = true)
        assertFalse(reel.visible)
        assertEquals(0, reel.index)
        start("screening")
        move(.45f)
        finish()
        node("stats").assertIsDisplayed()
    }

    @Test fun edgePreviewFollowsFingerBeforeTurningAndLandsFromEitherSide() {
        val poster = Rect(300f, 200f, 700f, 800f)
        val tile = Rect(40f, 900f, 240f, 1220f)
        for (edge in listOf(-1f, 1f)) {
            fun frame(p: Float, release: Float = 1f, visible: Boolean = true) = detailPageFrame(
                p, edge, Offset.Zero, IntSize(1080, 2200), Offset.Zero, poster, visible,
                SourcePoster(tile, 12f, Any(), 0f), 32f, 24f, 20f, release
            )
            val held = frame(.32f)
            assertTrue(held.translationX * edge > 0f)
            assertEquals(0f, held.translationY, .01f)
            assertEquals(held, frame(.32f, .32f))
            assertTrue(frame(.42f, .32f).translationY > 0f)
            assertEquals(frame(.75f), frame(.75f, .75f))
            val offscreen = frame(.8f, .32f, visible = false)
            assertEquals(0f, offscreen.translationY, .01f)
            assertTrue(offscreen.translationX * edge > held.translationX * edge)
            val end = frame(.94f, .32f)
            assertEquals(tile.center.x, poster.center.x + end.translationX, .01f)
            assertEquals(tile.center.y, poster.center.y + end.translationY, .01f)
        }
    }

    @Test fun tallTicketConvergesFromBothEdgesAndPullWithoutChangingDirection() {
        val poster = Rect(175f, 296f, 726f, 1123f)
        val tile = Rect(42f, 578f, 314f, 1259f)
        for (edge in listOf(-1f, 0f, 1f)) {
            val release = if (edge == 0f) .32f else .09f
            val follow = if (edge == 0f) Offset(0f, 265f) else Offset.Zero
            var previous: Rect? = null
            for (i in 1..40) {
                val frame = detailPageFrame(
                    release + (1f - release) * i / 40, edge, follow, IntSize(900, 2260), Offset.Zero,
                    poster, true, SourcePoster(tile, 20f, Unit, 0f), 32f, 24f, 20f, release
                )
                val rect = checkNotNull(frame.ticketBounds)
                assertEquals(poster.center.y + frame.translationY, rect.center.y, .01f)
                assertEquals(poster.width * frame.scale, rect.width, .01f)
                previous?.let { assertCloserToSlot(it, rect, tile) }
                previous = rect
            }
            assertEquals(tile, previous)
        }
    }

    @Test fun pullOnlyTurnsTowardTicketAfterRelease() {
        val poster = Rect(300f, 200f, 700f, 800f)
        val tile = Rect(40f, 60f, 240f, 380f)
        fun frame(p: Float, release: Float = 1f) = detailPageFrame(
            p, 0f, Offset(0f, 180f), IntSize(1080, 2200), Offset.Zero, poster, true,
            SourcePoster(tile, 12f, Any(), 0f), 32f, 24f, 20f, release
        )
        val held = frame(.32f)
        assertEquals(0f, held.translationX, .01f)
        assertEquals(180f, held.translationY, .01f)
        assertEquals(held, frame(.32f, .32f))
        val steps = (32..94).map { frame(it / 100f, .32f) }
        assertTrue(steps.zipWithNext().all { (a, b) -> b.translationX <= a.translationX && b.scale <= a.scale })
        val end = steps.last()
        assertEquals(tile.center.x, poster.center.x + end.translationX, .01f)
        assertEquals(tile.center.y, poster.center.y + end.translationY, .01f)
        assertEquals(end.translationX, steps[steps.lastIndex - 1].translationX, .2f)
    }

    @Test fun widePosterConvergesAndVerticalPullHasZeroHorizontalDrift() {
        val origin = Offset(300f, 120f)
        val size = IntSize(2560, 1600)
        val posterLocal = Rect(180f, 260f, 420f, 602f)
        val targetRect = Rect(900f, 400f, 1050f, 613.75f)
        // 双栏布局从右侧返回，在横移峰值处也要保留海报左边缘。
        val held = detailPageFrame(
            .5f, -1f, Offset.Zero, size, origin, posterLocal, true,
            SourcePoster(targetRect, 12f, Unit), 32f, 24f, 20f
        )
        assertTrue(held.translationX < 0f)
        assertTrue(posterLocal.center.x + held.translationX - posterLocal.width * held.scale / 2f >= 0f)
        val f = detailPageFrame(
            progress = 1f, edgeSign = -1f, followOffset = Offset(-120f, 0f),
            pageSize = size, pageOriginInWindow = origin, posterLocal = posterLocal,
            posterVisible = true, target = SourcePoster(targetRect, 12f, Any()),
            cornerStartPx = 32f, minTargetPx = 24f, shadowPx = 20f
        )
        val mappedPosterW = posterLocal.width * f.scale
        assertEquals(targetRect.width, mappedPosterW, .01f)
        val mappedCenterX = origin.x + posterLocal.center.x + f.translationX
        val mappedCenterY = origin.y + posterLocal.center.y + f.translationY
        assertEquals(targetRect.center.x, mappedCenterX, .01f)
        assertEquals(targetRect.center.y, mappedCenterY, .01f)
        fun mapX(lx: Float) = origin.x + posterLocal.center.x + (lx - posterLocal.center.x) * f.scale + f.translationX
        fun mapY(ly: Float) = origin.y + posterLocal.center.y + (ly - posterLocal.center.y) * f.scale + f.translationY
        assertEquals(targetRect.left, mapX(f.clipLeft), .01f)
        assertEquals(targetRect.right, mapX(f.clipRight), .01f)
        assertEquals(targetRect.top, mapY(f.clipTop), .01f)
        assertEquals(targetRect.bottom, mapY(f.clipBottom), .01f)

        // 垂直下拉即使 registry.edgeSign 残留非零方向，传入 frameEdge=0 也不得横向漂移。
        val pull = detailPageFrame(
            progress = .4f, edgeSign = 0f, followOffset = Offset(0f, 400f),
            pageSize = IntSize(1440, 3168), pageOriginInWindow = Offset.Zero,
            posterLocal = Rect(40f, 300f, 200f, 528f), posterVisible = false,
            target = null, cornerStartPx = 32f, minTargetPx = 24f, shadowPx = 20f
        )
        assertEquals(0f, pull.translationX, .01f)
        assertTrue(pull.translationY > 0f)
        assertEquals(0f, pull.clipLeft, .01f)
        assertEquals(1440f, pull.clipRight, .01f)
    }

    @Test fun dialogBackNeverPerformsAnActionOrClosesHome() {
        node("film-p02").performTouchInput { longClick() }
        settle()
        start("playFrom")
        move(.45f)
        finish(cancel = true)
        node("playFrom").assertIsDisplayed()
        start("playFrom")
        move(.5f)
        finish()
        assertFalse(has("playFrom"))
        node("film-p02").assertIsDisplayed()
        assertEquals(listOf(Page.Home), model.state.value.screens)
        assertEquals(36, model.state.value.shelf!!.library.items.size)
    }

    @Test fun screeningHidesRevealedBarsOnCancelAndRestoresThemOnExit() {
        fun barsVisible(visible: Boolean) {
            compose.waitUntil(4000) {
                var matched = false
                scenario.onActivity {
                    val insets = checkNotNull(ViewCompat.getRootWindowInsets(it.window.decorView))
                    matched = insets.isVisible(WindowInsetsCompat.Type.statusBars()) == visible &&
                        insets.isVisible(WindowInsetsCompat.Type.navigationBars()) == visible
                }
                matched
            }
        }
        click("play-2026")
        click("pause")
        barsVisible(false)
        val top = node("stage").fetchSemanticsNode().boundsInWindow.top
        start("screening")
        move(.25f)
        scenario.onActivity {
            WindowCompat.getInsetsController(it.window, it.window.decorView).show(WindowInsetsCompat.Type.systemBars())
        }
        barsVisible(true)
        finish(cancel = true)
        barsVisible(false)
        assertEquals(top, node("stage").fetchSemanticsNode().boundsInWindow.top, 1f)
        start("screening")
        move(.55f)
        finish()
        node("stats").assertIsDisplayed()
        barsVisible(true)
    }

    @Test fun nestedSettingsOnlyClearTheDraftOnCommit() {
        click("more")
        click("settings")
        click("webdav")
        val draft = "https://example.invalid/dav"
        compose.runOnIdle { model.forms.config = model.forms.config.copy(url = draft) }
        start("davUrl")
        move(.42f)
        finish(cancel = true)
        node("davUrl").assertTextContains(draft)
        start("davUrl")
        move(.55f)
        finish()
        node("webdav").assertIsDisplayed()
        assertEquals(listOf(Page.Home, Page.Settings), model.state.value.screens)
        assertEquals("", model.forms.config.url)
        assertNotEquals(draft, model.keys.sync?.url)
    }

    @Test fun featuredEntryDoesNotFlashOnFirstFrame() {
        Assume.assumeTrue(motion && android.os.Build.VERSION.SDK_INT >= 26)
        compose.runOnIdle { model.changeTheme(Appearance.Light) }
        settle()
        val id = model.state.value.shelf!!.library.featured.first().id
        val film = model.state.value.shelf!!.library.byId.getValue(id)
        val hero = node("featured-$id")
        val heroRect = hero.fetchSemanticsNode().boundsInRoot
        val posterRect = compose.onNode(
            hasContentDescription(film.record.title) and hasAnyAncestor(hasTestTag("featured-$id")),
            useUnmergedTree = true
        ).fetchSemanticsNode().boundsInRoot
        val before = compose.onRoot().captureToImage().asAndroidBitmap()
        fun maxRegionDiff(frame: android.graphics.Bitmap, rect: Rect, inset: Float = .2f): Int {
            val l = (rect.left + rect.width * inset).roundToInt()
            val r = (rect.right - rect.width * inset).roundToInt()
            val t = (rect.top + rect.height * inset).roundToInt()
            val b = (rect.bottom - rect.height * inset).roundToInt()
            var maxDiff = 0
            for (y in t until b step 4) {
                for (x in l until r step 4) {
                    val p0 = before.getPixel(x, y)
                    val p1 = frame.getPixel(x, y)
                    for (s in 0..16 step 8) {
                        val d = kotlin.math.abs((p0 shr s and 255) - (p1 shr s and 255))
                        if (d > maxDiff) maxDiff = d
                    }
                }
            }
            return maxDiff
        }
        compose.runOnIdle { model.open(id, featured = true) }
        val posterDiffs = mutableListOf<Int>()
        val bannerDiffs = mutableListOf<Int>()
        val rightBanner = Rect(posterRect.right + 20f, heroRect.top, heroRect.right, heroRect.bottom)
        repeat(3) {
            val frame = compose.onRoot().captureToImage().asAndroidBitmap()
            posterDiffs += maxRegionDiff(frame, posterRect)
            bannerDiffs += maxRegionDiff(frame, rightBanner, inset = .25f)
            compose.mainClock.advanceTimeByFrame()
        }
        assertTrue("首页轮播进场首帧海报闪烁: poster=$posterDiffs banner=$bannerDiffs",
            posterDiffs[0] <= 24 && posterDiffs[1] <= 24 && bannerDiffs[0] <= 24 && bannerDiffs[1] <= 24)
        settle()
        assertTrue(has("detailRoot"))
        node("back").performClick()
        settle()

        // 海报墙卡片在首帧同样不能先画出白纸再挂起飞海报。
        val tileRect = tilePoster()
        val beforeTile = compose.onRoot().captureToImage().asAndroidBitmap()
        compose.runOnIdle { model.open("p02") }
        compose.mainClock.advanceTimeByFrame()
        val tileFrame1 = compose.onRoot().captureToImage().asAndroidBitmap()
        var tileDiff = 0
        for (y in (tileRect.top + tileRect.height * .2f).roundToInt() until (tileRect.bottom - tileRect.height * .2f).roundToInt() step 4) {
            for (x in (tileRect.left + tileRect.width * .2f).roundToInt() until (tileRect.right - tileRect.width * .2f).roundToInt() step 4) {
                val p0 = beforeTile.getPixel(x, y)
                val p1 = tileFrame1.getPixel(x, y)
                for (s in 0..16 step 8) {
                    val d = kotlin.math.abs((p0 shr s and 255) - (p1 shr s and 255))
                    if (d > tileDiff) tileDiff = d
                }
            }
        }
        assertTrue("海报墙进场首帧海报闪烁: diff=$tileDiff", tileDiff <= 24)
        settle()
        assertTrue(has("detailRoot"))
    }
}
