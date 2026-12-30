package app.yingjian.android

import android.content.*
import android.graphics.*
import android.net.Uri
import android.util.Base64
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.util.concurrent.TimeUnit

class TicketTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val test = InstrumentationRegistry.getInstrumentation()
    private val app = test.targetContext
    private val snapshot = File(app.filesDir, "snapshot.json")
    private val photos = File(app.noBackupFilesDir, "TicketPhotos")
    private val prefs = app.getSharedPreferences("journal", 0)
    private var activity: ActivityScenario<MainActivity>? = null
    private lateinit var model: JournalModel
    private val sample get() = test.context.assets.open("sample.json").bufferedReader().use { it.readText() }
    private val state get() = model.state.value
    private val editor get() = state.editing!!
    private fun onMain(work: () -> Unit) = test.runOnMainSync { work() }
    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(18_000, condition)
    private fun node(tag: String): SemanticsNodeInteraction {
        waitFor { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithTag(tag)
    }
    private fun click(tag: String) = node(tag).performClick()
    private fun ticket(name: String): File {
        val file = File(app.cacheDir, "ticket-samples/$name.jpg")
        file.parentFile!!.mkdirs()
        test.context.assets.open("tickets/$name.jpg").use { src -> file.outputStream().use { src.copyTo(it) } }
        return file
    }
    private fun uri(name: String) = FileProvider.getUriForFile(app, app.packageName + ".shares", ticket(name))
    private fun share(name: String): Intent = Intent(app, MainActivity::class.java).apply {
        action = Intent.ACTION_SEND
        type = "image/jpeg"
        val source = uri(name)
        clipData = ClipData.newUri(app.contentResolver, "样票", source)
        putExtra(Intent.EXTRA_STREAM, source)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Before @After fun reset() {
        check(app.packageName == "app.yingjian.android.uitest")
        activity?.close()
        photos.deleteRecursively()
        snapshot.delete()
        File(app.cacheDir, "IncomingTickets").deleteRecursively()
        File(app.noBackupFilesDir, "journal.accounts").delete()
        prefs.edit().clear().commit()
    }

    private fun start(intent: Intent? = null) {
        activity = if (intent == null) ActivityScenario.launch(MainActivity::class.java) else ActivityScenario.launch(intent)
        activity!!.onActivity { model = ViewModelProvider(it)[JournalModel::class.java] }
        waitFor { state.shelf != null && !state.busy }
    }

    private fun scan(name: String = "month", send: Boolean = false) {
        val input = uri(name)
        onMain { model.readTicket(input) }
        if (send) click("sendTicket")
        waitFor { editor.ticket.progress.isEmpty() }
        assertNotNull(editor.ticket.notice, editor.ticket.image)
    }

    private fun cloud(server: MockWebServer) {
        server.start()
        val store = LibraryStore(app)
        store.load()
        store.saveVision(Preferences(visionMode = "cloud", visionProvider = "custom",
            visionCustomBaseURL = "http://127.0.0.1:${server.port}/v1", visionModels = mapOf("custom" to "screen-vl")),
            mapOf("custom" to "ticket-key"))
    }

    @Test fun longPressAndReaderSettingsPreserveDraft() {
        snapshot.writeText(sample)
        start()
        node("add").performTouchInput { longClick() }
        node("quickAlbum").assertIsDisplayed()
        node("quickCamera").assertIsDisplayed()
        click("quickManual")
        node("title").performTextInput("待核对的电影")
        node("scanSettings").performScrollTo().performClick()
        node("localEngine").assertIsDisplayed()
        click("visionMode1")
        node("provider").assertIsDisplayed()
        click("visionMode0")
        click("panelDone")
        node("scan-album")
        assertEquals("待核对的电影", editor.draft.title)
        assertEquals("local", model.settings.visionMode)
        assertNull(editor.ticket.image)
    }

    @Test fun deletionKeepsPhotoUntilDismissalOrTimeout() {
        snapshot.writeText(sample)
        start()
        photos.mkdirs()
        val first = ticket("month").copyTo(model.photos.file("p09"))
        val second = ticket("turned").copyTo(model.photos.file("p08"))
        fun remove(id: String) {
            onMain { model.delete(id) }
            waitFor { !state.busy && state.undo?.record?.id == id }
        }
        remove("p09")
        assertTrue(first.exists())
        click("undo")
        waitFor { !state.busy && state.undo == null }
        assertTrue(first.exists())
        remove("p09")
        onMain { model.dismissUndo() }
        waitFor { !first.exists() }
        assertTrue(second.exists())
        remove("p08")
        assertTrue(second.exists())
        waitFor { state.undo == null && !second.exists() }
        assertTrue(model.photos.ids().isEmpty())
    }

    @Test fun clipboardReviewCompleteUndoAndArchive() {
        val original = JSONObject(sample).put("schema", 6)
        original.getJSONArray("records").getJSONObject(8).put("customFields", org.json.JSONArray()
            .put(JSONObject().put("name", "同行人").put("value", "小林")))
        snapshot.writeText(original.toString())
        start()
        click("add")
        val source = uri("month")
        onMain { app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newUri(app.contentResolver, "样票", source)) }
        click("scan-paste")
        node("complete")
        assertEquals("晚风吹过", editor.draft.title)
        assertEquals("2026.07.18", editor.draft.date)
        assertEquals("6排9座", editor.draft.seat)
        assertEquals(3000, editor.ticket.image!!.width)
        click("original")
        node("zoomTicket").performTouchInput { doubleClick() }
        click("closePhoto")
        node("note").performScrollTo().performTextInput("新增草稿")
        node("complete").performScrollTo().performClick()
        assertEquals("p09", editor.id)
        assertEquals("新增草稿", editor.before?.note)
        assertEquals("", editor.draft.note)
        assertEquals("小林", editor.draft.customFields.single().value)
        node("undoComplete").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("新增草稿", editor.draft.note)
        assertTrue(editor.draft.customFields.isEmpty())
        node("complete").performScrollTo().assertIsDisplayed().performClick()
        click("save")
        waitFor { state.editing == null }
        val library = state.shelf!!.library
        assertEquals(36, library.items.size)
        assertEquals("2026.07.18", library.byId.getValue("p09").record.date)
        assertEquals("小林", library.byId.getValue("p09").record.customFields.single().value)
        val photo = BitmapFactory.decodeFile(File(photos, "p09.jpg").path)
        assertEquals(2000, photo.width)
        val qr = (1440..1820).map { Color.red(photo.getPixel(it, 690)) }
        assertTrue(qr.min() < 25 && qr.max() > 235)
        assertFalse(snapshot.readText().contains("TicketPhotos"))
        onMain { model.open("p09") }
        node("archivedTicket").performScrollTo().performClick()
        click("closePhoto")
        click("edit")
        click("removePhoto")
        click("cancel")
        node("archivedTicket")
        assertTrue(File(photos, "p09.jpg").isFile)
        click("edit")
        click("removePhoto")
        click("save")
        waitFor { state.editing == null }
        assertFalse(File(photos, "p09.jpg").exists())
    }

    @Test fun coldAndWarmSharesWaitForDraftAndRespectExif() {
        start(share("turned"))
        waitFor { state.editing?.ticket?.review != null }
        assertEquals("月光邮局", editor.draft.title)
        assertEquals(3000, editor.ticket.image!!.width)
        assertEquals("2026.10.08", editor.draft.date)
        node("title").performScrollTo().performTextReplacement("正在核对")
        app.startActivity(share("month"))
        node("waiting")
        assertEquals("正在核对", editor.draft.title)
        activity!!.recreate()
        node("waiting")
        assertEquals(1, state.waiting)
        click("cancel")
        waitFor { state.editing?.draft?.title == "晚风吹过" }
        assertEquals(0, state.waiting)
        assertTrue(model.photos.waiting().isEmpty())
        click("archive")
        click("save")
        waitFor { state.editing == null }
        assertTrue(model.photos.ids().isEmpty())
        assertEquals(1, state.shelf!!.library.items.size)
    }

    @Test fun receiptFailureOnlyRetriesImageAndLearnsAfterSave() {
        start()
        click("add")
        scan()
        node("cinema").performScrollTo().performTextReplacement("南城影院")
        assertNull(model.settings.ticketAliases)
        photos.writeText("占用目录")
        click("save")
        node("retryPhoto")
        val id = state.shelf!!.library.items.single().id
        assertEquals(id, editor.ticket.pendingId)
        assertNull(model.settings.ticketAliases)
        val snapshotAfterSave = snapshot.readText()
        assertTrue(photos.delete())
        click("retryPhoto")
        waitFor { state.editing == null }
        assertEquals(snapshotAfterSave, snapshot.readText())
        assertEquals(listOf(id), model.photos.ids())
        click("add")
        scan()
        assertEquals("南城影院", editor.draft.cinema)
        click("cinemaChoice")
        assertEquals("示例影城（测试广场店）", editor.draft.cinema)
        click("cancel")
        assertTrue(model.settings.ticketAliases.toString().contains("南城影院"))
    }

    @Test fun skipFailedArchiveThenContinueAndReplaceOnlyOnSave() {
        start()
        click("add")
        scan()
        photos.writeText("占用目录")
        node("saveNext").performScrollTo().performClick()
        node("skipPhoto").performClick()
        waitFor { state.editing?.lastAdded != null }
        assertEquals("", editor.draft.title)
        assertNull(editor.ticket.image)
        assertTrue(editor.ticket.archive)
        assertTrue(photos.delete())
        click("cancel")
        val film = state.shelf!!.library.items.single()
        onMain { model.edit(film) }
        scan("turned")
        assertEquals(film.record.title, editor.draft.title)
        assertFalse(model.photos.file(film.id).exists())
        click("save")
        waitFor { state.editing == null }
        assertTrue(model.photos.file(film.id).exists())
        assertEquals(1, state.shelf!!.library.items.size)
    }


    @Test fun sharedTicketNeedsApprovalAndLocalChoiceSendsNothing() {
        MockWebServer().use { server ->
            cloud(server)
            start(share("month"))
            node("localTicket").assertIsDisplayed()
            compose.onNodeWithText("127.0.0.1:${server.port}", substring = true).assertIsDisplayed()
            assertEquals(0, server.requestCount)
            click("localTicket")
            waitFor { editor.ticket.progress.isEmpty() }
            assertEquals("local", editor.ticket.review?.source)
            assertEquals("晚风吹过", editor.draft.title)
            assertTrue(editor.ticket.notice.contains("未上传"))
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun bothCodesMaskedInActualRequestButClearInLocalArchive() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"```json\n{\"title\":\"晚风吹过\",\"seat\":\"A3\"}\n```"}}]}"""))
            cloud(server)
            start()
            click("add")
            scan(send = true)
            val request = requireNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            assertEquals("/v1/chat/completions", request.path)
            val content = JSONObject(request.body.readUtf8()).getJSONArray("messages").getJSONObject(0).getJSONArray("content")
            assertTrue(content.getJSONObject(1).getString("text").contains("晚风吹过"))
            val data = Base64.decode(content.getJSONObject(0).getJSONObject("image_url").getString("url").substringAfter(","), Base64.DEFAULT)
            val masked = BitmapFactory.decodeByteArray(data,0,data.size)
            assertEquals(1600, masked.width)
            // 按合成票上的两个码区取样，覆盖黑白相间的图案和边缘留白。
            for (box in listOf(Rect(1130, 389, 1468, 729), Rect(196, 758, 881, 910))) {
                for (x in box.left..box.right step 9) for (y in box.top..box.bottom step 9) {
                    assertTrue("漏遮 ($x, $y)", Color.red(masked.getPixel(x, y)) < 18)
                }
            }
            assertEquals("cloud", editor.ticket.review?.source)
            assertEquals("2026.07.18", editor.draft.date)
            assertEquals("A3", editor.draft.seat)
            assertEquals("", editor.draft.priceText)
            assertEquals("", editor.draft.hall)
            node("mark-date").assertContentDescriptionEquals("待核对")
            click("save")
            waitFor { state.editing == null }
            val stored = BitmapFactory.decodeFile(model.photos.file(state.shelf!!.library.items.single().id).path)
            for (x in listOf(200..1140, 1440..1820)) {
                val y = if (x.first == 200) 1040 else 580
                val row = x.map { Color.red(stored.getPixel(it, y)) }
                assertTrue(row.min() < 25 && row.max() > 235)
            }
            val store = LibraryStore(app)
            store.load()
            val backup = store.export(ExportKind.Backup)
            assertFalse(backup.contains("ticket-key"))
            assertFalse(backup.contains("TicketPhotos"))
            assertFalse(backup.contains("base64"))
        }
    }

    @Test fun missingOrInvalidCodeBoundsNeverReachNetwork() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(500))
            cloud(server)
            start()
            val image = uprightTicket(ticket("month"))
            val shelf = state.shelf!!
            runBlocking(Dispatchers.IO) {
                for (failure in listOf(false, true)) {
                    val scan = TicketReader().read(image, shelf.library, shelf.options.providers, model.settings,
                        model.keys, "[]", { if (failure) error("识码失败") else listOf(Rect(80,80,80,100)) },
                        approveUpload = { error("遮盖失败时不应询问上传") }) {}
                    assertTrue(scan.notice.contains("未上传"))
                    assertEquals("晚风吹过", scan.review.fields["title"])
                    assertEquals("local", scan.review.source)
                }
            }
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun tiltedTicketKeepsTheOriginalAndReadsTheScreening() {
        start()
        val paper = uprightTicket(ticket("camera"))
        val matrix = Matrix().apply { setRotate(18f) }
        val tilted = Bitmap.createBitmap(paper, 0, 0, paper.width, paper.height, matrix, true)
        paper.recycle()
        val shelf = state.shelf!!
        val previous = tilted.copy(Bitmap.Config.ARGB_8888, false)
        try {
            val scan = runBlocking(Dispatchers.IO) {
                TicketReader().read(tilted, shelf.library, shelf.options.providers, model.settings,
                    model.keys, "[]", approveUpload = { error("本机识别不应询问上传") }) {}
            }
            assertEquals("local", scan.review.source)
            assertEquals("2026.10.08", scan.review.fields["date"])
            assertEquals("3号厅", scan.review.fields["hall"])
            assertEquals("6排9座", scan.review.fields["seat"])
            assertTrue(tilted.sameAs(previous))
        } finally {
            previous.recycle()
            tilted.recycle()
        }
    }

    @Test fun centeredPaperTicketUsesTheTextAreaForTitle() {
        start()
        click("add")
        scan("camera")
        assertEquals("月光邮局", editor.draft.title)
        assertEquals("2026.10.08", editor.draft.date)
        assertEquals("6排9座", editor.draft.seat)
        assertEquals(1280, editor.ticket.image!!.height)
        node("mark-title").assertContentDescriptionEquals("待核对")
        node("title").performTextReplacement("核对后的片名")
        compose.onNodeWithTag("mark-title").assertDoesNotExist()
    }

    @Test fun cloudTimeoutFallsBackToLocalAndCanRetry() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(504))
            server.enqueue(MockResponse().setResponseCode(401))
            cloud(server)
            start()
            click("add")
            scan(send = true)
            assertEquals("local", editor.ticket.review?.source)
            assertEquals("晚风吹过", editor.draft.title)
            assertTrue(editor.ticket.notice.contains("云端"))
            click("rescan")
            click("sendTicket")
            waitFor { editor.ticket.notice.contains("Key") }
            assertEquals("68", editor.draft.priceText)
            click("scanSettings")
            click("panelDone")
            assertEquals("晚风吹过", editor.draft.title)
        }
    }

    @Test fun cancellationDoesNotFillOrSaveTheDraft() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            cloud(server)
            start()
            click("add")
            node("title").performTextInput("正在填写")
            val input = uri("month")
            onMain { model.readTicket(input) }
            click("sendTicket")
            waitFor { server.requestCount == 1 }
            click("cancelScan")
            waitFor { editor.ticket.progress.isEmpty() }
            assertEquals("正在填写", editor.draft.title)
            assertNull(editor.ticket.review)
            click("cancel")
            waitFor { state.editing == null }
            assertTrue(state.shelf!!.library.items.isEmpty())
            assertTrue(model.photos.ids().isEmpty())
        }
    }
}
