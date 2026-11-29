package com.atasoy.sefer.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.domain.GeoFix
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Servisin canli durumu (ayni surec icinde UI ile paylasilir). */
object LiveLocation {
    val lastFix = MutableStateFlow<GeoFix?>(null)
    val serviceRunning = MutableStateFlow(false)
    val gpsEnabled = MutableStateFlow(true)
}

fun Location.toFix(): GeoFix = GeoFix(
    lat = latitude,
    lng = longitude,
    accuracyM = if (hasAccuracy()) accuracy else 999f,
    time = if (time > 0) time else System.currentTimeMillis(),
    speedMs = if (hasSpeed()) speed else null,
)

object LocationHelper {
    fun hasFine(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasAnyLocation(ctx: Context): Boolean = hasFine(ctx) ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasBackground(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun playServices(ctx: Context): Boolean = try {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(ctx) == ConnectionResult.SUCCESS
    } catch (e: Exception) {
        false
    }

    fun gpsEnabled(ctx: Context): Boolean = try {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
    } catch (e: Exception) {
        true
    }

    private suspend fun <T> Task<T>.awaitOrNull(): T? = suspendCancellableCoroutine { cont ->
        addOnCompleteListener { t ->
            val r = try {
                if (t.isSuccessful) t.result else null
            } catch (_: Exception) {
                null
            }
            if (cont.isActive) cont.resume(r)
        }
    }

    /** Düğmeye basıldıktan sonra ölçülen GPS konumunu alır. */
    @SuppressLint("MissingPermission")
    suspend fun arrivalFix(ctx: Context, timeoutMs: Long): GeoFix? {
        if (!hasFine(ctx)) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val pressedAt = android.os.SystemClock.elapsedRealtimeNanos()
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<GeoFix?> { cont ->
                val listener = object : androidx.core.location.LocationListenerCompat {
                    override fun onLocationChanged(location: Location) {
                        if (location.elapsedRealtimeNanos < pressedAt || !cont.isActive) return
                        lm.removeUpdates(this)
                        cont.resume(location.toFix())
                    }
                }
                try {
                    if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                        cont.resume(null)
                    } else {
                        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, android.os.Looper.getMainLooper())
                        cont.invokeOnCancellation { lm.removeUpdates(listener) }
                    }
                } catch (e: RuntimeException) {
                    AppLog.w("Location", "Varış konumu alınamadı", e)
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun currentFix(ctx: Context, timeoutMs: Long = 15_000): GeoFix? {
        val now = System.currentTimeMillis()
        LiveLocation.lastFix.value?.let { if (now - it.time < 45_000 && it.accuracyM <= 100f) return it }
        if (!hasAnyLocation(ctx)) return null
        try {
            if (playServices(ctx)) {
                val client = LocationServices.getFusedLocationProviderClient(ctx)
                val cts = CancellationTokenSource()
                val loc = withTimeoutOrNull(timeoutMs) {
                    client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).awaitOrNull()
                }
                if (loc == null) cts.cancel()
                if (loc != null) return loc.toFix()
                val last = withTimeoutOrNull(3_000) { client.lastLocation.awaitOrNull() }
                if (last != null && now - last.time < 120_000) return last.toFix()
            }
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val candidates = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (e: Exception) { null } }
                .filter { now - it.time < 120_000 }
            return candidates.minByOrNull { it.accuracy }?.toFix()
                ?: LiveLocation.lastFix.value?.takeIf { now - it.time < 300_000 }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("Location", "currentFix hata", e)
            return LiveLocation.lastFix.value
        }
    }
}
