package app.yingjian.android

import android.app.Application
import java.io.File
import java.io.IOException
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody

class FixtureApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        app = this
    }
}

private lateinit var app: Application
private fun marker(name: String) = File(app.filesDir, name)

internal val journalClient: OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
    val req = chain.request()
    val url = req.url
    fun reply(code: Int, bytes: ByteArray = byteArrayOf()) = Response.Builder().request(req)
        .protocol(Protocol.HTTP_1_1).code(code).message("Fixture").body(bytes.toResponseBody()).build()
    if (url.host == "tile.openstreetmap.org") throw IOException("Offline")
    if (url.host == "photon.komoot.io") {
        if (marker("places.offline").exists()) throw IOException("Offline")
        val query = url.queryParameter("q").orEmpty()
        val venue = query.substringAfter(" ")
        val branch = """{"geometry":{"coordinates":[121.51,31.22]},"properties":{"name":"$venue","city":"上海"}}"""
        val bj = """{"geometry":{"coordinates":[116.475,39.909]},"properties":{"name":"$venue","city":"北京","street":"建国路"}}"""
        val options = if (query.startsWith("北京 万达")) "$branch,$bj" else branch
        return@addInterceptor reply(200, """{"features":[$options]}""".toByteArray())
    }
    if (url.host !in setOf("api.tmdb.org", "www.omdbapi.com", "image.tmdb.org")) {
        return@addInterceptor chain.proceed(req)
    }
    if (marker("film.offline").exists()) throw IOException("Offline")
    fun asset(name: String) = reply(200, app.assets.open(name).use { it.readBytes() })
    val key = url.queryParameter("api_key") ?: url.queryParameter("apikey")
    when {
        url.host == "image.tmdb.org" -> {
            val name = url.pathSegments.last()
            if (name in listOf("night.png", "dawn.png")) asset(name) else reply(404)
        }
        key == "invalid" -> reply(401)
        key != "fixture" -> reply(503)
        url.encodedPath.endsWith("/configuration") -> reply(200)
        url.host == "www.omdbapi.com" -> asset("ratings.json")
        url.encodedPath.endsWith("/search/movie") -> {
            if (url.queryParameter("year") != null) {
                marker("auto.started").writeText("1")
                val until = System.currentTimeMillis() + 25_000
                while (marker("auto.hold").exists() && System.currentTimeMillis() < until) Thread.sleep(45)
                marker("auto.finished").writeText("1")
            }
            if (url.queryParameter("query") in listOf("银河漫游", "Across", "Across the Milky Way")) asset("candidates.json")
            else reply(200, """{"results":[]}""".toByteArray())
        }
        url.encodedPath.endsWith("/movie/7402") -> asset("details.json")
        else -> reply(404)
    }
}.build()
