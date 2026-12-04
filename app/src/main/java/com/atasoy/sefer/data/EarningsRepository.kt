package com.atasoy.sefer.data

import com.atasoy.sefer.domain.DayTotal
import com.atasoy.sefer.domain.Insights
import com.atasoy.sefer.domain.PeriodComparison
import com.atasoy.sefer.domain.PeriodTotals
import com.atasoy.sefer.domain.PortShare
import com.atasoy.sefer.domain.TripStatus
import com.atasoy.sefer.domain.WeekBucket
import com.atasoy.sefer.domain.WorkDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.time.LocalDate
import kotlin.math.roundToLong

/** Bir donemin (gun / hafta / ay) kazanc ve odeme ozeti. */
data class PeriodSummary(
    val startDate: LocalDate,
    val endDateExclusive: LocalDate,
    val from: Long,
    val to: Long,
    /** Donemdeki tum (silinmemis) seferler, iptal dahil. */
    val allTrips: List<Trip>,
    /** Ucrete dahil tamamlanmis seferler. */
    val trips: List<Trip>,
    val earned: Long,
    val payments: List<Payment>,
    val received: Long,
    /** Donem oncesi: tum kazanc - tum odemeler. */
    val carriedOver: Long,
    val daily: List<Pair<LocalDate, Long>>,
    val dailyCounts: List<Pair<LocalDate, Int>>,
    /** Sadece gidilen limanlar, sefer sayisina gore. */
    val portCounts: List<Pair<String, Int>>,
    /** Donemin her gunu: ucret + sefer sayisi (Insights.dailyTotals). [daily]/[dailyCounts] bundan turetilir. */
    val days: List<DayTotal> = emptyList(),
    /** Pazartesi baslayan haftalar (donem sinirina kirpilmis). */
    val weeks: List<WeekBucket> = emptyList(),
) {
    val remaining: Long get() = carriedOver + earned - received
    val totalDistanceM: Double get() = trips.sumOf { it.totalDistanceM }
    val totalWaitMs: Long get() = trips.sumOf { it.beklemeMs ?: 0L }

    /** Tamamlanmis (iptal/silinmis olmayan) seferler, baslangica gore — ucrete dahil olmayanlar da. */
    val completedTrips: List<Trip> get() = allTrips.filter { it.durum == TripStatus.TAMAMLANDI && !it.silindi }.sortedBy { it.baslangicZamani }

    /** Karsilastirma icin toplamlar (ucrete dahil seferler). */
    val totals: PeriodTotals get() = PeriodTotals(trips.size, totalDistanceM.roundToLong(), earned)
}

/** Kazanc ekrani icin hazir hesaplanmis gorunum (ana is parcacigi disinda uretilir). */
data class EarningsView(
    val sum: PeriodSummary,
    val previous: PeriodSummary,
    val comparison: PeriodComparison,
    val ports: List<PortShare>,
)

class EarningsRepository(private val db: AppDatabase, private val onChanged: () -> Unit = {}) {

    fun range(start: LocalDate, endExclusive: LocalDate, dayStartHour: Int): Pair<Long, Long> =
        WorkDay.startOf(start, dayStartHour) to WorkDay.startOf(endExclusive, dayStartHour)

    fun observe(start: LocalDate, endExclusive: LocalDate, dayStartHour: Int): Flow<PeriodSummary> {
        val (from, to) = range(start, endExclusive, dayStartHour)
        return combine(
            db.tripDao().observeRange(from, to),
            db.paymentDao().observeRange(from, to),
            db.tripDao().observeEarningsBefore(from),
            db.paymentDao().observeSumBefore(from),
        ) { trips, payments, eb, pb ->
            build(start, endExclusive, from, to, trips, payments, eb - pb, dayStartHour)
        }.flowOn(Dispatchers.Default)
    }

    /**
     * Donem + hemen onceki ayni uzunluktaki donem ([prevStart] .. [start]) ve karsilastirma.
     * Tum toplama/gruplama Dispatchers.Default'ta yapilir (Compose yalnizca hazir listeyi cizer).
     */
    fun observeView(start: LocalDate, endExclusive: LocalDate, prevStart: LocalDate, dayStartHour: Int): Flow<EarningsView> =
        combine(observe(start, endExclusive, dayStartHour), observe(prevStart, start, dayStartHour)) { cur, prev ->
            EarningsView(cur, prev, Insights.compare(cur.totals, prev.totals), Insights.portShares(cur.portCounts))
        }.flowOn(Dispatchers.Default)

    suspend fun load(start: LocalDate, endExclusive: LocalDate, dayStartHour: Int): PeriodSummary {
        val (from, to) = range(start, endExclusive, dayStartHour)
        val trips = db.tripDao().getRange(from, to)
        val payments = db.paymentDao().getRange(from, to)
        val carried = db.tripDao().earningsBefore(from) - db.paymentDao().sumBefore(from)
        return build(start, endExclusive, from, to, trips, payments, carried, dayStartHour)
    }

    private fun build(
        start: LocalDate,
        endExclusive: LocalDate,
        from: Long,
        to: Long,
        all: List<Trip>,
        payments: List<Payment>,
        carried: Long,
        dayStartHour: Int,
    ): PeriodSummary {
        val counted = all.filter { it.counted }
        val days = Insights.dailyTotals(start, endExclusive, counted, { WorkDay.dateOf(it.baslangicZamani, dayStartHour) }, { it.ucretKurus ?: 0L })
        val daily = days.map { it.date to it.kurus }
        val dailyCounts = days.map { it.date to it.trips }
        val portCounts = Insights.portCounts(all.filter { it.durum == TripStatus.TAMAMLANDI && !it.silindi }) { it.hedefAdi }
        return PeriodSummary(
            startDate = start,
            endDateExclusive = endExclusive,
            from = from,
            to = to,
            allTrips = all,
            trips = counted,
            earned = counted.sumOf { it.ucretKurus ?: 0L },
            payments = payments,
            received = payments.sumOf { it.tutarKurus },
            carriedOver = carried,
            daily = daily,
            dailyCounts = dailyCounts,
            portCounts = portCounts,
            days = days,
            weeks = Insights.weekBuckets(days),
        )
    }

    suspend fun addPayment(kurus: Long, date: LocalDate, aciklama: String?) {
        // Gun ici ogle saati: is gunu sinirlarindan bagimsiz olarak dogru gune duser.
        val zaman = date.atTime(12, 0).atZone(com.atasoy.sefer.domain.ISTANBUL).toInstant().toEpochMilli()
        db.paymentDao().insert(
            Payment(tutarKurus = kurus, zaman = zaman, aciklama = aciklama?.trim()?.ifBlank { null }, olusturma = System.currentTimeMillis()),
        )
        onChanged()
    }

    suspend fun deletePayment(id: Long) {
        db.paymentDao().delete(id)
        onChanged()
    }
}
