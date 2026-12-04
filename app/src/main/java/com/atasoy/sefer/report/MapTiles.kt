package com.atasoy.sefer.report

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.domain.WebMercator
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.modules.DatabaseFileArchive
import org.osmdroid.tileprovider.modules.SqlTileWriter
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * PDF haritalari icin OpenStreetMap karo altligi.
 *
 * Bir rapor uretimi boyunca tek ornek kullanilir (cevrimdisi bayragi ve sure butcesi paylasilir).
 * Karo once osmdroid'in yerel onbelleginden (uygulama ici haritanin kullandigi [SqlTileWriter], `files/osmdroid/tiles/cache.db`)
 * okunur — uygulamada bir kez gorulen bolge internetsiz de PDF'e girer. Yoksa MAPNIK'ten (osmdroid'in User-Agent'i ile,
 * OSM karo politikasi) kisa zaman asimlariyla indirilir ve onbellege yazilir. Hicbir hata disari sizmaz (null doner).
 *
 * Projeksiyon matematigi saf Kotlin: [WebMercator] (domain).
 */
class MapTiles(
    private val maxTiles: Int = MAX_TILES,
    /** Tum rapor icin indirme sure butcesi. Asilirsa yalnizca onbellek kullanilir. */
    private val downloadBudgetMs: Long = 45_000L,
) {
    companion object {
        const val MAX_TILES = 30
        const val ATTRIBUTION = "© OpenStreetMap katkıcıları"
        const val NO_MAP_NOTE = "Harita altlığı yüklenemedi (internet yok) — yalnızca GPS izi çizildi"
        private const val TAG = "MapTiles"
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val READ_TIMEOUT_MS = 8_000
        private const val BG = 0xFFEEF1F5.toInt()
    }

    /** Birlestirilmis harita goruntusu: [bitmap] 1 piksel = [WebMercator.Viewport.zoom] seviyesinde 1 dunya pikseli. */
    class MapImage(val bitmap: Bitmap, val viewport: WebMercator.Viewport, val tilesOk: Int, val tilesTotal: Int)

    private val source: OnlineTileSourceBase = TileSourceFactory.MAPNIK
    private val startedAt = System.currentTimeMillis()
    private var offline = false
    private var consecutiveFailures = 0
    private var cacheTried = false
    private var cache: SqlTileWriter? = null

    var fromCache = 0
        private set
    var downloaded = 0
        private set

    private fun cache(): SqlTileWriter? {
        if (!cacheTried) {
            cacheTried = true
            cache = try {
                SqlTileWriter()
            } catch (t: Throwable) {
                AppLog.w(TAG, "Karo onbellegi acilamadi", t)
                null
            }
        }
        return cache
    }

    /** [vp] gorunumunu kaplayan karolari birlestirir. Hic karo bulunamazsa (veya hata olursa) null. */
    fun render(vp: WebMercator.Viewport): MapImage? = try {
        renderInner(vp)
    } catch (t: Throwable) { // OutOfMemoryError dahil: rapor her durumda uretilsin
        AppLog.w(TAG, "Harita altligi olusturulamadi", t)
        null
    }

    private fun renderInner(vp: WebMercator.Viewport): MapImage? {
        val range = vp.tiles()
        if (range.count == 0 || range.count > maxTiles) return null
        val bw = min(ceil(vp.widthPx).toInt(), 4096).coerceAtLeast(1)
        val bh = min(ceil(vp.heightPx).toInt(), 4096).coerceAtLeast(1)
        val out = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        cv.drawColor(BG)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        var ok = 0
        val size = WebMercator.TILE_SIZE
        for (ty in range.minY..range.maxY) {
            for (tx in range.minX..range.maxX) {
                val bytes = loadCached(range.zoom, tx, ty) ?: download(range.zoom, tx, ty) ?: continue
                val tile = try {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                } catch (t: Throwable) {
                    null
                } ?: continue
                val left = (tx.toDouble() * size - vp.originX).toFloat()
                val top = (ty.toDouble() * size - vp.originY).toFloat()
                cv.drawBitmap(tile, null, RectF(left, top, left + size, top + size), paint)
                tile.recycle()
                ok++
            }
        }
        AppLog.i(TAG, "Altlik z=${range.zoom} karo $ok/${range.count} (onbellek $fromCache, indirilen $downloaded)")
        if (ok == 0) {
            out.recycle()
            return null
        }
        return MapImage(out, vp, ok, range.count)
    }

    private fun loadCached(z: Int, x: Int, y: Int): ByteArray? {
        val w = cache() ?: return null
        return try {
            val idx = MapTileIndex.getTileIndex(z, x, y)
            val params = SqlTileWriter.getPrimaryKeyParameters(SqlTileWriter.getIndex(idx), source)
            w.getTileCursor(params, arrayOf(DatabaseFileArchive.COLUMN_TILE)).use { c ->
                if (c.moveToFirst()) c.getBlob(0) else null
            }?.also { fromCache++ }
        } catch (t: Throwable) {
            null
        }
    }

    private fun download(z: Int, x: Int, y: Int): ByteArray? {
        if (offline) return null
        val now = System.currentTimeMillis()
        if (now - startedAt > downloadBudgetMs) return null
        val idx = MapTileIndex.getTileIndex(z, x, y)
        var conn: HttpURLConnection? = null
        return try {
            val conf = Configuration.getInstance()
            val policy = source.tileSourcePolicy
            val ua = (if (policy.normalizesUserAgent()) conf.normalizedUserAgent else null) ?: conf.userAgentValue
            if (!policy.acceptsUserAgent(ua)) {
                AppLog.w(TAG, "Gecersiz User-Agent, indirme yapilmadi")
                offline = true
                return null
            }
            conn = (URL(source.getTileURLString(idx)).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty(conf.userAgentHttpHeader, ua)
            }
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                AppLog.w(TAG, "Karo indirilemedi: HTTP $code")
                failure(false)
                return null
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.isEmpty()) return null
            consecutiveFailures = 0
            downloaded++
            val expires = try {
                policy.computeExpirationTime(conn, System.currentTimeMillis())
            } catch (t: Throwable) {
                System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000
            }
            try {
                cache()?.saveFile(source, idx, ByteArrayInputStream(bytes), expires)
            } catch (t: Throwable) {
                AppLog.w(TAG, "Karo onbellege yazilamadi", t)
            }
            bytes
        } catch (e: UnknownHostException) {
            failure(true)
            null
        } catch (e: ConnectException) {
            failure(true)
            null
        } catch (e: IOException) {
            failure(false)
            null
        } catch (t: Throwable) {
            AppLog.w(TAG, "Karo indirme hatasi", t)
            failure(false)
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    private fun failure(noNetwork: Boolean) {
        consecutiveFailures++
        if (noNetwork || consecutiveFailures >= 2) {
            if (!offline) AppLog.w(TAG, "Internet yok gibi; karo indirme bu rapor icin durduruldu")
            offline = true
        }
    }
}

/** Bir PDF kutusuna yerlestirilmis harita gorunumu: cografi koordinat -> sayfa noktasi (pt). */
class MapFrame(val box: RectF, val vp: WebMercator.Viewport) {
    fun x(lng: Double): Float = (box.left + vp.x(lng)).toFloat()
    fun y(lat: Double): Float = (box.top + vp.y(lat)).toFloat()

    companion object {
        /** [lats]/[lngs] noktalarini kutuya sigdiran cerceve; nokta yoksa null. */
        fun fit(box: RectF, lats: List<Double>, lngs: List<Double>, padPt: Double = 30.0): MapFrame? {
            if (lats.isEmpty() || lngs.isEmpty()) return null
            val vp = WebMercator.fit(
                lats.min(), lats.max(), lngs.min(), lngs.max(),
                box.width().toDouble(), box.height().toDouble(),
                padPt = padPt, maxTiles = MapTiles.MAX_TILES,
            )
            return MapFrame(box, vp)
        }
    }

    /**
     * Kutuyu cizer: zemin + (varsa) harita altligi. [tiles] null ise (ilk sayfa sayma gecisi) karo cekilmez.
     * @return harita altligi cizildiyse true.
     */
    fun drawBase(cv: Canvas, tiles: MapTiles?): Boolean {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEEF1F5.toInt() }
        cv.drawRoundRect(box, 6f, 6f, bg)
        val img = tiles?.render(vp) ?: return false
        cv.save()
        cv.clipRect(box)
        val s = vp.scale.toFloat()
        cv.drawBitmap(
            img.bitmap,
            null,
            RectF(box.left, box.top, box.left + img.bitmap.width * s, box.top + img.bitmap.height * s),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
        )
        cv.restore()
        return true
    }

    /** Olcek cubugu (sol alt), kuzey oku (sag ust), OSM atfi (sag alt), altlik yoksa not (sol ust), cerceve. */
    fun drawDecorations(cv: Canvas, mapOk: Boolean, showNote: Boolean) {
        val small = PdfKit.paint(7.5f, color = 0xFF2A3038.toInt())
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt() }
        val dark = 0xFF111418.toInt()

        // Olcek cubugu (Mercator: kutu ortasindaki enlemde)
        val mPerPt = vp.metersPerPt()
        if (mPerPt > 0 && mPerPt.isFinite()) {
            val target = mPerPt * 90
            val nice = listOf(50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10_000.0, 20_000.0, 50_000.0, 100_000.0, 200_000.0)
                .firstOrNull { it >= target * 0.6 } ?: 200_000.0
            val barPt = (nice / mPerPt).toFloat().coerceAtMost(box.width() / 2)
            val lbl = if (nice >= 1000) "${(nice / 1000).toInt()} km" else "${nice.toInt()} m"
            val x0 = box.left + 10f
            val sy = box.bottom - 10f
            cv.drawRoundRect(RectF(x0 - 5f, sy - 11f, x0 + barPt + 12f + small.measureText(lbl), sy + 5f), 3f, 3f, white)
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = dark
                strokeWidth = 1.5f
            }
            cv.drawLine(x0, sy, x0 + barPt, sy, sp)
            cv.drawLine(x0, sy - 4, x0, sy + 2, sp)
            cv.drawLine(x0 + barPt, sy - 4, x0 + barPt, sy + 2, sp)
            cv.drawText(lbl, x0 + barPt + 5f, sy + 3f, small)
        }

        // Kuzey oku
        val nx = box.right - 16f
        val ny = box.top + 10f
        cv.drawCircle(nx, ny + 10f, 12f, white)
        val path = Path().apply {
            moveTo(nx, ny)
            lineTo(nx - 5f, ny + 12f)
            lineTo(nx + 5f, ny + 12f)
            close()
        }
        cv.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dark })
        val kp = PdfKit.paint(7f, bold = true, color = dark)
        cv.drawText("K", nx - kp.measureText("K") / 2, ny + 20f, kp)

        // OSM atfi (zorunlu) — altlik cizildiyse
        if (mapOk) {
            val a = MapTiles.ATTRIBUTION
            val ap = PdfKit.paint(6.5f, color = 0xFF2A3038.toInt())
            val aw = ap.measureText(a)
            cv.drawRect(RectF(box.right - aw - 8f, box.bottom - 11f, box.right, box.bottom), white)
            cv.drawText(a, box.right - aw - 4f, box.bottom - 3f, ap)
        }

        if (showNote && !mapOk) {
            val note = MapTiles.NO_MAP_NOTE
            val np = PdfKit.paint(7.5f, bold = true, color = 0xFF8A5A00.toInt())
            val nw = min(np.measureText(note), box.width() - 60f)
            cv.drawRoundRect(RectF(box.left + 6f, box.top + 6f, box.left + 14f + nw, box.top + 20f), 3f, 3f, white)
            cv.drawText(note, box.left + 10f, box.top + 16f, np)
        }

        // Ince cerceve
        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
            color = 0xFFB8C0CC.toInt()
        }
        cv.drawRoundRect(box, 6f, 6f, frame)
    }

    /** Kutunun disina tasmayan, beyaz haleli etiket. [below] true ise noktanin altina yazar. */
    fun label(cv: Canvas, text: String, x: Float, y: Float, below: Boolean = false, size: Float = 8.5f) {
        val p = PdfKit.paint(size, bold = true)
        val halo = PdfKit.paint(size, bold = true, color = 0xFFFFFFFF.toInt()).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            strokeJoin = Paint.Join.ROUND
        }
        val w = p.measureText(text)
        val lx = (x + 11f).coerceAtMost(box.right - w - 4f).coerceAtLeast(box.left + 4f)
        var ly = if (below) y + 18f else y - 9f
        if (ly < box.top + 12f) ly = y + 18f
        if (ly > box.bottom - 18f) ly = y - 9f
        ly = ly.coerceIn(box.top + 12f, max(box.top + 12f, box.bottom - 18f))
        cv.drawText(text, lx, ly, halo)
        cv.drawText(text, lx, ly, p)
    }
}
