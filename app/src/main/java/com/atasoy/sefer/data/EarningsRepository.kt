package com.atasoy.sefer.data

import com.atasoy.sefer.domain.TripStatus
import com.atasoy.sefer.domain.WorkDay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate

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
) {
    val remaining: Long get() = carriedOver + earned - received
    val totalDistanceM: Double get() = trips.sumOf { it.totalDistanceM }
    val totalWaitMs: Long get() = trips.sumOf { it.beklemeMs ?: 0L }
}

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
        }
    }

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
        val days = generateSequence(start) { it.plusDays(1) }.takeWhile { it.isBefore(endExclusive) }.toList()
        val byDay = counted.groupBy { WorkDay.dateOf(it.baslangicZamani, dayStartHour) }
        val daily = days.map { d -> d to (byDay[d]?.sumOf { it.ucretKurus ?: 0L } ?: 0L) }
        val dailyCounts = days.map { d -> d to (byDay[d]?.size ?: 0) }
        val portCounts = all.filter { it.durum == TripStatus.TAMAMLANDI }
            .groupingBy { it.hedefAdi }.eachCount()
            .toList().sortedByDescending { it.second }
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
