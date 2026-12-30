package app.yingjian.android

import android.content.Context
import androidx.core.content.edit
import app.yingjian.core.*
import org.json.JSONObject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun localDay(): String = SimpleDateFormat("yyyy.MM.dd", Locale.ROOT).format(Date())

@Serializable
data class RecordCustomField(val name: String, val value: String)

@Serializable
data class Movie(
    val id: String, val title: String, val date: String,
    val cinema: String, val hall: String, val seat: String, val region: String,
    val special: String?, val format: String, val note: String?,
    val price: Double?, val currency: String, val year: Int, val updatedAt: Long,
    val customFields: List<RecordCustomField> = emptyList()
)

@Serializable
data class Draft(
    val title: String = "", val date: String = localDay(),
    val cinema: String = "", val hall: String = "", val seat: String = "", val region: String = "",
    val special: String = "", val format: String = "2D", val note: String = "",
    val priceText: String = "", val currency: String = "CNY",
    val customFields: List<RecordCustomField> = emptyList()
)

@Serializable
data class Imprint(
    val chainLogo: String?, val filmLogo: String?, val hallLogo: String?,
    val primaryLogo: String?, val merged: Boolean, val listTint: String, val summarySounds: List<String>,
    val soundLogos: List<String>, val dimension: String?,
    val extra: String?, val variant: String?, val category: String, val tint: String,
    val filmColor: String, val hallColor: String
)

@Serializable
data class PosterMatch(val id: Long, val title: String, val poster: String?, val year: Int?)

@Serializable
data class Film(
    val record: Movie, val ordinal: Int, val yearOrdinal: Int, val viewingYear: Int,
    val month: Int, val upcoming: Boolean, val relativeDate: String?, val shortDate: String, val fullDate: String,
    val spokenDate: String, val spokenPrice: String,
    val shortFormat: String, val placeLine: String, val ticketNumber: String,
    val priceLabel: String, val priceText: String, val print: Imprint, val posterText: String,
    val vertical: Boolean, val topColor: String, val bottomColor: String,
    val poster: PosterMatch?, val posterUpdatedAt: Long?, val posterCaption: String
) {
    val id get() = record.id
    val spokenSummary: String
        get() = listOf(
            record.title, if (upcoming) "待看" else "", spokenDate,
            record.cinema.takeUnless { it == "?" || it == "？" }.orEmpty(),
            record.format, "票价$spokenPrice"
        ).filter { it.isNotBlank() }.joinToString("，")

    fun draft() = with(record) {
        Draft(title, date, cinema, hall, seat, region, special.orEmpty(), format, note.orEmpty(), priceText, currency, customFields)
    }
}

@Serializable
data class YearBlock(val year: Int, val start: Int, val count: Int, val spendLabel: String)

@Serializable
data class Feature(val id: String, val label: String, val caption: String)

@Serializable
data class Cinema(val key: String, val label: String, val name: String, val region: String, val halls: List<String>)

@Serializable
data class Library(
    val items: List<Film>, val sections: List<YearBlock>, val featured: List<Feature>,
    val canShuffle: Boolean, val cinemas: List<Cinema>, val regions: List<String>, val regionCount: Int, val cinemaCount: Int,
    val formats: List<String>, val regionByCinema: Map<String, String>,
    val customFieldNames: List<String> = emptyList()
) {
    // 统计随片库快照一起更新，0 与年份分页的“全部年份”一致。
    internal val reports by lazy { java.util.concurrent.ConcurrentHashMap<Int, Statistics>() }
    val byId: Map<String, Film> by lazy { items.associateBy { it.id } }
    val byCinema: Map<String, Cinema> by lazy { cinemas.associateBy { it.key } }
    val cinemaNames by lazy { cinemas.map { it.name }.distinct() }

    fun halls(draft: Draft) = byCinema["${draft.region.trim()}\n${draft.cinema.trim()}"]?.halls.orEmpty()
}

@Serializable
data class Options(
    val formats: List<String>, val specialHalls: List<String>,
    val currencies: List<String>, val currencyNames: List<String>, val providers: List<Provider>
)

@Serializable
data class Prepared(val record: Movie, val duplicate: Movie?)

@Serializable
data class Deleted(val record: Movie, val deletedAt: Long)

@Serializable
private data class Mutation(val id: String, val changed: Boolean, val deletion: Deleted?, val payloadJson: String)

// 位置校正也会产生新快照，即使场次列表和影片信息完全相同。
class Shelf(val library: Library, val options: Options, val today: String, val seed: Long) {
    internal var venueDesk: VenueDesk? = null
}
data class Commit(val shelf: Shelf, val deletion: Deleted?, val id: String)

// 只有这个对象持有原始快照。新快照成功写入后才发布界面数据。
internal fun loadCoverFilms(directory: String): List<Film> {
    val snapshot = localStoreLoad(directory, false, "", "")
    return dataJson.decodeFromString<Library>(buildLibrary(snapshot, localDay(), 0)).items
}

class LibraryStore(context: Context) {
    private val directory = context.filesDir.path
    private val vault = CredentialStore(context)
    private val prefs = context.getSharedPreferences("journal", 0)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    lateinit var payload: String
        private set
    var keys = Credentials()
        private set
    var preferences = Preferences()
        private set
    var lastSync = 0L
        private set
    private var syncedKey: String? = null
    private val options by lazy { json.decodeFromString<Options>(recordOptions()) }

    private fun read(input: String, day: String, seed: Long): Shelf {
        val library = json.decodeFromString<Library>(buildLibrary(input, day, seed))
        library.byId
        library.byCinema
        return Shelf(library, options, day, seed)
    }

    fun load(): Shelf {
        keys = vault.read()
        preferences = dataJson.decodeFromString<Preferences>(prefs.getString("options", null) ?: "{}").copy(
            appearance = prefs.getString("appearance", null)?.lowercase() ?: "system",
            homeLayout = if (prefs.getBoolean("tickets", false)) "tickets" else "wall"
        )
        lastSync = prefs.getLong("lastSync", 0)
        val input = localStoreLoad(directory, keys.syncKeys, keys.tmdb, keys.omdb)
        val shelf = read(input, localDay(), 0)
        payload = input
        return shelf
    }

    fun refresh(seed: Long): Shelf = read(payload, localDay(), seed)

    fun prepare(draft: Draft, id: String): Prepared {
        val prepared = json.decodeFromString<Prepared>(prepareRecord(payload, json.encodeToString(draft), id))
        val filled = draft.customFields.count { it.name.isNotBlank() || it.value.isNotBlank() }
        if (prepared.record.customFields.size != filled) {
            throw StorageProblem("当前版本无法完整保存自定义栏。请先复制填写的内容，再更新影见。")
        }
        return prepared
    }

    fun save(shelf: Shelf, record: Movie) = commit(shelf, buildJsonObject {
        put("action", "save")
        put("record", json.encodeToJsonElement(record))
    }.toString())

    fun delete(shelf: Shelf, id: String) = commit(shelf, buildJsonObject {
        put("action", "delete")
        put("id", id)
    }.toString())

    fun undo(shelf: Shelf, deleted: Deleted) = commit(shelf, buildJsonObject {
        put("action", "undo")
        put("deletion", json.encodeToJsonElement(deleted))
    }.toString())

    private fun commit(shelf: Shelf, action: String): Commit {
        val result = json.decodeFromString<Mutation>(applyRecordChange(payload, action, System.currentTimeMillis()))
        if (!result.changed) return Commit(shelf, null, result.id)
        val next = read(result.payloadJson, localDay(), shelf.seed)
        persist(result.payloadJson)
        return Commit(next, result.deletion, result.id)
    }

    fun cleanup(shelf: Shelf, action: JSONObject): Shelf {
        val next = applyCleanup(payload, action.toString(), System.currentTimeMillis())
        if (next == payload) return shelf
        val updated = read(next, localDay(), shelf.seed)
        persist(next)
        return updated
    }

    fun saveLocation(shelf: Shelf, venue: Venue, point: CinemaPoint?): Shelf {
        val next = correctCinemaLocation(payload, venue.region, venue.name,
            dataJson.encodeToString(point), System.currentTimeMillis())
        val updated = read(next, localDay(), shelf.seed)
        persist(next)
        return updated
    }

    fun ignoreCinema(id: String?) {
        val saved = preferences.ignoredCinemaMerges.orEmpty()
        persist(payload, settings = preferences.copy(ignoredCinemaMerges = id?.let { (saved + it).distinct() }))
    }

    fun ignoreTitle(id: String?) {
        val saved = preferences.ignoredTitleFixes.orEmpty()
        val next = if (id == null) null else (saved + id).distinct()
        persist(payload, settings = preferences.copy(ignoredTitleFixes = next,
            ignoredMatchReviews = if (id == null) null else preferences.ignoredMatchReviews))
    }

    fun search(filter: SearchFilter): Results =
        dataJson.decodeFromString(searchLibrary(payload, dataJson.encodeToString(filter)))

    fun titleReport(query: String): TitleDesk = dataJson.decodeFromString(titleDesk(payload, query))

    fun previewTitles(titles: List<String>, target: String): TitleChange =
        dataJson.decodeFromString(previewTitleChange(payload, dataJson.encodeToString(titles), target))

    fun learnAliases(review: TicketReview, saved: Movie) {
        val current = preferences.ticketAliases?.toString() ?: "{}"
        val aliases = learnTicketAliases(current, review.recognized.toString(), json.encodeToString(saved))
        persist(payload, settings = preferences.copy(ticketAliases = dataJson.parseToJsonElement(aliases) as kotlinx.serialization.json.JsonObject))
    }

    fun display(theme: Appearance, tickets: Boolean) {
        preferences = preferences.copy(appearance = theme.name.lowercase(), homeLayout = if (tickets) "tickets" else "wall")
        prefs.edit { putString("appearance", theme.name).putBoolean("tickets", tickets) }
    }

    private fun writeOptions(options: Preferences?, syncedAt: Long) {
        val editor = prefs.edit().putLong("lastSync", syncedAt)
        if (options != null) {
            editor.putString("options", dataJson.encodeToString(options))
                .putString("appearance", options.theme.name).putBoolean("tickets", options.tickets)
        }
        if (!editor.commit()) throw StorageProblem("设置保存失败，请检查可用空间后重试。")
    }

    // 快照最后提交。前面的任一步失败都保留旧的片库、设置和凭据。
    private fun persist(next: String, secrets: Credentials = keys, settings: Preferences? = null,
                        syncedAt: Long = lastSync) {
        val saveOptions = (settings != null && settings != preferences) || syncedAt != lastSync
        val saveSecrets = secrets != keys
        if (saveSecrets) vault.write(secrets)
        try {
            if (saveOptions) writeOptions(settings, syncedAt)
            if (next != payload) localStoreSave(directory, next)
        } catch (e: Exception) {
            val optionsRestored = !saveOptions || runCatching { writeOptions(if (settings == null) null else preferences, lastSync) }.isSuccess
            val keysRestored = !saveSecrets || runCatching { vault.write(keys) }.isSuccess
            if (!keysRestored || !optionsRestored) throw StorageProblem("未能还原全部设置，请检查可用空间，重新打开影见后核对。")
            if (e is StorageProblem) throw e
            throw StorageProblem("未能保存更改，请检查可用空间后重试。")
        }
        payload = next
        if (settings != null) preferences = settings
        keys = secrets
        lastSync = syncedAt
    }

    private fun withKeys(input: String, nextKeys: Credentials): String {
        if (!keys.syncKeys) return input
        val changes = JSONObject()
        if (nextKeys.tmdb != keys.tmdb) changes.put("tmdb", nextKeys.tmdb)
        if (nextKeys.omdb != keys.omdb) changes.put("omdb", nextKeys.omdb)
        return if (changes.length() == 0) input else updateApiKeys(input, changes.toString(), System.currentTimeMillis())
    }

    fun saveMovieKeys(tmdb: String?, omdb: String?): Boolean {
        val next = keys.copy(tmdb = tmdb?.trim() ?: keys.tmdb, omdb = omdb?.trim() ?: keys.omdb)
        val updated = withKeys(payload, next)
        val changed = payload != updated
        persist(updated, next)
        return changed
    }

    fun saveVision(settings: Preferences, credentials: Map<String, String>) {
        persist(payload, keys.copy(vision = credentials.filterValues { it.isNotBlank() }),
            preferences.copy(visionMode = settings.visionMode, visionProvider = settings.visionProvider,
                visionCustomBaseURL = settings.visionCustomBaseURL.trim(),
                visionModels = settings.visionModels.filterValues { it.isNotBlank() }))
    }

    fun configure(config: DavConfig, cancel: () -> Unit): ConfigResult {
        val result = JSONObject(applySyncConfig(payload, dataJson.encodeToString(keys.sync),
            dataJson.encodeToString(config), keys.tmdb, keys.omdb))
        val change = ConfigResult(result.getBoolean("invalidateSync"), result.getBoolean("accountChanged"),
            result.getBoolean("keysChanged"))
        if (change.invalidate) cancel()
        persist(if (change.keysChanged) result.getJSONObject("payload").toString() else payload,
            keys.copy(sync = config), syncedAt = if (change.accountChanged) 0L else lastSync)
        if (change.invalidate) syncedKey = null
        return change
    }

    fun export(kind: ExportKind): String {
        if (kind == ExportKind.Backup) return exportFullBackup(payload, preferences.backup(keys).toString())
        val rows = JSONObject(payload).getJSONArray("records").toString()
        return if (kind == ExportKind.Csv) exportCsv(rows) else exportJson(rows)
    }

    fun applyImport(preview: ImportPreview, replace: Boolean, seed: Long): ImportResult {
        val now = System.currentTimeMillis()
        val result = JSONObject(if (replace) replacePayload(payload, preview.parsed, now)
            else mergeImport(payload, preview.parsed, now))
        var next = result.getJSONObject("payload").toString()
        var settings = preferences
        var credentials = keys
        var keepGateway = false
        result.optJSONObject("settings")?.let { incoming ->
            val applied = JSONObject(applyPreferences(preferences.backup(keys).toString(), incoming.toString(),
                !keys.vision["custom"].isNullOrBlank()))
            settings = dataJson.decodeFromString<Preferences>(applied.getJSONObject("settings").toString())
            keepGateway = applied.getBoolean("keepGateway")
            val changed = applied.getJSONObject("keyChanges")
            credentials = keys.copy(tmdb = changed.optString("tmdb", keys.tmdb), omdb = changed.optString("omdb", keys.omdb))
            next = withKeys(next, credentials)
        }
        val shelf = read(next, localDay(), seed)
        val changed = syncPayloadKey(payload) != syncPayloadKey(next)
        persist(next, credentials, settings)
        return ImportResult(shelf, result.getInt("added"), result.getInt("skipped"), keepGateway, changed)
    }

    fun needsPush() = syncedKey == null || syncedKey != syncPayloadKey(payload)

    fun receive(remote: String, seed: Long): SyncResult {
        val next = mergeSyncPayloads(remote, payload)
        val slots = if (keys.syncKeys) JSONObject(next).optJSONObject("apiKeys") else null
        val credentials = keys.copy(tmdb = slots?.optJSONObject("tmdb")?.getString("value") ?: keys.tmdb,
            omdb = slots?.optJSONObject("omdb")?.getString("value") ?: keys.omdb)
        val shelf = read(next, localDay(), seed)
        val serverKey = syncPayloadKey(remote)
        val pending = serverKey != syncPayloadKey(next)
        persist(next, credentials, syncedAt = System.currentTimeMillis())
        syncedKey = serverKey
        return SyncResult(shelf, pending)
    }
}
