package app.yingjian.android

import android.provider.Settings
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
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

    // 从系统边缘注入触摸，直接向 dispatcher 发送进度无法检测窗口回调缺失。
    @Test fun systemEdgeMovesWholeDetailBeforeRelease() {
        Assume.assumeTrue(motion && android.os.Build.VERSION.SDK_INT >= 35 &&
            Settings.Secure.getInt(app.contentResolver, "navigation_mode", -1) == 2)
        click("film-p02")
        settle()
        val restWidth = rootWin().width
        val screen = node("details").fetchSemanticsNode().boundsInWindow
        val down = SystemClock.uptimeMillis()
        fun touch(action: Int, x: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, screen.center.y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue(test.uiAutomation.injectInputEvent(event, true))
            } finally {
                event.recycle()
            }
            compose.mainClock.advanceTimeBy(32)
        }
        touch(MotionEvent.ACTION_DOWN, 1f)
        try {
            for (i in 1..14) touch(MotionEvent.ACTION_MOVE, screen.width * i * .022f)
            compose.waitUntil(3000) {
                compose.mainClock.advanceTimeByFrame()
                has("detailRoot") && rootWin().width < restWidth - 2f
            }
            assertTrue(rootWin().width < restWidth - 2f)
            assertEquals("p02", model.state.value.detail?.current)
        } finally {
            touch(MotionEvent.ACTION_UP, screen.width * .31f)
        }
        compose.waitUntil(4000) { model.state.value.detail == null && has("stats") }
        assertEquals(listOf(Page.Home), model.state.value.screens)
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
}
