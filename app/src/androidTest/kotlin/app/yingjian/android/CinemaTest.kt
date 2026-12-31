package app.yingjian.android

import app.yingjian.core.correctCinemaLocation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import app.yingjian.core.decryptText
import org.junit.*
import org.junit.Assert.*
import java.io.File

class CinemaTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext
    private val snapshot = File(app.filesDir, "snapshot.json")
    private val offline = File(app.filesDir, "places.offline")
    private val sample get() = test.context.assets.open("sample.json").bufferedReader().use { it.readText() }
    private var scenario: ActivityScenario<MainActivity>? = null
    private lateinit var model: JournalModel
    private val cbd = "万达影城（CBD店）"

    @Before @After fun clear() {
        check(app.packageName == "app.yingjian.android.uitest")
        scenario?.close()
        snapshot.delete()
        offline.delete()
        File(app.noBackupFilesDir, "journal.accounts").delete()
        for (name in listOf("journal", "automatic-places")) app.getSharedPreferences(name, 0).edit().clear().commit()
    }

    private fun launch(data: String? = null) {
        scenario?.close()
        if (data != null) snapshot.writeText(data)
        scenario = ActivityScenario.launch(MainActivity::class.java).also { activity ->
            activity.onActivity { model = ViewModelProvider(it)[JournalModel::class.java] }
        }
    }

    private fun node(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(12000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithTag(tag)
    }
    private fun click(tag: String) = node(tag).performSemanticsAction(SemanticsActions.OnClick)
    private fun text(s: String) {
        compose.waitUntil(12000) { compose.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun back() = compose.onNodeWithContentDescription("返回").performClick()
    private fun locations() = JSONObject(snapshot.readText()).getJSONObject("cinemaCorrections")
    private fun waitFor(block: () -> Boolean) = compose.waitUntil(15000, block)
    private fun applyEdit() {
        waitFor { compose.onAllNodes(hasTestTag("previewCinema") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        click("previewCinema"); click("commitCinema")
        waitFor { model.state.value.venuePages.lastOrNull() == Page.Cinema && !model.state.value.busy }
    }

    private fun sameNameBranches(): String {
        val data = JSONObject(sample)
        val rows = data.getJSONArray("records")
        rows.getJSONObject(1).put("cinema", cbd)
        return data.put("records", JSONArray(listOf(0, 1, 7).map(rows::getJSONObject))).toString()
    }

    @Test fun clearingCityDoesNotBorrowTheOtherBranchOnSave() {
        launch(sameNameBranches())
        click("film-p02")
        click("edit")
        node("region").performScrollTo().assertTextContains("上海").performTextClearance()
        click("save")
        waitFor { model.state.value.editing == null }
        val library = model.state.value.shelf!!.library
        assertEquals("", library.byId.getValue("p02").record.region)
        assertEquals(listOf("杜比影院"), library.halls(Draft(cinema = cbd)))
        assertEquals(listOf("IMAX厅"), library.halls(Draft(cinema = cbd, region = "北京")))
        assertEquals(2, library.cinemaCount)
    }

    @Test fun statsRankOpensOnlyTheSelectedCity() {
        launch(sameNameBranches())
        click("stats")
        node("statsBody-0")
        node("statsSummary").assertTextContains("2 家影院", substring = true)
        click("statsTab-1")
        node("statsBody-1").performScrollToNode(hasTestTag("rank-1"))
        node("rank-1").assertTextContains("上海").assertTextContains("1 场").performClick()
        node("cinemaRecords")
        assertEquals("上海\n$cbd", model.state.value.cinema)
        node("cinemaRecords").performScrollToNode(hasTestTag("result-p02"))
        node("result-p02").assertIsDisplayed()
        compose.onNodeWithTag("result-p01").assertDoesNotExist()
        compose.onNodeWithTag("result-p08").assertDoesNotExist()
    }

    @Test fun searchAndHallSuggestionsStayWithinTheSelectedBranch() {
        launch(sameNameBranches())
        click("search")
        val library = model.state.value.shelf!!.library
        assertNull(library.regionByCinema[cbd])
        assertEquals(listOf("杜比影院"), library.halls(Draft(cinema = cbd, region = "上海")))
        assertEquals(listOf("IMAX厅"), library.halls(Draft(cinema = cbd, region = "北京")))
        assertTrue(library.halls(Draft(cinema = cbd)).isEmpty())
        node("filter-影院").performScrollTo().performClick()
        click("choose-上海 · $cbd")
        waitFor { model.search.results?.ids == listOf("p02") }
        node("filter-地区").performScrollTo().performClick()
        click("choose-北京")
        waitFor { model.search.results?.ids == listOf("p01", "p08") }
        assertNull(model.search.filter.cinema)
    }

    @Test fun overviewKeepsCleanupAvailableWithNoDuplicates() {
        val data = JSONObject(sample)
        val one = data.getJSONArray("records").getJSONObject(0)
        launch(data.put("records", JSONArray().put(one)).toString())
        click("cinemas")
        click("mergeList")
        text("没有待确认的影院")
        back()
        click("mostVisited")
        node("cinemaMenu").assertHasClickAction()
    }

    @Test fun allCitiesRanksVenuesTogetherWithOrWithoutAChain() {
        val data = JSONObject(sample)
        val rows = data.getJSONArray("records")
        // 北京 CBD 3 场、上海五角场 2 场、北京资料馆和西单各 1 场。
        rows.getJSONObject(17).put("cinema", "万达影城（西单店）")
        launch(data.put("records", JSONArray(listOf(0, 1, 2, 7, 11, 17, 30).map(rows::getJSONObject))).toString())
        fun order(vararg ids: String) {
            text("${ids.size} 家影院")
            node("venueList").performScrollToNode(hasTestTag("venue-${ids.last()}"))
            val tops = ids.map { node("venue-$it").fetchSemanticsNode().boundsInRoot.top }
            assertTrue("影院位置 $tops", tops.zipWithNext().all { (a, b) -> a < b })
            node("venueList").performScrollToIndex(0)
        }
        click("cinemas")
        order("p01", "p02", "p03", "p18")
        click("chain-万达")
        order("p01", "p02", "p18")
        click("city-北京")
        order("p01", "p18")
        click("allCities")
        order("p01", "p02", "p18")
    }

    @Test fun chainAndCityFiltersLimitMergeChoicesToTheCurrentCity() {
        val data = JSONObject(sample)
        val rows = data.getJSONArray("records")
        launch(data.put("records", JSONArray((0..2).map { rows.getJSONObject(it) })).toString())
        click("cinemas"); click("chain-万达"); click("city-北京")
        text("1 家影院")
        compose.onNodeWithTag("venue-p03").assertDoesNotExist()
        click("chain-万达")
        text("2 家影院")
        click("venue-p01"); click("cinemaMenu"); click("change-Combine")
        node("mergeInto-p03").assertExists()
        compose.onNodeWithTag("mergeInto-p02").assertDoesNotExist()
        click("mergeInto-p03"); applyEdit()
        val records = model.state.value.shelf!!.library.byId
        assertEquals(rows.getJSONObject(2).getString("cinema"), records["p01"]!!.record.cinema)
        assertEquals(rows.getJSONObject(1).getString("cinema"), records["p02"]!!.record.cinema)
    }

    @Test fun completeMissingCinemaAndCity() {
        val data = JSONObject(sample)
        launch(data.put("records", JSONArray().put(data.getJSONArray("records").getJSONObject(8))).toString())
        click("cinemas"); click("venue-p09"); click("locate")
        node("newVenueValue").performTextReplacement("月光影院")
        applyEdit()
        click("locate")
        node("newVenueValue").performTextReplacement("上海")
        applyEdit()
        val item = model.state.value.shelf!!.library.byId.getValue("p09").record
        assertEquals("上海", item.region)
        assertEquals("月光影院", item.cinema)
        back(); click("venueMap"); text("1 座城市"); text("上海")
    }

    @Test fun fourCities() {
        val controls = JSONArray(test.context.assets.open("cinemas.json").bufferedReader().use { it.readText() })
        val data = JSONObject(sample)
        val rows = JSONArray()
        for (i in 0 until controls.length()) {
            val c = controls.getJSONObject(i)
            rows.put(data.getJSONArray("records").getJSONObject(i).put("region", c.getString("city"))
                .put("cinema", c.getString("name")))
        }
        offline.writeText("1")
        launch(data.put("records", rows).toString())
        click("cities")
        text("4 座城市")
        for (i in 0 until controls.length()) {
            val c = controls.getJSONObject(i)
            val city = c.getString("city")
            node("mapList").performScrollToNode(hasTestTag("map-$city"))
            click("map-$city")
            click("visit-${rows.getJSONObject(i).getString("id")}"); click("locate")
            node("latitude").performTextReplacement(c.getString("latitude"))
            node("longitude").performTextReplacement(c.getString("longitude"))
            node("venueAddress").performTextReplacement(city)
            click("savePlace"); text("已校正")
            back(); click("mapBack")
            text("4 座城市")
            val point = locations().getJSONObject(city + "\n" + c.getString("name")).getJSONObject("location")
            for (key in listOf("name", "latitude", "longitude")) assertEquals(c.get(key), point.get(key))
            assertEquals(city, point.getString("address"))
        }
        val store = LibraryStore(app)
        store.load()
        val backup = store.export(ExportKind.Backup)
        assertEquals(4, JSONObject(backup).getInt("schema"))
        File(app.filesDir, "android.venues.json").writeText(backup)
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(201))
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setResponseCode(201))
            compose.runOnIdle {
                model.panel(Page.Sync)
                model.forms.config = DavConfig("http://127.0.0.1:${server.port}/dav", "u", "p", "journal-test")
                model.configure(true)
            }
            waitFor { model.state.value.sync.lastSuccess > 0 }
            repeat(2) { server.takeRequest() }
            val put = server.takeRequest()
            assertEquals("*", put.getHeader("If-None-Match"))
            val file = put.body.readUtf8()
            val remote = JSONObject(decryptText(file, "journal-test"))
            assertEquals(4, remote.getJSONObject("cinemaCorrections").length())
            File(app.filesDir, "android.venues.enc").writeText(file)
        }
    }

    @Test fun mergeMoveAndRenameOnlyBeijing() {
        val data = JSONObject(sample)
        val records = data.getJSONArray("records")
        records.put(JSONObject(records.getJSONObject(0).toString()).put("id", "elsewhere").put("region", "上海"))
        val original = correctCinemaLocation(data.toString(), "北京", "万达影城(CBD店)",
            """{"name":"校正","address":"建国路","latitude":39.909,"longitude":116.475}""", 1700000000100L)
        launch(original)
        click("cinemas"); click("mergeList")
        click("ignore-p01"); click("restoreMerges")
        click("propose-p01"); click("previewCinema")
        text("目标影院已有 8 场"); text("将修改 1 场")
        click("commitCinema"); text("没有待确认的影院"); back()
        click("mostVisited"); text("9 场")
        click("cinemaMenu"); click("change-Region")
        node("newVenueValue").performTextReplacement("天津")
        applyEdit()
        text("天津")
        click("cinemaMenu"); click("change-Rename")
        node("newVenueValue").performTextReplacement("海河影城")
        applyEdit()
        text("海河影城")
        val locations = locations()
        assertTrue(locations.getJSONObject("北京\n$cbd").isNull("location"))
        assertEquals("建国路", locations.getJSONObject("天津\n海河影城").getJSONObject("location").getString("address"))
        val updated = model.state.value.shelf!!.library.items.map { it.record }
        assertEquals(9, updated.count { it.region == "天津" && it.cinema == "海河影城" })
        assertEquals(cbd, updated.first { it.id == "elsewhere" }.cinema)
    }

    @Test fun cityPinsSheetAndScopedHistory() {
        launch(sample)
        click("cities")
        text("8 座城市"); text("35 场")
        click("fullMap")
        compose.onNodeWithTag("mapPanel").assertDoesNotExist()
        click("fullMap")
        val panel = node("mapPanel").fetchSemanticsNode().boundsInRoot
        if (panel.top > node("mapBack").fetchSemanticsNode().boundsInRoot.bottom) {
            repeat(3) { click("mapPanel") }
        }
        // 将北京拖向状态栏，仍应能在工具按钮下方直接点按。
        val pin = node("pin-北京").fetchSemanticsNode().boundsInRoot
        val toolbar = node("mapBack").fetchSemanticsNode().boundsInRoot
        node("mapCanvas").performTouchInput {
            val start = Offset(width * .67f, height * .56f)
            swipe(start, start + Offset(center.x - pin.center.x, toolbar.center.y / 2 - pin.center.y), 450)
        }
        val moved = node("pin-北京").fetchSemanticsNode().boundsInRoot
        assertTrue(moved.top >= toolbar.bottom && moved.top < pin.top)
        node("pin-北京").performTouchInput { click(center) }
        text("自动匹配"); text("需要确认位置")
        click("pin-北京\n$cbd")
        text("建国路")
        click("visit-p01")
        text("8 场")
        node("cinemaRecords").performScrollToNode(hasTestTag("result-p01"))
        click("result-p01")
        node("pageNumber").assertTextEquals("1 / 8")
        back(); back(); click("mapBack")
        text("8 座城市")
        assertEquals(0, locations().length())
        launch()
        click("cities"); click("map-北京"); text("自动匹配")
        assertEquals("北京 建国路", model.locator.cached("北京\n$cbd")!!.address)
    }

    @Test fun mapCornersGestureAndControls() {
        val data = JSONObject(sample)
        val cities = listOf("西安", "青岛", "深圳", "香港", "东莞", "乌鲁木齐")
        val rows = JSONArray()
        cities.forEachIndexed { index, city ->
            rows.put(data.getJSONArray("records").getJSONObject(index).put("region", city).put("cinema", cbd))
        }
        offline.writeText("1")
        launch(data.put("records", rows).toString())
        click("cities")
        fun bounds(tag: String) = node(tag).fetchSemanticsNode().boundsInRoot
        val sidePanel = bounds("mapPanel").left > bounds("fullMap").right
        fun checkPanel() {
            val panel = bounds("mapPanel")
            val overlap = 23 * app.resources.displayMetrics.density
            if (sidePanel) {
                assertTrue(bounds("mapCanvas").right >= panel.left + overlap)
                assertTrue(bounds("mapCredit").right <= panel.left)
                assertTrue(bounds("fullMap").right <= panel.left)
            } else {
                assertTrue(bounds("mapCanvas").bottom >= panel.top + overlap)
                assertTrue(bounds("mapCredit").bottom <= panel.top)
            }
        }
        checkPanel()
        compose.onNodeWithTag("fitMap").assertDoesNotExist()
        val labels = cities.map { bounds("pin-$it") }
        labels.forEachIndexed { index, label ->
            assertTrue(label.top >= bounds("mapBack").bottom)
            assertTrue(label.bottom <= bounds("mapCredit").top)
            assertTrue(labels.drop(index + 1).none(label::overlaps))
        }
        node("mapCanvas").performTouchInput {
            val start = labels.first().center
            swipe(start, start + Offset(-width * .18f, -height * .12f), 480)
        }
        node("fitMap").assertIsDisplayed()
        assertTrue(bounds("pin-西安").center.x < labels.first().center.x)
        click("fitMap")
        assertEquals(labels.first(), bounds("pin-西安"))
        compose.onNodeWithTag("fitMap").assertDoesNotExist()
        node("pin-西安").performTouchInput { click(center) }
        text("重试街道图")
        checkPanel()
        val style = bounds("switchMap")
        assertFalse(style.overlaps(bounds("fullMap")))
        assertFalse(style.overlaps(bounds("cityCaption")))
        assertFalse(style.overlaps(bounds("mapCredit")))
        val panel = bounds("mapPanel")
        assertFalse("切图按钮 $style 与列表 $panel 重叠", style.overlaps(panel))
        click("mark-p01")
        node("locationForm").assertIsDisplayed()
        back()
        if (sidePanel) {
            click("fullMap")
            compose.onNodeWithTag("mapPanel").assertDoesNotExist()
            click("fullMap")
        } else {
            node("mapPanel").performTouchInput { swipe(center, center + Offset(0f, height * 1.5f), 400) }
            waitFor { model.places.panel == 0 }
        }
        checkPanel()
    }

    @Test fun mapFitsOutlyingVenueAndOpensCoincidentBranches() {
        val data = JSONObject(sample)
        val rows = JSONArray()
        val names = listOf("万达影城（高新店）", "万达影城（城北店）", "星光影城", "远郊电影院")
        for ((i, name) in names.withIndex()) {
            rows.put(data.getJSONArray("records").getJSONObject(i).put("region", "西安").put("cinema", name))
        }
        rows.put(data.getJSONArray("records").getJSONObject(4).put("region", "西安").put("cinema", names.first()))
        var snapshot = data.put("records", rows).toString()
        for ((i, name) in names.withIndex()) {
            val lon = if (i == names.lastIndex) 109.58 else 108.92
            snapshot = correctCinemaLocation(snapshot, "西安", name,
                """{"name":"$name","address":"分店$i","latitude":34.25,"longitude":$lon}""", 1700000000100L)
        }
        launch(snapshot)
        click("cities"); click("map-西安")
        text("重试街道图")
        val far = "pin-西安\n${names.last()}"
        val cluster = "cluster-西安\n${names.first()}"
        node(far).assertIsDisplayed()
        node(cluster).performTouchInput { click(center) }
        click("pin-西安\n${names[1]}")
        text("分店1")
        assertEquals("西安\n${names[1]}", model.places.selected)
        compose.onNodeWithTag(far).assertDoesNotExist()
        click("fitMap")
        node(far).assertIsDisplayed()
        val group = node(cluster).assertIsDisplayed()
        assertNull(model.places.selected)

        group.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(800)
        val branch = node("pin-西安\n${names[2]}").assertIsDisplayed().fetchSemanticsNode()
        val target = branch.positionOnScreen + branch.boundsInRoot.size.center - group.fetchSemanticsNode().positionOnScreen
        group.performTouchInput { moveTo(target); up() }
        text("分店2")
        assertEquals("西安\n${names[2]}", model.places.selected)
    }

    @Test fun retryPlacesThenConfirmFromMapWithSavedCandidates() {
        val data = JSONObject(sample)
        val records = data.getJSONArray("records")
        val other = records.getJSONObject(2)
        offline.writeText("1")
        launch(data.put("records", JSONArray().put(records.getJSONObject(0)).put(other)).toString())
        click("cities"); click("map-北京")
        node("retryPlaces").assertIsDisplayed()
        offline.delete()
        click("retryPlaces")
        text("自动匹配")
        text("需要确认位置")
        compose.onNodeWithTag("retryPlaces").assertDoesNotExist()
        val key = "北京\n" + other.getString("cinema")
        compose.onNodeWithTag("pin-$key").assertDoesNotExist()
        offline.writeText("1")
        click("mark-p03")
        node("pickPlace-0").assertExists()
        node("latitude").performTextReplacement("39.95")
        node("longitude").performTextReplacement("116.42")
        click("savePlace")
        node("pin-$key").assertIsDisplayed()
        assertEquals(Page.Map, model.state.value.screens.last())
        assertEquals(key, model.places.selected)
        assertFalse(key in model.places.candidates)
        assertEquals(39.95, locations().getJSONObject(key).getJSONObject("location").getDouble("latitude"), 1e-8)
    }

    @Test fun manualLocationWhileOfflineAndResetAfterRestart() {
        offline.writeText("1")
        launch(sample)
        click("cities"); click("map-北京"); text("地点服务暂不可用")
        click("visit-p01"); click("locate")
        text("地点服务暂不可用")
        node("mapCanvas").performTouchInput { click(center) }
        node("gcj")
        for (field in listOf("latitude", "longitude")) {
            val value = node(field).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
            assertTrue(value.substringAfter('.').length <= 7)
        }
        node("latitude").performTextReplacement("39.91")
        node("longitude").performTextReplacement("116.47")
        node("gcj").performScrollTo().performSemanticsAction(SemanticsActions.OnClick); text("将保存")
        click("savePlace"); text("已校正")
        val saved = locations().getJSONObject("北京\n$cbd")
        val wgs = CinemaPoint(39.91, 116.47).fromGCJ()
        assertEquals(wgs.longitude, saved.getJSONObject("location").getDouble("longitude"), 1e-8)
        launch()
        click("cinemas"); click("mostVisited"); text("已校正")
        click("locate"); click("resetPlace"); click("confirmReset")
        text("查看或校正影院位置")
        val reset = locations().getJSONObject("北京\n$cbd")
        assertTrue(reset.isNull("location"))
        assertTrue(reset.getLong("updatedAt") > saved.getLong("updatedAt"))
    }
}
