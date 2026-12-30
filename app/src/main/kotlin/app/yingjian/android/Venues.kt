package app.yingjian.android

import android.content.Context
import androidx.core.content.edit
import app.yingjian.core.gcj02ToWgs84
import app.yingjian.core.matchCinemaLocation
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import app.yingjian.demo.OkHttpTransport
import app.yingjian.core.serviceRequest
import org.json.JSONObject
import java.util.concurrent.TimeUnit

@Serializable
data class VenueFilter(val query: String = "", val region: String? = null, val chain: String? = null,
                       val sort: String = "visits")

@Serializable
data class SoundMark(val logo: String, val tint: String)

@Serializable
data class Frequency(
    val label: String, val count: Int, val logo: String?, val caption: String?,
    val tint: String?, val sounds: List<SoundMark>
)

@Serializable
data class CinemaPoint(val latitude: Double, val longitude: Double, val name: String = "", val address: String = "") {
    fun fromGCJ(): CinemaPoint {
        val wgs = dataJson.decodeFromString<CinemaPoint>(gcj02ToWgs84(latitude, longitude))
        return copy(latitude = wgs.latitude, longitude = wgs.longitude)
    }
}

@Serializable
data class Venue(
    val key: String, val name: String, val region: String, val unknown: Boolean, val chain: String,
    val ids: List<String>, val firstDate: String, val lastDate: String, val spend: String,
    val specials: List<Frequency>, val formats: List<Frequency>, val halls: List<Frequency>,
    val logo: String? = null, val correction: CinemaPoint? = null
) {
    val label get() = if (unknown) "没填影院" else name
}

@Serializable
data class VenueGroup(val label: String, val visits: Int, val keys: List<String>)

@Serializable
data class Footprint(val name: String, val visits: Int, val keys: List<String>, val center: CinemaPoint? = null)

@Serializable
data class Proposal(val id: String, val region: String, val names: List<String>, val reason: String) {
    fun hidden(ignored: Set<String>, venues: List<Venue>) = id in ignored ||
        (id.substringAfter('\n') in ignored && venues.none { it.region != region && it.name in names })
}

@Serializable
data class VenueDesk(
    val venues: List<Venue>, val count: Int, val cities: List<Footprint>, val unassigned: Int,
    val chainCount: Int, val chains: List<Frequency>, val groups: List<VenueGroup>, val proposals: List<Proposal>
) {
    val byKey by lazy { venues.associateBy { it.key } }
}

@Serializable
data class CinemaEdit(val city: String, val names: List<String>, val region: String, val target: String,
                      val action: String = "changeCinema")

@Serializable
data class CinemaPreview(val key: String, val target: String, val region: String, val ids: List<String>,
                         val existing: Int, val total: Int, val movesLocation: Boolean, val keepsLocation: Boolean)

enum class Change(val label: String) {
    Rename("修改影院名"), Combine("并入其他影院"), Region("修改城市"), Suggestion("合并影院")
}
data class VenueTask(val change: Change, val venue: Venue, val names: List<String> = listOf(venue.name))

class VenueSession {
    var filter by mutableStateOf(VenueFilter())
    var city by mutableStateOf<String?>(null)
    var selected by mutableStateOf<String?>(null)
    var panel by mutableIntStateOf(1)
    internal val overviewCamera = MapCamera()
    internal val cityCenters = mutableStateMapOf<String, CinemaPoint>()
    internal val candidates = mutableStateMapOf<String, List<CinemaPoint>>()
}

internal val mapAgent = "Yingjian/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})"

internal val mapClient = journalClient.newBuilder().addInterceptor { chain ->
    chain.proceed(chain.request().newBuilder().header("User-Agent", mapAgent).build())
}.callTimeout(8, TimeUnit.SECONDS).build()

class CinemaLocator(context: Context) {
    private val cache = context.getSharedPreferences("automatic-places", Context.MODE_PRIVATE)
    private val transport = OkHttpTransport(mapClient)
    private val lock = Mutex()
    private var nextSearch = 0L

    fun cached(key: String): CinemaPoint? =
        cache.getString(key, null)?.let { dataJson.decodeFromString<CinemaPoint>(it) }

    suspend fun query(text: String, center: CinemaPoint? = null, city: Boolean = false): List<CinemaPoint> = withContext(Dispatchers.IO) {
        lock.withLock {
            delay(nextSearch - android.os.SystemClock.elapsedRealtime())
            nextSearch = android.os.SystemClock.elapsedRealtime() + 1100
            val request = JSONObject().put("action", "places").put("query", text.trim()).put("citiesOnly", city)
            if (center != null) request.put("center", JSONObject(dataJson.encodeToString(center)))
            dataJson.decodeFromString<List<CinemaPoint>>(serviceRequest(request.toString(), transport))
        }
    }

    fun match(venue: Venue, options: List<CinemaPoint>): CinemaPoint? {
        val hit = dataJson.decodeFromString<CinemaPoint?>(matchCinemaLocation(
            venue.region, venue.name, dataJson.encodeToString(options)))
        if (hit != null) cache.edit { putString(venue.key, dataJson.encodeToString(hit)) }
        return hit
    }
}
