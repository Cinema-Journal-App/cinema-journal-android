package app.yingjian.android

import android.graphics.BitmapFactory
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.File

class PickupTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext
    private val snapshot = File(app.filesDir, "snapshot.json")
    private val photosDir = File(app.noBackupFilesDir, "TicketPhotos")
    private val prefs = app.getSharedPreferences("journal", 0)
    private val sample get() = JSONObject(test.context.assets.open("sample.json").bufferedReader().use { it.readText() })

    @Before @After fun reset() {
        check(app.packageName == "app.yingjian.android.uitest")
        photosDir.deleteRecursively()
        snapshot.delete()
        prefs.edit().clear().commit()
    }

    private fun has(tag: String) = runCatching {
        compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }.getOrDefault(false)

    private fun node(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(12_000) { has(tag) }
        return compose.onNodeWithTag(tag, useUnmergedTree = true)
    }

    private fun saveSampleTicket(id: String) {
        val photos = TicketPhotos(app)
        val bitmap = test.context.assets.open("tickets/camera.jpg").use { BitmapFactory.decodeStream(it) }
        try {
            photos.save(id, bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun pickupCodesDetectCacheAndCleanUp() {
        val photos = TicketPhotos(app)
        saveSampleTicket("p01")
        val first = photos.pickupCodes("p01")
        assertTrue("样票应检出取票码", first.isNotEmpty())
        assertTrue(photos.pickupCache("p01").isFile)
        // 缓存命中时不再调用检测器。
        val cached = photos.pickupCodes("p01") { error("应命中缓存") }
        assertEquals(first, cached)
        photos.remove("p01")
        assertFalse(photos.pickupCache("p01").exists())
    }

    @Test fun upcomingHomeDetailAndCoverFlowShowPickupQr() {
        val data = sample
        val records = data.getJSONArray("records")
        // p01 设为未来待看，p02 设为过去已看；两张都留档带码样票，只有待看场次展示取票入口。
        records.getJSONObject(0).put("date", "2099.12.25").put("year", 2099)
        records.getJSONObject(1).put("date", "2020.01.01").put("year", 2020)
        snapshot.writeText(data.toString())
        saveSampleTicket("p01")
        saveSampleTicket("p02")

        ActivityScenario.launch(MainActivity::class.java).use {
            node("homePickup").assertIsDisplayed().performClick()
            node("pickupDialog").assertIsDisplayed()
            node("pickupQrCard").assertIsDisplayed()
            node("pickupOriginal").performClick()
            node("pickupOriginalImage").assertIsDisplayed()
            node("pickupBackToCode").performClick()
            node("pickupQrCard").assertIsDisplayed()
            node("pickupDetail").performClick()
            node("detailPickup").assertIsDisplayed().performClick()
            node("pickupQrCard").assertIsDisplayed()
            node("closePickup").performClick()
            compose.waitUntil(5000) { !has("pickupDialog") }
            node("back").performClick()
            node("feed").performScrollToNode(hasTestTag("film-p02"))
            node("film-p02").performClick()
            node("detailTitle").assertIsDisplayed()
            assertFalse("已看场次不展示取票入口", has("detailPickup"))
        }

        ActivityScenario.launch(CoverFlowActivity::class.java).use {
            node("coverPickup").assertIsDisplayed().performClick()
            node("pickupQrCard").assertIsDisplayed()
            node("pickupOriginal").performClick()
            node("pickupOriginalImage").assertIsDisplayed()
            node("closePickup").performClick()
            compose.waitUntil(5000) { !has("pickupDialog") }
            node("screening").performTouchInput { click(percentOffset(.5f, .04f)) }
            node("coverWallMode").performClick()
            node("coverPickup").assertIsDisplayed().performClick()
            node("pickupQrCard").assertIsDisplayed()
            node("closePickup").performClick()
        }
    }
}
