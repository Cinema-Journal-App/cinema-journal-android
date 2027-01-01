package app.yingjian.android

import android.app.Application
import android.net.Uri
import java.io.File
import java.io.IOException
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import app.yingjian.core.webdavSync
import app.yingjian.core.CancelCheck
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Page { Home, Stats, StatsYear, Visits, Share, Screening, Search, Cinemas, Merges, Map, Cinema, ChangeCinema, Location, Titles, Detail, Editor, Poster, Settings, Sync, Keys, Vision, Privacy }
data class SyncStatus(
    val configured: Boolean = false, val running: Boolean = false, val error: String? = null,
    val lastSuccess: Long = 0, val pending: Boolean = false
)
enum class ThemeStyle(val key: String, val caption: String, val summary: String) {
    Paper("paper", "纸墨", "通透毛玻璃与轻盈排版"),
    Cinema("cinema", "放映厅", "温润陶瓷顶栏与亮橙釉面按键");

    companion object {
        fun parse(key: String?) = entries.firstOrNull { it.key == key } ?: Paper
    }
}

enum class Appearance(val caption: String) { System("跟随系统"), Light("浅色"), Dark("深色") }

data class PosterColumns(val compact: Int = 0, val wide: Int = 0)

data class Browsing(
    val ids: List<String>, val current: String, val origin: Page,
    val featured: String? = null, val initialId: String = current
)
data class Editing(
    val id: String = "", val draft: Draft = Draft(), val lastAdded: String? = null,
    val duplicate: Movie? = null, val keepOpen: Boolean = false, val removedElsewhere: Boolean = false,
    val ticket: TicketEntry = TicketEntry(), val before: Draft? = null, val lastCompleted: Boolean = false
)

data class JournalState(
    val appearance: Appearance, val tickets: Boolean, val posterColumns: PosterColumns,
    val shelf: Shelf? = null, val busy: Boolean = false, val error: String? = null,
    val detail: Browsing? = null, val editing: Editing? = null,
    val undo: Deleted? = null, val returnTo: String? = null,
    val visits: VisitGroup? = null, val sharing: ShareTarget? = null, val screening: Screening? = null,
    val tool: Page? = null, val statsYear: Int? = null, val posterFor: String? = null,
    val venuePages: List<Page> = emptyList(), val cinema: String? = null,
    val ignoredCinemas: Set<String> = emptySet(), val venueTask: VenueTask? = null,
    val ignoredTitles: Set<String> = emptySet(), val photoRevision: Int = 0, val waiting: Int = 0,
    val panels: List<Page> = emptyList(), val sync: SyncStatus = SyncStatus(),
    val preview: ImportPreview? = null, val notice: String? = null,
    val themeStyle: ThemeStyle = ThemeStyle.Paper
) {
    val panel get() = panels.lastOrNull()
    val screens get() = buildList {
        add(Page.Home)
        tool?.let { add(it) }
        if (statsYear != null) add(Page.StatsYear)
        if (visits != null) add(Page.Visits)
        addAll(venuePages)
        if (detail != null) add(Page.Detail)
        if (editing != null) add(Page.Editor)
        if (posterFor != null) add(Page.Poster)
        addAll(panels)
        if (sharing != null) add(Page.Share)
        if (screening != null) add(Page.Screening)
    }
}

class JournalModel(application: Application) : AndroidViewModel(application) {
    private val store = LibraryStore(application)
    private val resolver = application.contentResolver
    val photos = TicketPhotos(application)
    private val inbox = ArrayDeque<File>()
    private val receiveLock = Mutex()
    private var scanJob: Job? = null
    private var reader: TicketReader? = null
    private val writes = Mutex()
    private var autoJob: Job? = null
    private var lastPull: Long? = null
    @Volatile private var active: AtomicBoolean? = null
    val forms = SettingsForms()
    val catalog = FilmCatalog.shared(application.cacheDir)
    val matcher = PosterMatcher(viewModelScope, ::applyPosters)
    var search = SearchSession()
        private set
    private val ignoredTitles get() = (settings.ignoredTitleFixes.orEmpty() + settings.ignoredMatchReviews.orEmpty()).toSet()
    val keys get() = store.keys
    val settings get() = store.preferences
    private val prefs = application.getSharedPreferences("journal", 0)
    private val flow = MutableStateFlow(JournalState(
        Appearance.entries.firstOrNull { it.name == prefs.getString("appearance", "") } ?: Appearance.System,
        prefs.getBoolean("tickets", false),
        PosterColumns(prefs.getInt("posterColumns", 0), prefs.getInt("widePosterColumns", 0)),
        themeStyle = ThemeStyle.parse(prefs.getString("themeStyle", ""))
    ))
    val state = flow.asStateFlow()
    private var ui: JournalState
        get() = flow.value
        set(new) { flow.value = new }
    private var expiry: Job? = null

    init {
        viewModelScope.launch {
            receiveLock.withLock {
                inbox.addAll(withContext(Dispatchers.IO) { photos.waiting() })
                nextTicket()
            }
        }
        load()
    }

    private fun runAction(action: suspend () -> Unit) {
        if (ui.busy) return
        ui = ui.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                writes.withLock { action() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = reason(e)
                val hint = when {
                    e is StorageProblem -> reason
                    reason.startsWith("SchemaTooNew") -> "这份存档由新版影见创建，请更新应用后再读取。"
                    reason == "InvalidFormat" && ui.shelf == null -> "存档格式无法识别。原文件已保留，请检查后重试。"
                    reason == "InvalidFormat" -> "请检查片名和日期后重试。"
                    ui.shelf == null -> "未能读取片库，原文件已保留。请稍后重试。"
                    else -> "未能保存更改，请检查可用空间后重试。"
                }
                ui = ui.copy(error = hint)
            } finally {
                ui = ui.copy(busy = false)
                nextTicket()
            }
        }
    }

    fun load() = runAction {
        val shelf = withContext(Dispatchers.IO) { store.load() }
        ui = ui.copy(shelf = shelf, tickets = settings.tickets, appearance = settings.theme,
            sync = SyncStatus(configured = keys.sync != null, lastSuccess = store.lastSync))
        matchMissing()
        onActive()
    }

    fun refresh(shuffle: Boolean = false) {
        val shelf = ui.shelf ?: return
        if (!shuffle && shelf.today == localDay()) return
        runAction {
            val next = withContext(Dispatchers.Default) { store.refresh(if (shuffle) shelf.seed + 1 else 0) }
            ui = ui.copy(shelf = next)
        }
    }

    fun changeThemeStyle(style: ThemeStyle) {
        prefs.edit { putString("themeStyle", style.key) }
        ui = ui.copy(themeStyle = style)
    }

    fun changeTheme(appearance: Appearance) {
        if (ui.busy) return
        store.display(appearance, ui.tickets)
        ui = ui.copy(appearance = appearance)
    }

    fun toggleLayout() {
        val tickets = !ui.tickets
        if (ui.busy) return
        store.display(ui.appearance, tickets)
        ui = ui.copy(tickets = tickets)
    }

    fun changePosterColumns(wide: Boolean, count: Int) {
        val columns = ui.posterColumns
        prefs.edit { putInt(if (wide) "widePosterColumns" else "posterColumns", count) }
        ui = ui.copy(posterColumns = if (wide) columns.copy(wide = count) else columns.copy(compact = count))
    }

    fun find() {
        if (ui.busy) return
        search = SearchSession()
        ui = ui.copy(tool = Page.Search)
        val session = search
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) { photos.ids() }
            session.photos = found.filter { it in ui.shelf?.library?.byId.orEmpty() }
        }
    }

    fun stats() { if (!ui.busy) ui = ui.copy(tool = Page.Stats, statsYear = null) }
    fun openStatsYear(year: Int) { if (!ui.busy) ui = ui.copy(statsYear = year) }
    fun visits(title: String, ids: List<String>) {
        if (!ui.busy) ui = ui.copy(visits = VisitGroup(title, ids))
    }
    fun share(target: ShareTarget) { if (!ui.busy) ui = ui.copy(sharing = target) }
    fun play(year: Int? = null, start: String? = null, random: Boolean = false) {
        val films = ui.shelf?.library?.items ?: return
        val selected = if (year == null) films else films.filter { it.viewingYear == year }
        if (selected.isNotEmpty() && !ui.busy)
            ui = ui.copy(screening = Screening(selected, start, random))
    }

    fun titles() { if (!ui.busy) ui = ui.copy(tool = Page.Titles, ignoredTitles = ignoredTitles) }
    var places = VenueSession()
        private set
    val locator = CinemaLocator(application)
    fun venues(page: Page) {
        if (ui.busy || page in ui.venuePages) return
        if (ui.venuePages.isEmpty()) places = VenueSession()
        ui = ui.copy(venuePages = ui.venuePages + page, ignoredCinemas = settings.ignoredCinemaMerges.orEmpty().toSet())
    }
    fun cinema(key: String, location: Boolean = false) {
        if (ui.busy) return
        venues(if (location) Page.Location else Page.Cinema)
        ui = ui.copy(cinema = key)
    }
    fun reviseCinema(task: VenueTask) {
        if (ui.busy) return
        venues(Page.ChangeCinema)
        ui = ui.copy(venueTask = task)
    }
    suspend fun venueList(filter: VenueFilter): VenueDesk = withContext(Dispatchers.Default) {
        dataJson.decodeFromString(app.yingjian.core.cinemaDesk(store.payload, dataJson.encodeToString(filter)))
    }
    suspend fun venuePreview(edit: CinemaEdit): CinemaPreview = withContext(Dispatchers.Default) {
        dataJson.decodeFromString(app.yingjian.core.previewCinemaChange(store.payload, dataJson.encodeToString(edit)))
    }
    fun changeCinema(edit: CinemaEdit, preview: CinemaPreview) = runAction {
        if (preview != venuePreview(edit)) {
            ui = ui.copy(error = "场次或位置已经更新，请重新确认。")
            return@runAction
        }
        cleanup(JSONObject(dataJson.encodeToString(edit)))
        places.selected = preview.key
        if (places.city == edit.city && preview.region != edit.city) places.city = preview.region.ifEmpty { null }
        ui = ui.copy(cinema = preview.key, venuePages = ui.venuePages.dropLast(1))
    }
    fun correctLocation(venue: Venue, point: CinemaPoint?) = runAction {
        val shelf = ui.shelf ?: return@runAction
        val saved = withContext(Dispatchers.IO) { store.saveLocation(shelf, venue, point) }
        places.candidates.remove(venue.key)
        ui = ui.copy(shelf = saved, venuePages = ui.venuePages.dropLast(1))
        places.selected = venue.key
        changed()
    }
    fun ignoreCinema(id: String?) = runAction {
        withContext(Dispatchers.IO) { store.ignoreCinema(id) }
        ui = ui.copy(ignoredCinemas = settings.ignoredCinemaMerges.orEmpty().toSet())
    }
    fun pickPoster(title: String) { if (!ui.busy) ui = ui.copy(posterFor = title) }

    suspend fun searchRecords(filter: SearchFilter) = withContext(Dispatchers.Default) { store.search(filter) }
    suspend fun titleReport(query: String) = withContext(Dispatchers.Default) { store.titleReport(query) }
    suspend fun preview(titles: List<String>, target: String) = withContext(Dispatchers.Default) {
        store.previewTitles(titles, target)
    }

    fun ignoreTitle(id: String?) = runAction {
        withContext(Dispatchers.IO) { store.ignoreTitle(id) }
        ui = ui.copy(ignoredTitles = ignoredTitles)
    }

    private fun matchMissing(retry: Boolean = false) = matcher.enqueue(store.payload, keys.tmdb, retry)
    fun retryMatch() = matchMissing(true)

    private suspend fun cleanup(action: JSONObject) {
        val shelf = ui.shelf ?: return
        val updated = withContext(Dispatchers.IO) { store.cleanup(shelf, action) }
        if (updated !== shelf) {
            ui = ui.copy(shelf = updated)
            changed()
        }
    }

    private suspend fun applyPosters(key: String, matches: JSONObject) {
        try {
            writes.withLock {
                if (keys.tmdb == key) cleanup(JSONObject().put("action", "matchMissing").put("matches", matches))
            }
        } catch (e: StorageProblem) {
            ui = ui.copy(error = e.message)
        }
    }

    fun choosePoster(title: String, match: PosterMatch?) = runAction {
        val value = match?.let { JSONObject(dataJson.encodeToString(it)) } ?: JSONObject.NULL
        cleanup(JSONObject().put("action", "setPoster").put("title", title).put("match", value))
        ui = ui.copy(posterFor = null)
    }

    fun rename(titles: List<String>, target: String) = runAction {
        cleanup(JSONObject().put("action", "unifyTitles").put("titles", JSONArray(titles)).put("target", target))
        matchMissing()
    }

    fun openResult(id: String, ids: List<String>) {
        if (!ui.busy && ui.shelf?.library?.byId?.contains(id) == true && id in ids)
            ui = ui.copy(detail = Browsing(ids, id, ui.screens.last()))
    }

    fun open(id: String, featured: Boolean = false) {
        val library = ui.shelf?.library ?: return
        if (ui.busy || id !in library.byId) return
        ui = ui.copy(detail = Browsing(library.items.map { it.id }, id, Page.Home, id.takeIf { featured }))
    }

    private var coverRequest: Job? = null
    fun homeFromCover() {
        coverRequest?.cancel()
        if (ui.editing != null || ui.panel != null || ui.posterFor != null || ui.preview != null ||
            ui.venuePages.lastOrNull() in listOf(Page.ChangeCinema, Page.Location)) return
        ui = ui.copy(tool = null, visits = null, venuePages = emptyList(), detail = null, sharing = null, screening = null)
    }

    fun openFromCover(id: String) {
        coverRequest?.cancel()
        coverRequest = viewModelScope.launch {
            // 冷启动等片库就绪，已有表单先留给用户完成。
            state.first { !it.busy && it.shelf != null && it.editing == null && it.posterFor == null &&
                it.panel == null && it.preview == null && it.venuePages.lastOrNull() !in listOf(Page.ChangeCinema, Page.Location) }
            val library = ui.shelf?.library ?: return@launch
            if (id !in library.byId) {
                ui = ui.copy(error = "这场观影记录已不存在。")
                return@launch
            }
            val base = ui.copy(screening = null, sharing = null, detail = null)
            ui = base.copy(detail = Browsing(library.items.map { it.id }, id, base.screens.last()))
        }
    }

    fun view(id: String) { ui.detail?.let { ui = ui.copy(detail = it.copy(current = id)) } }
    fun returned(id: String) { if (ui.returnTo == id) ui = ui.copy(returnTo = null) }
    fun clearError() { ui = ui.copy(error = null); nextTicket() }
    fun edit(film: Film? = null, action: TicketAction? = null) {
        if (!ui.busy) ui = ui.copy(editing = Editing(film?.id.orEmpty(), film?.draft() ?: Draft(),
            ticket = TicketEntry(action = action)))
    }

    fun back() {
        if (ui.busy) return
        when {
            ui.screening != null -> ui = ui.copy(screening = null)
            ui.sharing != null -> ui = ui.copy(sharing = null)
            ui.preview != null -> ui = ui.copy(preview = null)
            ui.panel != null -> closeForm()
            ui.posterFor != null -> ui = ui.copy(posterFor = null)
            ui.editing != null -> {
                if (ui.editing?.ticket?.pendingId != null) return
                cancelScan()
                ui = ui.copy(editing = null)
            }
            ui.detail != null -> ui = ui.copy(returnTo = ui.detail?.current.takeIf { ui.tool == null && ui.venuePages.isEmpty() }, detail = null)
            ui.venuePages.isNotEmpty() -> ui = ui.copy(venuePages = ui.venuePages.dropLast(1))
            ui.visits != null -> ui = ui.copy(visits = null)
            ui.statsYear != null -> ui = ui.copy(statsYear = null)
            ui.tool != null -> ui = ui.copy(tool = null, notice = null)
        }
        nextTicket()
    }

    fun revise(draft: Draft) {
        val editor = ui.editing ?: return
        if (!ui.busy) ui = ui.copy(editing = editor.copy(draft = draft, duplicate = null))
    }

    fun dismissDuplicate() { ui = ui.copy(editing = ui.editing?.copy(duplicate = null)) }

    fun save(keepOpen: Boolean, confirmed: Boolean = false) {
        val editor = ui.editing ?: return
        if (editor.draft.title.isBlank() || editor.ticket.progress.isNotEmpty() || editor.ticket.pendingId != null) return
        runAction {
            val shelf = ui.shelf ?: return@runAction
            if (editor.id != ui.editing?.id) return@runAction
            if (editor.before != null && shelf.library.byId[editor.id]?.record != editor.ticket.review?.completion?.original) {
                ui = ui.copy(error = "原记录已更改，请重新识别后补全。")
                return@runAction
            }
            val check = withContext(Dispatchers.Default) { store.prepare(editor.draft, editor.id) }
            if (!confirmed && check.duplicate != null) {
                ui = ui.copy(editing = editor.copy(duplicate = check.duplicate, keepOpen = keepOpen))
                return@runAction
            }
            dismissDuplicate()
            val commit = withContext(Dispatchers.IO) { store.save(shelf, check.record) }
            ui = ui.copy(shelf = commit.shelf)
            if (commit.shelf !== shelf) { changed(); matchMissing() }
            finishEntry(editor.copy(keepOpen = keepOpen, duplicate = null), commit.id)
        }
    }

    private suspend fun finishEntry(editor: Editing, id: String, skipPhoto: Boolean = false) {
        val ticket = editor.ticket
        if (!skipPhoto && (ticket.remove || (ticket.image != null && ticket.archive))) {
            try {
                withContext(Dispatchers.IO) {
                    if (ticket.remove) photos.remove(id) else photos.save(id, requireNotNull(ticket.image))
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                ui = ui.copy(editing = editor.copy(ticket = ticket.copy(pendingId = id)))
                return
            }
            ui = ui.copy(photoRevision = ui.photoRevision + 1)
            search.photos = if (ticket.remove) search.photos - id else (search.photos + id).distinct()
        }
        val saved = ui.shelf?.library?.byId?.get(id)?.record
        if (saved != null && ticket.review != null) {
            try {
                withContext(Dispatchers.IO) { store.learnAliases(ticket.review, saved) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                ui = ui.copy(error = "记录已保存，但未记住票面别名。请检查可用空间。")
            }
        }
        val next = if (editor.keepOpen && inbox.isEmpty())
            Editing(lastAdded = saved?.title ?: editor.draft.title.trim(), lastCompleted = editor.before != null) else null
        ui = ui.copy(editing = next)
    }

    fun retryPhoto(skip: Boolean) {
        val editor = ui.editing ?: return
        val id = editor.ticket.pendingId ?: return
        runAction { finishEntry(editor, id, skip) }
    }

    fun shareUnavailable() { ui = ui.copy(error = "无法读取分享的图片，请重新分享或从相册选择。") }

    fun receivePhoto(uri: Uri) {
        viewModelScope.launch {
            receiveLock.withLock {
                try {
                    inbox.addLast(withContext(Dispatchers.IO) { photos.receive(uri) })
                    nextTicket()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    shareUnavailable()
                }
            }
        }
    }

    private fun nextTicket() {
        if (inbox.isNotEmpty() && ui.shelf != null && !ui.busy && ui.editing == null &&
            ui.panel == null && ui.posterFor == null && ui.error == null && ui.sharing == null && ui.screening == null) {
            ui = ui.copy(editing = Editing())
            readTicket(file = inbox.removeFirst())
        }
        ui = ui.copy(waiting = inbox.size)
    }

    fun updateTicket(change: (TicketEntry) -> TicketEntry) {
        val editor = ui.editing ?: return
        ui = ui.copy(editing = editor.copy(ticket = change(editor.ticket)))
    }

    fun cancelScan() {
        scanJob?.cancel()
        reader?.cancel()
        updateTicket { it.copy(progress = "", notice = "已取消识别，可手动填写或重识。") }
    }

    fun completeTicket() {
        val editor = ui.editing ?: return
        if (editor.before != null) {
            ui = ui.copy(editing = editor.copy(draft = editor.before, before = null, id = ""))
            return
        }
        val match = editor.ticket.review?.completion ?: return
        val film = ui.shelf?.library?.byId?.get(match.original.id)
        if (film?.record != match.original) {
            ui = ui.copy(error = "原记录已更改，请重新识别后补全。")
            return
        }
        ui = ui.copy(editing = editor.copy(id = film.id, before = editor.draft, draft = film.draft().fill(match.fields)))
    }

    private suspend fun confirmCloudUpload(recipient: String): Boolean = withContext(Dispatchers.Main) {
        val request = CloudUpload(recipient)
        updateTicket { it.copy(upload = request) }
        try {
            request.decision.await()
        } finally {
            updateTicket { if (it.upload === request) it.copy(upload = null) else it }
        }
    }

    fun readTicket(uri: Uri? = null, file: File? = null) {
        val editor = ui.editing ?: return
        val shelf = ui.shelf ?: return
        val replacement = editor.id.isNotEmpty() && editor.before == null
        val scanner = TicketReader()
        scanJob?.cancel()
        reader?.cancel()
        reader = scanner
        updateTicket { it.copy(progress = "正在读取图片…", notice = "", action = null) }
        scanJob = viewModelScope.launch {
            try {
                val photo = if (uri == null && file == null) requireNotNull(editor.ticket.image)
                    else withContext(Dispatchers.IO) {
                        val source = file ?: photos.receive(requireNotNull(uri))
                        try { uprightTicket(source) } finally { source.delete() }
                    }
                if (replacement) {
                    updateTicket { TicketEntry(image = photo) }
                    return@launch
                }
                val current = ui.editing ?: return@launch
                val started = TicketEntry(image = photo, archive = current.ticket.archive, progress = "正在识别…")
                ui = ui.copy(editing = current.copy(id = "", before = null, draft = current.before ?: current.draft,
                    duplicate = null, ticket = started))
                val settings = settings
                val credentials = keys
                val payload = store.payload
                val result = withContext(Dispatchers.IO) {
                    scanner.read(photo, shelf.library, shelf.options.providers, settings, credentials,
                        JSONObject(payload).getJSONArray("records").toString(), approveUpload = ::confirmCloudUpload) { progress ->
                        withContext(Dispatchers.Main) { updateTicket { it.copy(progress = progress) } }
                    }
                }
                val activeEditor = ui.editing ?: return@launch
                val review = result.review.takeIf { it.fields.isNotEmpty() }
                val done = activeEditor.ticket.copy(progress = "", notice = result.notice, engine = result.engine, review = review)
                ui = ui.copy(editing = activeEditor.copy(ticket = done,
                    draft = activeEditor.draft.fill(review?.fields.orEmpty())))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                updateTicket { it.copy(progress = "", notice = "未能读取这张票，请换一张或手动填写。") }
            } finally {
                if (reader === scanner) reader = null
            }
        }
    }

    fun delete(id: String) {
        val shelf = ui.shelf ?: return
        runAction {
            val commit = withContext(Dispatchers.IO) { store.delete(shelf, id) }
            dismissUndo()
            ui = ui.copy(shelf = commit.shelf, detail = null, undo = commit.deletion)
            changed()
            matchMissing()
            expiry = viewModelScope.launch {
                delay(6_000)
                dismissUndo()
            }
        }
    }

    private fun clearUndo() {
        expiry?.cancel()
        ui = ui.copy(undo = null)
    }

    fun dismissUndo() {
        val id = ui.undo?.record?.id ?: return
        clearUndo()
        viewModelScope.launch {
            writes.withLock {
                // 撤销、导入或同步已恢复同一场时，原图继续跟随记录。
                if (ui.shelf?.library?.byId?.containsKey(id) != false) return@withLock
                try {
                    withContext(Dispatchers.IO) { photos.remove(id) }
                    search.photos = search.photos - id
                    ui = ui.copy(photoRevision = ui.photoRevision + 1)
                } catch (_: IOException) {
                    ui = ui.copy(error = "记录已删除，但未能移除本机票根原图。")
                }
            }
        }
    }

    fun undo() {
        val shelf = ui.shelf ?: return
        val removed = ui.undo ?: return
        runAction {
            val commit = withContext(Dispatchers.IO) { store.undo(shelf, removed) }
            clearUndo()
            ui = ui.copy(shelf = commit.shelf, returnTo = removed.record.id.takeIf { ui.tool == null && ui.venuePages.isEmpty() })
            changed()
            matchMissing()
        }
    }

    fun panel(page: Page) {
        if (ui.busy || ui.panel == page) return
        forms.load(page, keys, settings)
        ui = ui.copy(panels = ui.panels + page, notice = null)
    }

    private fun closeForm() {
        forms.clear()
        ui = ui.copy(panels = ui.panels.dropLast(1), notice = null)
    }

    fun saveKeys() = runAction {
        val tmdb = forms.tmdb
        val omdb = forms.omdb
        val modified = withContext(Dispatchers.IO) { store.saveMovieKeys(tmdb, omdb) }
        closeForm()
        if (modified) changed()
        matchMissing(true)
    }

    fun saveVision() = runAction {
        val next = forms.vision
        val nextKeys = forms.providerKeys
        withContext(Dispatchers.IO) { store.saveVision(next, nextKeys) }
        closeForm()
    }

    fun configure(now: Boolean) {
        val config = forms.config.trimmed()
        if (!config.filled) return
        if (!allowedEndpoint(config.url)) {
            ui = ui.copy(error = "请填写完整的 HTTPS 目录地址，用户名和密码请单独填写。")
            return
        }
        runAction {
            val result = withContext(Dispatchers.IO) { store.configure(config) { active?.set(true) } }
            if (result.invalidate) lastPull = null
            if (result.invalidate || !config.autoSync) autoJob?.cancel()
            ui = ui.copy(sync = ui.sync.copy(
                configured = true, lastSuccess = store.lastSync, error = null,
                pending = result.invalidate || ui.sync.pending
            ))
            if (now) syncNow() else {
                closeForm()
                if (config.autoSync) schedule(false)
            }
        }
    }

    fun readFile(uri: Uri) = runAction {
        ui = ui.copy(notice = null)
        try {
            val preview = withContext(Dispatchers.IO) { resolver.readDocument(uri) }
            ui = ui.copy(preview = preview)
        } catch (ex: Exception) {
            if (ex is CancellationException || ex is StorageProblem) throw ex
            throw StorageProblem(when {
                reason(ex).startsWith("SchemaTooNew") -> "文件来自更高版本，请更新影见后再导入。"
                reason(ex) == "InvalidFormat" -> "无法识别文件。请选择影见完整备份、JSON 或 CSV。"
                else -> "无法读取所选文件，请确认文件可用后重试。"
            })
        }
    }

    fun export(uri: Uri, kind: ExportKind) = runAction {
        ui = ui.copy(notice = null)
        try {
            withContext(Dispatchers.IO) { resolver.writeDocument(uri, store.export(kind)) }
            ui = ui.copy(notice = "已导出${kind.prefix}。")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw StorageProblem("文件保存失败，请检查目标位置和可用空间。")
        }
    }

    fun applyImport(replace: Boolean) {
        val preview = ui.preview ?: return
        runAction {
            val seed = ui.shelf?.seed ?: 0
            val result = withContext(Dispatchers.IO) { store.applyImport(preview, replace, seed) }
            dismissUndo()
            val note = (if (replace) "已替换为 ${result.added} 场。" else
                "新增 ${result.added} 场，跳过重复 ${result.skipped} 场。") +
                (if (preview.dropped > 0) "另有 ${preview.dropped} 条无效记录。" else "") +
                (if (result.keptGateway) "已保留本机自定义网关。" else "")
            ui = ui.copy(shelf = result.shelf, preview = null, appearance = settings.theme,
                tickets = settings.tickets, notice = note, returnTo = result.shelf.library.items.firstOrNull()?.id)
            if (result.changed) changed()
            matchMissing()
        }
    }

    fun onActive() {
        if (ui.shelf == null || keys.sync?.autoSync != true) return
        val now = SystemClock.elapsedRealtime()
        if (lastPull?.let { now - it < 60_000 } == true) return
        lastPull = now
        schedule(true)
    }

    private fun changed() {
        if (keys.sync == null) return
        ui = ui.copy(sync = ui.sync.copy(pending = true))
        schedule(false)
    }

    private fun schedule(force: Boolean) {
        if (keys.sync?.autoSync != true) return
        autoJob?.cancel()
        autoJob = viewModelScope.launch {
            if (!force) delay(5_000)
            while (active != null) delay(5_000)
            if (keys.sync?.autoSync != true) return@launch
            autoJob = null
            startSync(force)
        }
    }

    fun syncNow() {
        autoJob?.cancel()
        startSync(true)
    }

    private fun startSync(force: Boolean) {
        if (active != null || keys.sync == null) return
        val cancelled = AtomicBoolean(false)
        active = cancelled
        ui = ui.copy(sync = ui.sync.copy(error = null, running = true))
        viewModelScope.launch {
            try {
                val input = writes.withLock {
                    if (cancelled.get()) return@launch
                    if (!force && !withContext(Dispatchers.Default) { store.needsPush() }) {
                        ui = ui.copy(sync = ui.sync.copy(pending = false))
                        return@launch
                    }
                    store.payload to dataJson.encodeToString(keys.sync)
                }
                val remote = withContext(Dispatchers.IO) {
                    webdavSync(input.second, input.first, transport, object : CancelCheck {
                        override fun shouldCancel() = cancelled.get()
                    })
                }
                writes.withLock {
                    if (cancelled.get()) return@launch
                    val seed = ui.shelf?.seed ?: 0
                    val result = withContext(Dispatchers.IO) { store.receive(remote, seed) }
                    val records = result.shelf.library.byId
                    val detail = ui.detail?.let { scope ->
                        val ids = scope.ids.filter { it in records }
                        if (ids.isEmpty()) null else {
                            val current = scope.current.takeIf { it in records }
                                ?: ids[scope.ids.indexOf(scope.current).coerceIn(ids.indices)]
                            scope.copy(ids = ids, current = current)
                        }
                    }
                    val editing = ui.editing?.let {
                        if (it.id.isNotEmpty() && it.id !in records) it.copy(id = "", removedElsewhere = true, before = null)
                        else it
                    }
                    ui = ui.copy(shelf = result.shelf, detail = detail, editing = editing, sync = ui.sync.copy(
                        error = null, lastSuccess = store.lastSync, pending = result.pending))
                    matchMissing()
                    if (result.pending && autoJob?.isActive != true) schedule(false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!cancelled.get()) ui = ui.copy(sync = ui.sync.copy(error = syncProblem(e)))
            } finally {
                active = null
                ui = ui.copy(sync = ui.sync.copy(running = false))
            }
        }
    }

    override fun onCleared() {
        active?.set(true)
        reader?.cancel()
        super.onCleared()
    }
}
