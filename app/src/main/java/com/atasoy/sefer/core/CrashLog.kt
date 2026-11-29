package com.atasoy.sefer.core

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.atasoy.sefer.BuildConfig
import kotlinx.coroutines.CoroutineExceptionHandler
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cokme kaydedici.
 * - Yakalanmamis istisna: files/crash/cokme_*.txt + Belgeler/AtasoySefer/hata_kayitlari/ (MediaStore) ve
 *   bir sonraki acilista "Uygulama beklenmedik sekilde kapandi" diyalogu.
 * - Yakalanan (olumcul olmayan) coroutine hatalari: files/crash/hata_*.txt (diyalog yok).
 */
object CrashLog {
    private const val TAG = "CrashLog"
    private const val PREFS = "atasoy_crash"
    private const val KEY_PENDING = "pending"
    private const val MAX_FILES = 40
    const val DOCS_SUBDIR = "hata_kayitlari"

    @Volatile private var appCtx: Context? = null

    fun dir(ctx: Context): File = File(ctx.filesDir, "crash").apply { mkdirs() }

    fun install(ctx: Context) {
        appCtx = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                writeFatal(ctx.applicationContext, t, e)
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(t, e)
        }
    }

    /** Servis / uygulama kapsamlari icin: hatayi kaydeder, uygulamayi cokertmez. */
    fun handler(where: String): CoroutineExceptionHandler = CoroutineExceptionHandler { _, e ->
        recordNonFatal(where, e)
    }

    fun recordNonFatal(where: String, e: Throwable) {
        AppLog.w(TAG, "Yakalanan hata ($where)", e)
        val ctx = appCtx ?: return
        try {
            val f = File(dir(ctx), "hata_${stamp()}.txt")
            f.writeText(report(ctx, Thread.currentThread(), e, "Yakalanan hata: $where"))
            prune(ctx)
        } catch (_: Throwable) {
        }
    }

    private fun stamp(): String = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(Date())

    fun report(ctx: Context, t: Thread, e: Throwable, title: String): String {
        val sb = StringBuilder()
        sb.append("Atasoy Sefer – $title\n")
        sb.append("Zaman: ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT).format(Date())).append('\n')
        sb.append("Uygulama: ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(") ")
            .append(BuildConfig.BUILD_TYPE).append(" · ").append(ctx.packageName).append('\n')
        sb.append("Cihaz: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(" (").append(Build.DEVICE).append(")\n")
        sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("İş parçacığı: ").append(t.name).append("\n\n")
        sb.append(Log.getStackTraceString(e))
        // Son uygulama gunlugu satirlari (baglam icin)
        try {
            val log = File(File(ctx.filesDir, "logs"), "app.log")
            if (log.exists()) {
                val lines = log.readLines().takeLast(60)
                sb.append("\n\n--- Son günlük satırları ---\n")
                lines.forEach { sb.append(it).append('\n') }
            }
        } catch (_: Throwable) {
        }
        return sb.toString()
    }

    private fun writeFatal(ctx: Context, t: Thread, e: Throwable) {
        val name = "cokme_${stamp()}.txt"
        val text = report(ctx, t, e, "Çökme raporu")
        val f = File(dir(ctx), name)
        f.writeText(text)
        // Surec olmek uzere: commit() ile senkron yaz.
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_PENDING, name).commit()
        try {
            AppLog.w(TAG, "COKME: ${e.javaClass.name}: ${e.message}")
        } catch (_: Throwable) {
        }
        try {
            writeToDocuments(ctx, name, text)
        } catch (_: Throwable) {
        }
        try {
            prune(ctx)
        } catch (_: Throwable) {
        }
    }

    private fun writeToDocuments(ctx: Context, name: String, text: String) {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = ctx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/AtasoySefer/$DOCS_SUBDIR")
            }
            val uri = resolver.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: return
            resolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
        } else {
            val d = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "AtasoySefer/$DOCS_SUBDIR").apply { mkdirs() }
            File(d, name).writeText(text)
        }
    }

    private fun prune(ctx: Context) {
        val files = list(ctx)
        files.drop(MAX_FILES).forEach { it.delete() }
    }

    /** Yeni->eski. */
    fun list(ctx: Context): List<File> =
        dir(ctx).listFiles()?.filter { it.isFile && it.name.endsWith(".txt") }?.sortedByDescending { it.lastModified() }.orEmpty()

    /** Bir onceki calismadan kalan, kullaniciya henuz gosterilmemis cokme dosyasi. */
    fun pendingCrash(ctx: Context): File? {
        val name = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PENDING, null) ?: return null
        return File(dir(ctx), name).takeIf { it.exists() }
    }

    fun clearPending(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PENDING).apply()
    }

    fun delete(ctx: Context, f: File) {
        if (f.parentFile == dir(ctx)) f.delete()
        if (pendingCrash(ctx) == null) clearPending(ctx)
    }

    fun deleteAll(ctx: Context) {
        list(ctx).forEach { it.delete() }
        clearPending(ctx)
    }
}
