package com.atasoy.sefer.backup

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import com.atasoy.sefer.data.TripPhoto
import com.atasoy.sefer.service.Notif
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
    /**
     * Fotograf SATIRLARI (dosyalar zip'e girmez; filesDir/photos + Resimler/AtasoySefer'de durur). 1.1.0'da eklendi:
     * eski yedeklerde yoktur (null) -> geri yuklemede mevcut fotograflar ayni seferlere aitse korunur. FORMAT degismedi
     * (eski surumler ignoreUnknownKeys ile bu alani yok sayar).
     */
    val photos: List<TripPhoto>? = null,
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

    /** Son basarili yedek zamani (UI'da "Son yedek: ..." gostergesi icin canli). */
    private val _lastBackup = MutableStateFlow(prefs.lastBackupTime)
    val lastBackup: StateFlow<Long> = _lastBackup
    private val _lastError = MutableStateFlow(prefs.lastBackupError)
    val lastError: StateFlow<String?> = _lastError

    companion object {
        const val FOLDER = "AtasoySefer"
        const val FORMAT = 1
        /** Tek yedek dosyasi: her yedekte AYNI dosyanin uzerine yazilir. */
        const val SUBDIR = "yedek"
        const val FILE_NAME = "AtasoySefer_yedek.zip"
        const val PRE_RESTORE_NAME = "AtasoySefer_yedek_geri_yukleme_oncesi.zip"
        val DISPLAY_PATH = "Belgeler/$FOLDER/$SUBDIR/$FILE_NAME"
    }

    /**
     * Tutarli anlik goruntu: kucuk tablolar kisa bir transaction icinde okunur ve o andaki en buyuk konum noktasi id'si
     * alinir; noktalar (yalnizca eklenir) transaction disinda sayfa sayfa bu id'ye kadar yazilir. Boylece yedek
     * sirasinda servis yeni noktalari yazmaya devam eder (uzun sure kilit tutulmaz).
     */
    private suspend fun writeZip(out: OutputStream) {
        var data = BackupData()
        var maxPointId = 0L
        var pointCount = 0L
        db.withTransaction {
            data = BackupData(
                settings = db.settingsDao().get(),
                ports = db.portDao().getAll(),
                portSamples = db.portDao().allSamples(),
                tariffs = db.tariffDao().tariffs(),
                tariffTiers = db.tariffDao().tiers(),
                trips = db.tripDao().all(),
                events = db.eventDao().all(),
                payments = db.paymentDao().all(),
                photos = db.photoDao().all(),
            )
            maxPointId = db.locationDao().maxId()
            pointCount = db.locationDao().count()
        }
        val meta = BackupMeta(
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            olusturma = System.currentTimeMillis(),
            seferSayisi = data.trips.size,
            noktaSayisi = pointCount,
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
                val page = db.locationDao().pageUpTo(after, maxPointId, 2000)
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

    private fun relativePath(subdir: String) = "${Environment.DIRECTORY_DOCUMENTS}/$FOLDER/$subdir"

    /** Bu kurulumun MediaStore'da olusturdugu ayni adli dosya (bekleyen/yarim kalanlar dahil). */
    private fun findExisting(subdir: String, name: String): Uri? {
        if (Build.VERSION.SDK_INT < 29) return null
        val resolver = ctx.contentResolver
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val rel = relativePath(subdir)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND " +
            "(${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?)"
        val args = arrayOf(name, rel, "$rel/")
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        return try {
            val cursor = if (Build.VERSION.SDK_INT >= 30) {
                val q = Bundle().apply {
                    putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                    putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                    putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
                }
                resolver.query(collection, projection, q, null)
            } else {
                resolver.query(collection, projection, selection, args, null)
            }
            cursor?.use { c ->
                if (c.moveToFirst()) ContentUris.withAppendedId(collection, c.getLong(0)) else null
            }
        } catch (e: Exception) {
            AppLog.w("Backup", "Mevcut dosya aranamadi", e)
            null
        }
    }

    /**
     * Belgeler/AtasoySefer/[subdir]/[name] dosyasina yazar; kullaniciya gosterilecek yolu dondurur.
     * [overwrite] ise ayni adli dosya varsa yerinde guncellenir ("wt"), yoksa olusturulur.
     */
    fun writeToDocuments(subdir: String, name: String, mime: String, overwrite: Boolean = true, writer: (OutputStream) -> Unit): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = ctx.contentResolver
            val existing = if (overwrite) findExisting(subdir, name) else null
            if (existing != null) {
                try {
                    val os = resolver.openOutputStream(existing, "wt") ?: throw IOException("Dosya açılamadı")
                    os.use(writer)
                    try {
                        resolver.update(existing, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                    } catch (_: Exception) {
                    }
                    return "Belgeler/$FOLDER/$subdir/$name"
                } catch (e: Exception) {
                    // Dosya baska bir kurulumdan kalmis / erisilemiyor: yeni dosya olusturmayi dene.
                    AppLog.w("Backup", "Mevcut dosyanin uzerine yazilamadi, yeni dosya olusturuluyor", e)
                }
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath(subdir))
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values) ?: throw IOException("Belgeler klasörüne yazılamadı")
            try {
                val os = resolver.openOutputStream(uri, "wt") ?: throw IOException("Dosya açılamadı")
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

    /**
     * Yedek alir ve her zaman AYNI dosyanin uzerine yazar (Belgeler/AtasoySefer/yedek/AtasoySefer_yedek.zip).
     * [preRestore] ise geri yukleme oncesi guvenlik yedegi ayri bir dosyaya yazilir.
     */
    suspend fun backupNow(preRestore: Boolean = false): String = mutex.withLock { doBackup(preRestore) }

    private suspend fun doBackup(preRestore: Boolean): String = withContext(Dispatchers.IO) {
        val name = if (preRestore) PRE_RESTORE_NAME else FILE_NAME
        try {
            // Once gecici dosyaya yaz (DB okumalari bitsin), sonra tek seferde Belgeler'deki dosyaya kopyala.
            val tmp = File(ctx.cacheDir, "backups").apply { mkdirs() }.let { File(it, "son_yedek.zip") }
            tmp.outputStream().use { writeZip(it) }
            val path = writeToDocuments(SUBDIR, name, "application/zip", overwrite = true) { os -> tmp.inputStream().use { it.copyTo(os) } }
            val now = System.currentTimeMillis()
            prefs.lastBackupTime = now
            prefs.lastBackupName = path
            prefs.lastBackupError = null
            _lastBackup.value = now
            _lastError.value = null
            AppLog.i("Backup", "Yedek alindi: $path")
            path
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            prefs.lastBackupError = msg
            _lastError.value = msg
            AppLog.w("Backup", "Yedek basarisiz", e)
            throw e
        }
    }

    /** Paylasim icin (WhatsApp vb.) cache'e yedek zip olusturur. */
    suspend fun exportForShare(): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "backups").apply { mkdirs() }
        dir.listFiles()?.filter { it.name.startsWith("AtasoySefer_yedek_") }?.forEach { it.delete() }
        val f = File(dir, "AtasoySefer_yedek_${stamp()}.zip")
        f.outputStream().use { writeZip(it) }
        f
    }

    /** Fotograf dosyasi bu cihazda duruyor mu (yol filesDir'e goreli veya mutlak). */
    internal fun photoFileExists(p: TripPhoto): Boolean = try {
        (if (p.path.startsWith("/")) File(p.path) else File(ctx.filesDir, p.path)).isFile
    } catch (_: Exception) {
        false
    }

    data class RestoreResult(val trips: Int, val points: Long, val createdAt: Long)

    /** SAF ile secilen yedek zip'ini geri yukler. Mevcut veriler once yedeklenir, sonra degistirilir. */
    suspend fun restore(uri: Uri): RestoreResult = mutex.withLock { restoreLocked(uri) }

    private suspend fun restoreLocked(uri: Uri): RestoreResult = withContext(Dispatchers.IO) {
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
                    doBackup(preRestore = true)
                } catch (e: Exception) {
                    AppLog.w("Restore", "Onceki veri yedeklenemedi", e)
                }

                var points = 0L
                db.withTransaction {
                    // Fotograf satirlari icin: mevcut seferlerin kimligi (id -> olusturma) ve mevcut fotograflar.
                    val oldTripStamp = db.tripDao().all().associate { it.id to it.olusturma }
                    val oldPhotos = db.photoDao().all()
                    db.photoDao().clear()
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
                    db.photoDao().insertAll(mergePhotos(data, oldTripStamp, oldPhotos))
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

/**
 * Geri yuklemeden sonra tutulacak fotograf satirlari (yeni id ile eklenir):
 * 1) yedekteki satirlar: dosyasi hala duruyorsa ve seferi yedekte varsa;
 * 2) mevcut satirlar: ayni sefer (ayni id + ayni olusturma zamani) geri yuklenen veride de varsa ve dosyasi duruyorsa
 *    (eski, fotografsiz yedekten geri yuklemede fotograflar kaybolmasin diye). Ayni yol iki kez eklenmez.
 */
private fun BackupManager.mergePhotos(data: BackupData, oldTripStamp: Map<Long, Long>, oldPhotos: List<TripPhoto>): List<TripPhoto> {
    val newTripStamp = data.trips.associate { it.id to it.olusturma }
    val fromBackup = data.photos.orEmpty().filter { it.tripId in newTripStamp && photoFileExists(it) }
    val paths = fromBackup.mapTo(HashSet()) { it.path }
    val kept = oldPhotos.filter { p ->
        p.path !in paths && oldTripStamp[p.tripId] != null && oldTripStamp[p.tripId] == newTripStamp[p.tripId] &&
            photoFileExists(p)
    }
    return (fromBackup + kept).distinctBy { it.path }.map { it.copy(id = 0) }
}

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = try {
        applicationContext.container.backup.backupNow()
        Result.success()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        if (runAttemptCount >= 1) {
            // Kullaniciyi her 30 dk'da rahatsiz etmemek icin en fazla 6 saatte bir bildirim.
            val sp = applicationContext.getSharedPreferences("atasoy_backup_notify", Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            if (now - sp.getLong("last", 0L) > 6 * 60 * 60 * 1000L) {
                sp.edit().putLong("last", now).apply()
                Notif.showSystem(applicationContext, "Yedekleme başarısız", e.message ?: "Bilinmeyen hata")
            }
            Result.success()
        } else {
            Result.retry()
        }
    }
}
