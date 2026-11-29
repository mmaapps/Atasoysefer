package com.atasoy.sefer.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
import com.atasoy.sefer.BuildConfig
import com.atasoy.sefer.container
import com.atasoy.sefer.core.AppLog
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

/** Servisi baslatmanin tek noktasi. */
object ServiceStarter {
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        if (!LocationHelper.hasAnyLocation(app)) {
            AppLog.w("ServiceStarter", "Konum izni yok, servis baslatilmadi")
            return
        }
        try {
            ContextCompat.startForegroundService(app, Intent(app, TrackingService::class.java))
        } catch (e: Exception) {
            // Android 12+: arka plandan FGS baslatma kisitlamasi (ForegroundServiceStartNotAllowedException)
            AppLog.w("ServiceStarter", "Servis baslatilamadi", e)
            Notif.showRestartNeeded(app)
        }
    }

    /** Aktif sefer varsa servisi baslatir. */
    suspend fun ensureRunning(ctx: Context) {
        val active = ctx.container.trips.getActive() ?: return
        AppLog.i("ServiceStarter", "Aktif sefer ${active.id} icin servis kontrolu")
        start(ctx)
    }
}

/** Telefon acilisi / uygulama guncellemesi sonrasi aktif seferi surdurur. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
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
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repo = app.container.trips
                when (intent.action) {
                    ACTION_ARRIVE -> {
                        val fix = LiveLocation.lastFix.value?.takeIf { System.currentTimeMillis() - it.time < 120_000 }
                        repo.markArrived(EventSource.BILDIRIM, fix)
                    }
                    ACTION_LEAVE -> repo.markLeftPort(EventSource.BILDIRIM, LiveLocation.lastFix.value)
                    ACTION_FINISH -> repo.finishTrip(EventSource.BILDIRIM, LiveLocation.lastFix.value)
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
    }
}

/** Aktif sefer varken servis olmus ise yeniden baslatir (15 dk). */
class WatchdogWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        val active = c.trips.getActive() ?: return Result.success()
        val stale = System.currentTimeMillis() - c.prefs.lastHeartbeat > 2 * 60_000
        if (stale || !LiveLocation.serviceRunning.value) {
            AppLog.w("Watchdog", "Servis yeniden baslatiliyor (sefer ${active.id}, stale=$stale)")
            ServiceStarter.start(applicationContext)
        }
        return Result.success()
    }
}

object Work {
    private const val WATCHDOG = "watchdog"
    private const val WATCHDOG_NOW = "watchdog_now"
    const val BACKUP_DAILY = "backup_daily"
    const val BACKUP_SOON = "backup_soon"
    private const val UPDATE_DAILY = "update_daily"

    fun scheduleAll(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        wm.enqueueUniquePeriodicWork(
            WATCHDOG,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WatchdogWorker>(15, TimeUnit.MINUTES).build(),
        )
        wm.enqueueUniquePeriodicWork(
            BACKUP_DAILY,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<com.atasoy.sefer.backup.BackupWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(1, TimeUnit.HOURS)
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

    fun scheduleBackupSoon(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            BACKUP_SOON,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<com.atasoy.sefer.backup.BackupWorker>().setInitialDelay(2, TimeUnit.MINUTES).build(),
        )
    }

    fun kickWatchdog(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            WATCHDOG_NOW,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<WatchdogWorker>().setInitialDelay(10, TimeUnit.SECONDS).build(),
        )
    }
}
