package com.atasoy.sefer

import com.atasoy.sefer.domain.DayTotal
import com.atasoy.sefer.domain.Delta
import com.atasoy.sefer.domain.Insights
import com.atasoy.sefer.domain.PeriodTotals
import com.atasoy.sefer.domain.Trend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class InsightsTest {
    private data class T(val day: LocalDate, val port: String, val kurus: Long)

    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)

    @Test
    fun dailyTotalsFillsEmptyDaysAndIgnoresOutside() {
        val items = listOf(
            T(d(12, 1), "Marport", 51000),
            T(d(12, 1), "Kumport", 51000),
            T(d(12, 1), "Ambarlı", 102000),
            T(d(12, 3), "Marport", 51000),
            T(d(11, 30), "Marport", 99999), // donem disi
        )
        val r = Insights.dailyTotals(d(12, 1), d(12, 8), items, { it.day }, { it.kurus })
        assertEquals(7, r.size)
        assertEquals(DayTotal(d(12, 1), 204000, 3), r[0])
        assertEquals(DayTotal(d(12, 2), 0, 0), r[1])
        assertEquals(DayTotal(d(12, 3), 51000, 1), r[2])
        assertEquals(255000L, r.sumOf { it.kurus })
    }

    @Test
    fun monthHasAllDays() {
        assertEquals(31, Insights.days(d(12, 1), d(12, 1).plusMonths(1)).size)
        assertEquals(28, Insights.days(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 1)).size)
    }

    @Test
    fun portCountsSortedByCountThenName() {
        val items = listOf("Marport", "Asyaport", "Marport", "Ceyport", " Asyaport ", "Çekmece", "")
        val r = Insights.portCounts(items) { it }
        assertEquals(listOf("Asyaport" to 2, "Marport" to 2, "—" to 1, "Ceyport" to 1, "Çekmece" to 1).map { it.second }, r.map { it.second })
        assertEquals("Asyaport", r[0].first)
        assertEquals("Marport", r[1].first)
        // Turkce siralama: C < Ç
        assertTrue(r.indexOfFirst { it.first == "Ceyport" } < r.indexOfFirst { it.first == "Çekmece" })
        val shares = Insights.portShares(r)
        assertEquals(1f, shares.sumOf { it.share.toDouble() }.toFloat(), 0.0001f)
        assertEquals(2f / 7f, shares[0].share, 0.0001f)
        assertTrue(Insights.portShares(emptyList()).isEmpty())
    }

    @Test
    fun weekBucketsClippedToMonth() {
        // Aralik 2026: 1 Aralik Sali. Haftalar: 1-6, 7-13, 14-20, 21-27, 28-31
        val start = d(12, 1)
        val items = listOf(T(d(12, 1), "A", 100), T(d(12, 6), "A", 200), T(d(12, 7), "A", 300), T(d(12, 31), "A", 400))
        val daily = Insights.dailyTotals(start, start.plusMonths(1), items, { it.day }, { it.kurus })
        val w = Insights.weekBuckets(daily)
        assertEquals(5, w.size)
        assertEquals(d(12, 1), w[0].start)
        assertEquals(d(12, 6), w[0].end)
        assertEquals(300L, w[0].kurus)
        assertEquals(2, w[0].trips)
        assertEquals(d(12, 7), w[1].start)
        assertEquals(d(12, 13), w[1].end)
        assertEquals(300L, w[1].kurus)
        assertEquals(d(12, 28), w[4].start)
        assertEquals(d(12, 31), w[4].end)
        assertEquals(400L, w[4].kurus)
        assertEquals(listOf(0, 1, 2, 3, 4), w.map { it.index })
        assertTrue(w[2].contains(d(12, 14)) && !w[2].contains(d(12, 21)))
        assertEquals(daily.sumOf { it.kurus }, w.sumOf { it.kurus })
        assertTrue(Insights.weekBuckets(emptyList()).isEmpty())
    }

    @Test
    fun deltaTrendAndPercent() {
        val up = Delta(150, 100)
        assertEquals(50L, up.diff)
        assertEquals(Trend.UP, up.trend)
        assertEquals(50, up.percent)
        val down = Delta(75, 100)
        assertEquals(Trend.DOWN, down.trend)
        assertEquals(-25, down.percent)
        val same = Delta(100, 100)
        assertEquals(Trend.SAME, same.trend)
        assertEquals(0, same.percent)
        // Onceki 0: yuzde yok, yon yukari
        val fresh = Delta(100, 0)
        assertNull(fresh.percent)
        assertEquals(Trend.UP, fresh.trend)
        assertEquals(Trend.SAME, Delta(0, 0).trend)
        assertNull(Delta(0, 0).percent)
        // Yuvarlama: 1/3 -> 33
        assertEquals(33, Delta(4, 3).percent)
    }

    @Test
    fun compareMonths() {
        val c = Insights.compare(PeriodTotals(12, 1_200_000, 900_000), PeriodTotals(10, 1_500_000, 900_000))
        assertEquals(Trend.UP, c.trips.trend)
        assertEquals(20, c.trips.percent)
        assertEquals(Trend.DOWN, c.distanceM.trend)
        assertEquals(-20, c.distanceM.percent)
        assertEquals(Trend.SAME, c.kurus.trend)
    }

    @Test
    fun groupByDaySortedAndKeepsOrder() {
        val items = listOf(T(d(12, 3), "B", 1), T(d(12, 1), "A", 2), T(d(12, 3), "C", 3))
        val g = Insights.groupByDay(items) { it.day }
        assertEquals(listOf(d(12, 1), d(12, 3)), g.map { it.first })
        assertEquals(listOf("B", "C"), g[1].second.map { it.port })
    }

    @Test
    fun bestDayAndAverage() {
        val daily = listOf(DayTotal(d(12, 1), 0, 0), DayTotal(d(12, 2), 102000, 2), DayTotal(d(12, 3), 204000, 3))
        assertEquals(d(12, 3), Insights.bestDay(daily)?.date)
        assertEquals(153000L, Insights.averagePerActiveDay(daily))
        assertNull(Insights.bestDay(listOf(DayTotal(d(12, 1), 0, 0))))
        assertEquals(0L, Insights.averagePerActiveDay(emptyList()))
    }

    @Test
    fun niceCeilAxis() {
        assertEquals(1L, Insights.niceCeil(0))
        assertEquals(1L, Insights.niceCeil(1))
        assertEquals(2L, Insights.niceCeil(2))
        assertEquals(5L, Insights.niceCeil(3))
        assertEquals(10L, Insights.niceCeil(10))
        assertEquals(20L, Insights.niceCeil(11))
        assertEquals(25L, Insights.niceCeil(21))
        assertEquals(200_000L, Insights.niceCeil(153_000))
        assertEquals(250_000L, Insights.niceCeil(204_000))
        assertEquals(500_000L, Insights.niceCeil(408_000))
        assertEquals(1_000_000L, Insights.niceCeil(510_000))
    }
}
