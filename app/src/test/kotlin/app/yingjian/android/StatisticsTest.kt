package app.yingjian.android

import org.junit.Assert.*
import org.junit.Test

class StatisticsTest {
    private val base = """
        "selectedYear":2024,"totalScreenings":4,"uniqueFilms":4,"uniqueCinemas":1,"uniqueRegions":1,
        "spending":[],"yearlyTrend":[],"monthlyTrend":[],"formats":[],"topCinemas":[],"rewatched":[],
        "yoy":null,"dayCounts":{"2-29":2,"10-1":1},"activeDays":2,"busiestDay":{"month":2,"day":29,"count":2}
    """.trimIndent()

    @Test fun missingOptionalStatsUseEmptyValues() {
        val stats = dataJson.decodeFromString<Statistics>("{$base}")
        assertNull(stats.priceSpread)
        assertTrue(stats.dayRecordIDs.isEmpty())
        assertTrue(stats.weekdayCounts.isEmpty())
        assertEquals(0, stats.specialFormatCount)
        assertEquals(0, stats.uniqueViewingDays)
        assertEquals(0, stats.weekendCount)
        assertEquals(0, stats.datedCount)
    }

    @Test fun priceAndCalendarKeepRecordScope() {
        val stats = dataJson.decodeFromString<Statistics>("""{
            $base,
            "priceSpread":{"currency":"CNY","min":0,"minRecordID":"b","minTitle":"乙",
                "median":34.5,"max":69,"maxRecordID":"a","maxTitle":"甲"},
            "dayRecordIDs":{"2-29":["a","b"],"10-1":["c"]},
            "weekdayCounts":[0,0,1,0,2,0,0],"datedCount":3,"uniqueViewingDays":2,"specialFormatCount":1
        }""")
        assertEquals(PriceSpread("CNY", 0.0, "b", "乙", 34.5, 69.0, "a", "甲"), stats.priceSpread)
        assertEquals(listOf("a", "b"), stats.dayRecordIDs["2-29"])
        assertEquals(1001, stats.calendarDate())
        assertEquals(229, stats.calendarDate(2))
        assertEquals(700, stats.calendarDate(7))
        assertEquals(28, stats.copy(selectedYear = 2025).days(2))
        assertEquals(3, stats.datedCount)
        assertEquals(2, stats.weekdayCounts[4])
        assertEquals(2, stats.uniqueViewingDays)
        assertEquals(1, stats.specialFormatCount)
    }

    @Test fun monthOnlyHasNoSelectedDay() {
        val stats = dataJson.decodeFromString<Statistics>("{$base}").copy(
            dayCounts = emptyMap(), activeDays = 0, busiestDay = null,
            monthlyTrend = listOf(Trend(month = 7, count = 1, cnySpend = 0.0))
        )
        assertEquals(700, stats.calendarDate())
    }
}
