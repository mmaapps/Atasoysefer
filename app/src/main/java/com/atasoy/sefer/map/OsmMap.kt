package com.atasoy.sefer.map

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.atasoy.sefer.BuildConfig
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay
import java.io.File

/**
 * osmdroid ayarlari. Karolar OSM Mapnik'ten indirilir ve files/osmdroid altinda onbellege alinir
 * (bir kez gorulen bolge internet olmadan da gorunur).
 * TODO(offline harita): mapsforge .map dosyasi ile tamamen gomulu offline harita (README > Sonraki adımlar).
 */
object MapSetup {
    fun init(ctx: Context) {
        try {
            val conf = Configuration.getInstance()
            conf.load(ctx, ctx.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
            conf.userAgentValue = "AtasoySefer/${BuildConfig.VERSION_NAME} (Android; ${ctx.packageName})"
            val base = File(ctx.filesDir, "osmdroid").apply { mkdirs() }
            conf.osmdroidBasePath = base
            conf.osmdroidTileCache = File(base, "tiles").apply { mkdirs() }
            conf.tileFileSystemCacheMaxBytes = 800L * 1024 * 1024
            conf.tileFileSystemCacheTrimBytes = 700L * 1024 * 1024
            conf.expirationOverrideDuration = 30L * 24 * 60 * 60 * 1000 // karolar 30 gun gecerli sayilir
        } catch (_: Exception) {
        }
    }
}

data class MapMarker(val lat: Double, val lng: Double, val title: String, val color: Int)
data class MapCircle(val lat: Double, val lng: Double, val radiusM: Double, val color: Int)

private fun dot(color: Int, sizePx: Int): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
    setStroke(sizePx / 6, Color.WHITE)
    setSize(sizePx, sizePx)
}

/**
 * Rota + isaretciler. [follow] true ise son noktaya odaklanir (aktif sefer), degilse tum rotayi sigdirir.
 */
@Composable
fun OsmRouteMap(
    points: List<GeoPoint>,
    markers: List<MapMarker>,
    modifier: Modifier = Modifier,
    circles: List<MapCircle> = emptyList(),
    follow: Boolean = false,
    routeColor: Int = 0xFF3DDC97.toInt(),
) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state = remember { MapHolder() }
    val mapView = remember {
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            isTilesScaledToDpi = true
            minZoomLevel = 5.0
            maxZoomLevel = 19.0
            controller.setZoom(9.0)
            controller.setCenter(GeoPoint(41.0, 28.3)) // Marmara
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            // Koyu temaya uyum: karolari ters renkli goster
            overlayManager.tilesOverlay.setColorFilter(TilesOverlay.INVERTED_COLORS)
        }
    }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        mapView.onResume()
        onDispose {
            lifecycle.removeObserver(obs)
            mapView.onPause()
            mapView.onDetach()
        }
    }
    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { mv ->
            mv.overlays.clear()
            val density = mv.resources.displayMetrics.density
            for (c in circles) {
                val poly = Polygon(mv)
                poly.points = Polygon.pointsAsCircle(GeoPoint(c.lat, c.lng), c.radiusM)
                poly.fillPaint.color = (c.color and 0x00FFFFFF) or 0x33000000
                poly.outlinePaint.color = c.color
                poly.outlinePaint.strokeWidth = 2f * density
                mv.overlays.add(poly)
            }
            if (points.size >= 2) {
                val line = Polyline(mv)
                line.setPoints(points)
                line.outlinePaint.color = routeColor
                line.outlinePaint.strokeWidth = 5f * density
                line.outlinePaint.strokeCap = Paint.Cap.ROUND
                line.outlinePaint.strokeJoin = Paint.Join.ROUND
                mv.overlays.add(line)
            }
            for (m in markers) {
                val mk = Marker(mv)
                mk.position = GeoPoint(m.lat, m.lng)
                mk.title = m.title
                mk.icon = dot(m.color, (18 * density).toInt())
                mk.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                mv.overlays.add(mk)
            }
            // Kamera
            val all = points + markers.map { GeoPoint(it.lat, it.lng) }
            if (follow) {
                val last = points.lastOrNull() ?: markers.lastOrNull()?.let { GeoPoint(it.lat, it.lng) }
                if (last != null) {
                    if (!state.centeredOnce) {
                        mv.controller.setZoom(15.0)
                        state.centeredOnce = true
                    }
                    mv.controller.animateTo(last)
                }
            } else if (all.isNotEmpty() && state.fittedCount != all.size) {
                state.fittedCount = all.size
                if (all.size == 1) {
                    mv.controller.setZoom(15.0)
                    mv.controller.setCenter(all[0])
                } else {
                    val box = BoundingBox.fromGeoPointsSafe(all)
                    mv.post {
                        try {
                            mv.zoomToBoundingBox(box.increaseByScale(1.3f), false, (32 * density).toInt())
                        } catch (_: Exception) {
                        }
                    }
                }
            }
            mv.invalidate()
        },
    )
}

private class MapHolder {
    var centeredOnce = false
    var fittedCount = -1
}
