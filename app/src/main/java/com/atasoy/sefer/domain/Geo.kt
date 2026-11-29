package com.atasoy.sefer.domain

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Tek konum olcumu (Android Location'dan bagimsiz). */
data class GeoFix(
    val lat: Double,
    val lng: Double,
    val accuracyM: Float,
    val time: Long,
    val speedMs: Float? = null,
)

object GeoMath {
    private const val R = 6_371_000.0

    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * R * atan2(sqrt(a), sqrt(1 - a))
    }

    fun distanceM(a: GeoFix, b: GeoFix): Double = distanceM(a.lat, a.lng, b.lat, b.lng)
}

/** Ogrenen liman icin bir ornek (varis konumu). */
data class LearnSample(val lat: Double, val lng: Double, val accuracyM: Float)

object PortLearner {
    const val MAX_SAMPLES = 20
    const val MAX_SAMPLE_ACCURACY_M = 100f

    enum class Decision { FIRST, ADD, FAR, INACCURATE }

    fun classify(centerLat: Double?, centerLng: Double?, sample: LearnSample, radiusM: Int): Decision {
        if (sample.accuracyM > MAX_SAMPLE_ACCURACY_M) return Decision.INACCURATE
        if (centerLat == null || centerLng == null) return Decision.FIRST
        val d = GeoMath.distanceM(centerLat, centerLng, sample.lat, sample.lng)
        return if (d <= 2.0 * radiusM) Decision.ADD else Decision.FAR
    }

    /** Agirlikli ortalama; agirlik 1 / max(dogruluk, 5)^2. Son [MAX_SAMPLES] ornek kullanilir (liste yeni->eski). */
    fun centroid(samplesNewestFirst: List<LearnSample>): Pair<Double, Double>? {
        val use = samplesNewestFirst.take(MAX_SAMPLES)
        if (use.isEmpty()) return null
        var sw = 0.0
        var sLat = 0.0
        var sLng = 0.0
        for (s in use) {
            val acc = max(s.accuracyM.toDouble(), 5.0)
            val w = 1.0 / (acc * acc)
            sw += w
            sLat += w * s.lat
            sLng += w * s.lng
        }
        return Pair(sLat / sw, sLng / sw)
    }
}

/**
 * Histerezisli otomatik varis algilama.
 * Giris: mesafe <= R ve dogruluk <= max(50, R/4) olan 2 ardisik fix (aralarinda >= 10 sn)
 *        VEYA tek fix mesafe <= R/2 ve dogruluk <= 30 m.
 * Varis zamani = girisi dogrulayan ILK fix'in zamani.
 */
class ArrivalDetector {
    private var candidate: GeoFix? = null

    fun reset() {
        candidate = null
    }

    fun onFix(fix: GeoFix, centerLat: Double, centerLng: Double, radiusM: Int): GeoFix? {
        val d = GeoMath.distanceM(centerLat, centerLng, fix.lat, fix.lng)
        val accLimit = max(50.0, radiusM / 4.0)
        if (d <= radiusM / 2.0 && fix.accuracyM <= 30f) {
            val first = candidate ?: fix
            candidate = null
            return first
        }
        if (d <= radiusM && fix.accuracyM <= accLimit) {
            val c = candidate
            if (c == null) {
                candidate = fix
                return null
            }
            if (fix.time - c.time >= 10_000L) {
                candidate = null
                return c
            }
            return null
        }
        candidate = null
        return null
    }
}

/**
 * Limandan cikis algilama: mesafe > R + 150 m olan 2 ardisik fix (aralarinda >= 60 sn).
 * Cikis zamani = son iceride gorulen fix.
 */
class ExitDetector {
    private var lastInside: GeoFix? = null
    private var firstOutside: GeoFix? = null

    fun reset() {
        lastInside = null
        firstOutside = null
    }

    fun onFix(fix: GeoFix, centerLat: Double, centerLng: Double, radiusM: Int): GeoFix? {
        val d = GeoMath.distanceM(centerLat, centerLng, fix.lat, fix.lng)
        if (d <= radiusM) {
            lastInside = fix
            firstOutside = null
            return null
        }
        if (d > radiusM + 150.0 && fix.accuracyM <= 50f) {
            val fo = firstOutside
            if (fo == null) {
                firstOutside = fix
                return null
            }
            if (fix.time - fo.time >= 60_000L) {
                val result = lastInside ?: fo
                reset()
                return result
            }
        }
        return null
    }
}

/**
 * Nokta filtresi ve km hesabi.
 * Gecerli: dogruluk <= 35 m, onceki gecerli noktaya gore hiz <= 42 m/s.
 * Kayit: gecerli noktada son km capasindan >= max(10 m, dogruluk) uzaksa (km eklenir) veya
 * son kayittan >= 60 sn gectiyse (km eklenmez). Gecersiz noktalar 30 sn'de bir kaydedilir.
 */
class TrackFilter(
    private val maxAccuracyM: Float = 35f,
    private val maxSpeedMs: Double = 42.0,
) {
    data class Result(val store: Boolean, val valid: Boolean, val addDistanceM: Double)

    private var anchor: GeoFix? = null
    private var lastStoredTime: Long = 0L
    private var lastTime: Long = Long.MIN_VALUE
    private var jumpRejects = 0

    /** Servis yeniden basladiginda DB'deki son gecerli nokta ile kurulur. */
    fun restore(lastValid: GeoFix?) {
        anchor = lastValid
        lastStoredTime = lastValid?.time ?: 0L
        lastTime = lastValid?.time ?: Long.MIN_VALUE
        jumpRejects = 0
    }

    fun evaluate(fix: GeoFix): Result {
        if (fix.time <= lastTime) return Result(store = false, valid = false, addDistanceM = 0.0)
        lastTime = fix.time
        if (fix.accuracyM > maxAccuracyM) {
            val store = fix.time - lastStoredTime >= 30_000L
            if (store) lastStoredTime = fix.time
            return Result(store, valid = false, addDistanceM = 0.0)
        }
        val a = anchor
        if (a == null) {
            anchor = fix
            lastStoredTime = fix.time
            return Result(store = true, valid = true, addDistanceM = 0.0)
        }
        val d = GeoMath.distanceM(a, fix)
        val dt = (fix.time - a.time) / 1000.0
        if (dt > 0 && d / dt > maxSpeedMs) {
            jumpRejects++
            if (jumpRejects >= 5) {
                // Capa muhtemelen hataliydi: km eklemeden yeni noktaya kay.
                jumpRejects = 0
                anchor = fix
                lastStoredTime = fix.time
                return Result(store = true, valid = true, addDistanceM = 0.0)
            }
            val store = fix.time - lastStoredTime >= 30_000L
            if (store) lastStoredTime = fix.time
            return Result(store, valid = false, addDistanceM = 0.0)
        }
        jumpRejects = 0
        if (d >= max(10.0, fix.accuracyM.toDouble())) {
            anchor = fix
            lastStoredTime = fix.time
            return Result(store = true, valid = true, addDistanceM = d)
        }
        if (fix.time - lastStoredTime >= 60_000L) {
            lastStoredTime = fix.time
            return Result(store = true, valid = true, addDistanceM = 0.0)
        }
        return Result(store = false, valid = true, addDistanceM = 0.0)
    }
}
