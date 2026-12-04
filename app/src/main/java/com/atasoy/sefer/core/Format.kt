package com.atasoy.sefer.core

import com.atasoy.sefer.domain.Delta
import com.atasoy.sefer.domain.ISTANBUL
import com.atasoy.sefer.domain.Trend
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.roundToLong

/** Para her zaman Long kurus olarak tutulur. 510 TL = 51000. */
object Money {
    private fun groupThousands(v: Long): String {
        val s = v.toString()
        val sb = StringBuilder()
        for ((i, c) in s.withIndex()) {
            if (i > 0 && (s.length - i) % 3 == 0) sb.append('.')
            sb.append(c)
        }
        return sb.toString()
    }

    /** "1.020 TL" (kurus yoksa) veya "1.020,50 TL". */
    fun format(kurus: Long, alwaysDecimals: Boolean = false, suffix: String = " TL"): String {
        val neg = kurus < 0
        val a = abs(kurus)
        val tl = a / 100
        val k = a % 100
        val body = if (k == 0L && !alwaysDecimals) groupThousands(tl) else groupThousands(tl) + "," + k.toString().padStart(2, '0')
        return (if (neg) "-" else "") + body + suffix
    }

    /** "1.020", "1.020,50", "1020.5", "510" -> kurus. Hatali girdide null. */
    fun parse(input: String): Long? {
        var s = input.trim().replace("TL", "", ignoreCase = true).replace("₺", "").replace(" ", "")
        if (s.isEmpty()) return null
        val neg = s.startsWith("-")
        if (neg) s = s.substring(1)
        val normalized = when {
            s.contains(',') -> s.replace(".", "").replace(',', '.')
            s.count { it == '.' } > 1 -> s.replace(".", "")
            s.contains('.') -> {
                val after = s.substringAfter('.')
                if (after.length == 3) s.replace(".", "") else s
            }
            else -> s
        }
        val d = normalized.toDoubleOrNull() ?: return null
        if (d.isNaN() || d.isInfinite()) return null
        val k = (d * 100).roundToLong()
        return if (neg) -k else k
    }
}

object TrFormat {
    val GUNLER = arrayOf("Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi", "Pazar")
    val GUNLER_KISA = arrayOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")
    val AYLAR = arrayOf(
        "Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran",
        "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık",
    )

    private fun z(ms: Long): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(ISTANBUL)
    private fun two(i: Int) = i.toString().padStart(2, '0')

    fun time(ms: Long?): String = if (ms == null) "—" else z(ms).let { "${two(it.hour)}:${two(it.minute)}" }

    fun date(ms: Long): String = z(ms).let { "${two(it.dayOfMonth)}.${two(it.monthValue)}.${it.year}" }

    fun dateTime(ms: Long): String = "${date(ms)} ${time(ms)}"

    fun date(d: LocalDate): String = "${two(d.dayOfMonth)}.${two(d.monthValue)}.${d.year}"

    /** "23.11 Pzt" */
    fun dayShort(d: LocalDate): String = "${two(d.dayOfMonth)}.${two(d.monthValue)} ${GUNLER_KISA[d.dayOfWeek.value - 1]}"

    /** "Pazar, 29 Kasım 2026" */
    fun longDate(d: LocalDate): String = "${GUNLER[d.dayOfWeek.value - 1]}, ${d.dayOfMonth} ${AYLAR[d.monthValue - 1]} ${d.year}"

    /** "29 Kasım 2026" */
    fun dayMonthYear(d: LocalDate): String = "${d.dayOfMonth} ${AYLAR[d.monthValue - 1]} ${d.year}"

    /** "Pazartesi 1 Aralık" (rapor tablosundaki gün başlığı) */
    fun dayHeader(d: LocalDate): String = "${GUNLER[d.dayOfWeek.value - 1]} ${d.dayOfMonth} ${AYLAR[d.monthValue - 1]}"

    /** "1–6 Aralık" veya "28 Aralık – 3 Ocak" (dahil iki uç). */
    fun dayRange(start: LocalDate, endInclusive: LocalDate): String = when {
        start == endInclusive -> "${start.dayOfMonth} ${AYLAR[start.monthValue - 1]}"
        start.monthValue == endInclusive.monthValue -> "${start.dayOfMonth}–${endInclusive.dayOfMonth} ${AYLAR[endInclusive.monthValue - 1]}"
        else -> "${start.dayOfMonth} ${AYLAR[start.monthValue - 1]} – ${endInclusive.dayOfMonth} ${AYLAR[endInclusive.monthValue - 1]}"
    }

    /**
     * Karşılaştırma metni: "+3 (%25)", "−1.020 TL (%10)", önceki 0 ise "+3 (yeni)", fark yoksa "aynı".
     * Yön oku/rengi ayrıca çizilir; [fmt] mutlak farkı biçimler.
     */
    fun delta(d: Delta, fmt: (Long) -> String): String {
        if (d.trend == Trend.SAME) return "aynı"
        val sign = if (d.diff > 0) "+" else "−"
        val pct = d.percent?.let { "%${abs(it)}" } ?: "yeni"
        return "$sign${fmt(abs(d.diff))} ($pct)"
    }

    fun monthYear(d: LocalDate): String = "${AYLAR[d.monthValue - 1]} ${d.year}"

    /** "23–29 Kasım 2026" veya "30 Kasım – 6 Aralık 2026" */
    fun weekRange(start: LocalDate): String {
        val end = start.plusDays(6)
        return when {
            start.monthValue == end.monthValue -> "${start.dayOfMonth}–${end.dayOfMonth} ${AYLAR[end.monthValue - 1]} ${end.year}"
            start.year == end.year -> "${start.dayOfMonth} ${AYLAR[start.monthValue - 1]} – ${end.dayOfMonth} ${AYLAR[end.monthValue - 1]} ${end.year}"
            else -> "${dayMonthYear(start)} – ${dayMonthYear(end)}"
        }
    }

    /** "1 sa 06 dk", "45 dk" */
    fun duration(ms: Long?): String {
        if (ms == null || ms < 0) return "—"
        val totalMin = ms / 60_000
        val h = totalMin / 60
        val m = totalMin % 60
        return if (h > 0) "$h sa ${two(m.toInt())} dk" else "$m dk"
    }

    /** Sayaç: "01:12:05" */
    fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "${two((s / 3600).toInt())}:${two(((s % 3600) / 60).toInt())}:${two((s % 60).toInt())}"
    }

    /** "86,4 km" */
    fun km(meters: Double): String {
        val tenths = (meters / 100.0).roundToLong()
        return "${tenths / 10},${tenths % 10} km"
    }
}
