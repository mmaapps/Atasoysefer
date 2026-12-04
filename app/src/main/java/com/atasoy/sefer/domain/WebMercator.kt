package com.atasoy.sefer.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Web Mercator (EPSG:3857, OSM karo semasi) hesaplari. Saf Kotlin, Android importu yok.
 * "Dunya pikseli": [zoom] seviyesinde haritanin tamami `256 * 2^zoom` piksel kare.
 */
object WebMercator {
    const val TILE_SIZE = 256
    const val MAX_LAT = 85.05112878

    /** Ekvatorda zoom 0'da bir pikselin metre karsiligi (2*pi*6378137 / 256). */
    const val METERS_PER_PX_Z0 = 156_543.033_928_041

    fun mapSize(zoom: Int): Double = TILE_SIZE * 2.0.pow(zoom)

    fun lngToX(lng: Double, zoom: Int): Double = (lng + 180.0) / 360.0 * mapSize(zoom)

    fun latToY(lat: Double, zoom: Int): Double {
        val s = sin(Math.toRadians(lat.coerceIn(-MAX_LAT, MAX_LAT)))
        return (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * mapSize(zoom)
    }

    fun xToLng(x: Double, zoom: Int): Double = x / mapSize(zoom) * 360.0 - 180.0

    fun yToLat(y: Double, zoom: Int): Double {
        val n = PI - 2.0 * PI * y / mapSize(zoom)
        return Math.toDegrees(kotlin.math.atan(0.5 * (exp(n) - exp(-n))))
    }

    /** Karo numarasi (x, y) — [lat],[lng] noktasini iceren karo. */
    fun tileOf(lat: Double, lng: Double, zoom: Int): Pair<Int, Int> {
        val n = 1 shl zoom
        val tx = floor(lngToX(lng, zoom) / TILE_SIZE).toInt().coerceIn(0, n - 1)
        val ty = floor(latToY(lat, zoom) / TILE_SIZE).toInt().coerceIn(0, n - 1)
        return tx to ty
    }

    fun metersPerPixel(lat: Double, zoom: Int): Double = METERS_PER_PX_Z0 * cos(Math.toRadians(lat)) / 2.0.pow(zoom)

    data class TileRange(val zoom: Int, val minX: Int, val maxX: Int, val minY: Int, val maxY: Int) {
        val count: Int get() = if (maxX < minX || maxY < minY) 0 else (maxX - minX + 1) * (maxY - minY + 1)
    }

    /**
     * Bir kutuya (genislik x yukseklik, nokta/pt) cizilen harita gorunumu.
     * [zoom] karo seviyesi, [scale] = dunya pikseli basina nokta (pt/px),
     * [originX]/[originY] kutunun sol ust kosesinin [zoom] seviyesindeki dunya pikseli.
     */
    data class Viewport(
        val zoom: Int,
        val scale: Double,
        val originX: Double,
        val originY: Double,
        val widthPt: Double,
        val heightPt: Double,
    ) {
        /** Kutu icindeki x (kutunun sol kenarina gore, pt). */
        fun x(lng: Double): Double = (lngToX(lng, zoom) - originX) * scale

        /** Kutu icindeki y (kutunun ust kenarina gore, pt). */
        fun y(lat: Double): Double = (latToY(lat, zoom) - originY) * scale

        fun lngAt(xPt: Double): Double = xToLng(originX + xPt / scale, zoom)
        fun latAt(yPt: Double): Double = yToLat(originY + yPt / scale, zoom)

        /** Kutunun kapsadigi genislik/yukseklik (dunya pikseli). */
        val widthPx: Double get() = widthPt / scale
        val heightPx: Double get() = heightPt / scale

        /** Kutuyu kaplamak icin gereken karolar (dunya disi satirlar kirpilir). */
        fun tiles(): TileRange {
            val n = 1 shl zoom
            val eps = 1e-6
            return TileRange(
                zoom,
                floor(originX / TILE_SIZE).toInt().coerceIn(0, n - 1),
                floor((originX + widthPx - eps) / TILE_SIZE).toInt().coerceIn(0, n - 1),
                floor(originY / TILE_SIZE).toInt().coerceIn(0, n - 1),
                floor((originY + heightPx - eps) / TILE_SIZE).toInt().coerceIn(0, n - 1),
            )
        }

        /** Kutunun ortasindaki enlemde 1 pt'nin metre karsiligi (olcek cubugu icin). */
        fun metersPerPt(): Double = metersPerPixel(latAt(heightPt / 2), zoom) / scale
    }

    /**
     * [minLat]..[maxLat] x [minLng]..[maxLng] kutusunu [widthPt] x [heightPt] alanina (her kenardan [padPt] bosluk)
     * sigdiran gorunum. Karo seviyesi, karolar yaklasik 1 pt = 1 px olacak sekilde secilir ([bias] > 0 biraz daha
     * yakin karo, yani daha net yazi). Gereken karo sayisi [maxTiles]'i asarsa zoom dusurulur.
     * Cok kisa rotalarda gorunum [maxDisplayZoom]'dan daha yakina girmez.
     */
    fun fit(
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double,
        widthPt: Double,
        heightPt: Double,
        padPt: Double = 24.0,
        maxTiles: Int = 30,
        minZoom: Int = 1,
        maxZoom: Int = 18,
        maxDisplayZoom: Double = 16.0,
        bias: Double = 0.3,
    ): Viewport {
        val x0a = lngToX(min(minLng, maxLng), 0)
        val x0b = lngToX(max(minLng, maxLng), 0)
        val y0a = latToY(max(minLat, maxLat), 0) // kuzey -> kucuk y
        val y0b = latToY(min(minLat, maxLat), 0)
        val spanX = max(x0b - x0a, 1e-12)
        val spanY = max(y0b - y0a, 1e-12)
        val availW = max(widthPt - 2 * padPt, 1.0)
        val availH = max(heightPt - 2 * padPt, 1.0)
        // Rotanin kutuya 1 pt = 1 px ile sigdigi (kesirli) zoom.
        val display = log2(min(availW / spanX, availH / spanY)).coerceIn(minZoom.toDouble(), max(maxDisplayZoom, minZoom.toDouble()))
        var zoom = floor(display + bias).toInt().coerceIn(minZoom, maxZoom)
        val cx0 = (x0a + x0b) / 2
        val cy0 = (y0a + y0b) / 2
        fun build(z: Int): Viewport {
            val scale = 2.0.pow(display - z)
            val f = 2.0.pow(z)
            return Viewport(
                zoom = z,
                scale = scale,
                originX = cx0 * f - widthPt / 2 / scale,
                originY = cy0 * f - heightPt / 2 / scale,
                widthPt = widthPt,
                heightPt = heightPt,
            )
        }
        var vp = build(zoom)
        while (vp.tiles().count > maxTiles && zoom > minZoom) {
            zoom--
            vp = build(zoom)
        }
        return vp
    }
}

/** Uzun GPS nokta listelerini cizim icin seyreltme (sekli bozmadan). */
object TrackThinner {
    /**
     * Tutulacak indeksleri dondurur. Ilk ve son nokta hep tutulur; son tutulan noktadan en az [minDistM] uzaklasan
     * nokta tutulur; [mustKeepPair] (onceki ham nokta, bu ham nokta) true ise (faz degisimi, GPS kesintisi) ikisi de
     * tutulur — boylece bu ozel bolumler ardisik ham indekslerle korunur.
     */
    fun <T> keepIndices(
        points: List<T>,
        minDistM: Double,
        lat: (T) -> Double,
        lng: (T) -> Double,
        mustKeepPair: (prev: T, cur: T) -> Boolean,
    ): List<Int> {
        if (points.size <= 2) return points.indices.toList()
        val keep = ArrayList<Int>()
        keep.add(0)
        var lastLat = lat(points[0])
        var lastLng = lng(points[0])
        for (i in 1 until points.size) {
            val p = points[i]
            val forced = mustKeepPair(points[i - 1], p)
            if (forced && keep.last() != i - 1) {
                keep.add(i - 1)
            }
            val isLast = i == points.size - 1
            if (forced || isLast || GeoMath.distanceM(lastLat, lastLng, lat(p), lng(p)) >= minDistM) {
                keep.add(i)
                lastLat = lat(p)
                lastLng = lng(p)
            }
        }
        return keep
    }
}
