package com.atasoy.sefer.photo

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.data.PhotoKind
import com.atasoy.sefer.data.PhotoRepository
import com.atasoy.sefer.data.TripPhoto
import com.atasoy.sefer.data.TripRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Konteyner / irsaliye fotograflari: dosya isleri.
 *
 * - Asil kopya: filesDir/photos/<tripId>/<ad>.jpg (uzun kenar ≤ [MAX_PX], JPEG kalite [QUALITY], EXIF yonu piksellere
 *   uygulanmis -> her goruntuleyicide dogru durur). [TripPhoto.path] filesDir'e GORE goreli yol ("photos/12/x.jpg");
 *   eski/mutlak yollar da [file] ile cozulur.
 * - Ayna: Resimler/AtasoySefer/<yyyy-MM-dd>_<liman>/ (API 29+ MediaStore RELATIVE_PATH + IS_PENDING; API 26-28 yalnizca
 *   WRITE_EXTERNAL_STORAGE izni varsa, yoksa atlanir). Ayna basarisiz olsa da fotograf kaydedilir.
 * - Silme: uygulama kopyasi + satir silinir; galerideki ayna KASITLI olarak silinmez (yanlislikla silmeye karsi yedek).
 * Tum agir isler IO'da; bitmap'ler orneklenerek (inSampleSize) cozulur -> OOM yok.
 */
class PhotoStore(
    private val ctx: Context,
    private val repo: PhotoRepository,
    private val trips: TripRepository,
) {
    companion object {
        const val MAX_PX = 2000
        const val QUALITY = 85
        const val DIR = "photos"
        const val MEDIA_FOLDER = "AtasoySefer"
        private const val TAG = "PhotoStore"
        private val ISTANBUL: ZoneId = ZoneId.of("Europe/Istanbul")
        private val DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

        /** Klasor adi icin guvenli metin (Turkce harfler kalir). */
        fun safeName(s: String): String =
            s.trim().replace(Regex("[^\\p{L}\\p{N} _-]"), "_").replace(Regex("\\s+"), "_").take(40).ifBlank { "Sefer" }
    }

    /** Kucuk resim onbellegi (yaklasik 16 MB). Anahtar: "id@boyut". */
    private val thumbs = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun file(p: TripPhoto): File = if (p.path.startsWith("/")) File(p.path) else File(ctx.filesDir, p.path)

    /** Kamera icin gecici hedef dosya (cache/camera/, FileProvider "camera" yolu). */
    fun newCameraFile(): File {
        val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
        // Eski (yarim kalmis) cekimleri temizle.
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
        return File(dir, "cekim_${System.currentTimeMillis()}.jpg")
    }

    fun uriFor(f: File): Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)

    /**
     * [source]'u (kamera dosyasi veya galeri Uri'si) sefere ekler. Basarisizsa IOException (Turkce mesaj) firlatir;
     * MediaStore aynasi hatasi yalnizca kaydedilir. Donen: eklenen satir ve aynanin yazilip yazilmadigi.
     */
    suspend fun import(tripId: Long, source: Uri, kind: String): Pair<TripPhoto, Boolean> = withContext(Dispatchers.IO) {
        val k = if (kind in PhotoKind.ALL) kind else PhotoKind.DIGER
        val now = System.currentTimeMillis()
        val name = "${STAMP.format(Instant.ofEpochMilli(now).atZone(ISTANBUL))}_${k.lowercase()}_${(now % 1000).toString().padStart(3, '0')}.jpg"
        val rel = "$DIR/$tripId/$name"
        val out = File(ctx.filesDir, rel)
        out.parentFile?.mkdirs()
        var bmp: Bitmap? = null
        try {
            val decoded = decodeScaled(source, MAX_PX) ?: throw IOException("Fotoğraf okunamadı.")
            bmp = decoded
            val oriented = applyOrientation(decoded, readOrientation(source))
            bmp = oriented
            out.outputStream().use { os ->
                if (!oriented.compress(Bitmap.CompressFormat.JPEG, QUALITY, os)) throw IOException("Fotoğraf kaydedilemedi.")
            }
        } catch (e: OutOfMemoryError) {
            out.delete()
            throw IOException("Fotoğraf çok büyük, kaydedilemedi.")
        } catch (e: IOException) {
            out.delete()
            throw e
        } catch (e: Exception) {
            out.delete()
            throw IOException("Fotoğraf kaydedilemedi: ${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            bmp?.recycle()
        }
        val row = TripPhoto(tripId = tripId, path = rel, createdAt = now, kind = k)
        val id = try {
            repo.add(row)
        } catch (e: Exception) {
            out.delete()
            throw IOException("Fotoğraf kaydı yazılamadı: ${e.message ?: e.javaClass.simpleName}", e)
        }
        val mirror = try {
            mirror(out, name, tripId)
        } catch (e: Exception) {
            AppLog.w(TAG, "Galeri aynasi yazilamadi", e)
            null
        }
        if (mirror != null) {
            try {
                repo.setMediaStoreUri(id, mirror)
            } catch (e: Exception) {
                AppLog.w(TAG, "mediaStoreUri yazilamadi", e)
            }
        }
        Pair(row.copy(id = id, mediaStoreUri = mirror), mirror != null)
    }

    /** Uygulama kopyasini ve satiri siler (galerideki ayna kalir). */
    suspend fun delete(p: TripPhoto) = withContext(Dispatchers.IO) {
        repo.delete(p.id)
        try {
            file(p).delete()
        } catch (e: Exception) {
            AppLog.w(TAG, "Dosya silinemedi", e)
        }
        synchronized(thumbs) { thumbs.snapshot().keys.filter { it.startsWith("${p.id}@") }.forEach { thumbs.remove(it) } }
    }

    /** Kucuk resim (uzun kenar ~[sizePx]); dosya yoksa null. IO'da cagrilmali. */
    fun thumbnail(p: TripPhoto, sizePx: Int): Bitmap? {
        val key = "${p.id}@$sizePx"
        synchronized(thumbs) { thumbs.get(key) }?.let { return it }
        val f = file(p)
        if (!f.exists()) return null
        val b = try {
            decodeFileScaled(f, sizePx, exact = false)
        } catch (e: OutOfMemoryError) {
            null
        } catch (e: Exception) {
            AppLog.w(TAG, "Kucuk resim", e)
            null
        } ?: return null
        synchronized(thumbs) { thumbs.put(key, b) }
        return b
    }

    /** Tam ekran icin (uzun kenar ≤ [maxPx]). IO'da cagrilmali. */
    fun full(p: TripPhoto, maxPx: Int): Bitmap? {
        val f = file(p)
        if (!f.exists()) return null
        return try {
            decodeFileScaled(f, maxPx, exact = false)
        } catch (e: OutOfMemoryError) {
            null
        } catch (e: Exception) {
            AppLog.w(TAG, "Tam ekran", e)
            null
        }
    }

    // --- ic yardimcilar ---

    private fun sampleSize(w: Int, h: Int, maxPx: Int): Int {
        var s = 1
        while (max(w, h) / (s * 2) >= maxPx) s *= 2
        return s
    }

    private fun decodeScaled(uri: Uri, maxPx: Int): Bitmap? {
        val r = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxPx) }
        val b = r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        return fit(b, maxPx)
    }

    private fun decodeFileScaled(f: File, maxPx: Int, exact: Boolean): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxPx) }
        val b = BitmapFactory.decodeFile(f.absolutePath, opts) ?: return null
        return if (exact) fit(b, maxPx) else b
    }

    /** Uzun kenari [maxPx]'e indirir (buyutmez). */
    private fun fit(b: Bitmap, maxPx: Int): Bitmap {
        val longest = max(b.width, b.height)
        if (longest <= maxPx) return b
        val scale = maxPx.toFloat() / longest
        val s = Bitmap.createScaledBitmap(b, (b.width * scale).roundToInt().coerceAtLeast(1), (b.height * scale).roundToInt().coerceAtLeast(1), true)
        if (s !== b) b.recycle()
        return s
    }

    private fun readOrientation(uri: Uri): Int = try {
        ctx.contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
    } catch (e: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun applyOrientation(b: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f)
                m.postScale(-1f, 1f)
            }
            else -> return b
        }
        val r = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
        if (r !== b) b.recycle()
        return r
    }

    /** Resimler/AtasoySefer/<tarih>_<liman>/[name] aynasi; Uri (veya API<29'da dosya yolu) ya da null. */
    private suspend fun mirror(src: File, name: String, tripId: Long): String? {
        val trip = trips.get(tripId)
        val start = trip?.baslangicZamani ?: System.currentTimeMillis()
        val folder = "${DAY.format(Instant.ofEpochMilli(start).atZone(ISTANBUL))}_${safeName(trip?.hedefAdi ?: "Sefer")}"
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = ctx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$MEDIA_FOLDER/$folder")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis())
            }
            val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values) ?: return null
            try {
                (resolver.openOutputStream(uri, "w") ?: throw IOException("Galeri dosyası açılamadı")).use { os ->
                    src.inputStream().use { it.copyTo(os) }
                }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Exception) {
                }
                throw e
            }
            return uri.toString()
        }
        // Android 8-9: herkese acik klasore yazmak icin izin gerekir; yoksa ayna atlanir (fotograf yine kaydedilir).
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            AppLog.i(TAG, "Depolama izni yok, galeri aynasi atlandi")
            return null
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "$MEDIA_FOLDER/$folder")
        if (!dir.exists() && !dir.mkdirs()) return null
        val dst = File(dir, name)
        src.inputStream().use { input -> dst.outputStream().use { input.copyTo(it) } }
        MediaScannerConnection.scanFile(ctx, arrayOf(dst.absolutePath), arrayOf("image/jpeg"), null)
        return dst.absolutePath
    }
}
