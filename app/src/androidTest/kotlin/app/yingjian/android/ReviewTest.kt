package app.yingjian.android

import android.graphics.BitmapFactory
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.File

class ReviewTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext
    private val cards = File(app.cacheDir, "cards")
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var model: JournalModel
    private val sample get() = test.context.assets.open("sample.json").bufferedReader().use { it.readText() }

    @Before fun setup() {
        check(app.packageName == "app.yingjian.android.uitest")
        app.getSharedPreferences("journal", 0).edit().clear().commit()
        cards.deleteRecursively()
    }

    private fun launch(input: String = sample) {
        File(app.filesDir, "snapshot.json").writeText(input)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { model = ViewModelProvider(it)[JournalModel::class.java] }
        node("stats")
    }

    @After fun close() {
        if (::scenario.isInitialized) scenario.close()
    }

    private fun has(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = tag == "ticketBack").fetchSemanticsNodes().isNotEmpty()
    private fun node(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(12000) { has(tag) }
        return compose.onNodeWithTag(tag, useUnmergedTree = tag == "ticketBack")
    }
    private fun click(tag: String) = node(tag).performClick()
    private fun back() = compose.onNodeWithContentDescription("返回").performClick()
    private fun text(label: String) {
        compose.waitUntil(6000) { compose.onAllNodesWithText(label, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun scroll(page: Int, tag: String): SemanticsNodeInteraction {
        node("statsBody-$page").performScrollToNode(hasTestTag(tag))
        return node(tag).performScrollTo()
    }
    private fun key(code: Int) { test.sendKeyDownUpSync(code); compose.waitForIdle() }

    @Test fun currenciesTrendFormatAndRank() {
        launch()
        click("stats")
        node("statsBody-0")
        node("statsCount").assertTextEquals("36")
        node("statsSummary").assertTextContains("30 部影片 · 11 家影院", substring = true)
        scroll(0, "insight-3").assertTextContains("8")
        scroll(0, "metricMode-1").performClick()
        text("花费趋势仅统计人民币票价")
        scroll(0, "trend-7").performTouchInput { click() }
        node("trend-value").assertTextContains("2026 年 · 16 场 · ¥660")
        click("trend-close")
        compose.onNodeWithTag("trend-close").assertDoesNotExist()
        scroll(0, "monthly-10").performClick()
        node("monthly-value").assertTextContains("11 月", substring = true)
        click("monthly-close")
        click("statsTab-1")
        scroll(1, "slice-0").performClick()
        node("format-0").assertIsSelected().performClick()
        node("results")
        val group = model.state.value.visits!!
        val films = model.state.value.shelf!!.library.items
        assertEquals(films.filter { it.print.category == group.title }.map { it.id }, group.ids)
        back()
        scroll(1, "rank-0").performClick()
        node("cinemaRecords")
        text("万达影城（CBD店）")
        back()
        click("statsTab-2")
        node("spend-CNY")
        for (label in listOf("¥1700.50", "29 场有票价", "¥58.6", "JP¥4000", "HK$285", "NT$330")) text(label)
        compose.onNodeWithText("最低票价").performScrollTo().performClick()
        node("details")
        assertEquals("p11", model.state.value.detail?.current)
        back()
        compose.onNodeWithText("最高票价").performScrollTo().performClick()
        node("details")
        assertEquals("p28", model.state.value.detail?.current)
    }

    @Test fun chartScrubCapturesDragUntilRelease() {
        launch()
        click("stats")
        val plot = node("trend-plot")
        plot.performTouchInput { down(percentOffset(.56f, .5f)) }
        compose.mainClock.advanceTimeBy(300)
        text("2023 年 · 3 场")
        plot.performTouchInput { moveTo(centerLeft) }
        text("2019 年 · 2 场")
        plot.performTouchInput { moveTo(centerRight) }
        text("2026 年 · 16 场")
        plot.performTouchInput { up() }
        node("statsTab-0").assertIsSelected()
        node("trend-value").assertTextContains("峰值", substring = true)
        plot.performTouchInput { swipeUp() }
        node("monthly-plot").assertIsDisplayed()
    }

    @Test fun yearSwipeRewatchAndCalendarScope() {
        launch()
        click("stats")
        click("statsYear")
        click("stats-2026")
        scroll(0, "yoy")
        node("statsCount").assertTextEquals("16")
        text("¥659.50")
        text("↑8 · +100%")
        text("↑¥250 · +61%")
        scroll(0, "trend-plot").performTouchInput { swipeLeft() }
        node("statsTab-1").assertIsSelected()
        scroll(1, "rewatch-0").performClick()
        click("result-p02")
        node("pageNumber").assertTextEquals("1 / 2")
        node("details").performTouchInput { swipeLeft() }
        node("pageNumber").assertTextEquals("2 / 2")
        back()
        node("results")
        back()
        node("statsYear").assertTextContains("2026 年", substring = true)
        click("statsTab-0")
        scroll(0, "trend-6").performClick()
        click("trendOpen")
        node("month-7").assertIsSelected()
        scroll(2, "day-7-1").performClick()
        text("共 15 个观影日")
        text("未观影")
        node("months").performScrollToIndex(11)
        click("month-12")
        scroll(2, "day-12-22").performClick()
        scroll(2, "dayFilm-p02").performClick()
        node("pageNumber").assertTextEquals("1 / 1")
        back()
        node("statsBody-2")
        click("annual")
        text("2026 年度报告")
        click("pickYear")
        click("share-2024")
        text("2024 年度报告")
        node("rendered")
    }

    private fun rendered(expectedHeight: Int, fileCount: Int): File {
        compose.waitUntil(12000) { (cards.listFiles()?.size ?: 0) >= fileCount && has("rendered") }
        val file = cards.listFiles()!!.maxBy { it.name.substringAfterLast("-") }
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, info)
        assertEquals(1200, info.outWidth)
        if (expectedHeight > 0) assertEquals(expectedHeight, info.outHeight) else assertTrue(info.outHeight > 2238)
        val intent = shareImage(app, file)
        val shared = intent.clipData!!.getItemAt(0).uri!!
        assertEquals("content", shared.scheme)
        val copy = File(app.cacheDir, "saved.png")
        saveImage(app.contentResolver, file, Uri.fromFile(copy))
        assertArrayEquals(file.readBytes(), copy.readBytes())
        assertArrayEquals(file.readBytes(), app.contentResolver.openInputStream(shared)!!.use { it.readBytes() })
        copy.delete()
        return file
    }

    @Test fun sixPngsReusePreviewForSaveAndShare() {
        app.getSharedPreferences("journal", 0).edit().putString("appearance", Appearance.Dark.name).commit()
        launch()
        click("film-p02")
        click("share")
        node("style-0").assertIsSelected()
        val first = rendered(2238, 1)
        click("style-1")
        assertFalse(first.readBytes().contentEquals(rendered(2238, 2).readBytes()))
        click("layout-1")
        rendered(630, 3)
        click("style-0")
        rendered(630, 4)
        click("shareDone")
        node("pageNumber")
        back()
        click("stats")
        click("annual")
        node("style-0").assertIsSelected()
        rendered(3310, 5)
        click("style-1")
        rendered(3310, 6)
    }

    @Test fun lightAppearanceStartsEachShareOnPaper() {
        app.getSharedPreferences("journal", 0).edit().putString("appearance", Appearance.Light.name).commit()
        launch()
        click("film-p02")
        click("share")
        node("style-1").assertIsSelected()
        fun darkBackground(file: File): Boolean {
            val image = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 8 })
            return android.graphics.Color.red(image.getPixel(0, 0)) < 128
        }
        assertFalse(darkBackground(rendered(2238, 1)))
        click("style-0")
        assertTrue(darkBackground(rendered(2238, 2)))
        click("shareDone")
        node("pageNumber")
        click("share")
        node("style-1").assertIsSelected()
        rendered(2238, 3)
        click("shareDone")
        node("pageNumber")
        back()
        click("stats")
        click("annual")
        node("style-1").assertIsSelected()
        assertFalse(darkBackground(rendered(3310, 4)))
        click("style-0")
        click("pickYear")
        click("share-2024")
        node("style-0").assertIsSelected()
        node("rendered")
    }

    @Test fun growingTicketAndEightDistinctCovers() {
        val input = JSONObject(sample)
        val r = input.getJSONArray("records").getJSONObject(1)
        r.put("note", "剧终后的灯光映在空座椅上。".repeat(44) + "\n下一场再见。")
        r.put("title", "很长很长的电影名称与特别放映版本".repeat(3))
        launch(input.toString())
        click("film-p02")
        click("share")
        rendered(0, 1)
        val library = model.state.value.shelf!!.library
        val films = library.items.mapIndexed { i, f -> f.copy(
            record = f.record.copy(title = if (i == 1) " ${library.items.first().record.title} " else f.record.title),
            poster = PosterMatch(i.toLong(), "", "/cover$i.jpg", null)
        ) }
        val paths = library.copy(items = films).annualPosters(2026)
        assertEquals(8, paths.size)
        assertEquals("/cover0.jpg", paths[0])
        assertFalse("/cover1.jpg" in paths)
        assertEquals("/cover8.jpg", paths.last())
    }

    @Test fun slideFromTicketReturnToCurrentAndPullDown() {
        launch()
        click("more")
        click("layout-tickets")
        click("film-p01")
        node("details").performTouchInput { swipeLeft() }
        node("pageNumber").assertTextEquals("2 / 36")
        node("details").performTouchInput { swipe(center, bottomCenter) }
        node("film-p02").assertIsDisplayed()
        assertNull(model.state.value.detail)
        click("film-p02")
        click("playCurrent")
        node("playTitle").assertTextEquals("雾港来信")
        click("closePlay")
        node("pageNumber").assertTextEquals("2 / 36")
    }

    @Test fun playFromYearAndShuffleFromLibrary() {
        launch()
        node("film-p02").performTouchInput { longClick() }
        click("playFrom")
        click("pause")
        node("playTitle").assertTextEquals("雾港来信")
        assertEquals(16, model.state.value.screening!!.order.size)
        click("next")
        node("playTitle").assertTextEquals("夏日终曲")
        text("35mm 胶片")
        click("closePlay")
        click("more")
        click("playRandom")
        click("pause")
        val reel = model.state.value.screening!!
        assertTrue(reel.shuffled)
        assertEquals(36, reel.order.map { it.id }.distinct().size)
        val current = reel.order[reel.index].id
        click("shuffle")
        assertFalse(reel.shuffled)
        assertEquals(current, reel.order[reel.index].id)
    }

    @Test fun screeningShowsCountdownForFutureTicket() {
        val input = JSONObject(sample)
        input.getJSONArray("records").getJSONObject(0).put("date", "2099.12.25").put("year", 2099)
        launch(input.toString())
        click("film-p01")
        click("playCurrent")
        node("playTitle").assertTextEquals("银河漫游")
        node("playCaption").assertTextContains("待看 · ", substring = true)
        click("flip")
        node("ticketBack")
        text("轻点翻回")
    }

    @Test fun screeningBlankTapAndConsecutiveFlings() {
        launch()
        click("play-2026")
        click("pause")
        val reel = model.state.value.screening!!
        fun tapSpace() = node("screening").performTouchInput { click(percentOffset(.5f, .045f)) }
        tapSpace()
        compose.waitForIdle()
        assertFalse(has("pause"))
        assertFalse(has("closePlay"))
        node("stage").performTouchInput {
            repeat(2) { swipe(percentOffset(.72f, .5f), percentOffset(.4f, .5f), 90) }
        }
        compose.waitForIdle()
        val forward = reel.index
        assertTrue(forward >= 2)
        assertFalse(reel.visible)
        node("stage").performTouchInput { swipe(percentOffset(.32f, .5f), percentOffset(.68f, .5f), 120) }
        compose.waitForIdle()
        assertTrue(reel.index < forward)
        assertEquals(reel.index.toFloat(), reel.position, .001f)
        tapSpace()
        node("pause").assertIsDisplayed()
        node("stage").performTouchInput { click(center) }
        node("ticketBack").assertExists()
        assertTrue(reel.visible)
    }

    @Test fun yearFlipScrubAndKeys() {
        launch()
        click("play-2026")
        node("playTitle").assertTextEquals("银河漫游")
        click("pause")
        click("flip")
        node("ticketBack")
        key(KeyEvent.KEYCODE_ESCAPE)
        assertFalse(has("ticketBack"))
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        node("playTitle").assertTextEquals("雾港来信")
        click("shuffle")
        node("playTitle").assertTextEquals("雾港来信")
        click("shuffle")
        node("stage").performTouchInput { swipeLeft() }
        assertTrue(model.state.value.screening!!.index > 1)
        node("scrubber").performTouchInput { swipe(center, centerRight) }
        node("playTitle").assertTextEquals("风的方向")
        click("next")
        node("playTitle").assertTextEquals("银河漫游")
        key(KeyEvent.KEYCODE_ENTER)
        node("ticketBack")
        key(KeyEvent.KEYCODE_SPACE)
        assertFalse(has("ticketBack"))
        key(KeyEvent.KEYCODE_ESCAPE)
        node("stats").assertIsDisplayed()
    }

    private fun keptAwake(): Boolean {
        fun holds(v: View): Boolean = v.keepScreenOn || (v is ViewGroup && (0 until v.childCount).any { holds(v.getChildAt(it)) })
        var result = false
        scenario.onActivity { result = holds(it.window.decorView) }
        return result
    }

    @Test fun feedReachesEdgesAndScreeningRestoresBars() {
        launch()
        compose.waitForIdle()
        val feed = node("feed").fetchSemanticsNode().boundsInWindow
        val toolbar = node("stats").fetchSemanticsNode().boundsInWindow
        val add = node("add").fetchSemanticsNode().boundsInWindow
        val status = WindowInsetsCompat.Type.statusBars()
        val navigation = WindowInsetsCompat.Type.navigationBars()
        var initiallyVisible = 0
        scenario.onActivity {
            val view = it.window.decorView
            val insets = requireNotNull(ViewCompat.getRootWindowInsets(view))
            val area = insets.getInsets(status or navigation or WindowInsetsCompat.Type.displayCutout())
            assertEquals(0f, feed.top, 1f)
            assertEquals(view.height.toFloat(), feed.bottom, 1f)
            assertTrue(toolbar.top >= area.top)
            assertTrue(add.bottom <= view.height - area.bottom)
            if (insets.isVisible(status)) initiallyVisible = initiallyVisible or status
            if (insets.isVisible(navigation)) initiallyVisible = initiallyVisible or navigation
        }
        fun visible(types: Int): Boolean {
            var result = false
            scenario.onActivity {
                result = requireNotNull(ViewCompat.getRootWindowInsets(it.window.decorView)).isVisible(types)
            }
            return result
        }
        click("more")
        click("playAll")
        node("stage")
        compose.waitUntil(4000) { !visible(status) && !visible(navigation) }
        val controls = node("pause").fetchSemanticsNode().boundsInWindow
        scenario.onActivity {
            val view = it.window.decorView
            val insets = requireNotNull(ViewCompat.getRootWindowInsets(view))
            assertTrue(controls.bottom <= view.height - insets.getInsetsIgnoringVisibility(navigation).bottom)
        }
        click("closePlay")
        node("stats")
        compose.waitUntil(4000) { visible(initiallyVisible) }
    }

    @Test fun foregroundClockAndIdleTimer() {
        launch()
        click("more")
        click("playAll")
        node("stage")
        val reel = model.state.value.screening!!
        compose.waitUntil(4500) { keptAwake() }
        compose.waitUntil(5500) { !has("pause") }
        compose.waitUntil(4500) { reel.index == 1 }
        key(KeyEvent.KEYCODE_ENTER)
        node("ticketBack")
        Thread.sleep(6300)
        assertEquals(1, reel.index)
        key(KeyEvent.KEYCODE_ENTER)
        scenario.moveToState(Lifecycle.State.CREATED)
        assertFalse(keptAwake())
        Thread.sleep(6300)
        assertEquals(1, reel.index)
        scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(5000) { keptAwake() }
        click("closePlay")
        node("stats")
        assertFalse(keptAwake())
    }
}
