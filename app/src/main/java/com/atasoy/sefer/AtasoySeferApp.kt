package com.atasoy.sefer

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.atasoy.sefer.backup.BackupManager
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.core.CrashLog
import com.atasoy.sefer.core.Prefs
import com.atasoy.sefer.data.AppDatabase
import com.atasoy.sefer.data.EarningsRepository
import com.atasoy.sefer.data.PhotoRepository
import com.atasoy.sefer.data.PortRepository
import com.atasoy.sefer.data.SettingsRepository
import com.atasoy.sefer.data.TariffRepository
import com.atasoy.sefer.data.Trip
import com.atasoy.sefer.data.TripRepository
import com.atasoy.sefer.map.MapSetup
import com.atasoy.sefer.photo.PhotoStore
import com.atasoy.sefer.report.ReportManager
import com.atasoy.sefer.service.Notif
import com.atasoy.sefer.service.ServiceStarter
import com.atasoy.sefer.service.Work
import com.atasoy.sefer.update.UpdateManager
import com.atasoy.sefer.widget.TripWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Basit elle DI: tum bagimliliklar burada bir kez olusturulur. */
class AppContainer(val app: Context) {
    /** Uygulama kapsamı: yakalanmayan hatalar kaydedilir, uygulama çökmez. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CrashLog.handler("appScope"))
    val prefs = Prefs(app)
    val db: AppDatabase = AppDatabase.build(app)
    val settings = SettingsRepository(db)
    val ports = PortRepository(db)
    val tariffs = TariffRepository(db, settings)
    val earnings = EarningsRepository(db) { Work.scheduleBackupSoon(app) }
    val trips = TripRepository(
        db, ports, tariffs, settings,
        object : TripRepository.Hooks {
            override fun onTripStarted(trip: Trip) = ServiceStarter.start(app)
            override fun onTripChanged(trip: Trip) = Unit // servis aktif seferi Flow ile izler
            override fun onTripFinished(trip: Trip) = Work.scheduleBackupSoon(app)
        },
    )
    val photos = PhotoRepository(db)
    val photoStore = PhotoStore(app, photos, trips)
    val backup = BackupManager(app, db, prefs)
    val updates = UpdateManager(app, prefs)
    val reports = ReportManager(app, this)
}

/** Uygulamanin on planda (gorunur Activity) olup olmadigi. Arka plandan FGS baslatma kararinda kullanilir. */
object AppVisibility {
    @Volatile var startedActivities = 0
        private set

    val isForeground: Boolean get() = startedActivities > 0

    internal fun register(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities++
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}

class AtasoySeferApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        CrashLog.install(this)
        AppVisibility.register(this)
        container = AppContainer(this)
        try {
            Notif.createChannels(this)
        } catch (e: Exception) {
            AppLog.w("App", "Bildirim kanallari", e)
        }
        MapSetup.init(this)
        try {
            Work.scheduleAll(this)
        } catch (e: Exception) {
            AppLog.w("App", "WorkManager", e)
        }
        // Ana ekran widget'i: acilista ve aktif sefer / liman listesi her degistiginde yenilenir.
        try {
            TripWidget.observe(container)
        } catch (e: Exception) {
            AppLog.w("App", "Widget", e)
        }
        // Kurtarma: aktif sefer varsa takip servisi yeniden baslatilir (arka planda yalnizca izin verilen durumda).
        container.appScope.launch { ServiceStarter.ensureRunning(this@AtasoySeferApp) }
    }
}

val Context.container: AppContainer get() = (applicationContext as AtasoySeferApp).container
