package com.atasoy.sefer

import com.atasoy.sefer.core.Money
import com.atasoy.sefer.domain.ArrivalDetector
import com.atasoy.sefer.domain.ExitDetector
import com.atasoy.sefer.domain.GeoFix
import com.atasoy.sefer.domain.ISTANBUL
import com.atasoy.sefer.domain.LearnSample
import com.atasoy.sefer.domain.PayPeriod
import com.atasoy.sefer.domain.PaymentCalculator
import com.atasoy.sefer.domain.PortLearner
import com.atasoy.sefer.domain.PricedItem
import com.atasoy.sefer.domain.TariffDef
import com.atasoy.sefer.domain.TierDef
import com.atasoy.sefer.domain.TrackFilter
import com.atasoy.sefer.domain.WorkDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class DomainTest {
    private val t2026 = TariffDef(1, LocalDate.of(2026, 1, 1).toEpochDay(), PayPeriod.GUNLUK, listOf(TierDef(1, 51000), TierDef(3, 102000)))
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(ISTANBUL).toInstant().toEpochMilli()

    @Test
    fun threeTripsOneDay() {
        val calc = PaymentCalculator(listOf(t2026))
        val items = listOf(
            PricedItem(1, ms(2026, 11, 23, 6), false),
            PricedItem(2, ms(2026, 11, 23, 9), false),
            PricedItem(3, ms(2026, 11, 23, 12), false),
        )
        val r = calc.recalcGroup(t2026, items)
        assertEquals(listOf(51000L, 51000L, 102000L), r.map { it.kurus })
        assertEquals(204000L, r.sumOf { it.kurus ?: 0 })
    }

    @Test
    fun fiveTripsAndDelete() {
        val calc = PaymentCalculator(listOf(t2026))
        val five = (1..5).map { PricedItem(it.toLong(), ms(2026, 11, 25, 5 + it), false) }
        assertEquals(408000L, calc.recalcGroup(t2026, five).sumOf { it.kurus ?: 0 })
        val afterDelete = five.drop(1).take(2)
        assertEquals(102000L, calc.recalcGroup(t2026, afterDelete).sumOf { it.kurus ?: 0 })
    }

    @Test
    fun manualPriceKept() {
        val calc = PaymentCalculator(listOf(t2026))
        val r = calc.recalcGroup(t2026, listOf(PricedItem(1, 1, true), PricedItem(2, 2, false)))
        assertNull(r[0].kurus)
        assertEquals(1, r[0].sira)
        assertEquals(51000L, r[1].kurus)
    }

    @Test
    fun nightTripsSameWorkDay() {
        val a = WorkDay.periodKey(ms(2026, 11, 28, 23), PayPeriod.GUNLUK, 4)
        val b = WorkDay.periodKey(ms(2026, 11, 29, 2, 30), PayPeriod.GUNLUK, 4)
        val c = WorkDay.periodKey(ms(2026, 11, 29, 4, 10), PayPeriod.GUNLUK, 4)
        assertEquals("G-2026-11-28", a)
        assertEquals(a, b)
        assertEquals("G-2026-11-29", c)
    }

    @Test
    fun weeklyKey() {
        assertEquals("H-2026-W48", WorkDay.periodKey(ms(2026, 11, 23, 8), PayPeriod.HAFTALIK, 4))
        assertEquals("H-2026-W48", WorkDay.periodKey(ms(2026, 11, 29, 20), PayPeriod.HAFTALIK, 4))
        assertEquals("Y-2026", WorkDay.periodKey(ms(2026, 6, 1, 8), PayPeriod.YILLIK, 4))
    }

    @Test
    fun tariffSelection() {
        val t2027 = TariffDef(2, LocalDate.of(2027, 1, 1).toEpochDay(), PayPeriod.GUNLUK, listOf(TierDef(1, 60000), TierDef(3, 120000)))
        val calc = PaymentCalculator(listOf(t2026, t2027))
        assertEquals(1L, calc.tariffFor(LocalDate.of(2026, 12, 31).toEpochDay())!!.id)
        assertEquals(2L, calc.tariffFor(LocalDate.of(2027, 1, 1).toEpochDay())!!.id)
        assertEquals(60000L, calc.nextPrice(t2027, 0))
        assertEquals(120000L, calc.nextPrice(t2027, 2))
    }

    @Test
    fun money() {
        assertEquals("1.020 TL", Money.format(102000))
        assertEquals("510 TL", Money.format(51000))
        assertEquals("10.200,50 TL", Money.format(1020050))
        assertEquals(102000L, Money.parse("1.020"))
        assertEquals(102050L, Money.parse("1.020,50"))
        assertEquals(51000L, Money.parse("510"))
        assertEquals(51050L, Money.parse("510.5"))
        assertNull(Money.parse("abc"))
    }

    @Test
    fun centroidWeighted() {
        val c = PortLearner.centroid(listOf(LearnSample(41.0, 28.0, 8f), LearnSample(41.001, 28.001, 20f)))!!
        assertTrue(c.first < 41.0005)
        assertEquals(PortLearner.Decision.FIRST, PortLearner.classify(null, null, LearnSample(41.0, 28.0, 10f), 600))
        assertEquals(PortLearner.Decision.ADD, PortLearner.classify(41.0, 28.0, LearnSample(41.005, 28.0, 10f), 600))
        assertEquals(PortLearner.Decision.FAR, PortLearner.classify(41.0, 28.0, LearnSample(41.05, 28.0, 10f), 600))
        assertEquals(PortLearner.Decision.INACCURATE, PortLearner.classify(41.0, 28.0, LearnSample(41.0, 28.0, 150f), 600))
    }

    @Test
    fun arrivalNeedsTwoFixes() {
        val det = ArrivalDetector()
        // ~500 m kuzey, dogruluk 40 m -> R/2 disinda, 2 fix gerekir
        val f1 = GeoFix(41.0045, 28.0, 40f, 1_000)
        val f2 = GeoFix(41.0044, 28.0, 40f, 12_000)
        assertNull(det.onFix(f1, 41.0, 28.0, 600))
        assertEquals(f1, det.onFix(f2, 41.0, 28.0, 600))
        // Merkeze cok yakin, iyi dogruluk: tek fix yeter
        det.reset()
        assertNotNull(det.onFix(GeoFix(41.0001, 28.0, 10f, 20_000), 41.0, 28.0, 600))
    }

    @Test
    fun exitUsesLastInside() {
        val det = ExitDetector()
        val inside = GeoFix(41.0, 28.0, 10f, 0)
        assertNull(det.onFix(inside, 41.0, 28.0, 600))
        assertNull(det.onFix(GeoFix(41.01, 28.0, 10f, 30_000), 41.0, 28.0, 600))
        assertEquals(inside, det.onFix(GeoFix(41.012, 28.0, 10f, 95_000), 41.0, 28.0, 600))
    }

    @Test
    fun trackFilterRejectsJumps() {
        val f = TrackFilter()
        assertTrue(f.evaluate(GeoFix(41.0, 28.0, 10f, 0)).valid)
        val r = f.evaluate(GeoFix(41.0, 28.012, 10f, 5_000)) // ~1 km / 5 sn => sicrama
        assertTrue(!r.valid)
        val ok = f.evaluate(GeoFix(41.0, 28.0012, 10f, 10_000)) // ~100 m / 10 sn
        assertTrue(ok.valid && ok.store && ok.addDistanceM > 90)
    }
}
