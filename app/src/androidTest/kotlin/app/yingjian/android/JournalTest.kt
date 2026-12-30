package app.yingjian.android

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.updateLayoutParams
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.File

class JournalTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext
    private val snapshot = File(app.filesDir, "snapshot.json")
    private val prefs = app.getSharedPreferences("journal", 0)
    private val sample by lazy { test.context.assets.open("sample.json").bufferedReader().use { it.readText() } }
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun setup() {
        check(app.packageName == "app.yingjian.android.uitest")
        snapshot.delete()
        prefs.edit().clear().commit()
    }

    @After fun close() {
        scenario?.close()
    }

    private fun launch(file: String? = null) {
        scenario?.close()
        if (file != null) snapshot.writeText(file)
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun shown(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(15_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() }
        return compose.onNodeWithTag(tag)
    }

    private fun gone(tag: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }
    }

    private fun click(tag: String) = shown(tag).performClick()
    private fun records() = JSONObject(snapshot.readText()).getJSONArray("records")

    @Test fun appearanceMenuRetainsSelectionAndOpensSettings() {
        launch(sample)
        click("more")
        compose.onNodeWithText("深色").performTouchInput { click() }
        compose.waitForIdle()
        click("more")
        compose.onNodeWithText("深色").assertIsSelected()
        compose.onNodeWithText("浅色").performTouchInput { click() }
        compose.waitForIdle()
        click("more")
        compose.onNodeWithText("浅色").assertIsSelected()
        click("settings")
        shown("panelDone").assertIsDisplayed()
    }

    @Test fun posterColumnsFollowAvailableWidthAndTextSize() {
        fun auto(width: Int, scale: Float = 1f) = RecordGrid(width.dp, scale, PosterColumns()).count
        assertEquals(2, auto(280))
        assertEquals(3, auto(320))
        assertEquals(3, auto(500))
        assertEquals(3, auto(599))
        assertEquals(4, auto(600))
        assertEquals(3, auto(600, 1.5f))
        assertEquals(4, auto(697))
        assertEquals(3, auto(697, 1.3f))
        assertEquals(6, auto(1024))

        val choices = PosterColumns(compact = 4, wide = 6)
        assertEquals(4, RecordGrid(390.dp, 1f, choices).count)
        assertEquals(3, RecordGrid(390.dp, 1.3f, choices).count)
        assertEquals(6, RecordGrid(697.dp, 1f, choices).count)
        assertEquals(2, RecordGrid(697.dp, 1f, choices, tickets = true).count)
    }

    @Test fun posterColumnsSwitchWithTheFeedWidthAndPersistSeparately() {
        launch(sample)
        val feed = shown("feed")
        val width = feed.getUnclippedBoundsInRoot().run { right - left }
        Assume.assumeTrue(width >= 600.dp && app.resources.configuration.fontScale <= 1.1f)
        fun resize(compact: Boolean) {
            // 只改变内容区域，窗口仍然是宽屏。
            scenario!!.onActivity { activity ->
                val host = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
                host.updateLayoutParams {
                    this.width = if (compact) (500 * host.resources.displayMetrics.density).toInt()
                        else ViewGroup.LayoutParams.MATCH_PARENT
                }
            }
            compose.waitForIdle()
        }
        fun choose(from: Int, to: Int) {
            click("more")
            click("posterColumns")
            shown("posterColumns-$from").assertIsSelected()
            click("posterColumns-$to")
            gone("posterColumns-$to")
        }
        fun checkRow(columns: Int, search: Boolean = false) {
            val prefix = if (search) "result" else "film"
            val list = if (search) shown("results") else feed
            if (!search) list.performScrollToIndex(3)
            val viewport = list.fetchSemanticsNode().boundsInRoot
            val first = shown("$prefix-p01").fetchSemanticsNode().boundsInRoot
            val last = shown("$prefix-p0$columns").fetchSemanticsNode().boundsInRoot
            assertEquals(first.top, last.top, 1f)
            assertEquals(first.left - viewport.left, viewport.right - last.right, 1f)
        }
        choose(0, 5)
        checkRow(5)
        resize(true)
        checkRow(3)
        choose(0, 2)
        checkRow(2)
        feed.performScrollToIndex(7)
        val before = shown("film-p09").fetchSemanticsNode().boundsInRoot.top
        resize(false)
        shown("film-p09").assertIsDisplayed()
        resize(true)
        assertEquals(before, shown("film-p09").fetchSemanticsNode().boundsInRoot.top, 1f)
        resize(false)
        checkRow(5)
        launch()
        checkRow(5)
        resize(true)
        checkRow(2)
        choose(2, 0)
        checkRow(3)
        resize(false)
        click("search")
        click("filter-年份")
        click("choose-2026 年")
        checkRow(5, search = true)
    }

    @Test fun ticketColumnsRespectWindowAndTextSize() {
        fun columns(width: Int, scale: Float = 1f) = ticketColumns(width.dp - 32.dp, 18.dp, scale)
        assertEquals(1, columns(649))
        assertEquals(2, columns(650))
        assertEquals(2, columns(697))
        assertEquals(1, columns(697, 1.3f))
        assertEquals(2, columns(1024))
        assertEquals(3, columns(1208))
    }

    @Test fun twoColumnTicketsKeepTheirOrderInHomeAndSearch() {
        prefs.edit().putBoolean("tickets", true).commit()
        launch(sample)
        val feed = shown("feed")
        val width = feed.getUnclippedBoundsInRoot().run { right - left }
        val scale = app.resources.configuration.fontScale.coerceAtLeast(1f)
        Assume.assumeTrue(ticketColumns(width - 32.dp, 18.dp, scale) == 2)
        val viewport = feed.fetchSemanticsNode().boundsInRoot
        fun checkPair(prefix: String) {
            val first = shown("$prefix-p01").fetchSemanticsNode().boundsInRoot
            val second = shown("$prefix-p02").fetchSemanticsNode().boundsInRoot
            assertEquals(first.top, second.top, 1f)
            assertTrue(first.right < second.left)
            assertEquals(first.width, second.width, 1f)
            assertEquals(first.left - viewport.left, viewport.right - second.right, 1f)
        }
        feed.performScrollToIndex(3)
        checkPair("film")
        click("film-p02")
        shown("pageNumber").assertTextEquals("2 / 36")
        compose.onNodeWithContentDescription("返回").performClick()
        checkPair("film")
        click("search")
        click("filter-年份")
        click("choose-2026 年")
        checkPair("result")
    }

    @Test fun monthMenuAndSpokenTicketFields() {
        val input = JSONObject(sample)
        input.getJSONArray("records").getJSONObject(0).put("date", "2099.12.25").put("year", 2099)
        launch(input.toString())
        shown("feed").performScrollToIndex(3)
        val label = "雾港来信，2026年12月22日，周二，万达影城（五角场店），杜比视界 2D，票价78元"
        shown("film-p02").assertContentDescriptionEquals(label).assertHasClickAction()
        click("more")
        click("layout-tickets")
        shown("feed").performScrollToIndex(3)
        shown("film-p01").assertContentDescriptionContains("待看", substring = true)
        click("months-2026")
        shown("month-2026-7").performScrollTo().performClick()
        shown("film-p09").assertIsDisplayed()
            .assertContentDescriptionEquals("晚风吹过，2026年7月，日期未记录，2D，票价未记录")
        click("film-p09")
        shown("pageNumber").assertContentDescriptionEquals("第9页，共36页")
        compose.onNodeWithContentDescription("日期，2026年7月，日期未记录").assertExists()
        compose.onNodeWithContentDescription("票价，未记录").assertExists()
        compose.onNodeWithContentDescription("返回").performClick()
        shown("film-p11").performScrollTo().assertContentDescriptionContains("票价0元", substring = true)
    }

    @Test fun accessibilityFocusOpensScreeningAndReadsDate() {
        val service = test.uiAutomation
        val options = service.serviceInfo
        val flags = options.flags
        try {
            options.flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
            service.serviceInfo = options
            checkScreenReaderFocus()
        } finally {
            options.flags = flags
            service.serviceInfo = options
        }
    }

    private fun checkScreenReaderFocus() {
        val service = test.uiAutomation
        launch(sample)
        shown("film-p02").assertIsDisplayed()
        val summary = "雾港来信，2026年12月22日，周二，万达影城（五角场店），杜比视界 2D，票价78元"
        fun focus(description: String): AccessibilityNodeInfo {
            fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (node.contentDescription?.toString() == description && node.isVisibleToUser) return node
                for (i in 0 until node.childCount) node.getChild(i)?.let { find(it) }?.let { return it }
                return null
            }
            var target: AccessibilityNodeInfo? = null
            compose.waitUntil(8000) {
                target = service.rootInActiveWindow?.let(::find)
                target != null
            }
            val node = checkNotNull(target)
            if (!node.isAccessibilityFocused) {
                assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS))
            }
            compose.waitUntil(5000) { node.refresh() && node.isAccessibilityFocused }
            return node
        }
        assertTrue(focus(summary).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        shown("pageNumber").assertContentDescriptionEquals("第2页，共36页")
        focus("日期，2026年12月22日，周二")
    }

    @Test fun keyboardAdvancesThroughTicketFieldsAndKeepsHallCode() {
        launch()
        click("add")
        shown("title").performClick().performTextInput("远行")
        for ((current, next) in listOf("title", "cinema", "hall", "seat", "region", "price", "note").zipWithNext()) {
            shown(current).assertIsFocused().performImeAction()
            shown(next).assertIsFocused()
        }
        compose.onNodeWithText("IMAX 商业激光").performScrollTo().performClick()
        shown("special").assertTextContains("IMAX COLA")
        click("save")
        shown("feed")
        assertEquals("IMAX COLA", records().getJSONObject(0).getString("special"))
    }

    @Test fun customFieldsFollowTheViewingAndOnlySuggestNames() {
        launch()
        click("add")
        shown("title").performTextInput("午夜专场")
        shown("addCustomField").performScrollTo().performClick()
        shown("customName-0").assertIsFocused().performTextInput("  映后交流  ")
        shown("save").assertIsNotEnabled()
        shown("customName-0").performImeAction()
        shown("customValue-0").assertIsFocused().performTextInput("  主创见面\n第二场 ")
        shown("saveNext").performScrollTo()
        compose.onNodeWithText("同行人").assertIsDisplayed().performClick()
        shown("customValue-1").assertIsFocused().performTextInput("小艺")
        shown("saveNext").performScrollTo().performClick()
        gone("customValue-0")
        val record = records().getJSONObject(0)
        val fields = record.getJSONArray("customFields")
        assertEquals(2, fields.length())
        assertEquals("映后交流", fields.getJSONObject(0).getString("name"))
        assertEquals("主创见面\n第二场", fields.getJSONObject(0).getString("value"))
        shown("title").performTextInput("下一场")
        shown("saveNext").performScrollTo()
        compose.onNodeWithText("映后交流").performScrollTo().assertIsDisplayed().performClick()
        shown("customValue-0").assertTextContains("")
        launch()
        click("film-" + record.getString("id"))
        compose.onNodeWithContentDescription("同行人，小艺").performScrollTo().assertIsDisplayed()
        click("edit")
        shown("customValue-0").performScrollTo().performClick()
        click("removeCustom-0")
        shown("customValue-0").assertTextContains("小艺").performTextReplacement("小林")
        click("save")
        gone("save")
        val remaining = records().getJSONObject(0).getJSONArray("customFields")
        assertEquals(1, remaining.length())
        assertEquals("同行人", remaining.getJSONObject(0).getString("name"))
        assertEquals("小林", remaining.getJSONObject(0).getString("value"))
        click("edit")
        shown("removeCustom-0").performScrollTo().performClick()
        click("save")
        gone("save")
        launch()
        shown("film-" + record.getString("id"))
        assertFalse(records().getJSONObject(0).has("customFields"))
        assertEquals(3, JSONObject(snapshot.readText()).getInt("schema"))
    }

    @Test fun offlineSaveNextRestartAndDuplicate() {
        launch()
        click("add")
        shown("save").assertIsNotEnabled()
        shown("title").performTextInput("  测试电影  ")
        click("monthOnly")
        shown("price").performScrollTo().performTextInput("０")
        shown("saveNext").performScrollTo().performClick()
        compose.waitUntil(8000) { snapshot.isFile }
        compose.waitUntil(8000) { compose.onAllNodesWithText("已添加《测试电影》，接着记下一张").fetchSemanticsNodes().isNotEmpty() }
        val record = records().getJSONObject(0)
        assertTrue(record.getString("date").endsWith(".?"))
        assertEquals(0.0,record.getDouble("price"),0.0)
        assertEquals("测试电影",record.getString("title"))
        shown("title").performTextInput("测试电影")
        click("monthOnly")
        click("save")
        click("addAnyway")
        gone("save")
        assertEquals(2,records().length())
        launch()
        shown("film-" + record.getString("id")).assertIsDisplayed()
    }

    @Test fun layoutAndDetailsKeepScope() {
        launch(sample)
        click("more")
        shown("layout-wall").assertIsSelected()
        click("layout-tickets")
        gone("layout-tickets")
        launch()
        click("more")
        shown("layout-tickets").assertIsSelected()
        click("layout-wall")
        click("film-p02")
        shown("pageNumber").assertTextEquals("2 / 36")
        compose.onNode(hasTestTag("detailTitle") and hasText("雾港来信")).assertIsDisplayed()
        compose.onNodeWithText("73745453").assertExists()
        click("edit")
        click("monthOnly")
        click("save")
        gone("save")
        shown("pageNumber").assertTextEquals("2 / 36")
        compose.onNode(hasTestTag("detailTitle") and hasText("雾港来信")).assertIsDisplayed()
        val rows = records()
        val p02 = (0 until rows.length()).map { rows.getJSONObject(it) }.first { it.getString("id") == "p02" }
        assertEquals("2026.12.?",p02.getString("date"))
        shown("details").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        shown("pageNumber").assertTextEquals("3 / 36")
        compose.onNode(hasTestTag("detailTitle") and hasText("夏日终曲")).assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        shown("film-p03").assertIsDisplayed()
    }

    @Test fun yearJumpAndResizeKeepTheViewing() {
        launch(sample)
        click("more")
        click("jumpYear")
        compose.onNodeWithText("2019 年", substring = true).performScrollTo().performClick()
        shown("film-p35").assertIsDisplayed()
        click("more")
        click("layout-tickets")
        shown("film-p35").assertIsDisplayed()
        click("film-p35")
        shown("pageNumber").assertTextEquals("35 / 36")
        click("edit")
        shown("title").performTextReplacement("老电影")
        scenario!!.recreate()
        shown("title").assertTextContains("老电影")
        click("save")
        gone("save")
        shown("pageNumber").assertTextEquals("35 / 36")
        compose.onNodeWithContentDescription("返回").performClick()
        shown("film-p35").assertIsDisplayed()
    }

    @Test fun editingPreservesMapCorrections() {
        fun read(path: String) = JSONObject(test.context.assets.open(path).bufferedReader().use { it.readText() })
        val cases = read("library_coordinates.json")
        val inputs = listOf("ios", "web").flatMap { source ->
            listOf(JSONObject(sample).put("schema", 4).put("cinemaCorrections", cases.getJSONObject(source)),
                read("device_exchange/$source.map.json"))
        }
        for (input in inputs) {
            val points = input.getJSONObject("cinemaCorrections")
            launch(input.toString())
            click("film-p02")
            click("edit")
            click("monthOnly")
            click("save")
            gone("save")
            val saved = JSONObject(snapshot.readText())
            assertEquals(4, saved.getInt("schema"))
            val actual = saved.getJSONObject("cinemaCorrections")
            assertEquals(points.length(), actual.length())
            for (key in points.keys()) {
                val a = actual.getJSONObject(key)
                val e = points.getJSONObject(key)
                assertEquals(e.getLong("updatedAt"), a.getLong("updatedAt"))
                for (field in listOf("name", "address", "longitude", "latitude")) {
                    assertEquals(e.getJSONObject("location").get(field), a.getJSONObject("location").get(field))
                }
            }
        }
    }

    @Test fun deleteAndUndoOriginalId() {
        val data = JSONObject(sample).put("schema", 6)
        val entries = data.getJSONArray("records")
        val original = (0 until entries.length()).map { entries.getJSONObject(it) }.first { it.getString("id") == "p01" }
        val field = JSONObject().put("name", "同行人").put("value", "小林")
        original.put("customFields", org.json.JSONArray().put(field))
        launch(data.toString())
        click("film-p01")
        shown("delete").performScrollTo().performClick()
        click("confirmDelete")
        shown("undo")
        assertEquals(35,records().length())
        val tombstone = JSONObject(snapshot.readText()).getJSONArray("tombstones").getJSONObject(0)
        assertEquals("p01",tombstone.getString("id"))
        click("undo")
        gone("undo")
        shown("film-p01")
        assertEquals(36,records().length())
        val rows = records()
        val movie = (0 until rows.length()).map { rows.getJSONObject(it) }.first { it.getString("id") == "p01" }
        assertTrue(movie.getLong("updatedAt") > tombstone.getLong("deletedAt"))
        assertEquals("小林", movie.getJSONArray("customFields").getJSONObject(0).getString("value"))
        assertEquals(0,JSONObject(snapshot.readText()).optJSONArray("tombstones")?.length() ?: 0)
    }

    @Test fun unknownSchemaAndCorruptFileArePreserved() {
        val newer = """{"schema":7,"records":[]}"""
        launch(newer)
        shown("retry")
        compose.onNodeWithText("请更新应用", substring = true).assertExists()
        assertEquals(newer,snapshot.readText())
        snapshot.writeText("{")
        click("retry")
        compose.waitUntil(8000) { compose.onAllNodesWithText("原文件已保留",substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("{",snapshot.readText())
        snapshot.writeText(sample)
        click("retry")
        shown("film-p01")
    }

    @Test fun failedWriteRetainsDraftForRetry() {
        launch()
        click("add")
        shown("title").performTextInput("再试一次")
        check(snapshot.mkdir())
        click("save")
        compose.waitUntil(8000) { compose.onAllNodesWithText("操作未完成").fetchSemanticsNodes().isNotEmpty() }
        check(snapshot.delete())
        compose.onNodeWithText("返回").performClick()
        shown("title").assertTextContains("再试一次")
        click("save")
        gone("save")
        assertEquals(1,records().length())
    }
}
