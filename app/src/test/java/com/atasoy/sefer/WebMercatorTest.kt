package com.atasoy.sefer

import com.atasoy.sefer.domain.GeoMath
import com.atasoy.sefer.domain.TrackThinner
import com.atasoy.sefer.domain.WebMercator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebMercatorTest {

    @Test
    fun originAndCenter() {
        assertEquals(128.0, WebMercator.lngToX(0.0, 0), 1e-9)
        assertEquals(128.0, WebMercator.latToY(0.0, 0), 1e-9)
        assertEquals(0.0, WebMercator.lngToX(-180.0, 3), 1e-9)
        assertEquals(2048.0, WebMercator.lngToX(180.0, 3), 1e-9)
        assertEquals(0.0, WebMercator.latToY(WebMercator.MAX_LAT, 0), 1e-3)
    }

    @Test
    fun knownTileIstanbul() {
        // Sultanahmet ~ (41.0082, 28.9784) zoom 10 -> karo 594/383 (OSM)
        assertEquals(594 to 383, WebMercator.tileOf(41.0082, 28.9784, 10))
        assertEquals(594.42744888, WebMercator.lngToX(28.9784, 10) / 256, 1e-6)
        assertEquals(383.89334174, WebMercator.latToY(41.0082, 10) / 256, 1e-6)
    }

    @Test
    fun roundTrip() {
        for (z in listOf(1, 8, 14, 18)) {
            for ((lat, lng) in listOf(40.97 to 27.52, 41.05 to 29.0, -33.9 to 151.2, 0.0 to 0.0)) {
                assertEquals(lat, WebMercator.yToLat(WebMercator.latToY(lat, z), z), 1e-9)
                assertEquals(lng, WebMercator.xToLng(WebMercator.lngToX(lng, z), z), 1e-9)
            }
        }
    }

    @Test
    fun metersPerPixel() {
        assertEquals(156_543.03, WebMercator.metersPerPixel(0.0, 0), 0.01)
        // 41 derecede zoom 15: ~3.61 m/px
        assertEquals(3.608, WebMercator.metersPerPixel(41.0, 15), 0.01)
    }

    @Test
    fun fitKeepsRouteInsideBoxAndCapsTiles() {
        // Tekirdag (Asyaport civari) -> Istanbul Avrupa yakasi, ~120 km
        val minLat = 40.95
        val maxLat = 41.10
        val minLng = 27.45
        val maxLng = 28.85
        val w = 531.0
        val h = 480.0
        val pad = 24.0
        val vp = WebMercator.fit(minLat, maxLat, minLng, maxLng, w, h, pad, maxTiles = 30)
        assertTrue(vp.tiles().count <= 30)
        for ((lat, lng) in listOf(minLat to minLng, maxLat to maxLng, minLat to maxLng, maxLat to minLng)) {
            val x = vp.x(lng)
            val y = vp.y(lat)
            assertTrue("x=$x", x >= pad - 1e-6 && x <= w - pad + 1e-6)
            assertTrue("y=$y", y >= pad - 1e-6 && y <= h - pad + 1e-6)
        }
        // Genislik sinirlayici: rota yatayda kutuyu (bosluk haric) doldurur.
        assertEquals(w - 2 * pad, vp.x(maxLng) - vp.x(minLng), 1e-6)
        // Olcek makul (yaklasik 1 pt = 1 px).
        assertTrue(vp.scale > 0.5 && vp.scale <= 2.0)
        // Projeksiyon tersine cevrilebilir.
        assertEquals(minLng, vp.lngAt(vp.x(minLng)), 1e-9)
        assertEquals(maxLat, vp.latAt(vp.y(maxLat)), 1e-9)
    }

    @Test
    fun fitLowersZoomWhenTooManyTiles() {
        val a = WebMercator.fit(40.95, 41.10, 27.45, 28.85, 531.0, 480.0, maxTiles = 30)
        val b = WebMercator.fit(40.95, 41.10, 27.45, 28.85, 531.0, 480.0, maxTiles = 6)
        assertTrue(b.tiles().count <= 6)
        assertTrue(b.zoom < a.zoom)
        // Ayni sigdirma: noktalar ayni yere duser.
        assertEquals(a.x(28.0), b.x(28.0), 1e-6)
        assertEquals(a.y(41.0), b.y(41.0), 1e-6)
    }

    @Test
    fun fitSinglePointDoesNotExplode() {
        val vp = WebMercator.fit(41.0, 41.0, 29.0, 29.0, 500.0, 400.0)
        assertTrue(vp.zoom in 1..18)
        assertEquals(250.0, vp.x(29.0), 1e-6)
        assertEquals(200.0, vp.y(41.0), 1e-6)
        assertTrue(vp.metersPerPt() > 0.5)
    }

    private data class P(val lat: Double, val lng: Double, val phase: Int, val t: Long)

    @Test
    fun thinnerKeepsShapeEndsPhaseChangesAndGaps() {
        // 1000 nokta, her biri ~1.1 m kuzeye
        val pts = (0 until 1000).map { i ->
            P(41.0 + i * 0.00001, 29.0, if (i < 600) 0 else 1, i * 1000L + if (i >= 300) 10_000_000L else 0L)
        }
        val keep = TrackThinner.keepIndices(
            pts, 15.0, { it.lat }, { it.lng },
            { a, b -> a.phase != b.phase || b.t - a.t > 5 * 60_000 },
        )
        assertEquals(0, keep.first())
        assertEquals(999, keep.last())
        assertTrue(keep.size < 120)
        assertTrue(keep.zipWithNext().all { (a, b) -> a < b })
        assertTrue(599 in keep && 600 in keep) // faz degisimi
        assertTrue(299 in keep && 300 in keep) // GPS kesintisi
        // Tutulan ardisik noktalar arasi (zorunlu ciftler haric) en fazla ~15 m + bir adim.
        for ((a, b) in keep.zipWithNext()) {
            val d = GeoMath.distanceM(pts[a].lat, pts[a].lng, pts[b].lat, pts[b].lng)
            assertTrue("d=$d", d < 17.0)
        }
    }

    @Test
    fun thinnerSmallLists() {
        val one = listOf(P(1.0, 1.0, 0, 0))
        assertEquals(listOf(0), TrackThinner.keepIndices(one, 15.0, { it.lat }, { it.lng }, { _, _ -> false }))
        assertEquals(emptyList<Int>(), TrackThinner.keepIndices(emptyList<P>(), 15.0, { it.lat }, { it.lng }, { _, _ -> false }))
    }
}
