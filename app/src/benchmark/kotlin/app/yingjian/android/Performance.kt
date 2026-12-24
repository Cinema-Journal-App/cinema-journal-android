package app.yingjian.android

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationStartInfo
import android.app.Instrumentation
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.*
import android.view.FrameMetrics
import android.view.MotionEvent
import android.view.Window
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.math.ceil

/** 仅供独立测量包使用。触控事件只分派到本次启动的影见窗口。 */
@androidx.annotation.RequiresApi(31)
class Performance : Instrumentation() {
    private lateinit var args: Bundle
    private lateinit var page: MainActivity
    private lateinit var model: JournalModel
    private val report = JSONObject()
    private data class Frame(
        val total: Long, val vsync: Long, val gpu: Long, val deadline: Long,
        val layout: Long, val draw: Long, val animation: Long
    )
    private val frames = CopyOnWriteArrayList<Frame>()
    @Volatile private var peak = 0L

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        args = arguments
        start()
    }

    override fun onStart() {
        val result = Bundle()
        val status = runCatching {
            check(Build.VERSION.SDK_INT >= 31)
            check(targetContext.packageName == "app.yingjian.android.benchmark")
            val count = requireNotNull(args.getString("count")).toInt()
            report.put("count", count)
            if (args.getString("mode") == "seed") {
                val data = targetContext.assets.open("$count.json")
                data.use { File(targetContext.filesDir, "snapshot.json").outputStream().use(it::copyTo) }
                targetContext.getSharedPreferences("journal", 0).edit().clear().commit()
                CredentialStore(targetContext).write(Credentials(omdb = "local-sample"))
            } else {
                check(CredentialStore(targetContext).read().omdb == "local-sample")
                report.put("keystore", true)
                if (Build.VERSION.SDK_INT >= 35) coldStarts()
                runBlocking { measure(count) }
            }
            result.putString("report", report.toString())
            Activity.RESULT_OK
        }.getOrElse {
            result.putString("failure", it.stackTraceToString())
            Activity.RESULT_CANCELED
        }
        finish(status, result)
    }

    @androidx.annotation.RequiresApi(35)
    private fun coldStarts() {
        val starts = targetContext.getSystemService(ActivityManager::class.java)!!.getHistoricalProcessStartReasons(12)
        val durations = starts.filter { it.startType == ApplicationStartInfo.START_TYPE_COLD }
            .mapNotNull {
                val times = it.startupTimestamps
                val start = times[ApplicationStartInfo.START_TIMESTAMP_LAUNCH] ?: return@mapNotNull null
                val end = times[ApplicationStartInfo.START_TIMESTAMP_FULLY_DRAWN] ?: return@mapNotNull null
                (end - start) / 1e6
            }.take(3).reversed()
        report.put("coldMs", JSONArray(durations))
    }

    private suspend fun waitFor(condition: () -> Boolean) = withTimeout(15000) {
        while (!withContext(Dispatchers.Main) { condition() }) delay(5)
    }

    private suspend fun sample(key: String, action: suspend () -> Unit) {
        peak = Debug.getPss()
        frames.clear()
        val start = SystemClock.elapsedRealtimeNanos()
        action()
        val elapsed = SystemClock.elapsedRealtimeNanos() - start
        delay(160)
        val recorded = frames.toList()
        val index = ceil(.95 * recorded.size).toInt() - 1
        fun p95(value: (Frame) -> Long) = recorded.map(value).sorted().getOrNull(index)?.let { it / 1e6 }
        report.put(key, JSONObject().put("elapsedMs", elapsed / 1e6)
            .put("frames", recorded.size).put("withinFrameBudget", recorded.count { it.total <= 16_666_667L })
            .put("withinDeadline", recorded.count { it.total <= it.deadline })
            .put("gpuP95Ms", p95 { it.gpu }).put("layoutP95Ms", p95 { it.layout })
            .put("drawP95Ms", p95 { it.draw }).put("animationP95Ms", p95 { it.animation })
            .put("p95Ms", p95 { it.total }).put("peakPssKiB", maxOf(peak, Debug.getPss())))
    }

    private suspend fun scroll() {
        val view = page.window.decorView
        repeat(6) {
            val start = SystemClock.uptimeMillis()
            for (step in 0..16) {
                val type = when (step) {
                    0 -> MotionEvent.ACTION_DOWN
                    16 -> MotionEvent.ACTION_UP
                    else -> MotionEvent.ACTION_MOVE
                }
                withContext(Dispatchers.Main) {
                    check(view.hasWindowFocus()) { "测量页失去焦点" }
                    val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), type, view.width * .46f,
                        view.height * (.78f - step * .036f), 0)
                    view.dispatchTouchEvent(event)
                    event.recycle()
                }
                delay(15)
            }
            delay(200)
        }
    }

    private suspend fun measure(count: Int) {
        page = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        model = withContext(Dispatchers.Main) { ViewModelProvider(page)[JournalModel::class.java] }
        waitFor { model.state.value.shelf?.library?.items?.size == count && page.hasWindowFocus() }
        report.put("readyPssKiB", Debug.getPss())
        val metrics = HandlerThread("frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, f, _ ->
            frames.add(Frame(f.getMetric(FrameMetrics.TOTAL_DURATION), f.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
                f.getMetric(FrameMetrics.GPU_DURATION), f.getMetric(FrameMetrics.DEADLINE),
                f.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION), f.getMetric(FrameMetrics.DRAW_DURATION),
                f.getMetric(FrameMetrics.ANIMATION_DURATION)))
        }
        page.window.addOnFrameMetricsAvailableListener(listener, Handler(metrics.looper))
        val sampler = thread {
            try {
                while (!Thread.interrupted()) {
                    peak = maxOf(peak, Debug.getPss())
                    Thread.sleep(100)
                }
            } catch (_: InterruptedException) { }
        }
        try {
            delay(700)
            sample("posters") { scroll() }
            sample("toggle") {
                val tap = withContext(Dispatchers.Main) { model.toggleLayout(); System.nanoTime() }
                waitFor { frames.any { it.vsync >= tap } }
            }
            delay(320)
            sample("tickets") { scroll() }
            withContext(Dispatchers.Main) { model.find(); model.search.focused = true }
            delay(550)
            val queries = JSONArray()
            sample("search") {
                repeat(5) {
                    val start = SystemClock.elapsedRealtimeNanos()
                    val previous = withContext(Dispatchers.Main) {
                        val old = model.search.results
                        model.search.filter = SearchFilter(query = "北京 万达", sort = if (it % 2 == 0) "dateDesc" else "dateAsc")
                        old
                    }
                    waitFor { model.search.results !== previous && model.search.results!!.ids.isNotEmpty() }
                    val resultAt = System.nanoTime()
                    val resultMs = (SystemClock.elapsedRealtimeNanos() - start) / 1e6
                    waitFor { frames.any { it.vsync >= resultAt - 16_666_667L } }
                    queries.put(resultMs)
                    delay(110)
                }
            }
            report.put("queryMs", queries).put("hits", model.search.results!!.ids.size)
            withContext(Dispatchers.Main) { model.back() }
            delay(450)
            val dir = File(targetContext.cacheDir, "cards")
            dir.mkdirs()
            val saved = CompletableDeferred<File>()
            val watcher = object : FileObserver(dir, CLOSE_WRITE) {
                override fun onEvent(event: Int, path: String?) {
                    if (path != null && path.endsWith(".png")) saved.complete(File(dir, path))
                }
            }
            watcher.startWatching()
            try {
                sample("annual") {
                    withContext(Dispatchers.Main) { model.share(ShareTarget(year = 2026)) }
                    withTimeout(15000) { saved.await() }
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(saved.await().path, bounds)
                check(bounds.outWidth > 0 && bounds.outHeight > 0)
                report.put("png", "${bounds.outWidth}x${bounds.outHeight}")
            } finally {
                watcher.stopWatching()
            }
            if (count == 1000) {
                val shelf = model.state.value.shelf!!
                val ticket = File(targetContext.cacheDir, "camera.jpg")
                targetContext.assets.open("camera.jpg").use { input -> ticket.outputStream().use(input::copyTo) }
                val image = uprightTicket(ticket)
                val scan = withContext(Dispatchers.IO) {
                    TicketReader().read(image, shelf.library, shelf.options.providers, model.settings, model.keys, "[]", approveUpload = { false }) {}
                }
                image.recycle()
                check(scan.review.fields["title"] == "月光邮局" && scan.review.fields["date"] == "2026.10.08") {
                    "离线识票未读出样票标题或日期：${scan.notice}"
                }
                report.put("localOcr", JSONObject(scan.review.fields))
            }
        } finally {
            sampler.interrupt()
            page.window.removeOnFrameMetricsAvailableListener(listener)
            metrics.quitSafely()
            withContext(Dispatchers.Main) { page.finish() }
        }
    }
}
