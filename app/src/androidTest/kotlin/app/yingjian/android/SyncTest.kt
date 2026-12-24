package app.yingjian.android

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import app.yingjian.core.decryptText
import app.yingjian.core.encryptText
import app.yingjian.core.seedApiKeys
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.mockwebserver.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

class SyncTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext.applicationContext as Application
    private val snapshot = File(app.filesDir, "snapshot.json")
    private val server = MockWebServer()
    private val sample by lazy { test.context.assets.open("sample.json").bufferedReader().use { it.readText() } }
    private lateinit var model: JournalModel
    private lateinit var config: DavConfig
    private var holdGet: CountDownLatch? = null
    private val reading = CountDownLatch(1)
    private val sent = AtomicInteger()
    @Volatile private var file: String? = null
    @Volatile private var tag = "\"v1\""
    @Volatile private var conflicts = 0
    @Volatile private var rejection = 0
    @Volatile private var condition = ""

    private fun main(block: () -> Unit) = test.runOnMainSync { block() }
    private fun waitState(predicate: (JournalState) -> Boolean) = runBlocking {
        withTimeout(18_000L) { model.state.first { !it.busy && predicate(it) } }
    }
    private fun idle() = waitState { !it.sync.running }

    @Before fun start() {
        check(app.packageName.endsWith(".uitest"))
        clear()
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader("Authorization") != "Basic dTpw") return MockResponse().setResponseCode(401)
                if (rejection != 0) return MockResponse().setResponseCode(rejection)
                if (request.method == "MKCOL" && request.path == "/dav/movie-tracker/")
                    return MockResponse().setResponseCode(if (file == null) 201 else 405)
                if (request.path != "/dav/movie-tracker/snapshot.json.enc") return MockResponse().setResponseCode(400)
                if (request.method == "GET") {
                    reading.countDown()
                    holdGet?.await(9, TimeUnit.SECONDS)
                    val old = file ?: return MockResponse().setResponseCode(404)
                    return MockResponse().setHeader("ETag", tag).setBody(old)
                }
                if (request.method == "PUT") {
                    sent.incrementAndGet()
                    condition = request.getHeader(if (file == null) "If-None-Match" else "If-Match").orEmpty()
                    if (condition != (if (file == null) "*" else tag)) return MockResponse().setResponseCode(412)
                    if (conflicts > 0) {
                        conflicts--
                        tag = "\"v${sent.get() + 1}\""
                        return MockResponse().setResponseCode(412)
                    }
                    file = request.body.readUtf8()
                    return MockResponse().setResponseCode(201)
                }
                return MockResponse().setResponseCode(400)
            }
        }
        server.start()
        config = DavConfig("http://127.0.0.1:${server.port}/dav", "u", "p", "本地测试")
        snapshot.writeText(sample)
        main { model = JournalModel(app) }
        waitState { it.shelf != null }
    }

    private fun clear() {
        app.getSharedPreferences("journal", 0).edit().clear().commit()
        File(app.noBackupFilesDir, "journal.accounts").delete()
        snapshot.delete()
    }

    @After fun stop() {
        holdGet?.countDown()
        main { model.viewModelScope.cancel() }
        server.shutdown()
        clear()
    }

    private fun save(config: DavConfig = this.config, now: Boolean = true) {
        main {
            model.panel(Page.Sync)
            model.forms.config = config
            model.configure(now)
        }
    }

    @Test fun harmonyResetClearsOnlyBeijingAcrossDav() {
        fun fixture(name: String) = test.context.assets.open("device_exchange/$name").bufferedReader().use { it.readText() }
        fun points() = JSONObject(snapshot.readText()).getJSONObject("cinemaCorrections")
        file = fixture("android.venues.enc")
        save(config.copy(passphrase = "journal-test"))
        assertNull(idle().sync.error)
        val before = points()
        val key = "北京\n中国电影资料馆艺术影院"
        assertEquals(4, before.length())
        assertEquals(39.9515387, before.getJSONObject(key).getJSONObject("location").getDouble("latitude"), 1e-7)
        file = fixture("harmony.reset.enc")
        tag = "\"harmony-edit\""
        main { model.syncNow() }
        assertNull(idle().sync.error)
        val after = points()
        assertTrue(after.getJSONObject(key).isNull("location"))
        assertTrue(after.getJSONObject(key).getLong("updatedAt") > before.getJSONObject(key).getLong("updatedAt"))
        for (other in before.keys()) {
            if (other != key) assertEquals(before.getJSONObject(other).toString(), after.getJSONObject(other).toString())
        }
    }

    @Test fun conflictsStrongTagsAndDisabledKeys() {
        file = encryptText(seedApiKeys("[]", "only-on-other-device", ""), config.passphrase)
        conflicts = 1
        save()
        val ui = idle()
        assertNull(ui.sync.error)
        assertEquals(2, sent.get())
        assertEquals("\"v2\"", condition)
        assertTrue(ui.sync.lastSuccess > 0)
        assertEquals("", model.keys.tmdb)
        assertFalse(snapshot.readText().contains("only-on-other-device"))
        val remote = JSONObject(decryptText(file!!, config.passphrase))
        assertEquals("only-on-other-device", remote.getJSONObject("apiKeys").getJSONObject("tmdb").getString("value"))
        assertEquals(36, remote.getJSONArray("records").length())
        save(config.copy(syncAPIKeys = true))
        assertNull(idle().sync.error)
        assertEquals("only-on-other-device", CredentialStore(app).read().tmdb)
        assertEquals(2, sent.get())
        main {
            model.panel(Page.Keys)
            model.forms.tmdb = ""
            model.saveKeys()
        }
        idle()
        main { model.syncNow() }
        assertNull(idle().sync.error)
        assertEquals("", JSONObject(decryptText(file!!, config.passphrase)).getJSONObject("apiKeys").getJSONObject("tmdb").getString("value"))
        assertTrue(JSONObject(snapshot.readText()).getJSONObject("localTMDB").getBoolean("cleared"))
    }

    @Test fun saveDuringGetKeepsLatestAndSchedulesAnotherUpload() {
        val latch = CountDownLatch(1)
        holdGet = latch
        save(config.copy(autoSync = true))
        assertTrue(reading.await(6, TimeUnit.SECONDS))
        main {
            model.back()
            model.back()
            model.edit()
            model.revise(Draft(title = "同步时录入"))
            model.save(false)
        }
        waitState { it.shelf!!.library.items.size == 37 }
        latch.countDown()
        assertTrue(idle().sync.pending)
        assertEquals("*", condition)
        assertEquals(36, JSONObject(decryptText(file!!, config.passphrase)).getJSONArray("records").length())
        waitState { !it.sync.pending && !it.sync.running }
        assertEquals(2, sent.get())
        assertEquals(37, JSONObject(decryptText(file!!, config.passphrase)).getJSONArray("records").length())
        assertEquals(37, JSONObject(snapshot.readText()).getJSONArray("records").length())
    }

    @Test fun accountChangeAbortsPutAndDropsLatePull() {
        val latch = CountDownLatch(1)
        holdGet = latch
        file = encryptText(seedApiKeys("[]", "old-server", ""), config.passphrase)
        save(config.copy(syncAPIKeys = true))
        assertTrue(reading.await(6, TimeUnit.SECONDS))
        save(config.copy(username = "new-account", syncAPIKeys = true), false)
        waitState { it.panel == null && it.sync.configured }
        latch.countDown()
        val result = idle()
        assertNull(result.sync.error)
        assertEquals(0, sent.get())
        assertEquals(0L, result.sync.lastSuccess)
        assertEquals("", model.keys.tmdb)
        assertEquals("new-account", model.keys.sync?.username)
    }

    @Test fun readOnlyFailureAndRecovery() {
        file = encryptText("[]", config.passphrase)
        tag = "W/\"x\""
        save()
        assertTrue(idle().sync.error.orEmpty().contains("只读"))
        assertEquals(0, sent.get())
        rejection = 401
        main { model.syncNow() }
        assertTrue(idle().sync.error.orEmpty().contains("应用密码"))
        rejection = 0
        tag = "\"v1\""
        save(config.copy(passphrase = "other"))
        assertTrue(idle().sync.error.orEmpty().contains("口令"))
        file = encryptText("""{"schema":6,"records":[]}""", config.passphrase)
        save()
        assertTrue(idle().sync.error.orEmpty().contains("更高版本"))
        file = encryptText("[]", config.passphrase)
        conflicts = 3
        main { model.syncNow() }
        assertTrue(idle().sync.error.orEmpty().contains("冲突"))
        assertEquals(3, sent.get())
        main { model.syncNow() }
        assertNull(idle().sync.error)
        assertEquals(4, sent.get())
        tag = "W/\"next\""
        main { model.syncNow() }
        assertNull(idle().sync.error)
        assertEquals(4, sent.get())
    }

    @Test fun remoteDeletionKeepsDraftForNewScreening() {
        val input = JSONObject(sample)
        val movie = input.getJSONArray("records").getJSONObject(0)
        val id = movie.getString("id")
        save(now = false)
        idle()
        val remote = JSONObject().put("schema", 3).put("records", org.json.JSONArray())
            .put("tombstones", org.json.JSONArray().put(JSONObject().put("id", id).put("deletedAt", System.currentTimeMillis())))
        file = encryptText(remote.toString(), config.passphrase)
        main {
            model.open(id)
            model.edit(model.state.value.shelf!!.library.byId.getValue(id))
            model.revise(model.state.value.editing!!.draft.copy(note = "编辑中的草稿"))
            model.syncNow()
        }
        val result = idle()
        assertTrue(result.editing!!.removedElsewhere)
        val detail = requireNotNull(result.detail)
        assertEquals(35, detail.ids.size)
        assertNotEquals(id, detail.current)
        assertFalse(detail.ids.contains(id))
        main { model.save(false) }
        val copy = idle().shelf!!.library.items.single { it.record.note == "编辑中的草稿" }
        assertNotEquals(id, copy.id)
        assertEquals(movie.getString("title"), copy.record.title)
        assertEquals(id, JSONObject(snapshot.readText()).getJSONArray("tombstones").getJSONObject(0).getString("id"))
    }

    @Test fun foregroundPullIsThrottled() {
        save(config.copy(autoSync = true), false)
        idle()
        main { model.onActive() }
        waitState { it.sync.lastSuccess > 0 && !it.sync.running }
        assertEquals(3, server.requestCount)
        main { repeat(3) { model.onActive() } }
        test.waitForIdleSync()
        assertFalse(model.state.value.sync.running)
        assertEquals(3, server.requestCount)
    }
}
