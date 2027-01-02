package app.yingjian.android

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.text.format.Formatter
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.math.roundToInt

class TicketPhotos(private val app: Context) {
    private val directory = File(app.noBackupFilesDir, "TicketPhotos")
    private val inbox = File(app.cacheDir, "IncomingTickets")
    fun file(id: String) = File(directory, Uri.encode(id) + ".jpg")
    fun pickupCache(id: String) = File(directory, Uri.encode(id) + ".codes.json")
    fun ids() = directory.list().orEmpty().filter { it.endsWith(".jpg") }.map { Uri.decode(it.dropLast(4)) }

    fun summary(): String {
        val files = directory.listFiles().orEmpty().filter { it.extension == "jpg" }
        return if (files.isEmpty()) "暂无" else
            "${files.size} 张 · ${Formatter.formatShortFileSize(app, files.sumOf { it.length() })}"
    }

    // 外部临时授权只用于收件。正在填写其他票时，队列中只保留文件。
    fun receive(uri: Uri): File {
        inbox.mkdirs()
        val tmp = File.createTempFile("ticket-", ".part", inbox)
        return try {
            app.contentResolver.openInputStream(uri)!!.use { source ->
                tmp.outputStream().use { target -> source.copyTo(target) }
            }
            val ready = File(inbox, "${System.currentTimeMillis()}-${tmp.nameWithoutExtension}")
            if (!tmp.renameTo(ready)) throw IOException()
            ready
        } finally { tmp.delete() }
    }

    fun waiting() = inbox.listFiles().orEmpty().filter { !it.name.endsWith(".part") }.sortedBy { it.name }

    fun save(id: String, image: Bitmap) {
        directory.mkdirs()
        val tmp = File.createTempFile("photo-", ".part", directory)
        try {
            tmp.outputStream().use { image.jpeg(it, 2000, 82) }
            if (!tmp.renameTo(file(id))) throw IOException()
            pickupCache(id).delete()
        } finally { tmp.delete() }
    }

    fun remove(id: String) {
        pickupCache(id).delete()
        val file = file(id)
        if (file.exists() && !file.delete()) throw IOException()
    }
}

internal fun Bitmap.jpeg(out: OutputStream, maxSide: Int, quality: Int) {
    val factor = minOf(1f, maxSide.toFloat() / maxOf(width, height))
    val image = if (factor == 1f) this else scale(
        (width * factor).roundToInt().coerceAtLeast(1), (height * factor).roundToInt().coerceAtLeast(1))
    try {
        if (!image.compress(Bitmap.CompressFormat.JPEG, quality, out)) throw IOException()
    } finally { if (image !== this) image.recycle() }
}

internal fun uprightTicket(file: File): Bitmap {
    val exif = ExifInterface(file)
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    val longest = maxOf(options.outWidth, options.outHeight)
    require(longest > 0)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (longest / (2 * options.inSampleSize) >= 3000) options.inSampleSize *= 2
    val raw = BitmapFactory.decodeFile(file.path, options) ?: throw IOException()
    val scale = minOf(1f, 3000f / maxOf(raw.width, raw.height))
    val matrix = Matrix().apply {
        setScale(if (exif.isFlipped) -scale else scale, scale)
        postRotate(exif.rotationDegrees.toFloat())
    }
    val rect = RectF(0f, 0f, raw.width.toFloat(), raw.height.toFloat())
    matrix.mapRect(rect)
    matrix.postTranslate(-rect.left, -rect.top)
    val output = createBitmap(rect.width().roundToInt().coerceAtLeast(1),
        rect.height().roundToInt().coerceAtLeast(1))
    Canvas(output).apply {
        drawColor(Color.WHITE)
        drawBitmap(raw, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    raw.recycle()
    return output
}
