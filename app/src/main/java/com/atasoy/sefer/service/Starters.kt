package com.atasoy.sefer.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.atasoy.sefer.AppVisibility
import com.atasoy.sefer.BuildConfig
import com.atasoy.sefer.container
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.core.CrashLog
import com.atasoy.sefer.data.TripException
import com.atasoy.sefer.domain.EventSource
import com.atasoy.sefer.location.LiveLocation
import com.atasoy.sefer.location.LocationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Servisi baslatmanin tek noktasi. Hicbir durumda istisna firlatmaz. */
object ServiceStarter {
    private const val TAG = "ServiceStarter"

    /**
     * Konum takibini baslatir. Konum izni yoksa servis BASLATILMAZ (sefer yine saatlerle kaydedilir) ve
     * izin isteyen bildirim gosterilir. Android 14+ arka planda "Her zaman" izni yoksa location FGS baslatilamaz;
     * bu durumda da baslatmayip "dokunun" bildirimi gosterilir (aksi halde startForeground SecurityException verir
     * ve startForegroundService sozlesmesi bozulur -> cokme).
     */
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        try {
            if (!LocationHelper.hasAnyLocation(app)) {
                AppLog.w(TAG, "Konum izni yok, servis baslatilmadi (sefer saatlerle kaydediliyor)")
                if (shouldNotify(app, "perm", throttleInForeground = true)) Notif.showPermissionNeeded(app)
                return
            }
            if (!canStartNow(app)) {
                AppLog.w(TAG, "Arka planda konum servisi baslatilamaz (Her zaman izni yok).")
                if (shouldNotify(app, "restart")) Notif.showRestartNeeded(app)
                return
            }
            ContextCompat.startForegroundService(app, Intent(app, TrackingService::class.java))
        } catch (e: Exception) {
            // Android 12+: arka plandan FGS baslatma kisitlamasi (ForegroundServiceStartNotAllowedException) vb.
            AppLog.w(TAG, "Servis baslatilamadi", e)
            if (shouldNotify(app, "restart")) Notif.showRestartNeeded(app)
        }
    }

    /** Ayni uyari en fazla 30 dk'da bir (on planda yalnizca [throttleInForeground] ise sinirlanir). */
    private fun shouldNotify(ctx: Context, key: String, throttleInForeground: Boolean = false): Boolean {
        if (AppVisibility.isForeground && !throttleInForeground) return true
        val sp = ctx.getSharedPreferences("atasoy_starter", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = sp.getLong(key, 0L)
        if (now - last < 30 * 60_000L) return false
        sp.edit().putLong(key, now).apply()
        return true
    }

    /** Uygulama on planda degilse ve Android 14+ ise arka plan konum izni gerekir. */
    fun canStartNow(ctx: Context): Boolean {
        if (AppVisibility.isForeground) return true
        if (Build.VERSION.SDK_INT >= 34 && !LocationHelper.hasBackground(ctx)) return false
        return true
    }

    /** Aktif sefer varsa servisi baslatir. */
    suspend fun ensureRunning(ctx: Context) {
        try {
            val active = ctx.container.trips.getActive() ?: return
            if (LiveLocation.serviceRunning.value) return
            AppLog.i(TAG, "Aktif sefer ${active.id} icin servis kontrolu")
            start(ctx)
        } catch (e: Exception) {
            AppLog.w(TAG, "ensureRunning", e)
        }
    }
}

/** Telefon acilisi / uygulama guncellemesi sonrasi aktif seferi surdurur. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.handler("BootReceiver")).launch {
            try {
                AppLog.i("BootReceiver", "Alindi: ${intent.action}")
                Work.scheduleAll(context.applicationContext)
                ServiceStarter.ensureRunning(context.applicationContext)
            } catch (e: Exception) {
                AppLog.w("BootReceiver", "hata", e)
            } finally {
                pending.finish()
            }
        }
    }
}

/** Bildirimdeki VARDIM / Limandan cıktım / Seferi bitir butonlari. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.handler("NotifAction")).launch {
            try {
                val repo = app.container.trips
                when (intent.action) {
                    ACTION_ARRIVE -> {
                        val trip = repo.getActive() ?: throw TripException("Aktif sefer yok.")
                        val fix = LocationHelper.arrivalFix(app, 6_000)
                        val result = repo.markArrived(trip.id, EventSource.BILDIRIM, fix)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(app, com.atasoy.sefer.ui.screens.learnMessage(trip.hedefAdi, result.learn), Toast.LENGTH_LONG).show()
                        }
                    }
                    ACTION_LEAVE -> repo.markLeftPort(EventSource.BILDIRIM, LiveLocation.lastFix.value)
                    ACTION_FINISH -> repo.finishTrip(EventSource.BILDIRIM, LiveLocation.lastFix.value)
                    ACTION_UNDO -> {
                        val t = repo.getActive()
                        if (t != null && t.durum == com.atasoy.sefer.domain.TripStatus.LIMANDA) {
                            app.container.prefs.undoSuppressTripId = t.id
                            repo.undoLastStep()
                            Notif.cancel(app, Notif.ID_ARRIVAL)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(app, "Varış geri alındı. Sefer yolda.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                Notif.cancel(app, Notif.ID_SUGGEST)
            } catch (e: TripException) {
                withContext(Dispatchers.Main) { Toast.makeText(app, e.message, Toast.LENGTH_SHORT).show() }
            } catch (e: Exception) {
                AppLog.w("NotifAction", "hata", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_ARRIVE = "com.atasoy.sefer.ARRIVE"
        const val ACTION_LEAVE = "com.atasoy.sefer.LEAVE"
        const val ACTION_FINISH = "com.atasoy.sefer.FINISH"
        const val ACTION_UNDO = "com.atasoy.sefer.UNDO_ARRIVAL"
    }
}

/** Aktif sefer varken servis olmus ise yeniden baslatir (15 dk). */
class WatchdogWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        try {
            val c = applicationContext.container
            val active = c.trips.getActive() ?: return Result.success()
            val stale = System.currentTimeMillis() - c.prefs.lastHeartbeat > 2 * 60_000
            if (stale || !LiveLocation.serviceRunning.value) {
                AppLog.w("Watchdog", "Servis yeniden baslatiliyor (sefer ${active.id}, stale=$stale)")
                ServiceStarter.start(applicationContext)
            }
        } catch (e: Exception) {
            AppLog.w("Watchdog", "hata", e)
        }
        return Result.success()
    }
}

object Work {
    private const val WATCHDOG = "watchdog"
    private const val WATCHDOG_NOW = "watchdog_now"
    private const val BACKUP_DAILY_OLD = "backup_daily"
    const val BACKUP_PERIODIC = "backup_30dk"
    const val BACKUP_SOON = "backup_soon"
    private const val UPDATE_DAILY = "update_daily"

    fun scheduleAll(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        wm.enqueueUniquePeriodicWork(
            WATCHDOG,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WatchdogWorker>(15, TimeUnit.MINUTES).build(),
        )
        // Eski gunluk yedek isi (1.0.3 ve oncesi) kaldirilir; yerine 30 dakikalik yedek.
        wm.cancelUniqueWork(BACKUP_DAILY_OLD)
        wm.enqueueUniquePeriodicWork(
            BACKUP_PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<com.atasoy.sefer.backup.BackupWorker>(30, TimeUnit.MINUTES)
                .setInitialDelay(5, TimeUnit.MINUTES)
                .build(),
        )
        if (BuildConfig.AUTO_UPDATE) {
            wm.enqueueUniquePeriodicWork(
                UPDATE_DAILY,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<com.atasoy.sefer.update.UpdateWorker>(24, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        }
    }

    /** Sefer bitince / odeme degisince: 1 dk sonra yedek (art arda degisikliklerde tek yedek - debounce). */
    fun scheduleBackupSoon(ctx: Context) {
        try {
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                BACKUP_SOON,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<com.atasoy.sefer.backup.BackupWorker>().setInitialDelay(1, TimeUnit.MINUTES).build(),
            )
        } catch (e: Exception) {
            AppLog.w("Work", "Yedek planlanamadi", e)
        }
    }

    fun kickWatchdog(ctx: Context) {
        try {
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                WATCHDOG_NOW,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<WatchdogWorker>().setInitialDelay(10, TimeUnit.SECONDS).build(),
            )
        } catch (e: Exception) {
            AppLog.w("Work", "Watchdog planlanamadi", e)
        }
    }
}
