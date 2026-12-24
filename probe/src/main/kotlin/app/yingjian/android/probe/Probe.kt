package app.yingjian.android.probe

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import app.yingjian.core.gcj02ToWgs84
import app.yingjian.core.parseTicketOcr
import app.yingjian.core.wgs84ToGcj02
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import java.io.File
import kotlin.math.abs

class Probe : Activity() {
    private lateinit var mapView: MapView
    private lateinit var feedback: TextView
    private lateinit var ticket: ImageView
    private lateinit var sites: JSONArray
    private val report = JSONObject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        MapLibre.getInstance(this)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xfff3eee5.toInt())
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
                val bar = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                v.setPadding(36, bar.top + 20, 36, bar.bottom + 24)
                insets
            }
        }
        fun weighted(child: View) = page.addView(child, LinearLayout.LayoutParams(-1,0,1f))
        page.addView(TextView(this).apply {
            text = "影见  ·  设备验证"; textSize = 24f; setTextColor(0xff1c1917.toInt())
        })
        feedback = TextView(this).apply { textSize = 15f; setTextColor(0xff78410b.toInt()); setPadding(0,20,0,20) }
        page.addView(feedback)
        ticket = ImageView(this)
        weighted(ticket)
        mapView = MapView(this)
        weighted(mapView)
        val basemap = Button(this).apply { text = "加载 MapLibre 演示底图（联网）" }
        page.addView(basemap)
        setContentView(page)
        mapView.onCreate(state)
        sites = JSONArray(assets.open("cinemas.json").bufferedReader().use { it.readText() })
        mapView.addOnDidFailLoadingMapListener { message -> report.put("mapError", message); display() }
        mapView.getMapAsync { map ->
            map.cameraPosition = CameraPosition.Builder().target(LatLng(31.0, 127.0)).zoom(2.5).build()
            val local = """{"version":8,"sources":{},"layers":[{"id":"paper","type":"background","paint":{"background-color":"#dfddd6"}}]}"""
            map.setStyle(Style.Builder().fromJson(local)) { style -> points(map, style, "local") }
            basemap.setOnClickListener {
                map.setStyle("https://demotiles.maplibre.org/style.json") { style -> points(map, style, "online") }
            }
        }
        val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        report.put("share", intent.action == Intent.ACTION_SEND && uri != null)
        display()
        if (uri == null) return
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { recognize(uri) } }
                .onSuccess { (image, output) ->
                    ticket.setImageBitmap(image)
                    report.put("recognition", output)
                }.onFailure { report.put("imageError", it.message) }
            display()
        }
    }

    private fun recognize(uri: Uri): Pair<Bitmap, JSONObject> {
        val bitmap = contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
            .copy(Bitmap.Config.ARGB_8888, true)
        val input = InputImage.fromBitmap(bitmap, 0)
        val lines = JSONArray()
        val codes = JSONArray()
        fun bounds(rect: Rect) = JSONObject().put("x", rect.left).put("y", rect.top)
            .put("width", rect.width()).put("height", rect.height())
        // 码点会被中文 OCR 当成方块字。保留原图，仅在识字副本上填平码区。
        val textImage = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val mask = Canvas(textImage)
        val white = Paint().apply { color = Color.WHITE }
        BarcodeScanning.getClient().use { scanner ->
            for (code in Tasks.await(scanner.process(input))) {
                val box = code.boundingBox ?: continue
                codes.put(bounds(box).put("format", code.format))
                val margin = (maxOf(box.width(), box.height()) * 0.08).toInt()
                mask.drawRect(Rect(box).apply { inset(-margin, -margin) }, white)
            }
        }
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()).use { reader ->
            for (block in Tasks.await(reader.process(InputImage.fromBitmap(textImage, 0))).textBlocks) for (line in block.lines) {
                val box = line.boundingBox ?: continue
                lines.put(bounds(box).put("text", line.text))
            }
        }
        textImage.recycle()
        val canvas = Canvas(bitmap)
        val pen = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 4f }
        fun outline(boxes: JSONArray, tint: Int) {
            pen.color = tint
            for (n in 0 until boxes.length()) {
                val box = boxes.getJSONObject(n)
                val x = box.getInt("x")
                val y = box.getInt("y")
                canvas.drawRect(Rect(x, y, x + box.getInt("width"), y + box.getInt("height")), pen)
            }
        }
        outline(lines, Color.rgb(26, 133, 88))
        outline(codes, Color.rgb(190, 70, 9))
        val ocr = JSONObject(parseTicketOcr(lines.toString(), "[]", "2026.12.22"))
        return bitmap to JSONObject().put("lines", lines).put("codes", codes).put("draft", ocr.getJSONObject("draft"))
    }

    private fun points(map: MapLibreMap, style: Style, stage: String) {
        val features = JSONArray()
        val checks = JSONArray()
        val locations = (0 until sites.length()).map { i ->
            val site = sites.getJSONObject(i)
            val lat = site.getDouble("latitude")
            val lon = site.getDouble("longitude")
            val geometry = JSONObject().put("type","Point").put("coordinates", JSONArray().put(lon).put(lat))
            features.put(JSONObject().put("type","Feature").put("geometry",geometry)
                .put("properties", JSONObject().put("name", site.getString("name"))))
            val converted = JSONObject(wgs84ToGcj02(lat,lon))
            val back = JSONObject(gcj02ToWgs84(converted.getDouble("latitude"),converted.getDouble("longitude")))
            val diff = maxOf(abs(back.getDouble("latitude") - lat), abs(back.getDouble("longitude") - lon))
            checks.put(JSONObject().put("city",site.getString("city")).put("gcj",converted).put("roundTripError",diff))
            LatLng(lat,lon)
        }
        report.put("coords", checks)
        val geo = JSONObject().put("type","FeatureCollection").put("features",features)
        style.addSource(GeoJsonSource("cinemas", geo.toString()))
        style.addLayer(CircleLayer("cinemas-points", "cinemas").withProperties(
            circleColor(0xffb45309.toInt()), circleRadius(8f), circleStrokeWidth(2f), circleStrokeColor(Color.WHITE)
        ))
        scope.launch {
            var count = 0
            for (n in 1..25) {
                delay(160)
                count = locations.count { location ->
                    val point = map.projection.toScreenLocation(location)
                    point.x in 0f..mapView.width.toFloat() && point.y in 0f..mapView.height.toFloat() &&
                        map.queryRenderedFeatures(point,"cinemas-points").isNotEmpty()
                }
                if (count == locations.size) break
            }
            report.put(stage, count)
            display()
        }
    }

    private fun display() {
        val recognition = report.optJSONObject("recognition")
        val lines = recognition?.getJSONArray("lines")?.length() ?: 0
        val codes = recognition?.getJSONArray("codes")?.length() ?: 0
        val title = recognition?.getJSONObject("draft")?.optString("title").orEmpty()
        val local = report.optInt("local")
        val online = if (report.has("online")) "  ·  在线 ${report.optInt("online")}/4" else ""
        feedback.text = "分享${if (report.optBoolean("share")) "已接收" else "未接收"}   ·   文字 $lines 行   ·   条码 $codes 个\n" +
            "$title   ·   本地地图 $local/4$online" + report.optString("imageError") + report.optString("mapError")
        File(filesDir, "result.json").writeText(report.toString(2))
    }

    override fun onStart() { super.onStart(); mapView.onStart() }
    override fun onResume() { super.onResume(); mapView.onResume() }
    override fun onPause() { mapView.onPause(); super.onPause() }
    override fun onStop() { mapView.onStop(); super.onStop() }
    override fun onDestroy() { scope.cancel(); mapView.onDestroy(); super.onDestroy() }
}
