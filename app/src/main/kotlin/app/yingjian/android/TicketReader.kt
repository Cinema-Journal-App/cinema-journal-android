package app.yingjian.android

import android.graphics.*
import android.util.Base64
import app.yingjian.core.*
import app.yingjian.demo.OkHttpTransport
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil

@Serializable data class CinemaAdvice(val kind: String, val name: String)
@Serializable data class Completion(val original: Movie, val fields: Map<String, String>)
@Serializable data class TicketReview(
    val source: String, val recognized: JsonObject, val fields: Map<String, String>,
    val doubtful: Set<String>, val cinemaNote: CinemaAdvice?, val rememberedSpecial: Boolean,
    val completion: Completion?, val rewatch: Int
)
data class ScanResult(val review: TicketReview, val engine: String, val notice: String)

private fun codes(image: Bitmap): List<Rect> = BarcodeScanning.getClient().use { scanner ->
    Tasks.await(scanner.process(InputImage.fromBitmap(image, 0))).map { requireNotNull(it.boundingBox) }
}

private fun lineBoxes(lines: List<Text.Line>): JSONArray {
    // 识票取文字区域的上边缘为原点，拍纸票时上方的桌面不参与片名位置判断。
    val top = lines.mapNotNull { it.boundingBox?.top }.minOrNull() ?: 0
    val boxes = JSONArray()
    for (line in lines) {
        val box = line.boundingBox ?: continue
        boxes.put(JSONObject().put("text", line.text.trim())
            .put("x", box.left).put("y", box.top - top).put("width", box.width()).put("height", box.height()))
    }
    return boxes
}

private fun lines(image: Bitmap): String {
    TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()).use { reader ->
        fun recognize(bitmap: Bitmap) = Tasks.await(reader.process(InputImage.fromBitmap(bitmap, 0)))
            .textBlocks.flatMap { it.lines }.filter { it.boundingBox != null && it.text.isNotBlank() }
        val original = recognize(image)
        // 长行角度的中位数不易受竖排副券干扰。另建位图，留档和遮码仍用原图坐标。
        val angles = original.filter { it.text.length >= 4 }.map { it.angle }.sorted()
        val angle = if (angles.size >= 3) angles[angles.size / 2] else 0f
        val area = Rect()
        original.forEach { area.union(it.boundingBox!!) }
        // 远拍的小票优先裁去桌面。大角度斜拍时保留整张画面，避免切掉漏读的边角。
        val crop = area.width() * area.height() < image.width * image.height / 3 && abs(angle) < 15f
        if (abs(angle) > 4f || (crop && abs(angle) > 1f)) {
            if (crop) {
                area.inset(-64, -64)
                area.intersect(0, 0, image.width, image.height)
            } else {
                area.set(0, 0, image.width, image.height)
            }
            val english = original.any { it.text.startsWith("House:", true) } &&
                original.any { it.text.startsWith("Seat:", true) }
            val matrix = Matrix().apply {
                setRotate(-angle)
                if (english) {
                    val scale = minOf(1.55f, 2800f / maxOf(area.width(), area.height()))
                    postScale(scale, scale)
                }
            }
            var upright: Bitmap? = null
            try {
                upright = Bitmap.createBitmap(image, area.left, area.top, area.width(), area.height(), matrix, true)
                val aligned = recognize(upright)
                if (aligned.isNotEmpty()) {
                    return JSONObject().put("original", JSONArray(original.map { it.text.trim() }))
                        .put("aligned", lineBoxes(aligned)).toString()
                }
            } catch (_: Exception) {
                // 重读失败时仍能用第一次识别的文字。
            } finally { upright?.recycle() }
        }
        return lineBoxes(original).toString()
    }
}

internal fun coverCodes(bitmap: Bitmap, boxes: List<Rect>, color: Int) {
    val canvas = Canvas(bitmap)
    val ink = Paint().also { it.color = color }
    for (box in boxes) {
        require(!box.isEmpty && Rect.intersects(box, Rect(0, 0, bitmap.width, bitmap.height)))
        val margin = ceil(.08 * maxOf(box.width(), box.height())).toInt()
        canvas.drawRect(Rect(box).apply { inset(-margin, -margin) }, ink)
    }
}

private fun ticketProblem(error: Exception): String {
    val message = reason(error)
    return when {
        message.startsWith("InvalidAPIKey") || message.startsWith("HTTP 403") -> "识票 Key 无效，请检查识别设置"
        message.startsWith("ModelNotFound") -> "模型不可用，请检查识别设置"
        message.startsWith("HTTP 429") -> "云端请求过于频繁"
        message == "NoResult" || message == "Unparsable" -> "云端没有读出这张票"
        else -> "云端未能完成识别，请检查网络后重试"
    }
}

class TicketReader {
    @Volatile private var call: Call? = null
    fun cancel() { call?.cancel() }

    suspend fun read(original: Bitmap, library: Library, providers: List<Provider>, prefs: Preferences,
                     keys: Credentials, records: String, detect: (Bitmap) -> List<Rect> = ::codes,
                     approveUpload: suspend (String) -> Boolean, progress: suspend (String) -> Unit): ScanResult {
        val job = currentCoroutineContext().job
        val today = localDay()
        val service = providers.find { it.id == prefs.visionProvider }
        val key = keys.vision[service?.id].orEmpty().trim()
        val model = prefs.visionModels[service?.id].orEmpty().trim().ifEmpty { service?.defaultModel.orEmpty() }
        val cloud = prefs.visionMode == "cloud"
        var notice = when {
            !cloud -> ""
            service == null -> "请选择识票服务商"
            service.isCustom && !allowedEndpoint(prefs.visionCustomBaseURL) -> "请检查自定义接口地址"
            key.isBlank() -> "请填写 ${service.shortName} 的 API Key"
            model.isBlank() -> "请填写模型名称"
            else -> ""
        }

        progress("正在读取票面文字…")
        val copy = original.copy(Bitmap.Config.ARGB_8888, true)
        val local: JSONObject
        var jpeg: String? = null
        var localFailed = false
        try {
            // 只处理副本。文字识别用白底消除码点，云端图片把同一组码框全部涂黑。
            val boxes = try {
                detect(original).also { coverCodes(copy, it, Color.WHITE) }
            } catch (_: Exception) {
                if (cloud && notice.isEmpty()) notice = "票码遮盖失败，图片未上传"
                null
            }
            job.ensureActive()
            val text = try { lines(copy) } catch (_: Exception) {
                localFailed = true
                "[]"
            }
            job.ensureActive()
            local = JSONObject(parseTicketOcr(text, dataJson.encodeToString(library.regions), today))
            if (cloud && notice.isEmpty() && boxes != null) {
                try {
                    coverCodes(copy, boxes, Color.BLACK)
                    val bytes = ByteArrayOutputStream()
                    copy.jpeg(bytes, 1600, 92)
                    jpeg = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
                } catch (_: Exception) { notice = "图片处理失败，图片未上传" }
            }
        } finally { copy.recycle() }

        job.ensureActive()
        var ai = "null"
        if (jpeg != null && service != null) {
            val recipient = if (service.isCustom) {
                prefs.visionCustomBaseURL.trim().toHttpUrl().let { "${it.host}:${it.port}" }
            } else service.name
            if (!approveUpload(recipient)) {
                jpeg = null
                notice = "本次仅在本机识别，未上传票根。"
            }
        }
        if (jpeg != null && service != null) {
            progress("正在使用 $model 识别…")
            val config = JSONObject().put("provider", service.id).put("model", model).put("apiKey", key)
            if (service.isCustom) config.put("baseURL", prefs.visionCustomBaseURL.trim())
            val message = JSONObject().put("action", "readTicket").put("config", config)
                .put("jpegBase64", jpeg).put("ocrText", local.getString("fullText")).put("today", today)
            val http = journalClient.newBuilder().eventListener(object : EventListener() {
                override fun callStart(call: Call) {
                    this@TicketReader.call = call
                    if (!job.isActive) call.cancel()
                }
            }).build()
            try {
                job.ensureActive()
                ai = serviceRequest(message.toString(), OkHttpTransport(http))
            } catch (error: Exception) {
                job.ensureActive()
                notice = ticketProblem(error)
            } finally { call = null }
        }
        job.ensureActive()
        val review = dataJson.decodeFromString<TicketReview>(resolveTicketDraft(
            local.getJSONObject("draft").toString(), ai, records, prefs.ticketAliases?.toString() ?: "{}"))
        if (review.source == "local") {
            if (cloud && notice.isEmpty()) notice = "云端没有读出这张票"
            if (localFailed) notice += (if (notice.isEmpty()) "" else "。") + "本机文字识别暂不可用"
        }
        val engine = if (review.source == "cloud") "${service?.shortName} · $model" else "本机规则"
        return ScanResult(review, engine, notice)
    }
}
