package com.atasoy.sefer.backup

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.atasoy.sefer.BuildConfig
import com.atasoy.sefer.container
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.core.Prefs
import com.atasoy.sefer.data.AppDatabase
import com.atasoy.sefer.data.AppSettings
import com.atasoy.sefer.data.LocationPoint
import com.atasoy.sefer.data.Payment
import com.atasoy.sefer.data.Port
import com.atasoy.sefer.data.PortSample
import com.atasoy.sefer.data.Tariff
import com.atasoy.sefer.data.TariffTier
import com.atasoy.sefer.data.Trip
import com.atasoy.sefer.data.TripEvent
import com.atasoy.sefer.service.Notif
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@Serializable
data class BackupMeta(
    val format: Int = 1,
    val app: String = "AtasoySefer",
    val appVersion: String,
    val versionCode: Int,
    val olusturma: Long,
    val seferSayisi: Int,
    val noktaSayisi: Long,
)

@Serializable
data class BackupData(
    val settings: AppSettings? = null,
    val ports: List<Port> = emptyList(),
    val portSamples: List<PortSample> = emptyList(),
    val tariffs: List<Tariff> = emptyList(),
    val tariffTiers: List<TariffTier> = emptyList(),
    val trips: List<Trip> = emptyList(),
    val events: List<TripEvent> = emptyList(),
    val payments: List<Payment> = emptyList(),
)

/**
 * Yedek: ZIP icinde manifest.json + data.json + location_points.jsonl (her satir bir JSON nokta).
 * Konum: Belgeler/AtasoySefer/yedekler (MediaStore, izin gerekmez, uygulama silinse de kalir).
 */
class BackupManager(private val ctx: Context, private val db: AppDatabase, private val prefs: Prefs) {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }
    private val mutex = Mutex()

    companion object {
        const val FOLDER = "AtasoySefer"
        const val KEEP = 30
        const val FORMAT = 1
    }

    private suspend fun writeZip(out: OutputStream) {
        val trips = db.tripDao().all()
        val data = BackupData(
            settings = db.settingsDao().get(),
            ports = db.portDao().getAll(),
            portSamples = db.portDao().allSamples(),
            tariffs = db.tariffDao().tariffs(),
            tariffTiers = db.tariffDao().tiers(),
            trips = trips,
            events = db.eventDao().all(),
            payments = db.paymentDao().all(),
        )
        val meta = BackupMeta(
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            olusturma = System.currentTimeMillis(),
            seferSayisi = trips.size,
            noktaSayisi = db.locationDao().count(),
        )
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(json.encodeToString(BackupMeta.serializer(), meta).toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("data.json"))
            zip.write(json.encodeToString(BackupData.serializer(), data).toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("location_points.jsonl"))
            var after = 0L
            while (true) {
                val page = db.locationDao().page(after, 2000)
                if (page.isEmpty()) break
                val sb = StringBuilder()
                for (p in page) sb.append(json.encodeToString(LocationPoint.serializer(), p)).append('\n')
                zip.write(sb.toString().toByteArray())
                after = page.last().id
            }
            zip.closeEntry()
        }
    }

    private fun stamp(): String = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.ROOT).format(Date())

    /** Belgeler/AtasoySefer/[subdir]/[name] dosyasina yazar; kullaniciya gosterilecek yolu dondurur. */
    fun writeToDocuments(subdir: String, name: String, mime: String, writer: (OutputStream) -> Unit): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = ctx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/$FOLDER/$subdir")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values) ?: throw IOException("Belgeler klasörüne yazılamadı")
            try {
                val os = resolver.openOutputStream(uri) ?: throw IOException("Dosya açılamadı")
                os.use(writer)
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            } catch (e: Exception) {
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Exception) {
                }
                throw e
            }
            return "Belgeler/$FOLDER/$subdir/$name"
        } else {
            // Android 9 ve alti: uygulamaya ozel Belgeler klasoru (izin gerektirmez)
            val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "$FOLDER/$subdir").apply { mkdirs() }
            val f = File(dir, name)
            f.outputStream().use(writer)
            return f.absolutePath
        }
    }

    /** Yedek alir. [tag] dosya adina eklenir (ör. "geri_yukleme_oncesi"). */
    suspend fun backupNow(tag: String? = null): String = mutex.withLock {
        withContext(Dispatchers.IO) {
            val name = "AtasoySefer_yedek_${stamp()}${if (tag != null) "_$tag" else ""}.zip"
            try {
                // Once gecici dosyaya yaz (suspend DB okumalari icin), sonra Belgeler'e kopyala.
                val tmp = File(ctx.cacheDir, "backups").apply { mkdirs() }.let { File(it, "son_yedek.zip") }
                tmp.outputStream().use { writeZip(it) }
                val path = writeToDocuments("yedekler", name, "application/zip") { os -> tmp.inputStream().use { it.copyTo(os) } }
                prefs.lastBackupTime = System.currentTimeMillis()
                prefs.lastBackupName = path
                prefs.lastBackupError = null
                prune()
                AppLog.i("Backup", "Yedek alindi: $path")
                path
            } catch (e: Exception) {
                prefs.lastBackupError = e.message ?: e.javaClass.simpleName
                AppLog.w("Backup", "Yedek basarisiz", e)
                throw e
            }
        }
    }

    /** Paylasim icin (WhatsApp vb.) cache'e yedek zip olusturur. */
    suspend fun exportForShare(): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "backups").apply { mkdirs() }
        val f = File(dir, "AtasoySefer_yedek_${stamp()}.zip")
        f.outputStream().use { writeZip(it) }
        f
    }

    /** Bu kurulumun olusturdugu eski yedekleri siler (son [KEEP] kalir). */
    private fun prune() {
        if (Build.VERSION.SDK_INT < 29) return
        try {
            val resolver = ctx.contentResolver
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val ids = mutableListOf<Long>()
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                arrayOf("${Environment.DIRECTORY_DOCUMENTS}/$FOLDER/yedekler%", "AtasoySefer_yedek_%"),
                "${MediaStore.MediaColumns.DATE_ADDED} DESC",
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                while (c.moveToNext()) {
                    // Geri yukleme oncesi yedekler de sayilir ama silinmez.
                    if (!c.getString(nameCol).contains("geri_yukleme")) ids.add(c.getLong(idCol))
                }
            }
            ids.drop(KEEP).forEach { id ->
                try {
                    resolver.delete(ContentUris.withAppendedId(collection, id), null, null)
                } catch (_: Exception) {
                }
            }
        } catch (e: Exception) {
            AppLog.w("Backup", "Eski yedek temizligi", e)
        }
    }

    data class RestoreResult(val trips: Int, val points: Long, val createdAt: Long)

    /** SAF ile secilen yedek zip'ini geri yukler. Mevcut veriler once yedeklenir, sonra degistirilir. */
    suspend fun restore(uri: Uri): RestoreResult = withContext(Dispatchers.IO) {
        val tmp = File(ctx.cacheDir, "restore.zip")
        ctx.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            ?: throw IOException("Dosya okunamadı")
        try {
            ZipFile(tmp).use { zf ->
                val metaEntry = zf.getEntry("manifest.json")
                val meta = metaEntry?.let {
                    json.decodeFromString(BackupMeta.serializer(), zf.getInputStream(it).readBytes().decodeToString())
                }
                if (meta != null && meta.format > FORMAT) throw IOException("Bu yedek daha yeni bir sürümle alınmış. Önce uygulamayı güncelleyin.")
                val dataEntry = zf.getEntry("data.json") ?: throw IOException("Geçerli bir Atasoy Sefer yedeği değil")
                val data = json.decodeFromString(BackupData.serializer(), zf.getInputStream(dataEntry).readBytes().decodeToString())

                // Guvenlik: mevcut verinin yedegi
                try {
                    backupNow("geri_yukleme_oncesi")
                } catch (e: Exception) {
                    AppLog.w("Restore", "Onceki veri yedeklenemedi", e)
                }

                var points = 0L
                db.withTransaction {
                    db.locationDao().clear()
                    db.eventDao().clear()
                    db.tripDao().clear()
                    db.portDao().clearSamples()
                    db.portDao().clearPorts()
                    db.tariffDao().clearTiers()
                    db.tariffDao().clearTariffs()
                    db.paymentDao().clear()
                    data.settings?.let { db.settingsDao().upsert(it) }
                    db.portDao().insertAll(data.ports)
                    db.portDao().insertSamples(data.portSamples)
                    db.tariffDao().insertTariffs(data.tariffs)
                    db.tariffDao().insertTiers(data.tariffTiers)
                    db.tripDao().insertAll(data.trips)
                    db.eventDao().insertAll(data.events)
                    db.paymentDao().insertAll(data.payments)
                    val pe = zf.getEntry("location_points.jsonl")
                    if (pe != null) {
                        zf.getInputStream(pe).bufferedReader().useLines { lines ->
                            lines.filter { it.isNotBlank() }.chunked(1000).forEach { batch ->
                                val pts = batch.map { json.decodeFromString(LocationPoint.serializer(), it) }
                                db.locationDao().insertAll(pts)
                                points += pts.size
                            }
                        }
                    }
                }
                RestoreResult(data.trips.size, points, meta?.olusturma ?: 0L)
            }
        } finally {
            tmp.delete()
        }
    }
}

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = try {
        applicationContext.container.backup.backupNow()
        Result.success()
    } catch (e: Exception) {
        if (runAttemptCount >= 2) {
            Notif.showSystem(applicationContext, "Yedekleme başarısız", e.message ?: "Bilinmeyen hata")
            Result.failure()
        } else {
            Result.retry()
        }
    }
}
