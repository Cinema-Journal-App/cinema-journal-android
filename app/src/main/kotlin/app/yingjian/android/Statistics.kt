package app.yingjian.android

import app.yingjian.core.computeStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

@Serializable
data class Spend(val currency: String, val total: Double, val count: Int, val average: Double) {
    fun label(options: Options, mean: Boolean = false): String {
        return priceLabel(options, currency, if (mean) average else total, mean)
    }
}

internal fun priceLabel(options: Options, currency: String, value: Double, mean: Boolean = false): String {
    val symbol = options.currencyNames.getOrNull(options.currencies.indexOf(currency))
        ?.substringAfter(' ') ?: "$currency "
    val n = if (mean) (value * 10).roundToLong() / 10.0 else value
    return symbol + when {
        abs(n - n.roundToLong()) < 1e-7 -> n.roundToLong().toString()
        mean -> String.format(Locale.ROOT, "%.1f", n)
        else -> String.format(Locale.ROOT, "%.2f", n)
    }
}

@Serializable
data class Trend(val year: Int? = null, val month: Int? = null, val count: Int, val cnySpend: Double) {
    val label get() = if (year != null) "$year 年" else "$month 月"
}

@Serializable
data class Slice(val category: String, val count: Int, val share: Float, val colorHex: Int)
@Serializable
data class Rank(val name: String, val chain: String, val region: String, val count: Int, val latestDate: String = "") {
    val key get() = "$region\n${name.trim()}"
    fun logo(library: Library) = library.items.firstOrNull {
        it.record.date == latestDate && it.record.cinema.trim() == name && it.record.region.trim() == region
    }?.print?.chainLogo
}
@Serializable
data class Rewatch(val title: String, val count: Int, val recordIDs: List<String>, val latestDate: String = "")
@Serializable
data class Comparison(
    val previousYear: Int, val maxMonth: Int, val count: Int, val previousCount: Int,
    val cnySpend: Double, val previousCNYSpend: Double, val countDelta: Int, val countPercent: Int?,
    val spendDelta: Long, val spendPercent: Long?
) {
    val period get() = "较 $previousYear 年同期（1–$maxMonth 月）"
    val shows get() = difference(countDelta.toLong(), countPercent?.toLong())

    private fun difference(n: Long, change: Long?): String {
        if (n == 0L) return "持平"
        val arrow = if (n > 0) "↑" else "↓"
        return "$arrow${abs(n)}" + if (change == null) "" else " (${if (change > 0) "+" else ""}$change%)"
    }
}
@Serializable
data class PeakDay(val month: Int, val day: Int, val count: Int)
@Serializable
data class PriceSpread(
    val currency: String, val min: Double, val minRecordID: String, val minTitle: String,
    val median: Double, val max: Double, val maxRecordID: String, val maxTitle: String
)

@Serializable
data class Statistics(
    val selectedYear: Int?, val totalScreenings: Int, val uniqueFilms: Int,
    val uniqueCinemas: Int, val uniqueRegions: Int, val spending: List<Spend>,
    val yearlyTrend: List<Trend>, val monthlyTrend: List<Trend>, val formats: List<Slice>,
    val topCinemas: List<Rank>, val rewatched: List<Rewatch>, val yoy: Comparison?,
    val dayCounts: Map<String, Int>, val activeDays: Int, val busiestDay: PeakDay?,
    val priceSpread: PriceSpread? = null, val specialFormatCount: Int = 0,
    val dayRecordIDs: Map<String, List<String>> = emptyMap(), val uniqueViewingDays: Int = 0,
    val weekdayCounts: List<Int> = emptyList(), val weekendCount: Int = 0, val datedCount: Int = 0
) {
    val comparison get() = yoy?.takeIf { it.previousCount > 0 || it.previousCNYSpend > 0 }
    fun days(month: Int): Int {
        val y = selectedYear ?: return 0
        return when (month) {
            2 -> if (y % 400 == 0 || y % 4 == 0 && y % 100 != 0) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }
    }
}

// 月日按 MMDD 排序，日为 0 表示仅选中月份。
internal fun Statistics.calendarDate(month: Int? = null, day: Int? = null): Int {
    val m = month ?: monthlyTrend.lastOrNull { it.count > 0 }?.month ?: 1
    if (day != null) return m * 100 + day
    if (month != null) return m * 100 + ((1..days(m)).firstOrNull { "$m-$it" in dayCounts } ?: 0)
    for (i in 12 downTo 1) {
        val last = (days(i) downTo 1).firstOrNull { "$i-$it" in dayCounts }
        if (last != null) return i * 100 + last
    }
    return m * 100
}

suspend fun Library.statistics(year: Int?): Statistics = withContext(Dispatchers.Default) {
    reports.computeIfAbsent(year ?: 0) {
        dataJson.decodeFromString(computeStats(dataJson.encodeToString(items.map { it.record }), year))
    }
}

data class VisitGroup(val title: String, val ids: List<String>)
data class ShareTarget(val record: String? = null, val year: Int? = null)

internal fun heat(count: Int) = when (count) { 0 -> 0f; 1 -> .42f; 2 -> .72f; else -> 1f }
