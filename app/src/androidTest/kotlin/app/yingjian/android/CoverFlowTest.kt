package app.yingjian.android

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.File

class CoverFlowTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext
    private val prefs = app.getSharedPreferences("journal", 0)
    private val snapshot = File(app.filesDir, "snapshot.json")
    private val sample get() = JSONObject(test.context.assets.open("sample.json").bufferedReader().use { it.readText() })

    @Before fun setup() {
        check(app.packageName == "app.yingjian.android.uitest")
        prefs.edit().clear().commit()
    }

    private fun has(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun node(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(10000) { has(tag) }
        return compose.onNodeWithTag(tag, useUnmergedTree = true)
    }

    @Test fun manualPlaybackAndBack() {
        val data = sample
        val records = data.getJSONArray("records")
        records.getJSONObject(0).put("date", "2099.12.25").put("year", 2099)
        records.getJSONObject(1).put("date", "2020.01.01").put("year", 2020)
        snapshot.writeText(data.toString())
        val films = loadCoverFilms(app.filesDir.path)
        val initial = films.first { !it.upcoming }
        ActivityScenario.launch(CoverFlowActivity::class.java).use { scenario ->
            node("playTitle").assertTextEquals(initial.record.title)
            assertFalse(has("flip"))
            assertFalse(has("stats"))
            fun holds(view: View): Boolean = view.keepScreenOn ||
                (view is ViewGroup && (0 until view.childCount).any { holds(view.getChildAt(it)) })
            scenario.onActivity { assertFalse(holds(it.window.decorView)) }
            node("screening").performTouchInput { click(percentOffset(.5f, .04f)) }
            node("scrubber").assertIsDisplayed()
            assertFalse(has("pause"))
            assertFalse(has("shuffle"))
            node("next").performClick()
            val next = films[films.indexOf(initial) + 1]
            node("playTitle").assertTextEquals(next.record.title)
            node("flip").performClick()
            node("ticketBack").assertIsDisplayed()
            scenario.recreate()
            node("ticketBack").assertIsDisplayed()
            node("playTitle").assertTextEquals(next.record.title)
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(4000) { !has("ticketBack") }
            node("stage").assertIsDisplayed()
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(4000) { scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        }
    }

    @Test fun journalEntryAndBothLayouts() {
        snapshot.writeText(sample.toString())
        ActivityScenario.launch(MainActivity::class.java).use {
            node("more").performClick()
            node("coverFlow").performScrollTo().performClick()
            node("screening").performTouchInput { click(percentOffset(.5f, .04f)) }
            node("coverHome").performClick()
            node("feed").performScrollToNode(hasTestTag("film-p02"))
            node("film-p02").performClick()
            node("detailTitle").assertTextEquals("雾港来信")
            node("back").performClick()
            node("more").performClick()
            node("layout-tickets").performClick()
            node("feed").performScrollToNode(hasTestTag("film-p02"))
            node("film-p02").performClick()
            node("detailTitle").assertTextEquals("雾港来信")
            node("playCurrent").performClick()
            node("playTitle").assertTextEquals("雾港来信")
            node("pause").assertIsDisplayed()
            node("closePlay").performClick()
            node("details").assertIsDisplayed()
        }
    }

    @Test fun optionalLauncherAndMenuKeepMainTask() {
        snapshot.writeText(sample.toString())
        val alias = ComponentName(app, "app.yingjian.android.CoverLauncher")
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.packageName)
        fun icons() = app.packageManager.queryIntentActivities(launcher, 0).map { it.activityInfo.name }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            node("more").performClick()
            node("coverFlow").performClick()
            node("stage").assertIsDisplayed()
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            node("more").performClick()
            node("settings").performClick()
            try {
                assertFalse(alias.className in icons())
                node("coverLauncher").performScrollTo().performClick()
                compose.waitUntil(5000) { alias.className in icons() }
                assertTrue(MainActivity::class.java.name in icons())
                scenario.onActivity { it.startActivity(launcher.setComponent(alias).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                node("stage").assertIsDisplayed()
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                node("coverLauncher").performScrollTo().assertIsOn().performClick()
                launcher.component = null
                compose.waitUntil(5000) { alias.className !in icons() }
            } finally {
                app.packageManager.setComponentEnabledSetting(alias, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    PackageManager.DONT_KILL_APP)
            }
        }
    }

    @Test fun idleCoverStaysOnFilmAndNotesScrollVertically() {
        val data = sample
        data.getJSONArray("records").getJSONObject(1).put("note", "一段很长的观影笔记。".repeat(40))
        snapshot.writeText(data.toString())
        prefs.edit().putString("coverId", "p02").commit()
        ActivityScenario.launch(CoverFlowActivity::class.java).use {
            node("playTitle").assertTextEquals("雾港来信")
            node("screening").performTouchInput { click(percentOffset(.5f, .04f)) }
            node("next").assertIsDisplayed()
            compose.mainClock.advanceTimeBy(7000)
            compose.waitUntil(6000) { !has("next") }
            node("playTitle").assertTextEquals("雾港来信")
            node("cover-p02").performTouchInput { click(center) }
            node("ticketBack").performTouchInput { swipe(percentOffset(.48f, .7f), percentOffset(.53f, .29f), 450) }
            node("ticketBack").assertIsDisplayed()
            node("playTitle").assertTextEquals("雾港来信")
        }
    }

    @Test fun backdropBlendsOnBothScreens() {
        Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 26 &&
            Settings.Global.getFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f)
        val data = sample
        val poster = JSONObject().put("id", 7402).put("title", "夏日终曲").put("poster", "/dawn.png").put("year", 2026)
        data.getJSONObject("posters").put("夏日终曲|2026", JSONObject().put("match", poster).put("updatedAt", 0))
        snapshot.writeText(data.toString())
        prefs.edit().putString("coverId", "p02").commit()
        fun verify() {
            node("playTitle").assertTextEquals("雾港来信")
            node("poster-500/dawn.png")
            val backdrop = node("screeningBackdrop")
            fun sampleColor(): Int {
                compose.waitForIdle()
                val bitmap = backdrop.captureToImage().asAndroidBitmap()
                return bitmap.getPixel(bitmap.width / 2, bitmap.height / 24)
            }
            val clock = compose.mainClock
            clock.autoAdvance = false
            try {
                val start = sampleColor()
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                val frames = List(7) { clock.advanceTimeBy(64); sampleColor() }
                clock.advanceTimeBy(1100)
                val end = sampleColor()
                val shift = listOf(16, 8, 0).maxBy { kotlin.math.abs((start shr it and 255) - (end shr it and 255)) }
                val a = start shr shift and 255
                val b = end shr shift and 255
                val steps = frames.map { it shr shift and 255 }
                assertTrue("放映背景 $a → $steps → $b", steps.distinct().count { it > minOf(a, b) && it < maxOf(a, b) } >= 2)
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                clock.advanceTimeBy(150)
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                clock.advanceTimeBy(1100)
                assertEquals(b.toDouble(), (sampleColor() shr shift and 255).toDouble(), 1.0)
            } finally {
                clock.autoAdvance = true
            }
        }
        ActivityScenario.launch(CoverFlowActivity::class.java).use { verify() }
        ActivityScenario.launch(MainActivity::class.java).use {
            node("film-p02").performTouchInput { longClick() }
            node("playFrom").performClick()
            node("pause").performClick()
            verify()
        }
    }

    @Test fun longHallLeavesRoomForHome() {
        snapshot.writeText(sample.toString())
        val film = loadCoverFilms(app.filesDir.path).first()
        val ticket = film.copy(record = film.record.copy(hall = "IMAX 商业激光巨幕厅", seat = "12排13座、14座"))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            node("feed")
            scenario.onActivity { activity ->
                activity.setContent {
                    JournalTheme(true) {
                        CoverStub(ticket, DpRect(0.dp, 0.dp, 122.dp, 150.dp), {}, dark = true)
                    }
                }
            }
            node("coverHome").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        }
    }

    @Test fun coverKeepsDraftAndOpensDetailAfterEditing() {
        snapshot.writeText(sample.toString())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            node("add").performClick()
            node("title").performTextInput("远行")
            scenario.onActivity {
                it.startActivity(Intent(it, MainActivity::class.java).setAction(COVER_HOME))
            }
            scenario.recreate()
            node("title").assertTextContains("远行")
            scenario.onActivity {
                it.startActivity(Intent(it, MainActivity::class.java).putExtra(COVER_FILM, "p02"))
            }
            node("title").assertTextContains("远行")
            node("cancel").performClick()
            node("detailTitle").assertTextEquals("雾港来信")
        }
    }

    @Test fun openDetailOnColdAndWarmLaunch() {
        snapshot.writeText(sample.toString())
        val films = loadCoverFilms(app.filesDir.path)
        fun detail(index: Int) = Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(COVER_FILM, films[index].id)
        ActivityScenario.launch<MainActivity>(detail(3)).use { scenario ->
            node("pageNumber").assertTextEquals("4 / ${films.size}")
            scenario.onActivity { it.startActivity(detail(6)) }
            compose.waitUntil(6000) {
                compose.onAllNodes(hasTestTag("pageNumber") and hasText("7 / ${films.size}"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            node("details").performTouchInput { swipeLeft() }
            node("pageNumber").assertTextEquals("8 / ${films.size}")
            scenario.onActivity { it.startActivity(detail(6)) }
            compose.waitUntil(6000) {
                compose.onAllNodes(hasTestTag("pageNumber") and hasText("7 / ${films.size}"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test fun emptySingleAndDeletedSelection() {
        snapshot.writeText("[]")
        ActivityScenario.launch(CoverFlowActivity::class.java).use {
            node("coverMessage").assertTextContains("空的", substring = true)
            assertFalse(has("stage"))
        }
        prefs.edit().putString("coverId", "deleted").putBoolean("coverBack", true).commit()
        val data = sample
        val records = data.getJSONArray("records")
        while (records.length() > 1) records.remove(1)
        snapshot.writeText(data.toString())
        ActivityScenario.launch(CoverFlowActivity::class.java).use {
            node("playTitle").assertTextEquals("银河漫游")
            assertFalse(has("ticketBack"))
            node("screening").performTouchInput { click(percentOffset(.5f, .04f)) }
            node("flip").assertIsDisplayed()
            assertFalse(has("scrubber"))
            assertFalse(has("next"))
            assertFalse(has("previous"))
        }
    }
}
