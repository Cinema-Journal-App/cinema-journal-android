package app.yingjian.android

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.File

class DiscoveryTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext
    private fun file(name: String) = File(app.filesDir, name)
    private val snapshot = file("snapshot.json")
    private val photos = File(app.noBackupFilesDir, "TicketPhotos")
    private val sample get() = test.context.assets.open("sample.json").bufferedReader().use { it.readText() }
    private val journal get() = app.assets.open("journal.json").bufferedReader().use { it.readText() }
    private var scenario: ActivityScenario<MainActivity>? = null
    private lateinit var model: JournalModel

    @Before @After fun clear() {
        check(app.packageName == "app.yingjian.android.uitest")
        scenario?.close()
        snapshot.delete()
        listOf("film.offline", "auto.started", "auto.hold", "auto.finished").forEach { file(it).delete() }
        photos.deleteRecursively()
        File(app.cacheDir, "FilmInfo").deleteRecursively()
        File(app.cacheDir, "Posters").deleteRecursively()
        File(app.noBackupFilesDir, "journal.accounts").delete()
        app.getSharedPreferences("journal", 0).edit().clear().commit()
    }

    private fun launch(data: String? = null, key: String? = null) {
        scenario?.close()
        if (data != null) snapshot.writeText(data)
        if (key != null) CredentialStore(app).write(Credentials(tmdb = key, omdb = "fixture"))
        scenario = ActivityScenario.launch(MainActivity::class.java).also { activity ->
            activity.onActivity { model = ViewModelProvider(it)[JournalModel::class.java] }
        }
    }

    private fun node(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(12000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithTag(tag)
    }
    private fun click(tag: String) = node(tag).performClick()
    private fun back() = compose.onNodeWithContentDescription("返回").performClick()
    private fun text(s: String) {
        compose.waitUntil(10000) { compose.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun count(n: Int) = text("$n 场")
    private fun waitFor(block: () -> Boolean) = compose.waitUntil(12000, block)
    private fun poster(): JSONObject = JSONObject(snapshot.readText()).getJSONObject("posters").getJSONObject("银河漫游|2026")

    @Test fun dismissingSearchKeyboardKeepsTextAndScopedResults() {
        launch(sample)
        click("search")
        node("query").performTextInput("北京 万达")
        click("endSearch")
        node("query").assertIsNotFocused().assertTextContains("北京 万达")
        count(9)
        click("resultLayout")
        node("result-p01").assertExists()
    }

    @Test fun slideAcrossRegionsSelectsOnlyOnRelease() {
        launch(sample)
        click("search")
        val chip = node("filter-地区")
        fun hold() {
            chip.performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(800)
            node("choose-北京").assertIsDisplayed()
        }
        fun point(city: String): Offset {
            val option = node("choose-$city").fetchSemanticsNode()
            return option.positionOnScreen + option.boundsInRoot.size.center - chip.fetchSemanticsNode().positionOnScreen
        }
        hold()
        node("query").assertIsNotFocused()
        val beijing = point("北京")
        chip.performTouchInput { moveTo(beijing) }
        assertNull(model.search.filter.region)
        chip.performTouchInput { moveTo(Offset(-width.toFloat(), center.y)); up() }
        compose.onNodeWithTag("choose-北京").assertDoesNotExist()
        assertNull(model.search.filter.region)

        hold()
        val first = point("北京")
        val last = point("上海")
        chip.performTouchInput { moveTo(first); moveTo(last); up() }
        count(8)
        assertEquals("上海", model.search.filter.region)
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test fun filterAndMenuPressStayInsideTheirOutlines() {
        launch(sample)
        click("search")
        click("endSearch")
        fun SemanticsNodeInteraction.image() = captureToImage().asAndroidBitmap()
        val chip = node("filter-地区").performScrollTo()
        val rest = chip.image()
        val x = rest.width / 2
        val y = rest.height / 2
        val edge = rest.height / 16
        // 从上方留白按下，等水波纹到达文字左侧，再取上下留白和圆角。
        chip.performTouchInput { down(Offset(center.x, 2.dp.toPx())) }
        compose.waitUntil(3000) { chip.image().getPixel(rest.width / 10, y) != rest.getPixel(rest.width / 10, y) }
        val held = chip.image()
        assertEquals(rest.getPixel(x, edge), held.getPixel(x, edge))
        assertEquals(rest.getPixel(x, rest.height - edge), held.getPixel(x, rest.height - edge))
        assertEquals(rest.getPixel(edge, rest.height / 5), held.getPixel(edge, rest.height / 5))
        chip.performTouchInput { up() }

        val option = node("choose-上海").assertIsDisplayed()
        val before = option.image()
        val inset = before.height / 16
        val mid = before.height / 2
        // 从左侧按下，等水波纹到达右侧，左上角仍应保持菜单底色。
        option.performTouchInput { down(Offset(6.dp.toPx(), center.y)) }
        compose.waitUntil(3000) {
            option.image().getPixel(before.width - inset, mid) != before.getPixel(before.width - inset, mid)
        }
        assertEquals(before.getPixel(inset, inset), option.image().getPixel(inset, inset))
        option.performTouchInput { up() }
        count(8)
    }

    @Test fun filterSortAndEditAreScopedToFourResults() {
        launch(sample)
        click("search")
        node("query").assertIsFocused()
        click("suggest-北京")
        count(14)
        waitFor { model.search.results?.ids?.size == 14 }
        node("filter-地区").performClick()
        click("choose-全部城市")
        node("query").performTextReplacement("北京 万达")
        node("query").performImeAction()
        click("filter-年份")
        click("choose-2026 年")
        val ids = listOf("p01", "p08", "p12", "p13")
        waitFor { model.search.results?.ids == ids }
        node("filter-排序").performScrollTo().performClick()
        click("choose-最早观影")
        waitFor { model.search.results?.ids == ids.reversed() }
        click("resultLayout")
        click("result-p13")
        node("pageNumber").assertTextEquals("1 / 4")
        node("details").performTouchInput { swipeRight() }
        node("pageNumber").assertTextEquals("1 / 4")
        node("details").performTouchInput { swipeLeft() }
        node("pageNumber").assertTextEquals("2 / 4")
        click("edit")
        click("monthOnly")
        click("save")
        waitFor { model.state.value.editing == null }
        node("pageNumber").assertTextEquals("2 / 4")
        assertEquals("p12", model.state.value.detail?.current)
        assertEquals("2026.04.?", model.state.value.shelf!!.library.byId.getValue("p12").record.date)
        back()
        node("query").assertTextContains("北京 万达")
        text("最早观影")
        assertEquals(2026, model.search.filter.year)
        assertTrue(model.state.value.tickets)
        node("query").performTextReplacement("不存在的观影")
        click("resetAll")
        node("suggest-北京")
    }

    @Test fun queryCanRecoverFromNoResultsAndCombineWithFormatAndCinema() {
        launch(sample)
        click("search")
        click("suggest-北京")
        node("query").performTextReplacement("没有这个片名")
        node("query").performImeAction()
        node("resetAll")
        node("query").performTextReplacement("万达")
        node("query").performImeAction()
        waitFor { model.search.results?.ids?.size == 9 }
        click("filter-制式")
        click("choose-IMAX 激光")
        waitFor { model.search.results?.ids?.size == 8 }
        node("filter-影院").performScrollTo().performClick()
        click("choose-万达影城（CBD店）")
        waitFor { model.search.filter.cinema == "万达影城（CBD店）" }
        node("filter-制式").performScrollTo().performClick()
        click("choose-全部制式")
        waitFor { model.search.results?.ids == listOf("p01", "p08", "p12", "p13", "p21", "p24", "p27", "p32") }
        node("resetFilters").performScrollTo().performClick()
        node("query").assertTextContains("万达")
        node("cinema-万达影城（CBD店）")
    }

    @Test fun cinemaShortcutsPhotoFilterAndReturnAnchor() {
        launch(sample)
        click("search")
        node("query").performTextInput("北京 万达")
        node("query").performImeAction()
        click("cinema-万达影城（CBD店）")
        node("cinemaRecords").assertIsDisplayed()
        count(8)
        compose.onNode(hasTestTag("result-p01") and hasAnyAncestor(hasTestTag("cinemaRecords")))
            .performScrollTo().assertIsDisplayed().performClick()
        node("pageNumber").assertTextEquals("1 / 8")
        back()
        back()
        node("query").assertTextContains("北京 万达")
        compose.onNodeWithTag("photos").assertDoesNotExist()
        back()
        photos.mkdirs()
        app.assets.open("night.png").use { File(photos, "p08.jpg").writeBytes(it.readBytes()) }
        click("search")
        node("photos").performScrollTo().performClick()
        waitFor { model.search.results?.ids == listOf("p08") }
        click("result-p08")
        node("pageNumber").assertTextEquals("1 / 1")
        node("delete").performScrollTo().performClick()
        click("confirmDelete")
        click("undo")
        node("result-p08").assertIsDisplayed()
    }

    @Test fun returningAfterDateReordersResultsPreservesQueryAndListPosition() {
        launch(sample)
        click("search")
        click("suggest-北京")
        count(14)
        click("resultLayout")
        node("results").performScrollToNode(hasTestTag("result-p27"))
        node("result-p27").performScrollTo().performClick()
        node("pageNumber").assertTextEquals("12 / 14")
        click("edit")
        node("title")
        compose.runOnIdle { model.revise(model.state.value.editing!!.draft.copy(date = "2017.02.01")) }
        click("save")
        waitFor { model.state.value.editing == null }
        node("pageNumber").assertTextEquals("12 / 14")
        back()
        node("filter-地区").assertTextContains("北京")
        waitFor { model.search.results?.ids?.last() == "p27" }
        compose.onNodeWithTag("result-p01").assertIsNotDisplayed()
        node("results").performScrollToNode(hasTestTag("result-p27"))
        node("result-p27").assertIsDisplayed()
    }

    @Test fun posterChangesReachExistingTiles() {
        fun cover(parent: String, file: String) {
            val onTile = hasTestTag("poster-342/$file") and hasAnyAncestor(hasTestTag(parent))
            waitFor { compose.onAllNodes(onTile, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(onTile, useUnmergedTree = true).assertIsDisplayed()
        }
        launch(journal, "fixture")
        click("film-p01")
        click("detailPoster")
        click("candidate-7402")
        waitFor { model.state.value.posterFor == null }
        back()
        cover("film-p01", "night.png")
        click("search")
        click("suggest-北京")
        cover("result-p01", "night.png")
        click("result-p01")
        click("detailPoster")
        click("candidate-7401")
        waitFor { model.state.value.posterFor == null }
        back()
        cover("result-p01", "dawn.png")
        back()
        cover("film-p01", "dawn.png")
    }

    @Test fun manualWinsAfterLateAutoAndOfflineRestart() {
        file("auto.hold").writeText("1")
        launch(journal, "fixture")
        waitFor { file("auto.started").exists() }
        click("film-p01")
        click("detailPoster")
        node("posterQuery").performTextReplacement("Across")
        click("submitQuery")
        click("candidate-7402")
        waitFor { model.state.value.posterFor == null }
        file("auto.hold").delete()
        waitFor { file("auto.finished").exists() }
        node("filmInfo").performScrollTo()
        text("叶远舟")
        text("Across the Milky Way")
        text("94%")
        text("8.2")
        text("79")
        waitFor { File(app.cacheDir, "Posters/w500/night.png").isFile }
        assertEquals(7402, poster().getJSONObject("match").getInt("id"))
        assertTrue(poster().getLong("updatedAt") > 0)
        file("film.offline").writeText("1")
        launch()
        click("film-p01")
        node("filmInfo").performScrollTo()
        text("叶远舟")
        text("94%")
        text("8.4")
        node("link-豆瓣").assertExists()
        assertNotNull(model.catalog.thumbnail("/night.png", 500))
        compose.onNodeWithTag("retryFilm").assertDoesNotExist()
        listOf("tmdb-7402.json", "omdb-tt0740200.json").forEach { name ->
            assertTrue(File(app.cacheDir, "FilmInfo/$name").setLastModified(1))
        }
        launch()
        click("film-p01")
        node("filmInfo").performScrollTo()
        text("TMDB 暂时无法连接")
        text("叶远舟")
        text("94%")
        node("changePoster").performScrollTo().performClick()
        click("textOnly")
        waitFor { model.state.value.posterFor == null }
        text("已选择文字海报")
        compose.onNodeWithTag("retryFilm").assertDoesNotExist()
        assertTrue(poster().isNull("match"))
        assertTrue(poster().getLong("updatedAt") > 0)
    }

    @Test fun invalidKeyCanBeRetestedAndAutomaticPosterUsesZeroTimestamp() {
        launch(journal, "invalid")
        waitFor { model.matcher.invalid }
        click("film-p01")
        node("filmKeys").performScrollTo().performClick()
        click("checkTmdb")
        text("TMDB 不认这个 Key")
        node("tmdb").performTextReplacement("fixture")
        click("checkTmdb")
        text("可以用")
        click("panelDone")
        waitFor { model.state.value.shelf?.library?.byId?.get("p01")?.poster?.id == 7401L }
        assertEquals(0, poster().getLong("updatedAt"))
        node("retryFilm").performScrollTo().performClick()
        node("edit").performClick()
        node("title").assertTextContains("银河漫游")
    }

    @Test fun ignoreRestoreMergeAndManualRenameCarryThePoster() {
        launch(journal)
        click("titles")
        node("ignoreFix").performClick()
        node("restoreIgnored").performScrollTo().assertTextContains("1 条", substring = true)
        compose.onNodeWithText("忽略").performScrollTo().performClick()
        text("恢复已忽略的 2 条")
        text("没发现问题")
        launch()
        click("titles")
        text("恢复已忽略的 2 条")
        click("restoreIgnored")
        text("匹配到《春日列车》")
        click("unify")
        node("titlePreview").assertTextContains("合并后共 2 场", substring = true)
        click("confirmRename")
        waitFor { model.state.value.shelf?.library?.items?.count { it.record.title.contains("雾港") } == 2 &&
            model.state.value.shelf!!.library.items.map { it.record.title }.distinct().size == 3 }
        node("titleQuery").performTextReplacement("夜航")
        click("title-夜航手记")
        node("newTitle").performTextReplacement("夜航笔记")
        node("titlePreview").assertTextContains("将改动 1 场", substring = true)
        click("confirmRename")
        waitFor { model.state.value.shelf?.library?.byId?.get("p04")?.record?.title == "夜航笔记" }
        val migrated = JSONObject(snapshot.readText()).getJSONObject("posters").getJSONObject("夜航笔记|2026")
        assertEquals(7403, migrated.getJSONObject("match").getInt("id"))
    }
}
