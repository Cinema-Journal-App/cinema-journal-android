package app.yingjian.android

import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.*

enum class CardLayout { Portrait, Landscape, Annual }

internal data class CardSource(
    val shelf: Shelf, val film: Film?, val stats: Statistics?, val posters: List<Bitmap>
)

internal fun Library.annualPosters(year: Int): List<String> = items.asSequence()
    .filter { it.viewingYear == year && it.record.title.isNotBlank() }
    .sortedWith(compareByDescending<Film> { it.record.date }.thenBy { it.record.title })
    .distinctBy { it.record.title.trim() }.mapNotNull { it.poster?.poster }.take(8).toList()

internal suspend fun cardSource(shelf: Shelf, id: String?, year: Int?, catalog: FilmCatalog): CardSource = coroutineScope {
    val film = shelf.library.byId[id]
    val stats = year?.let { shelf.library.statistics(it) }
    require(film != null || stats != null) { "这场电影已不在片库中" }
    val paths = if (year == null) listOfNotNull(film?.poster?.poster)
        else withContext(Dispatchers.Default) { shelf.library.annualPosters(year) }
    val images = paths.map { path ->
        async {
            val size = if (year == null) 500 else 342
            var loaded = catalog.thumbnail(path, size)
            withTimeoutOrNull(6500) {
                catalog.image(path, size) { loaded = it }
                if (loaded == null) catalog.image(path, if (size == 500) 342 else 154) { loaded = it }
            }
            loaded
        }
    }.awaitAll().filterNotNull()
    CardSource(shelf, film, stats, images)
}

internal class ShareArt(
    private val source: CardSource, private val dark: Boolean, private val logos: LogoStore,
    private val fields: List<RecordCustomField> = emptyList()
) {
    private val bg = if (dark) 0xff0d0c0b.toInt() else 0xffeae3d7.toInt()
    private val paper = if (dark) 0xff1a1816.toInt() else 0xfffffdf8.toInt()
    private val tile = if (dark) 0xff24211e.toInt() else 0xfff4efe6.toInt()
    private val ink = if (dark) 0xfff4f1ea.toInt() else 0xff1c1917.toInt()
    private val muted = if (dark) 0xffa8a29e.toInt() else 0xff78716c.toInt()
    private val accent = if (dark) 0xfff59e0b.toInt() else 0xffb45309.toInt()
    private val line = alpha(ink, .105f)
    private val faint = alpha(ink, .07f)
    private val normal = Typeface.create("sans-serif", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val bold = Typeface.DEFAULT_BOLD
    private val book = Typeface.SERIF
    private val numbers = Typeface.MONOSPACE
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private lateinit var canvas: Canvas

    private fun alpha(c: Int, a: Float) = (c and 0xffffff) or ((a * 255).roundToInt() shl 24)
    private fun brand(c: Int) = if (dark) c else Color.rgb((c.red * .66f).roundToInt(),
        (c.green * .66f).roundToInt(), (c.blue * .66f).roundToInt())

    private fun brush(color: Int): TextPaint {
        paint.reset()
        paint.flags = Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.FILTER_BITMAP_FLAG
        paint.color = color
        paint.letterSpacing = 0f
        paint.textAlign = Paint.Align.LEFT
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.clearShadowLayer()
        paint.pathEffect = null
        return paint
    }

    private fun box(x: Float, y: Float, w: Float, h: Float, r: Float, color: Int, shadow: Float = 0f) {
        val p = brush(color)
        if (shadow > 0) p.setShadowLayer(shadow, 0f, shadow / 3f, if (dark) 0x88000000.toInt() else 0x33271d12)
        canvas.drawRoundRect(x, y, x + w, y + h, r, r, p)
    }

    private fun line(x: Float, y: Float, end: Float, bottom: Float, dashed: Boolean = false) {
        val p = brush(if (dashed) alpha(ink, .26f) else line)
        p.strokeWidth = .9f
        if (dashed) p.pathEffect = DashPathEffect(floatArrayOf(4f, 5f), 0f)
        canvas.drawLine(x, y, end, bottom, p)
    }

    private fun type(size: Float, font: Typeface, color: Int = ink): TextPaint = brush(color).apply {
        textSize = size
        typeface = font
    }

    private fun text(value: String, x: Float, top: Float, size: Float, color: Int = ink, font: Typeface = normal,
                     width: Float = 340f, right: Boolean = false, tracking: Float = 0f) {
        val p = type(size, font, color)
        p.letterSpacing = tracking / size
        if (right) p.textAlign = Paint.Align.RIGHT
        val fitted = TextUtils.ellipsize(value.replace('\n', ' '), p, width, TextUtils.TruncateAt.END).toString()
        canvas.drawText(fitted, x, top + size * .9f, p)
    }

    private fun wrap(value: String, width: Float, size: Float = 14f, font: Typeface = medium): List<String> {
        val p = type(size, font)
        return buildList {
            for (paragraph in value.split('\n')) {
                if (paragraph.isEmpty()) add("")
                var start = 0
                while (start < paragraph.length) {
                    val length = p.breakText(paragraph, start, paragraph.length, true, width, null).coerceAtLeast(1)
                    add(paragraph.substring(start, start + length))
                    start += length
                }
            }
        }
    }

    private fun image(bitmap: Bitmap, x: Float, y: Float, w: Float, h: Float, r: Float) {
        val scale = max(w / bitmap.width, h / bitmap.height)
        val dw = bitmap.width * scale
        val dh = bitmap.height * scale
        val left = x + (w - dw) / 2
        val top = y + (h - dh) / 2
        canvas.withSave {
            clipPath(Path().apply { addRoundRect(RectF(x,y,x+w,y+h), r, r, Path.Direction.CW) })
            drawBitmap(bitmap, null, RectF(left, top, left + dw, top + dh), brush(ink))
        }
    }

    private fun mark(name: String?, group: String, x: Float, y: Float) {
        val bmp = name?.let { logos.decode(it) }
        if (bmp != null) image(bmp, x, y, 22f, 22f, 5f) else {
            box(x, y, 22f, 22f, 5f, 0xff827e4a.toInt())
            text(group.take(2), x + 3f, y + 6.5f, 8f, Color.WHITE, bold, 17f)
        }
    }

    private fun poster(f: Film, x: Float, y: Float, w: Float, shadow: Boolean) {
        val h = w * 1.5f
        if (shadow) box(x, y, w, h, 10f, paper, 19f)
        val art = source.posters.firstOrNull()
        if (art != null) image(art, x, y, w, h, 10f)
        else {
            val p = brush(ink)
            p.shader = LinearGradient(x, y, x, y + h, f.topColor.toColorInt(), f.bottomColor.toColorInt(), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(x, y, x + w, y + h, 10f, 10f, p)
            val count = f.posterText.count { it != '\n' }.coerceAtLeast(1)
            val size = w * if (f.vertical) min(.18f, 1.16f / (count * 1.2f)) else .125f
            val lines = wrap(f.posterText, w * .8f, size, bold)
            lines.take(6).forEachIndexed { i, row ->
                text(row, x + w * .108f, y + w * .13f + size * 1.25f * i, size, 0xfff2efe9.toInt(), bold, w * .8f)
            }
            text("影 见", x + w * .89f, y + h - w * .18f, w * .06f, 0x88ffffff.toInt(), normal, w * .4f, true, 1f)
        }
        val border = brush(alpha(if (shadow) Color.WHITE else accent, .48f))
        border.style = Paint.Style.STROKE
        border.strokeWidth = .8f
        canvas.drawRoundRect(x, y, x + w, y + h, 10f, 10f, border)
    }

    private fun tags(f: Film, x: Float, y: Float) {
        var left = x
        fun tag(label: String, tint: Int) {
            val width = min(type(10f, bold).measureText(label) + 18f, x + 320f - left)
            if (width < 25f) return
            box(left, y, width, 20f, 10f, alpha(tint, .14f))
            val p = brush(alpha(tint, .4f))
            p.style = Paint.Style.STROKE
            p.strokeWidth = .7f
            canvas.drawRoundRect(left, y, left + width, y + 20f, 10f, 10f, p)
            text(label, left + 9, y + 4.4f, 10f, tint, bold, width - 17f)
            left += width + 6
        }
        tag(f.print.category, brand(f.print.tint.toColorInt()))
        f.record.special?.takeIf { it.isNotBlank() && it != f.print.category }?.let { tag(it, accent) }
    }

    private fun barcode(number: String, x: Float, y: Float, w: Float, h: Float) {
        var n = number.toDouble() * 2654435761.0 % 4294967296.0
        fun next(): Double {
            n = (n * 1103515245.0 + 12345.0) % 4294967296.0
            return n / 4294967295.0
        }
        var left = x
        while (left < x + w) {
            val width = (2 + (next() * 5).toInt()) * .6f
            if (next() > .45) box(left, y, min(width, x + w - left), h, 0f, alpha(ink, .85f))
            left += width + 1.2f
        }
    }

    private fun page(height: Float, wide: Boolean = false, render: () -> Unit): Bitmap {
        val scale = if (wide) 2f else 3f
        val result = createBitmap(1200, (height * scale).roundToInt())
        canvas = Canvas(result)
        canvas.scale(scale, scale)
        canvas.drawColor(bg)
        val r = if (wide) 18f else 20f
        val w = if (wide) 564f else 364f
        box(18f, 18f, w, height - 36f, r, paper, if (wide) 0f else 17f)
        val p = brush(line)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f
        canvas.drawRoundRect(18f, 18f, 18f + w, height - 18f, r, r, p)
        render()
        return result
    }

    private fun tear(y: Float) {
        line(34f, y, 366f, y, true)
        for (x in listOf(18f, 382f)) canvas.drawCircle(x, y, 11f, brush(bg))
    }

    private fun portrait(film: Film): Bitmap {
        val r = film.record
        val title = wrap(r.title, 320f, 24f, bold)
        val cinema = wrap(r.cinema.ifBlank { "—" }, if (r.cinema.isBlank()) 320f else 290f)
        val hall = wrap(r.hall.ifBlank { "—" }, 153f)
        val seat = wrap(r.seat.ifBlank { "—" }, 153f)
        val note = r.note?.takeIf { it.isNotEmpty() }?.let { wrap(it, 320f) }.orEmpty()
        val details = fields.map { wrap(it.name, 320f, 10f, bold) to wrap(it.value, 320f) }
        val dateY = 366f + (title.size - 1) * 30
        val cinemaY = dateY + 44f
        val hallY = cinemaY + 51f + max(0, cinema.size * 17 - 22) + if (r.region.isNotEmpty()) 17f else 0f
        val priceY = hallY + 44f + (max(hall.size, seat.size) - 1) * 17
        val fieldsY = priceY + 44f + if (note.isEmpty()) 0f else 27f + note.size * 17
        val perforation = fieldsY + 9f + details.sumOf { (name, value) -> 12 + name.size * 15 + value.size * 17 }
        return page(perforation + 110f) {
            val tint = brush(tile)
            tint.shader = LinearGradient(18f, 18f, 382f, 262f, tile, paper, Shader.TileMode.CLAMP)
            canvas.withSave {
                clipPath(Path().apply { addRoundRect(RectF(18f, 18f, 382f, 310f), 20f, 20f, Path.Direction.CW) })
                drawRect(18f, 18f, 382f, 262f, tint)
                source.posters.firstOrNull()?.let { image(it, 18f, 18f, 364f, 244f, 0f); drawRect(18f, 18f, 382f, 262f, brush(0xC0000000.toInt())) }
            }
            val photo = source.posters.isNotEmpty()
            text("影见 · ADMIT ONE", 38f, 35f, 10f, if (photo) 0xfff59e0b.toInt() else accent, bold, tracking = 2f)
            text("No.${film.ticketNumber}", 362f, 35f, 10f, if (photo) Color.WHITE else muted, numbers, right = true)
            poster(film, 138f, 60f, 124f, true)
            title.forEachIndexed { i, row -> text(row, 40f, 282f + i * 30f, 24f, ink, bold, 320f) }
            tags(film, 40f, dateY - 49f)
            line(40f, dateY - 15f, 360f, dateY - 15f)
            fun field(label: String, data: List<String>, y: Float, x: Float = 40f, font: Typeface = medium) {
                text(label, x, y, 10f, muted, bold, tracking = 1.6f)
                data.forEachIndexed { i, row -> text(row, x, y + 15f + i * 17, 14f, ink, font) }
            }
            field("日期", listOf(film.fullDate), dateY, font = numbers)
            text("影院", 40f, cinemaY, 10f, muted, bold, tracking = 1.6f)
            if (r.cinema.isNotBlank()) mark(film.print.chainLogo, r.cinema, 40f, cinemaY + 16f)
            cinema.forEachIndexed { i, row -> text(row, if (r.cinema.isBlank()) 40f else 70f,
                cinemaY + 19f + i * 17, 14f, ink, medium) }
            if (r.region.isNotEmpty()) text(r.region, 40f, hallY - 26f, 11f, muted)
            field("影厅", hall, hallY)
            field("座位", seat, hallY, 207f)
            field("票价", listOf(film.priceLabel), priceY, font = numbers)
            if (note.isNotEmpty()) field("备注", note, priceY + 44)
            var y = fieldsY
            details.forEach { (name, value) ->
                name.forEach { text(it, 40f, y, 10f, muted, bold); y += 15f }
                value.forEach { text(it, 40f, y, 14f, ink, medium); y += 17f }
                y += 12f
            }
            tear(perforation)
            barcode(film.ticketNumber, 40f, perforation + 21f, 140f, 32f)
            text("NO.${film.ticketNumber}", 40f, perforation + 59f, 10f, muted, numbers, tracking = 2f)
            val digits = film.ordinal.toString()
            val size = min(34f, 34f * 104f / type(34f, book).measureText(digits))
            text("第", 329f - type(size, book).measureText(digits), perforation + 40f, 11f, muted)
            text(digits, 346f, perforation + 51f - size * .9f, size, ink, book, 109f, true)
            text("部", 360f, perforation + 40f, 11f, muted, right = true)
            text("${film.viewingYear} 年第 ${film.yearOrdinal} 部", 360f, perforation + 61f, 11f, muted, right = true)
        }
    }

    private fun landscape(f: Film): Bitmap {
        val labelWidth = (fields.maxOfOrNull { type(11f, normal).measureText(it.name) } ?: 0f).coerceIn(26f, 96f)
        val details = fields.map { wrap(it.name, labelWidth, 11f, normal) to wrap(it.value, 316f - labelWidth, 12.5f) }
        val extra = details.sumOf { (name, value) -> 5 + max(name.size, value.size) * 16 }.toFloat()
        return page(315f + extra, true) {
            val r = f.record
            poster(f, 40f, 46.5f + extra / 2, 148f, false)
            line(210f, 34f, 210f, 281f + extra, true)
            text("影见 · CINEMA JOURNAL", 232f, 37f, 10f, accent, bold, tracking = 2.2f)
            text("第 ${f.ordinal} 部", 560f, 37f, 11f, muted, numbers, right = true)
            val title = wrap(r.title, 328f, 22f, bold)
            title.take(2).forEachIndexed { i, value ->
                text(if (i == 1 && title.size > 2) value + "…" else value, 232f, 61f + 25 * i, 22f, ink, bold, 328f)
            }
            tags(f, 232f, if (title.size > 1) 122f else 98f)
            listOf("日期" to f.fullDate, "影院" to r.cinema, "影厅" to listOf(r.hall, r.seat)
                .filter { it.isNotBlank() }.joinToString(" · "), "票价" to f.priceLabel).forEachIndexed { i, pair ->
                val top = 157f + i * 21f
                text(pair.first, 232f, top, 11f, muted)
                text(pair.second.ifEmpty { "—" }, 270f, top - 1f, 12.5f, ink, if (i == 0 || i == 3) numbers else medium, 290f)
            }
            var y = 241f
            details.forEach { (name, value) ->
                name.forEachIndexed { i, row -> text(row, 232f, y + i * 16, 11f, muted) }
                value.forEachIndexed { i, row -> text(row, 244f + labelWidth, y - 1f + i * 16, 12.5f, ink, medium) }
                y += 5f + max(name.size, value.size) * 16
            }
            line(232f, 246f + extra, 560f, 246f + extra, true)
            barcode(f.ticketNumber, 232f, 256f + extra, 112f, 22f)
            text("NO.${f.ticketNumber}", 354f, 262f + extra, 10f, muted, numbers)
            r.note?.let { text(it, 560f, 261f + extra, 11f, accent, normal, 116f, true) }
        }
    }

    private fun annual(s: Statistics): Bitmap {
        val yr = requireNotNull(s.selectedYear)
        val formats = s.formats.take(5)
        val cinemas = s.topCinemas.take(3)
        val repeats = s.rewatched.take(5)
        val costs = s.spending.map { it.label(source.shelf.options) }
        val posters = source.posters
        val formatTop = 313f + if (s.comparison != null) 53f else 0f
        val calendar = formatTop + if (formats.isEmpty()) 0f else 60f + formats.size * 22f
        val ranks = calendar + 262f
        val second = ranks + if (cinemas.isEmpty()) 0f else 58f + cinemas.size * 30f
        val wall = second + if (repeats.isEmpty()) 0f else 38f + repeats.size * 23f
        val stub = wall + 1f / 3f + if (posters.isEmpty()) 0f else 62f + ((posters.size + 3) / 4) * 119f
        return page(stub + 96f) {
            text("影见 · CINEMA JOURNAL", 40f, 40f, 10f, accent, bold, tracking = 2f)
            text("生成于 ${source.shelf.today}", 360f, 40f, 10f, muted, numbers, right = true)
            text(yr.toString(), 40f, 62f, 44f, ink, book)
            text("年度观影报告", 151f, 81f, 22f, ink, bold)
            val labels = listOf("观影场次", "不同影片", "打卡影院", "累计花费")
            val values = listOf(s.totalScreenings.toString(), s.uniqueFilms.toString(), s.uniqueCinemas.toString(), costs.firstOrNull() ?: "—")
            for (i in 0..3) {
                val x = 40f + i % 2 * 165f
                val y = 133f + i / 2 * 85f
                box(x, y, 155f, if (i < 2) 68f else 76f, 12f, tile, 8f)
                val size = min(25f, 25f * 131f / type(25f, book).measureText(values[i]))
                text(values[i], x + 12f, y + 11f, size, if (i == 0) accent else ink, book, 133f)
                text(labels[i], x + 12f, y + 43f, 10f, muted)
                if (i == 3 && costs.size > 1) text("另有 " + costs.drop(1).joinToString(" · "), x + 12f, y + 57f,
                    9f, muted, normal, 132f)
            }
            s.comparison?.let { yoy ->
                box(40f, 313f, 320f, 33f, 10f, tile)
                text(yoy.period, 51f, 324f, 10.5f, muted, width = 136f)
                text("${yoy.count} vs ${yoy.previousCount} 场", 190f, 324f, 11f, ink, numbers, 86f)
                val tint = when {
                    yoy.countDelta == 0 -> muted
                    yoy.countDelta > 0 -> if (dark) 0xff4ade80.toInt() else 0xff059669.toInt()
                    else -> if (dark) 0xfffb7185.toInt() else 0xffe11d48.toInt()
                }
                text(yoy.shows, 350f, 324f, 11f, tint, bold, 71f, true)
            }
            if (formats.isNotEmpty()) {
                line(40f, formatTop, 360f, formatTop)
                text("制式偏好", 40f, formatTop + 20f, 14f, ink, bold)
                formats.forEachIndexed { i, slice ->
                    val y = formatTop + 48f + 22f * i
                    text(slice.category, 122f, y, 11.5f, muted, medium, 82f, true)
                    box(130f, y + 2f, 198f, 8f, 4f, line)
                    box(130f, y + 2f, max(6f, 198f * slice.count / formats.first().count), 8f, 4f,
                        brand(slice.colorHex or Color.BLACK))
                    text(slice.count.toString(), 360f, y, 11.5f, ink, numbers, right = true)
                }
            }
            line(40f, calendar, 360f, calendar)
            text("观影日历", 40f, calendar + 20f, 14f, ink, bold)
            text("共观影 ${s.activeDays} 天", 360f, calendar + 22f, 11f, muted, normal, right = true)
            fun cell(x: Float, y: Float, count: Int) = box(x, y, 7.2f, 7.2f, 1.8f,
                if (count == 0) faint else alpha(accent, heat(count)))
            for (m in 1..12) {
                val y = calendar + 49f + (m - 1) * 14.75f
                text("${m}月", 68f, y - 2f, 10f, muted, numbers, right = true)
                for (d in 1..s.days(m)) cell(75f + (d - 1) * 9.2f, y, s.dayCounts["$m-$d"] ?: 0)
            }
            text("少", 298f, calendar + 229f, 10f, muted)
            repeat(4) { cell(312f + it * 9.4f, calendar + 231f, it) }
            text("多", 350f, calendar + 229f, 10f, muted)
            if (cinemas.isNotEmpty() || repeats.isNotEmpty()) line(40f, ranks, 360f, ranks)
            if (cinemas.isNotEmpty()) {
                text("常去影院", 40f, ranks + 20f, 14f, ink, bold)
                cinemas.forEachIndexed { i, c ->
                    val y = ranks + 47f + i * 30f
                    mark(c.logo(source.shelf.library), c.chain.ifBlank { c.name }, 40f, y)
                    text(source.shelf.library.byCinema[c.key]?.label ?: c.name, 70f, y + 4f, 12.5f, ink, medium, 244f)
                    text("${c.count} 场", 360f, y + 5f, 11.5f, accent, numbers, right = true)
                }
            }
            if (repeats.isNotEmpty()) {
                val top = second + if (cinemas.isEmpty()) 16f else 0f
                text("二刷影片", 40f, top, 14f, ink, bold)
                repeats.forEachIndexed { i, r ->
                    text(r.title, 40f, top + 26f + 23f * i, 12.5f, ink, medium, 274f)
                    text("×${r.count}", 360f, top + 26f + 23f * i, 11.5f, accent, numbers, right = true)
                }
            }
            if (posters.isNotEmpty()) {
                line(40f, wall, 360f, wall)
                text("这一年看过的", 40f, wall + 20f, 14f, ink, bold)
                posters.forEachIndexed { i, art -> image(art, 40f + i % 4 * 82f, wall + 48f + i / 4 * 119f, 74f, 111f, 6f) }
            }
            tear(stub)
            barcode(yr.toString(), 40f, stub + 25f, 118f, 28f)
            text("NO.$yr", 170f, stub + 33f, 10.5f, muted, numbers)
            text("影见 · 每一次影院之旅", 360f, stub + 33f, 10.5f, muted, right = true)
        }
    }

    fun render(layout: CardLayout, file: File) {
        val bitmap = when (layout) {
            CardLayout.Portrait -> portrait(requireNotNull(source.film))
            CardLayout.Landscape -> landscape(requireNotNull(source.film))
            CardLayout.Annual -> annual(requireNotNull(source.stats))
        }
        try {
            file.outputStream().buffered().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }
}
