package app.yingjian.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import android.util.LruCache
import androidx.compose.runtime.*
import app.yingjian.core.filmCard
import app.yingjian.core.postersToMatch
import app.yingjian.core.serviceRequest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import okhttp3.Request
import org.json.JSONObject
import java.io.File

@Serializable
data class Candidate(val match: PosterMatch, val originalTitle: String, val overview: String)
@Serializable
data class Rating(val source: String, val value: String, val detail: String)
@Serializable
data class FilmCard(
    val facts: String, val countries: List<String>, val directors: String, val cast: String, val originalTitle: String,
    val tagline: String, val overview: String, val ratings: List<Rating>,
    val douban: String, val imdb: String?, val tmdb: String?
)
data class DetailsState(val card: FilmCard, val loaded: Boolean = false, val refreshing: Boolean = false,
                        val error: String? = null)
@Serializable
private data class PosterJob(val key: String, val title: String, val year: Int)

internal fun filmProblem(e: Exception, service: String): String = when (reason(e).substringBefore('(')) {
    "InvalidAPIKey" -> "$service Key 无效，请到设置中检查。"
    "LimitReached" -> "$service 今日额度已用完，请稍后重试。"
    else -> "$service 暂时无法连接，请检查网络后重试。"
}

private suspend fun requestFilm(action: String, key: String, fields: JSONObject): String =
    withContext(Dispatchers.IO) {
        serviceRequest(fields.put("action", action).put("key", key).toString(), transport)
    }

suspend fun candidates(query: String, key: String): List<Candidate> =
    dataJson.decodeFromString(requestFilm("candidates", key, JSONObject().put("title", query)))

// 队列与用户写操作共用提交入口。只在提交时占用写锁，手选不必等自动匹配。
class PosterMatcher(private val scope: CoroutineScope, private val commit: suspend (String, JSONObject) -> Unit) {
    private var key = ""
    private var latest: String? = null
    private var worker: Job? = null
    var invalid by mutableStateOf(false)
        private set

    fun enqueue(input: String, tmdb: String, retry: Boolean = false) {
        if (tmdb != key || retry) {
            worker?.cancel()
            worker = null
            key = tmdb
            invalid = false
            latest = null
        }
        if (key.isBlank() || invalid) return
        latest = input
        if (worker?.isActive == true) return
        worker = scope.launch {
            while (isActive && latest != null && !invalid) {
                val snapshot = latest ?: break
                latest = null
                val queue = withContext(Dispatchers.Default) {
                    dataJson.decodeFromString<List<PosterJob>>(postersToMatch(snapshot))
                }
                var patch = JSONObject()
                var lastWrite = android.os.SystemClock.elapsedRealtime()
                for (batch in queue.chunked(3)) {
                    if (latest != null || invalid) break
                    val results = batch.map { job ->
                        async {
                            try {
                                val request = JSONObject().put("title", job.title).put("year", job.year)
                                job.key to JSONObject(requestFilm("search", tmdb, request)).get("best")
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                if (tmdb == key && reason(e).startsWith("InvalidAPIKey")) invalid = true
                                null
                            }
                        }
                    }.awaitAll()
                    results.filterNotNull().forEach { (id, match) -> patch.put(id, match) }
                    if (patch.length() > 0 && android.os.SystemClock.elapsedRealtime() - lastWrite > 700) {
                        commit(tmdb, patch)
                        patch = JSONObject()
                        lastWrite = android.os.SystemClock.elapsedRealtime()
                    }
                }
                if (patch.length() > 0) commit(tmdb, patch)
            }
        }
    }
}

private fun File.cache(bytes: ByteArray) {
    val file = AtomicFile(this)
    runCatching {
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }
}

private data class CacheHit(val json: String, val stale: Boolean)

class FilmCatalog private constructor(cache: File) {
    companion object {
        private var instance: FilmCatalog? = null
        fun shared(cache: File): FilmCatalog = instance ?: FilmCatalog(cache).also { instance = it }
    }

    private val scope = MainScope()
    private val infoDir = File(cache, "FilmInfo")
    private val artDir = File(cache, "Posters")
    private val requests = mutableMapOf<Pair<String, String>, Deferred<String>>()
    private val pictures = mutableMapOf<String, Deferred<Bitmap?>>()
    private val decodes = mutableMapOf<String, Deferred<Pair<Int, Bitmap>?>>()
    private val downloads = Semaphore(4)
    private val localDecodes = Semaphore(3)
    private val memory = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 6).coerceIn(24L * 1024 * 1024, 64L * 1024 * 1024).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private suspend fun read(name: String, days: Int): CacheHit? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(infoDir, name)
            val json = file.readText()
            if (name.startsWith("tmdb-")) JSONObject(json).getJSONObject("info").getLong("tmdbID")
            else JSONObject(json)
            CacheHit(json, System.currentTimeMillis() - file.lastModified() > days * 86_400_000L)
        }.getOrNull()
    }

    private suspend fun fetch(name: String, action: String, key: String, fields: JSONObject): String {
        val token = name to key
        val request = requests.getOrPut(token) {
            scope.async {
                try {
                    val result = requestFilm(action, key, fields)
                    withContext(Dispatchers.IO) { File(infoDir, name).cache(result.toByteArray()) }
                    result
                } finally {
                    requests.remove(token)
                }
            }
        }
        return request.await()
    }

    suspend fun details(title: String, id: Long, tmdb: String, omdb: String,
                        show: (DetailsState) -> Unit) {
        val file = "tmdb-$id.json"
        var info = if (id > 0) read(file, 14) else null
        var imdb = info?.json?.imdbId()
        var ratings = imdb?.let { read("omdb-$it.json", 3) }
        var error: String? = null
        fun publish(loading: Boolean) {
            val raw = filmCard(title, id, info?.json ?: "null", ratings?.json ?: "null")
            show(DetailsState(dataJson.decodeFromString(raw), info != null, loading, error))
        }
        if (id > 0 && tmdb.isNotBlank() && info?.stale != false) {
            publish(true)
            try {
                val response = fetch(file, "details", tmdb, JSONObject().put("id", id))
                info = CacheHit(response, false)
                val updated = response.imdbId()
                if (imdb != updated) {
                    imdb = updated
                    ratings = updated?.let { read("omdb-$it.json", 3) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = filmProblem(e, "TMDB")
            }
        }
        if (imdb != null && omdb.isNotBlank() && ratings?.stale != false) {
            publish(true)
            try {
                val response = fetch("omdb-$imdb.json", "ratings", omdb, JSONObject().put("imdbId", imdb))
                ratings = CacheHit(response, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (error == null) error = filmProblem(e, "OMDb")
            }
        }
        publish(false)
    }

    private fun String.imdbId(): String? = JSONObject(this).getJSONObject("info")
        .let { if (it.isNull("imdbID")) null else it.getString("imdbID") }

    fun thumbnail(path: String, width: Int): Bitmap? =
        memory["w$width$path"] ?: memory["w342$path"] ?: memory["w500$path"] ?: memory["w154$path"]

    private fun cachedAtLeast(path: String, width: Int): Bitmap? =
        listOf(width, 342, 500).firstNotNullOfOrNull { size ->
            if (size >= width) memory["w$size$path"] else null
        }

    private suspend fun decodeLocal(path: String, width: Int): Pair<Int, Bitmap>? {
        val key = "w$width$path"
        val job = synchronized(decodes) {
            decodes.getOrPut(key) {
                scope.async {
                    try {
                        localDecodes.withPermit {
                            withContext(Dispatchers.IO) {
                                listOf(width, 342, 500, 154).distinct().firstNotNullOfOrNull { size ->
                                    val file = File(artDir, "w$size$path")
                                    if (!file.exists()) null
                                    else BitmapFactory.decodeFile(file.path)?.let {
                                        memory.put("w$size$path", it)
                                        size to it
                                    }
                                }
                            }
                        }
                    } finally {
                        synchronized(decodes) { decodes.remove(key) }
                    }
                }
            }
        }
        return job.await()
    }

    suspend fun warm(path: String, width: Int) {
        if (!path.startsWith('/') || '/' in path.drop(1)) return
        if (cachedAtLeast(path, width) != null) return
        decodeLocal(path, width)
    }

    suspend fun image(path: String, width: Int, onLocalMiss: () -> Unit = {}, show: (Bitmap) -> Unit) {
        if (!path.startsWith('/') || '/' in path.drop(1)) return
        cachedAtLeast(path, width)?.let { show(it); return }
        val local = decodeLocal(path, width)
        if (local != null) {
            show(local.second)
            if (local.first >= width) return
        } else {
            onLocalMiss()
        }
        val name = "w$width$path"
        val job = pictures.getOrPut(name) {
            scope.async {
                try {
                    downloads.withPermit {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val request = Request.Builder().url("https://image.tmdb.org/t/p/$name").build()
                                journalClient.newCall(request).execute().use { response ->
                                    if (!response.isSuccessful) return@use null
                                    val bytes = response.body?.bytes() ?: return@use null
                                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also {
                                        File(artDir, name).cache(bytes)
                                        memory.put(name, it)
                                    }
                                }
                            }.getOrNull()
                        }
                    }
                } finally {
                    pictures.remove(name)
                }
            }
        }
        job.await()?.let(show)
    }
}

val LocalFilms = staticCompositionLocalOf<FilmCatalog> { error("FilmCatalog") }
