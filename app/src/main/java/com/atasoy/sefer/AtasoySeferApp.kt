package com.atasoy.sefer

import android.app.Application
import android.content.Context
import com.atasoy.sefer.backup.BackupManager
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.core.Prefs
import com.atasoy.sefer.data.AppDatabase
import com.atasoy.sefer.data.EarningsRepository
import com.atasoy.sefer.data.PortRepository
import com.atasoy.sefer.data.SettingsRepository
import com.atasoy.sefer.data.TariffRepository
import com.atasoy.sefer.data.Trip
import com.atasoy.sefer.data.TripRepository
import com.atasoy.sefer.map.MapSetup
import com.atasoy.sefer.report.ReportManager
import com.atasoy.sefer.service.Notif
import com.atasoy.sefer.service.ServiceStarter
import com.atasoy.sefer.service.Work
import com.atasoy.sefer.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Basit elle DI: tum bagimliliklar burada bir kez olusturulur. */
class AppContainer(val app: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs = Prefs(app)
    val db: AppDatabase = AppDatabase.build(app)
    val settings = SettingsRepository(db)
    val ports = PortRepository(db, settings)
    val tariffs = TariffRepository(db, settings)
    val earnings = EarningsRepository(db)
    val trips = TripRepository(
        db, ports, tariffs, settings,
        object : TripRepository.Hooks {
            override fun onTripStarted(trip: Trip) = ServiceStarter.start(app)
            override fun onTripChanged(trip: Trip) = Unit // servis aktif seferi Flow ile izler
            override fun onTripFinished(trip: Trip) = Work.scheduleBackupSoon(app)
        },
    )
    val backup = BackupManager(app, db, prefs)
    val updates = UpdateManager(app, prefs)
    val reports = ReportManager(app, this)
}

class AtasoySeferApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        installCrashHandler()
        container = AppContainer(this)
        Notif.createChannels(this)
        MapSetup.init(this)
        Work.scheduleAll(this)
        // Kurtarma: aktif sefer varsa takip servisi yeniden baslatilir.
        container.appScope.launch { ServiceStarter.ensureRunning(this@AtasoySeferApp) }
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val dir = File(filesDir, "logs").apply { mkdirs() }
                val name = "crash-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date()) + ".txt"
                File(dir, name).writeText(android.util.Log.getStackTraceString(e))
            } catch (_: Exception) {
            }
            previous?.uncaughtException(t, e)
        }
    }
}

val Context.container: AppContainer get() = (applicationContext as AtasoySeferApp).container
