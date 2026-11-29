package com.atasoy.sefer.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import com.atasoy.sefer.container
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.AppSettings
import com.atasoy.sefer.data.LearnResult
import com.atasoy.sefer.data.Trip
import com.atasoy.sefer.data.learned
import com.atasoy.sefer.domain.ArrivalDetector
import com.atasoy.sefer.domain.EventSource
import com.atasoy.sefer.domain.ExitDetector
import com.atasoy.sefer.domain.GeoFix
import com.atasoy.sefer.domain.TrackFilter
import com.atasoy.sefer.domain.TripStatus
import com.atasoy.sefer.domain.phase
import com.atasoy.sefer.location.LiveLocation
import com.atasoy.sefer.location.LocationHelper
import com.atasoy.sefer.location.toFix
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Aktif sefer boyunca calisan on plan servisi (type=location).
 * Her konum aninda Room'a yazilir; servis yeniden baslarsa durum DB'den kurulur.
 * Konum isleme tamamen offline (yalnizca GPS) calisir.
 */
class TrackingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fixes = Channel<GeoFix>(Channel.UNLIMITED)
    private var started = false

    private var fused: FusedLocationProviderClient? = null
    private var fusedCallback: LocationCallback? = null
    private var gpsListener: LocationListener? = null

    private val filter = TrackFilter()
    private val arrival = ArrivalDetector()
    private val exit = ExitDetector()
    private var detectorKey = ""
    private var suggestedKey = ""

    @Volatile private var currentTrip: Trip? = null
    @Volatile private var settings: AppSettings = AppSettings()
    @Volatile private var estimate: Long? = null
    @Volatile private var lastFixAt = 0L
    private var serviceStartAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notif.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!goForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started) {
            started = true
            serviceStartAt = System.currentTimeMillis()
            LiveLocation.serviceRunning.value = true
            scope.launch { runMain() }
        }
        return START_STICKY
    }

    private fun goForeground(): Boolean = try {
        val n = Notif.trackingNotification(this, currentTrip, estimate, warningText())
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(this, Notif.ID_TRACKING, n, type)
        true
    } catch (e: Exception) {
        AppLog.w(TAG, "startForeground basarisiz", e)
        Notif.showRestartNeeded(this)
        false
    }

    private fun warningText(): String? = when {
        !LocationHelper.hasAnyLocation(this) -> "Konum izni yok!"
        !LiveLocation.gpsEnabled.value -> "GPS kapalı!"
        else -> null
    }

    private suspend fun runMain() {
        val c = container
        val trip = c.trips.getActive()
        if (trip == null) {
            stopTracking()
            return
        }
        currentTrip = trip
        settings = c.settings.get()
        // Filtreyi DB'deki son gecerli noktadan kur; kesinti varsa kaydet.
        val lastValid = c.db.locationDao().lastValid(trip.id)
        filter.restore(lastValid?.let { GeoFix(it.lat, it.lng, it.dogrulukM, it.zaman, it.hizMs) })
        val last = c.db.locationDao().last(trip.id)
        val gapMin = last?.let { (System.currentTimeMillis() - it.zaman) / 60_000 } ?: 0
        if (last != null && gapMin >= 5) {
            c.trips.recordOutage(trip.id, gapMin)
            AppLog.w(TAG, "Servis kesintisi: $gapMin dk")
        }
        estimate = c.trips.estimate(trip)?.kurus
        updateNotification()

        withContext(Dispatchers.Main) { startLocationUpdates() }

        scope.launch {
            c.trips.active.collect { t ->
                if (t == null) {
                    stopTracking()
                } else {
                    val changed = currentTrip?.durum != t.durum || currentTrip?.id != t.id
                    currentTrip = t
                    if (changed) {
                        estimate = c.trips.estimate(t)?.kurus
                        updateNotification()
                    }
                }
            }
        }
        scope.launch { c.settings.settings.collect { settings = it } }
        scope.launch {
            for (fix in fixes) {
                try {
                    process(fix)
                } catch (e: Exception) {
                    AppLog.w(TAG, "process hata", e)
                }
            }
        }
        // Kalp atisi + bildirim guncelleme + GPS yedegi
        scope.launch {
            while (true) {
                delay(30_000)
                c.prefs.lastHeartbeat = System.currentTimeMillis()
                LiveLocation.gpsEnabled.value = LocationHelper.gpsEnabled(this@TrackingService)
                updateNotification()
                val now = System.currentTimeMillis()
                val since = if (lastFixAt == 0L) now - serviceStartAt else now - lastFixAt
                if (since > 120_000 && gpsListener == null && LiveLocation.gpsEnabled.value) {
                    AppLog.w(TAG, "120 sn konum yok: platform GPS yedegi aciliyor")
                    withContext(Dispatchers.Main) { startPlatformGps() }
                }
            }
        }
    }

    private fun updateNotification() {
        try {
            val n = Notif.trackingNotification(this, currentTrip, estimate, warningText())
            if (Notif.canPost(this)) {
                androidx.core.app.NotificationManagerCompat.from(this).notify(Notif.ID_TRACKING, n)
            }
        } catch (e: SecurityException) {
            AppLog.w(TAG, "bildirim", e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        if (!LocationHelper.hasAnyLocation(this)) {
            AppLog.w(TAG, "Konum izni yok")
            return
        }
        LiveLocation.gpsEnabled.value = LocationHelper.gpsEnabled(this)
        if (LocationHelper.playServices(this)) {
            try {
                val client = LocationServices.getFusedLocationProviderClient(this)
                val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000L)
                    .setMinUpdateIntervalMillis(2_000L)
                    .setMinUpdateDistanceMeters(0f)
                    .setWaitForAccurateLocation(false)
                    .build()
                val cb = object : LocationCallback() {
                    override fun onLocationResult(result: LocationResult) {
                        for (loc in result.locations) onRawFix(loc.toFix())
                    }
                }
                client.requestLocationUpdates(req, cb, Looper.getMainLooper())
                fused = client
                fusedCallback = cb
                return
            } catch (e: Exception) {
                AppLog.w(TAG, "Fused baslatilamadi, GPS'e geciliyor", e)
            }
        }
        startPlatformGps()
    }

    @SuppressLint("MissingPermission")
    private fun startPlatformGps() {
        if (gpsListener != null || !LocationHelper.hasAnyLocation(this)) return
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            // Eski API'lerde (<30) tum metotlar soyut oldugu icin hepsi uygulanir.
            val l = object : LocationListener {
                override fun onLocationChanged(location: android.location.Location) = onRawFix(location.toFix())

                override fun onProviderEnabled(provider: String) {
                    LiveLocation.gpsEnabled.value = true
                }

                override fun onProviderDisabled(provider: String) {
                    LiveLocation.gpsEnabled.value = false
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5_000L, 0f, l, Looper.getMainLooper())
            gpsListener = l
        } catch (e: Exception) {
            AppLog.w(TAG, "Platform GPS baslatilamadi", e)
        }
    }

    private fun onRawFix(fix: GeoFix) {
        lastFixAt = System.currentTimeMillis()
        LiveLocation.lastFix.value = fix
        fixes.trySend(fix)
    }

    private suspend fun process(fix: GeoFix) {
        val c = container
        c.prefs.lastHeartbeat = System.currentTimeMillis()
        val trip = c.trips.getActive() ?: return
        currentTrip = trip
        if (trip.baslangicLat == null && fix.accuracyM <= 100f) {
            c.trips.setStartLocationIfMissing(trip.id, fix)
        }
        val r = filter.evaluate(fix)
        if (r.store) c.trips.addPoint(trip.id, fix, trip.durum.phase(), r.valid, r.addDistanceM)

        val portId = trip.portId ?: return
        val port = c.ports.get(portId) ?: return
        if (!port.learned) return
        val lat = port.merkezLat ?: return
        val lng = port.merkezLng ?: return
        val radius = port.yaricapM ?: settings.varsayilanYaricapM
        val key = "${trip.id}-${trip.durum}"
        if (key != detectorKey) {
            arrival.reset()
            exit.reset()
            detectorKey = key
        }
        val s = settings
        when (trip.durum) {
            TripStatus.YOLDA -> {
                val first = arrival.onFix(fix, lat, lng, radius) ?: return
                if (s.otomatikVaris) {
                    val out = c.trips.markArrived(EventSource.OTOMATIK_KONUM, first)
                    val learnText = if (out.learn == LearnResult.REFINED) " Liman konumu biraz daha hassaslaştı." else ""
                    Notif.showAlert(
                        this,
                        "✓ ${trip.hedefAdi}'a varıldı ${TrFormat.time(out.trip.varisZamani)}",
                        "Varış saati ve konum kaydedildi.$learnText",
                        sound = s.sesliUyari,
                    )
                } else if (suggestedKey != key) {
                    suggestedKey = key
                    Notif.showAlert(
                        this, "${trip.hedefAdi}'a yaklaştınız", "Vardıysanız VARDIM'a basın.", s.sesliUyari,
                        "VARDIM", NotificationActionReceiver.ACTION_ARRIVE,
                    )
                }
            }
            TripStatus.LIMANDA -> {
                val lastInside = exit.onFix(fix, lat, lng, radius) ?: return
                if (s.otomatikLimanCikis) {
                    val t = c.trips.markLeftPort(EventSource.OTOMATIK_KONUM, lastInside)
                    Notif.showAlert(
                        this, "Limandan çıkış kaydedildi ${TrFormat.time(t.limanCikisZamani)}",
                        "Dönüş yolu başladı. Bekleme: ${TrFormat.duration(t.limanCikisZamani?.minus(t.varisZamani ?: 0L))}",
                        s.sesliUyari,
                    )
                } else if (suggestedKey != key) {
                    suggestedKey = key
                    Notif.showAlert(
                        this, "Limandan çıktınız mı?", "Çıktıysanız \"Limandan çıktım\"a basın.", s.sesliUyari,
                        "Limandan çıktım", NotificationActionReceiver.ACTION_LEAVE,
                    )
                }
            }
            else -> Unit
        }
    }

    private fun stopTracking() {
        try {
            fusedCallback?.let { fused?.removeLocationUpdates(it) }
        } catch (_: Exception) {
        }
        try {
            gpsListener?.let { (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(it) }
        } catch (_: Exception) {
        }
        fusedCallback = null
        gpsListener = null
        LiveLocation.serviceRunning.value = false
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // stopWithTask=false: servis calismaya devam eder. Ek guvence olarak watchdog'u hemen calistir.
        Work.kickWatchdog(applicationContext)
    }

    override fun onDestroy() {
        LiveLocation.serviceRunning.value = false
        try {
            fusedCallback?.let { fused?.removeLocationUpdates(it) }
            gpsListener?.let { (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(it) }
        } catch (_: Exception) {
        }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "TrackingService"
    }
}
