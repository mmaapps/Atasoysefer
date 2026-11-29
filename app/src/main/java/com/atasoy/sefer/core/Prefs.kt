package com.atasoy.sefer.core

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Yedege girmesi gerekmeyen cihaz-ozel durumlar. */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("atasoy_prefs", Context.MODE_PRIVATE)

    var onboardingDone: Boolean
        get() = sp.getBoolean("onboardingDone", false)
        set(v) = sp.edit().putBoolean("onboardingDone", v).apply()

    var lastHeartbeat: Long
        get() = sp.getLong("lastHeartbeat", 0L)
        set(v) = sp.edit().putLong("lastHeartbeat", v).apply()

    var lastBackupTime: Long
        get() = sp.getLong("lastBackupTime", 0L)
        set(v) = sp.edit().putLong("lastBackupTime", v).apply()

    var lastBackupName: String?
        get() = sp.getString("lastBackupName", null)
        set(v) = sp.edit().putString("lastBackupName", v).apply()

    var lastBackupError: String?
        get() = sp.getString("lastBackupError", null)
        set(v) = sp.edit().putString("lastBackupError", v).apply()

    var lastUpdateCheck: Long
        get() = sp.getLong("lastUpdateCheck", 0L)
        set(v) = sp.edit().putLong("lastUpdateCheck", v).apply()

    var notifiedUpdateRun: Int
        get() = sp.getInt("notifiedUpdateRun", 0)
        set(v) = sp.edit().putInt("notifiedUpdateRun", v).apply()

    /** "Yanlis varis/cikis - geri al" yapilan sefer: otomatik algilama gecici olarak susturulur. 0 = yok. */
    var undoSuppressTripId: Long
        get() = sp.getLong("undoSuppressTripId", 0L)
        set(v) = sp.edit().putLong("undoSuppressTripId", v).apply()

    var oemGuideSeen: Boolean
        get() = sp.getBoolean("oemGuideSeen", false)
        set(v) = sp.edit().putBoolean("oemGuideSeen", v).apply()
}

/** Basit dosya logu: files/logs/app.log (1 MB'ta doner). */
object AppLog {
    private var dir: File? = null
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

    fun init(context: Context) {
        dir = File(context.filesDir, "logs").apply { mkdirs() }
    }

    @Synchronized
    fun w(tag: String, msg: String, t: Throwable? = null) {
        Log.w(tag, msg, t)
        val d = dir ?: return
        try {
            val f = File(d, "app.log")
            if (f.length() > 1_000_000) {
                f.renameTo(File(d, "app.old.log"))
            }
            File(d, "app.log").appendText(
                "${fmt.format(Date())} [$tag] $msg${if (t != null) "\n" + Log.getStackTraceString(t) else ""}\n",
            )
        } catch (_: Exception) {
        }
    }

    fun i(tag: String, msg: String) = w(tag, msg)
}
