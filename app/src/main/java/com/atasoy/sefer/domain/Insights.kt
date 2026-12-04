package com.atasoy.sefer.domain

import java.text.Collator
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Bir is gununun toplami (ucrete dahil seferler). Para kurus. */
data class DayTotal(val date: LocalDate, val kurus: Long, val trips: Int)

/** Limana gore sefer sayisi + paydaki orani (0..1). */
data class PortShare(val port: String, val trips: Int, val share: Float)

/**
 * Donem icindeki bir takvim haftasi (Pazartesi baslar). [start]/[end] donem sinirina kirpilir
 * (ör. ay 3 Aralik Carsamba basliyorsa ilk kova 1–7 degil, ayin ilk gunuyle baslar).
 */
data class WeekBucket(
    val index: Int,
    val start: LocalDate,
    /** Dahil. */
    val end: LocalDate,
    val kurus: Long,
    val trips: Int,
) {
    fun contains(d: LocalDate): Boolean = !d.isBefore(start) && !d.isAfter(end)
}

enum class Trend { UP, DOWN, SAME }

/** Bu donem / onceki donem farki. */
data class Delta(val current: Long, val previous: Long) {
    val diff: Long get() = current - previous
    val trend: Trend get() = when {
        diff > 0 -> Trend.UP
        diff < 0 -> Trend.DOWN
        else -> Trend.SAME
    }

    /** Yuvarlanmis yuzde degisim; onceki donem 0 ise hesaplanamaz → null (ekranda "yeni" / "—"). */
    val percent: Int? get() = if (previous == 0L) null else (diff * 100.0 / abs(previous)).roundToInt()
}

/** Bir donemin karsilastirilan toplamlari: sefer sayisi, mesafe (metre), kazanc (kurus). */
data class PeriodTotals(val trips: Int, val distanceM: Long, val kurus: Long)

data class PeriodComparison(val trips: Delta, val distanceM: Delta, val kurus: Delta)

/**
 * Kazanc ekrani ve PDF raporlari icin saf hesaplar (Android yok, birim testli: InsightsTest).
 * Seferler genel tiplerle verilir; [com.atasoy.sefer.data.EarningsRepository] Trip -> deger eslemesini yapar.
 */
object Insights {
    private val trCollator: Collator = Collator.getInstance(Locale.forLanguageTag("tr")).apply { strength = Collator.SECONDARY }

    /** [start] dahil, [endExclusive] haric tum gunler. */
    fun days(start: LocalDate, endExclusive: LocalDate): List<LocalDate> =
        generateSequence(start) { it.plusDays(1) }.takeWhile { it.isBefore(endExclusive) }.toList()

    /** Donemin her gunu icin toplam ucret ve sefer sayisi (seferi olmayan gunler 0). Donem disi kalemler yok sayilir. */
    fun <T> dailyTotals(
        start: LocalDate,
        endExclusive: LocalDate,
        items: List<T>,
        dayOf: (T) -> LocalDate,
        kurusOf: (T) -> Long,
    ): List<DayTotal> {
        val byDay = items.groupBy(dayOf)
        return days(start, endExclusive).map { d ->
            val list = byDay[d].orEmpty()
            DayTotal(d, list.sumOf(kurusOf), list.size)
        }
    }

    /** Limana gore sefer sayisi: cok olandan aza, esitlikte ada gore (Turkce siralama). Bos ad "—". */
    fun <T> portCounts(items: List<T>, portOf: (T) -> String): List<Pair<String, Int>> =
        items.groupingBy { portOf(it).trim().ifEmpty { "—" } }.eachCount()
            .toList()
            .sortedWith { a, b -> if (a.second != b.second) b.second - a.second else trCollator.compare(a.first, b.first) }

    fun portShares(counts: List<Pair<String, Int>>): List<PortShare> {
        val total = counts.sumOf { it.second }
        return counts.map { (p, n) -> PortShare(p, n, if (total == 0) 0f else n.toFloat() / total) }
    }

    /** Gunluk toplamlari Pazartesi baslayan haftalara toplar (donem sinirina kirpilmis). */
    fun weekBuckets(daily: List<DayTotal>): List<WeekBucket> {
        if (daily.isEmpty()) return emptyList()
        val sorted = daily.sortedBy { it.date }
        return sorted.groupBy { WorkDay.weekStart(it.date) }
            .toSortedMap()
            .values
            .mapIndexed { i, list ->
                WeekBucket(i, list.first().date, list.last().date, list.sumOf { it.kurus }, list.sumOf { it.trips })
            }
    }

    fun compare(current: PeriodTotals, previous: PeriodTotals): PeriodComparison = PeriodComparison(
        trips = Delta(current.trips.toLong(), previous.trips.toLong()),
        distanceM = Delta(current.distanceM, previous.distanceM),
        kurus = Delta(current.kurus, previous.kurus),
    )

    /** Kalemleri gune gore gruplar: gunler artan, gun icinde verilen sira korunur. Bos gun dondurmez. */
    fun <T> groupByDay(items: List<T>, dayOf: (T) -> LocalDate): List<Pair<LocalDate, List<T>>> =
        items.groupBy(dayOf).toSortedMap().map { (d, l) -> d to l }

    /** En cok kazanilan gun (hic kazanc yoksa null). */
    fun bestDay(daily: List<DayTotal>): DayTotal? = daily.filter { it.kurus > 0 }.maxByOrNull { it.kurus }

    /** Seferli gunlerin ortalama kazanci (kurus); seferli gun yoksa 0. */
    fun averagePerActiveDay(daily: List<DayTotal>): Long {
        val active = daily.filter { it.trips > 0 }
        return if (active.isEmpty()) 0L else active.sumOf { it.kurus } / active.size
    }

    /**
     * Grafik ekseni icin "guzel" ust sinir: [v]'den kucuk olmayan 1 / 2 / 2,5 / 5 x 10^n.
     * ör. 1.530 -> 2.000, 204.000 -> 250.000. v <= 0 ise 1.
     */
    fun niceCeil(v: Long): Long {
        if (v <= 0L) return 1L
        var p = 1L
        while (p <= v / 10) p *= 10
        for (m in longArrayOf(10, 20, 25, 50, 100)) {
            val c = p * m / 10
            if (c >= v) return c
        }
        return p * 10
    }
}
