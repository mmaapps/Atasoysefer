package com.atasoy.sefer.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters

val ISTANBUL: ZoneId = ZoneId.of("Europe/Istanbul")

/**
 * Is gunu hesaplari. [dayStartHour] = 4 ise 03:30'da baslayan sefer bir onceki gune sayilir
 * (gece seferleri ayni is gunune duser).
 */
object WorkDay {
    fun dateOf(millis: Long, dayStartHour: Int, zone: ZoneId = ISTANBUL): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).minusHours(dayStartHour.toLong()).toLocalDate()

    /** Is gununun baslangic ani (o gunun saat dayStartHour'u). */
    fun startOf(date: LocalDate, dayStartHour: Int, zone: ZoneId = ISTANBUL): Long =
        date.atStartOfDay(zone).plusHours(dayStartHour.toLong()).toInstant().toEpochMilli()

    fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun monthStart(date: LocalDate): LocalDate = date.withDayOfMonth(1)

    fun periodKey(millis: Long, period: PayPeriod, dayStartHour: Int, zone: ZoneId = ISTANBUL): String {
        val d = dateOf(millis, dayStartHour, zone)
        return when (period) {
            PayPeriod.GUNLUK -> "G-$d"
            PayPeriod.HAFTALIK -> String.format(
                Locale.ROOT,
                "H-%d-W%02d",
                d.get(IsoFields.WEEK_BASED_YEAR),
                d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR),
            )
            PayPeriod.YILLIK -> "Y-${d.year}"
        }
    }
}

data class TierDef(val fromSira: Int, val kurus: Long)

data class TariffDef(
    val id: Long,
    val startDay: Long, // LocalDate.toEpochDay()
    val period: PayPeriod,
    val tiers: List<TierDef>,
)

/** Bir sefer icin ucret atamasi. */
data class PriceAssignment(val tripId: Long, val sira: Int, val kurus: Long?)

data class PricedItem(val tripId: Long, val startMillis: Long, val manual: Boolean)

/**
 * Saf Kotlin ucret hesaplayici. Donem icindeki ucrete dahil seferler baslangic zamanina gore
 * siralanir; sira numarasina gore kademe ucreti uygulanir (varsayilan 1-2: 510 TL, 3+: 1.020 TL).
 */
class PaymentCalculator(private val tariffs: List<TariffDef>) {

    fun tariffFor(dayEpoch: Long): TariffDef? =
        tariffs.filter { it.startDay <= dayEpoch }.maxByOrNull { it.startDay }
            ?: tariffs.minByOrNull { it.startDay }

    fun tariffById(id: Long?): TariffDef? = tariffs.firstOrNull { it.id == id }

    fun priceFor(t: TariffDef, sira: Int): Long {
        val tier = t.tiers.filter { it.fromSira <= sira }.maxByOrNull { it.fromSira }
            ?: t.tiers.minByOrNull { it.fromSira }
        return tier?.kurus ?: 0L
    }

    /** Ayni (tarife + donem) grubundaki seferleri yeniden numaralar. Manuel ucretler korunur (kurus=null). */
    fun recalcGroup(tariff: TariffDef, items: List<PricedItem>): List<PriceAssignment> =
        items.sortedWith(compareBy<PricedItem>({ it.startMillis }, { it.tripId }))
            .mapIndexed { i, item ->
                val sira = i + 1
                PriceAssignment(item.tripId, sira, if (item.manual) null else priceFor(tariff, sira))
            }

    /** Bir sonraki seferin ucreti (donemde zaten [completedInPeriod] sefer varsa). */
    fun nextPrice(tariff: TariffDef, completedInPeriod: Int): Long = priceFor(tariff, completedInPeriod + 1)
}
