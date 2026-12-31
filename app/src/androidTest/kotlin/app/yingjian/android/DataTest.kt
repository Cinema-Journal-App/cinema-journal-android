package app.yingjian.android

import android.app.Application
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.yingjian.core.parseSyncPayload
import app.yingjian.core.encryptText
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.io.File
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

class DataTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext.applicationContext as Application
    private val snapshot = File(app.filesDir, "snapshot.json")
    private val accounts = File(app.noBackupFilesDir, "journal.accounts")
    private val settings = app.getSharedPreferences("journal", 0)
    private val cases by lazy {
        JSONObject(test.context.assets.open("backup_transfer_cases.json").bufferedReader().use { it.readText() })
    }
    private val config = DavConfig("https://demo.invalid/dav", "demo", "test-app-password", "test-passphrase", false, true)

    @Before @After fun clear() {
        check(app.packageName == "app.yingjian.android.uitest")
        snapshot.delete()
        accounts.delete()
        settings.edit().clear().commit()
    }

    @Test fun secureKeysAccountChangesAndClear() {
        val store = LibraryStore(app)
        store.load()
        store.saveMovieKeys("  sample-tmdb ", "sample-omdb")
        store.configure(config) {}
        assertEquals(0, JSONObject(store.payload).getJSONObject("apiKeys").getJSONObject("tmdb").getLong("updatedAt"))
        store.saveMovieKeys("", null)
        val disk = JSONObject(snapshot.readText())
        assertTrue(disk.getJSONObject("localTMDB").getBoolean("cleared"))
        assertFalse(disk.getJSONObject("localOMDb").getBoolean("cleared"))
        assertFalse(disk.has("apiKeys"))
        for (secret in listOf(config.password, config.passphrase, "sample-omdb", config.url)) {
            assertFalse((accounts.readText() + snapshot.readText() + settings.all.toString()).contains(secret))
        }
        val restored = LibraryStore(app)
        restored.load()
        assertEquals(config, restored.keys.sync)
        assertEquals("sample-omdb", restored.keys.omdb)
        assertEquals("", JSONObject(restored.payload).getJSONObject("apiKeys").getJSONObject("tmdb").getString("value"))
        val newAccount = config.copy(username = "other")
        assertTrue(restored.configure(newAccount) {}.accountChanged)
        assertFalse(JSONObject(restored.payload).getJSONObject("apiKeys").has("tmdb"))
        restored.configure(newAccount.copy(syncAPIKeys = false)) {}
        assertFalse(JSONObject(restored.payload).has("apiKeys"))
        restored.configure(newAccount) {}
        CredentialStore(app).write(restored.keys.copy(omdb = ""))
        val missing = LibraryStore(app)
        missing.load()
        assertFalse(JSONObject(missing.payload).has("apiKeys"))
    }

    @Test fun iosAndWebBackupsRestoreKeysAndPreserveGateway() {
        val store = LibraryStore(app)
        store.load()
        store.configure(config) {}
        store.saveVision(Preferences(visionCustomBaseURL = "https://old.example/v1"), mapOf("custom" to "local-vision-secret"))
        for (name in listOf("ios", "web")) {
            val input = cases.getJSONObject(name)
            val preview = parseDocument(input.toString(), "json")
            assertEquals("影见完整备份", preview.type)
            val result = store.applyImport(preview, name == "web", 0)
            if (name == "ios") assertTrue(result.keptGateway)
            assertEquals(input.getJSONArray("records").length(), result.added)
            assertTrue(store.preferences.tickets)
            val file = store.export(ExportKind.Backup)
            val root = JSONObject(file)
            assertEquals("yingjian-backup", root.getString("_type"))
            assertTrue(root.getInt("schema") <= 4)
            assertFalse(root.has("apiKeys"))
            assertFalse(file.contains("local-vision-secret"))
            assertFalse(file.contains(config.password))
            assertFalse(file.contains(config.passphrase))
            assertEquals("tmdb-backup-key", root.getJSONObject("settings").getString("tmdbKey"))
            assertEquals("omdb-backup-key", root.getJSONObject("settings").getString("omdbKey"))
            assertEquals("https://old.example/v1", root.getJSONObject("settings").getString("visionCustomBaseURL"))
            assertEquals(5, JSONObject(store.payload).getInt("schema"))
            assertFalse(settings.all.toString().contains("backup-key"))
            assertFalse(snapshot.readText().contains("backup-key"))
            val again = store.applyImport(preview, false, 0)
            assertEquals(0, again.added)
            assertEquals(result.added, again.skipped)
        }
        assertTrue(JSONObject(store.payload).getJSONArray("tombstones").length() >= 2)
        val empty = cases.getJSONObject("web").put("settings", JSONObject().put("tmdbKey", " ").put("omdbKey", ""))
        store.applyImport(parseDocument(empty.toString(), ""), false, 0)
        assertEquals("tmdb-backup-key", store.keys.tmdb)
        assertEquals("omdb-backup-key", store.keys.omdb)
        assertEquals("local-vision-secret", CredentialStore(app).read().vision["custom"])
        val csv = store.export(ExportKind.Csv)
        assertTrue(csv.startsWith('\uFEFF'))
        assertEquals(1, parseDocument(csv, "csv").count)
        assertEquals(1, parseDocument(store.export(ExportKind.Json), "json").count)
    }

    @Test fun rollbackAndRetryImportAfterWriteError() {
        val store = LibraryStore(app)
        store.load()
        val input = parseDocument(cases.getJSONObject("ios").toString(), "json")
        check(snapshot.mkdir())
        assertTrue(runCatching { store.applyImport(input, true, 0) }.isFailure)
        assertEquals(0, JSONObject(store.payload).getJSONArray("records").length())
        assertEquals("", CredentialStore(app).read().tmdb)
        assertFalse(settings.getBoolean("tickets", false))
        check(snapshot.delete())
        store.applyImport(input, true, 0)
        assertEquals(2, JSONObject(parseSyncPayload(snapshot.readText())).getJSONArray("records").length())
        assertEquals("tmdb-backup-key", CredentialStore(app).read().tmdb)
        val disk = snapshot.readText()
        accounts.writeText("invalid")
        assertTrue(runCatching { LibraryStore(app).load() }.exceptionOrNull() is StorageProblem)
        assertEquals(disk, snapshot.readText())
        assertEquals("invalid", accounts.readText())
    }

    private fun node(tag: String): SemanticsNodeInteraction {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithTag(tag)
    }

    @Test fun privacyIsReadableWithoutKeysOrANetworkAndReturnsToSettings() {
        ActivityScenario.launch(MainActivity::class.java).use {
            node("more").performClick()
            node("settings").performClick()
            node("filmCredits").performScrollTo().assertIsDisplayed()
            compose.onNodeWithContentDescription("TMDB").assertIsDisplayed()
            node("privacy").performScrollTo().performClick()
            node("privacySummary").assertIsDisplayed()
            compose.onNodeWithText("默认使用 Google ML Kit", substring = true).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("明文 TMDB 和 OMDb", substring = true).performScrollTo().assertIsDisplayed()
            node("privacy-contact").performScrollTo().assertIsDisplayed()
            node("privacy-web").performScrollTo().assertIsDisplayed()
            node("privacyLanguage1").performScrollTo().performClick()
            node("privacySummary").assertTextContains("Your journal", substring = true)
            compose.onNodeWithText("Issues are public", substring = true).performScrollTo().assertIsDisplayed()
            node("panelDone").performClick()
            node("privacy").assertIsDisplayed()
            node("panelDone").performClick()
            node("more").assertIsDisplayed()
        }
    }

    @Test fun customGatewayModelAndKeysSurviveRestart() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"data":[{"id":"sample-vl"},{"id":"model-beta"}]}"""))
            server.start()
            val address = "http://127.0.0.1:${server.port}/v1"
            ActivityScenario.launch(MainActivity::class.java).use {
                node("more").performClick()
                node("settings").performClick()
                node("vision").performScrollTo().performClick()
                node("visionMode1").performClick()
                node("provider").performClick()
                node("provider-custom").performClick()
                node("baseURL").performTextInput(address)
                node("visionKey").performTextInput("local-vision-secret")
                node("visionKey").performImeAction()
                node("checkVision").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
                node("checkVisionResult").assertExists()
                compose.onNodeWithText("从 2 个可用模型中选择").performScrollTo().performClick()
                compose.onNodeWithText("model-beta").performClick()
                node("panelDone").performClick()
                node("movieKeys").performScrollTo().performClick()
                node("tmdb").performTextInput("sample-tmdb")
                node("omdb").performTextInput("sample-omdb")
                node("panelDone").performClick()
                node("movieKeys").assertExists()
            }
            val request = server.takeRequest()
            assertEquals("/v1/models", request.path)
            assertEquals("Bearer local-vision-secret", request.getHeader("Authorization"))
            val store = LibraryStore(app)
            store.load()
            assertEquals("cloud", store.preferences.visionMode)
            assertEquals("custom", store.preferences.visionProvider)
            assertEquals(address, store.preferences.visionCustomBaseURL)
            assertEquals("model-beta", store.preferences.visionModels["custom"])
            assertEquals("local-vision-secret", store.keys.vision["custom"])
            assertEquals("sample-tmdb", store.keys.tmdb)
            assertEquals("sample-omdb", store.keys.omdb)
            for (key in listOf("local-vision-secret", "sample-tmdb", "sample-omdb"))
                assertFalse((settings.all.toString() + accounts.readText()).contains(key))
            assertFalse(store.export(ExportKind.Backup).contains("local-vision-secret"))
        }
    }

    @Test fun syncReplacesCurrentFilmAndKeepsSelectedYear() {
        val sample = test.context.assets.open("sample.json").bufferedReader().use { it.readText() }
        snapshot.writeText(sample)
        MockWebServer().use { server ->
            server.start()
            val dav = config.copy(url = "http://127.0.0.1:${server.port}/dav", autoSync = false, syncAPIKeys = false)
            LibraryStore(app).apply { load(); configure(dav) {} }
            val remote = JSONObject(sample)
            val records = remote.getJSONArray("records")
            val removed = records.remove(1) as JSONObject
            remote.getJSONArray("tombstones").put(JSONObject().put("id", removed.getString("id"))
                .put("deletedAt", System.currentTimeMillis()))
            fun queueSnapshot() {
                server.enqueue(MockResponse().setResponseCode(405))
                server.enqueue(MockResponse().setHeader("ETag", "\"snapshot\"")
                    .setBody(encryptText(remote.toString(), dav.passphrase)))
            }
            queueSnapshot()
            records.put(removed.put("id", "next-year").put("date", "2027.01.03").put("year", 2027))
            queueSnapshot()
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var model: JournalModel
                scenario.onActivity { model = ViewModelProvider(it)[JournalModel::class.java] }
                fun sync() {
                    scenario.onActivity { model.syncNow() }
                    compose.waitUntil(10_000) { !model.state.value.sync.running }
                    assertNull(model.state.value.sync.error)
                    compose.waitForIdle()
                }
                node("film-p02").performClick()
                node("pageNumber").assertTextEquals("2 / 36")
                sync()
                node("pageNumber").assertTextEquals("2 / 35")
                assertEquals("p03", model.state.value.detail?.current)
                node("back").performClick()
                node("stats").performClick()
                node("statsYear").performClick()
                node("stats-2026").performClick()
                node("statsYear").assertTextContains("2026 年", substring = true)
                sync()
                node("statsYear").performClick()
                node("stats-2027").assertIsDisplayed()
                node("stats-2026").assertIsSelected()
            }
        }
    }

    @Test fun emptySyncAndPullToRefresh() {
        MockWebServer().use { server ->
            val encrypted = encryptText(test.context.assets.open("sample.json").bufferedReader().use { it.readText() }, "device-demo")
            repeat(2) {
                server.enqueue(MockResponse().setResponseCode(405))
                server.enqueue(MockResponse().setHeader("ETag", "\"v1\"").setBody(encrypted))
            }
            server.start()
            ActivityScenario.launch(MainActivity::class.java).use {
                node("emptySync").performClick()
                node("panelDone").assertIsNotEnabled()
                node("davUrl").performTextInput("http://127.0.0.1:${server.port}/dav")
                node("davUser").performTextInput("u")
                node("davPassword").performTextInput("p")
                node("davPhrase").performTextInput("device-demo")
                node("autoSync").assertIsOff()
                node("syncKeys").assertIsOff()
                node("panelDone").performClick()
                node("homeSync").assertContentDescriptionEquals("本机更改待同步").performClick()
                node("feed").performTouchInput { swipeDown() }
                compose.waitUntil(8_000) { server.requestCount >= 4 }
                node("homeSync").performTouchInput { longClick() }
                node("syncSuccess").assertExists()
                node("davUser").assertTextContains("u")
                assertEquals(36, JSONObject(snapshot.readText()).getJSONArray("records").length())
                assertEquals(4, server.requestCount)
            }
        }
    }

    @Test fun previewCancelReplaceAndMergeWithNativeUi() {
        val sample = test.context.assets.open("sample.json").bufferedReader().use { it.readText() }
        snapshot.writeText(sample)
        val doc = File(app.cacheDir, "ios.json").apply { writeText(cases.getJSONObject("ios").toString()) }
        val uri = Uri.fromFile(doc)
        fun tap(tag: String) = node(tag).performClick()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun preview() = scenario.onActivity { ViewModelProvider(it)[JournalModel::class.java].readFile(uri) }
            tap("more")
            tap("settings")
            tap("backup")
            compose.onNodeWithText("取消").performClick()
            preview()
            tap("replace")
            compose.onNodeWithText("返回").performClick()
            compose.onNodeWithText("取消").performClick()
            assertEquals(sample, snapshot.readText())
            preview()
            tap("merge")
            compose.waitUntil(8_000) { compose.onAllNodesWithTag("transferNotice").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(38, JSONObject(snapshot.readText()).getJSONArray("records").length())
            preview()
            tap("replace")
            tap("confirmReplace")
            compose.waitUntil(8_000) { compose.onAllNodesWithTag("importSummary").fetchSemanticsNodes().isEmpty() }
            val disk = JSONObject(snapshot.readText())
            assertEquals(2, disk.getJSONArray("records").length())
            assertTrue(disk.getJSONArray("tombstones").length() >= 36)
            tap("panelDone")
            compose.waitUntil(8_000) { compose.onAllNodesWithTag("film-id-2").fetchSemanticsNodes().isNotEmpty() }
        }
        doc.delete()
    }
}
