package com.atasoy.sefer.report

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.atasoy.sefer.R
import com.atasoy.sefer.AppContainer
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.core.Money
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.AppSettings
import com.atasoy.sefer.data.LocationPoint
import com.atasoy.sefer.data.PeriodSummary
import com.atasoy.sefer.data.Trip
import com.atasoy.sefer.data.beklemeMs
import com.atasoy.sefer.data.counted
import com.atasoy.sefer.data.totalDistanceM
import com.atasoy.sefer.data.yolSuresiMs
import com.atasoy.sefer.domain.TripPhase
import com.atasoy.sefer.domain.Insights
import com.atasoy.sefer.domain.TrackThinner
import com.atasoy.sefer.domain.TripStatus
import com.atasoy.sefer.domain.WorkDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.LocalDate
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

data class ReportFile(val file: File, val savedPath: String?)

/** Haftalik sefer raporu, guzergah PDF'i ve aylik ozet. android.graphics.pdf.PdfDocument ile, ek kutuphane yok. */
class ReportManager(private val ctx: Context, private val c: AppContainer) {

    private companion object {
        /** Sefer sayfasindaki harita kutusu yuksekligi (pt). A4 = 595 x 842 pt. */
        const val ROUTE_MAP_H = 480f
        const val OVERVIEW_MAP_H = 520f
        const val GAP_MS = 5 * 60_000L
        const val THIN_M = 15.0
        const val THIN_OVERVIEW_M = 30.0
        val COLOR_GIDIS = 0xFF1FA971.toInt()
        val COLOR_LIMAN = 0xFF2F7FD8.toInt()
        val COLOR_DONUS = 0xFFE08A00.toInt()
        val COLOR_GAP = 0xFF8A96A6.toInt()
        val TRIP_COLORS = intArrayOf(
            0xFFE53935.toInt(), 0xFF1E88E5.toInt(), 0xFF43A047.toInt(), 0xFFFB8C00.toInt(),
            0xFF8E24AA.toInt(), 0xFF00897B.toInt(), 0xFF6D4C41.toInt(), 0xFFD81B60.toInt(),
            0xFF3949AB.toInt(), 0xFF7CB342.toInt(), 0xFF00ACC1.toInt(), 0xFFF4511E.toInt(),
        )
    }

    private fun footer(): String = "Atasoy Sefer · oluşturma: ${TrFormat.dateTime(System.currentTimeMillis())}"

    @Volatile private var logoCache: Bitmap? = null

    /**
     * Renkli uygulama logosu: uyarlanabilir simgenin arka plan + on plan vektorleri bir bitmap'e cizilir
     * (gorunen 72dp alan, yuvarlatilmis kare). Hata olursa null (PDF logosuz devam eder).
     */
    private fun logo(): Bitmap? {
        logoCache?.let { return it }
        return try {
            val size = 192
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp)
            val clip = Path().apply {
                addRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), size * 0.22f, size * 0.22f, Path.Direction.CW)
            }
            cv.clipPath(clip)
            // 108dp tuvalin ortadaki 72dp'si gorunur: kenarlardan 18dp tasir.
            val scale = size / 72f
            val l = (-18 * scale).toInt()
            val r = (90 * scale).toInt()
            for (id in intArrayOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground)) {
                val d = ContextCompat.getDrawable(ctx, id) ?: continue
                d.setBounds(l, l, r, r)
                d.draw(cv)
            }
            logoCache = bmp
            bmp
        } catch (e: Exception) {
            AppLog.w("Report", "Logo cizilemedi", e)
            null
        }
    }

    /** Iki gecisli cizim: ilk geciste sayfa sayisi bulunur, ikincide "Sayfa x / n" yazilir. */
    private fun render(name: String, draw: (PdfKit) -> Unit): File {
        val lg = logo()
        val dry = PdfDocument()
        val k0 = PdfKit(dry, 0, footer(), lg)
        draw(k0)
        k0.finish()
        val total = k0.pageNo
        dry.close()

        val doc = PdfDocument()
        val k = PdfKit(doc, total, footer(), lg)
        draw(k)
        k.finish()
        val dir = File(ctx.cacheDir, "reports").apply { mkdirs() }
        val f = File(dir, name)
        FileOutputStream(f).use { doc.writeTo(it) }
        doc.close()
        return f
    }

    private fun save(f: File): ReportFile {
        val path = try {
            c.backup.writeToDocuments("Raporlar", f.name, "application/pdf") { os -> f.inputStream().use { it.copyTo(os) } }
        } catch (e: Exception) {
            AppLog.w("Report", "Belgeler'e kaydedilemedi", e)
            null
        }
        return ReportFile(f, path)
    }

    private fun header(k: PdfKit, title: String, subtitle: String, s: AppSettings) {
        k.ensure(80f)
        k.y += 20f
        k.canvas.drawText(title, k.m, k.y, k.title)
        // Sag ust: renkli logo + "Atasoy Sefer"
        val brand = "Atasoy Sefer"
        val brandW = k.accent.measureText(brand)
        val logoSize = 26f
        k.textRight(brand, k.w - k.m, k.y - 2f, k.accent)
        k.drawLogo(k.w - k.m - brandW - 6f - logoSize, k.y - logoSize + 4f, logoSize)
        k.textRight(PdfKit.WEBSITE, k.w - k.m, k.y + 9f, k.small)
        k.y += 16f
        k.canvas.drawText(subtitle, k.m, k.y, k.body)
        k.y += 10f
        val info = listOfNotNull(
            "Sürücü: ${s.surucuAdi.ifBlank { "—" }}",
            "Plaka: ${s.plaka.ifBlank { "—" }}",
            s.firmaAdi.takeIf { it.isNotBlank() }?.let { "Firma: $it" },
        ).joinToString("     ")
        k.box(k.m, k.y, k.contentWidth, 22f)
        k.canvas.drawText(info, k.m + 8, k.y + 14.5f, k.bodyBold)
        k.y += 28f
    }

    private fun accountBlock(k: PdfKit, sum: PeriodSummary, periodWord: String) {
        k.heading("Hesap")
        k.row("Devreden alacak (önceki dönemlerden)", Money.format(sum.carriedOver, true))
        k.row("+ Bu $periodWord eklenen (${sum.trips.size} sefer)", Money.format(sum.earned, true))
        k.row("− Bu $periodWord alınan ödemeler", Money.format(sum.received, true))
        for (p in sum.payments) {
            k.row("      ${TrFormat.date(p.zaman)}${p.aciklama?.let { " · $it" } ?: ""}", Money.format(p.tutarKurus, true), k.small, k.body)
        }
        k.ensure(24f)
        k.y += 4f
        k.canvas.drawLine(k.m, k.y, k.w - k.m, k.y, k.strongLine)
        k.row("= Kalan alacak", Money.format(sum.remaining, true), k.bodyBold, k.h2)
    }

    // ---------------- Haftalik ----------------

    /** Surus suresi: gidis (cikis -> varis) + donus (limandan cikis -> bitis), bilinenler toplanir. */
    private val Trip.driveMs: Long
        get() {
            val go = yolSuresiMs ?: 0L
            val back = if (limanCikisZamani != null && bitisZamani != null) bitisZamani - limanCikisZamani else 0L
            return go.coerceAtLeast(0L) + back.coerceAtLeast(0L)
        }

    private fun kmText(m: Double): String = TrFormat.km(m).removeSuffix(" km")

    /** Ilk iki satir ozet karti (haftalik ve aylik ortak). */
    private fun summaryCards(k: PdfKit, sum: PeriodSummary, earnedLabel: String, periodWord: String) {
        val completed = sum.completedTrips
        val excluded = completed.count { !it.counted }
        val activeDays = sum.days.count { it.trips > 0 }
        val n = sum.trips.size
        k.statCards(
            listOf(
                PdfStat(
                    "Sefer sayısı", "$n",
                    if (excluded > 0) "+$excluded ücrete dahil değil" else "$activeDays gün çalışıldı",
                    PdfColors.BLUE,
                ),
                PdfStat("Toplam km", TrFormat.km(sum.totalDistanceM), "gidiş + liman + dönüş", PdfColors.GREEN),
                PdfStat(earnedLabel, Money.format(sum.earned), if (n > 0) "sefer başı ort. ${Money.format(sum.earned / n)}" else "sefer yok", PdfColors.AMBER),
                PdfStat("Kalan alacak", Money.format(sum.remaining), "devreden dahil", PdfColors.AMBER_DARK, highlight = true),
            ),
        )
        val drive = sum.trips.sumOf { it.driveMs }
        val waits = sum.trips.mapNotNull { it.beklemeMs }
        k.statCards(
            listOf(
                PdfStat("Toplam yol süresi", TrFormat.duration(drive), "gidiş + dönüş", PdfColors.BLUE),
                PdfStat(
                    "Limanda bekleme", TrFormat.duration(sum.totalWaitMs),
                    if (waits.isNotEmpty()) "ort. ${TrFormat.duration(waits.average().toLong())}" else null, PdfColors.MUTED,
                ),
                PdfStat("Devreden alacak", Money.format(sum.carriedOver), "önceki dönemlerden", PdfColors.MUTED),
                PdfStat(
                    "Bu $periodWord alınan", Money.format(sum.received),
                    if (sum.payments.isEmpty()) "ödeme yok" else "${sum.payments.size} ödeme", PdfColors.GREEN,
                ),
            ),
            height = 44f,
        )
    }

    /** Sefer tablosu, gun gun gruplu (tamamlanan tum seferler; ucrete dahil olmayan "dahil değil"). */
    private fun tripTable(k: PdfKit, trips: List<Trip>, sum: PeriodSummary, s: AppSettings, emptyText: String) {
        val cols = listOf(
            PdfKit.Col("#", 24f),
            PdfKit.Col("Liman", 165f),
            PdfKit.Col("Çıkış", 52f),
            PdfKit.Col("Varış", 52f),
            PdfKit.Col("Bekleme", 72f),
            PdfKit.Col("Km", 60f, right = true),
            PdfKit.Col("Ücret", 106f, right = true),
        )
        val table = PdfTable(k, cols)
        table.header()
        if (trips.isEmpty()) {
            table.emptyRow(emptyText)
            return
        }
        var no = 0
        for ((day, list) in Insights.groupByDay(trips) { WorkDay.dateOf(it.baslangicZamani, s.gunBaslangicSaati) }) {
            val dayEarned = list.filter { it.counted }.sumOf { it.ucretKurus ?: 0L }
            table.dayRow(
                TrFormat.dayHeader(day),
                "${list.size} sefer · ${TrFormat.km(list.sumOf { it.totalDistanceM })} · ${Money.format(dayEarned)}",
            )
            list.forEachIndexed { i, t ->
                no++
                val port = t.konteynerNo?.let { "${t.hedefAdi} · $it" } ?: t.hedefAdi
                table.row(
                    listOf(
                        "$no",
                        port,
                        TrFormat.time(t.baslangicZamani),
                        TrFormat.time(t.varisZamani),
                        TrFormat.duration(t.beklemeMs),
                        kmText(t.totalDistanceM),
                        if (t.counted) Money.format(t.ucretKurus ?: 0) else "dahil değil",
                    ),
                    zebra = i % 2 == 1,
                    colColors = if (t.counted) emptyMap() else mapOf(6 to PdfColors.MUTED),
                )
            }
        }
        table.totalRow(
            listOf(
                "", "Toplam · ${trips.size} sefer", "", "",
                TrFormat.duration(sum.totalWaitMs), kmText(sum.totalDistanceM), Money.format(sum.earned),
            ),
        )
    }

    /** Liman dagilimi yatay cubuklari (sefer sayisi, yuzde, ort. bekleme). */
    private fun portBars(k: PdfKit, sum: PeriodSummary) {
        val shares = Insights.portShares(sum.portCounts)
        if (shares.isEmpty()) {
            k.row("Bu dönemde gidilen liman yok.", "", k.small, k.small)
            return
        }
        val maxN = shares.maxOf { it.trips }.coerceAtLeast(1)
        val byPort = sum.completedTrips.groupBy { it.hedefAdi.trim().ifEmpty { "—" } }
        k.hBars(
            shares.map { p ->
                val waits = byPort[p.port].orEmpty().mapNotNull { it.beklemeMs }
                val wait = if (waits.isEmpty()) "" else " · ort. bekleme ${TrFormat.duration(waits.average().toLong())}"
                PdfBar(p.port, p.trips.toFloat() / maxN, "${p.trips} sefer · %${(p.share * 100).roundToInt()}$wait")
            },
            labelW = 140f,
            rightW = 190f,
        )
    }

    suspend fun weekly(weekStart: LocalDate): ReportFile = withContext(Dispatchers.IO) {
        val s = c.settings.get()
        val sum = c.earnings.load(weekStart, weekStart.plusDays(7), s.gunBaslangicSaati)
        val trips = sum.completedTrips
        val name = "Haftalik_Sefer_Raporu_${weekStart}.pdf"
        val title = "Haftalık Sefer Raporu"
        val range = TrFormat.weekRange(weekStart)
        val f = render(name) { k ->
            k.newPage()
            k.brandHeader(title, range, s)
            k.onNewPage = { k.continuationHeader(title, range) }
            summaryCards(k, sum, "Haftalık kazanç", "hafta")
            k.sectionBand("Seferler — gün gün", "${trips.size} sefer · ${TrFormat.km(sum.totalDistanceM)}", keep = 70f)
            tripTable(k, trips, sum, s, "Bu hafta tamamlanan sefer yok.")
            k.sectionBand("Liman dağılımı", "yalnızca gidilen limanlar")
            portBars(k, sum)
            k.sectionBand("Hesap", "devreden + eklenen − alınan", keep = 110f)
            k.accountCard(sum, "hafta")
            k.signatureLines("Sürücü imza", "Firma onayı")
        }
        save(f)
    }

    // ---------------- Guzergah ----------------

    suspend fun route(weekStart: LocalDate): ReportFile = withContext(Dispatchers.IO) {
        val s = c.settings.get()
        val sum = c.earnings.load(weekStart, weekStart.plusDays(7), s.gunBaslangicSaati)
        val trips = sum.allTrips.filter { it.durum == TripStatus.TAMAMLANDI }.sortedBy { it.baslangicZamani }
        // Eski seferler dahil: rota her zaman kayitli GPS noktalarindan cizilir (veri degisikligi yok).
        val pts = trips.associate { it.id to c.db.locationDao().getValid(it.id) }
        val tiles = MapTiles()
        val range = TrFormat.weekRange(weekStart)
        val f = render("Guzergah_${weekStart}.pdf") { k ->
            if (trips.isNotEmpty()) drawWeekOverview(k, trips, pts, s, range, tiles)
            drawRoutePages(k, trips, pts, s, range, tiles)
        }
        save(f)
    }

    suspend fun routeSingle(tripId: Long): ReportFile = withContext(Dispatchers.IO) {
        val s = c.settings.get()
        val t = c.trips.get(tripId) ?: throw IllegalStateException("Sefer bulunamadı")
        val pts = mapOf(t.id to c.db.locationDao().getValid(t.id))
        val tiles = MapTiles()
        val f = render("Guzergah_sefer_${t.id}.pdf") { k -> drawRoutePages(k, listOf(t), pts, s, TrFormat.date(t.baslangicZamani), tiles) }
        save(f)
    }

    /** Ilk (sayma) geciste karo cekilmez; ikinci geciste ayni [tiles] oturumu kullanilir. */
    private fun tilesFor(k: PdfKit, tiles: MapTiles): MapTiles? = if (k.isDryRun) null else tiles

    private fun drawRoutePages(
        k: PdfKit,
        trips: List<Trip>,
        pts: Map<Long, List<LocationPoint>>,
        s: AppSettings,
        range: String,
        tiles: MapTiles,
    ) {
        if (trips.isEmpty()) {
            k.newPage()
            header(k, "Güzergah Haritası", range, s)
            k.row("Bu dönemde tamamlanan sefer yok.", "")
            return
        }
        trips.forEachIndexed { i, t ->
            k.newPage()
            header(k, "Güzergah Haritası", range, s)
            k.y += 6f
            val title = "Sefer ${i + 1} / ${trips.size} · ${TrFormat.dayShort(WorkDay.dateOf(t.baslangicZamani, s.gunBaslangicSaati))} · ${t.hedefAdi}"
            k.canvas.drawText(k.ellipsize(title, k.h2, k.contentWidth), k.m, k.y + 10f, k.h2)
            k.y += 20f
            val box = RectF(k.m, k.y, k.w - k.m, k.y + ROUTE_MAP_H)
            try {
                drawRoute(k, box, t, pts[t.id].orEmpty(), tilesFor(k, tiles))
            } catch (e: Exception) {
                AppLog.w("Report", "Rota cizilemedi", e)
            }
            k.y = box.bottom + 6f
            phaseLegend(k)
            val items = buildList {
                add("Çıkış" to TrFormat.dateTime(t.baslangicZamani))
                add("Limana varış" to (t.varisZamani?.let { TrFormat.time(it) } ?: "—"))
                add("Limandan çıkış" to (t.limanCikisZamani?.let { TrFormat.time(it) } ?: "—"))
                add("Sefer bitişi" to (t.bitisZamani?.let { TrFormat.time(it) } ?: "—"))
                add("Yol süresi (gidiş)" to TrFormat.duration(t.yolSuresiMs))
                add("Limanda bekleme" to TrFormat.duration(t.beklemeMs))
                add("Gidiş / dönüş" to "${TrFormat.km(t.gidisMesafeM)} / ${TrFormat.km(t.donusMesafeM)}")
                add("Toplam mesafe" to TrFormat.km(t.totalDistanceM))
                add("Ücret" to if (t.counted) "${Money.format(t.ucretKurus ?: 0)} (${t.donemSirasi ?: "-"}. sefer)" else "dahil değil")
                t.konteynerNo?.let { add("Konteyner no" to it) }
                if (t.kesintiSayisi > 0) add("GPS/servis kesintisi" to "${t.kesintiSayisi} kez")
            }
            gridRows(k, items)
            t.hedefAciklama?.let { k.row("Açıklama", k.ellipsize(it, k.bodyBold, k.contentWidth - 80f)) }
            t.notMetni?.let { k.row("Not", k.ellipsize(it, k.bodyBold, k.contentWidth - 80f)) }
        }
    }

    /** Iki sutunlu etiket/deger satirlari (harita sayfasinda yer kazanmak icin). */
    private fun gridRows(k: PdfKit, items: List<Pair<String, String>>) {
        val colW = (k.contentWidth - 20f) / 2
        items.chunked(2).forEach { pair ->
            k.ensure(16f)
            k.y += 13f
            pair.forEachIndexed { col, (label, value) ->
                val x0 = k.m + col * (colW + 20f)
                k.canvas.drawText(label, x0, k.y, k.body)
                val vw = colW - k.body.measureText(label) - 10f
                k.textRight(k.ellipsize(value, k.bodyBold, vw), x0 + colW, k.y, k.bodyBold)
            }
            k.y += 3f
            k.canvas.drawLine(k.m, k.y, k.w - k.m, k.y, k.line)
        }
    }

    /** Harita altinda renk aciklamasi (cizgi ornekleriyle). */
    private fun phaseLegend(k: PdfKit) {
        val cv = k.canvas
        val base = k.y + 9f
        var x = k.m
        val items = listOf(
            COLOR_GIDIS to "Gidiş",
            COLOR_LIMAN to "Liman içi",
            COLOR_DONUS to "Dönüş",
            COLOR_GAP to "GPS kesintisi",
        )
        for ((color, label) in items) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                strokeWidth = if (color == COLOR_GAP) 1.6f else 3.4f
                strokeCap = Paint.Cap.ROUND
                if (color == COLOR_GAP) pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
            }
            cv.drawLine(x, base - 3f, x + 18f, base - 3f, p)
            x += 22f
            cv.drawText(label, x, base, k.small)
            x += k.small.measureText(label) + 12f
        }
        val src = "GPS kaydından çizildi"
        k.textRight(k.ellipsize(src, k.small, k.w - k.m - x), k.w - k.m, base, k.small)
        k.y += 14f
    }

    private fun phaseColor(p: TripPhase): Int = when (p) {
        TripPhase.GIDIS -> COLOR_GIDIS
        TripPhase.LIMAN -> COLOR_LIMAN
        TripPhase.DONUS -> COLOR_DONUS
    }

    private fun isGap(a: LocationPoint, b: LocationPoint) = b.zaman - a.zaman > GAP_MS

    private class Seg(val ax: Float, val ay: Float, val bx: Float, val by: Float, val color: Int, val gap: Boolean)

    /** Seyreltilmis cizim parcalari: >= 15 m hareket; faz degisimi ve GPS kesintisi sinirlari korunur. */
    private fun segments(frame: MapFrame, points: List<LocationPoint>, colorOf: (LocationPoint) -> Int, minDistM: Double): List<Seg> {
        if (points.size < 2) return emptyList()
        val keep = TrackThinner.keepIndices(points, minDistM, { it.lat }, { it.lng }) { a, b -> a.faz != b.faz || isGap(a, b) }
        return keep.zipWithNext().map { (ia, ib) ->
            val a = points[ia]
            val b = points[ib]
            Seg(frame.x(a.lng), frame.y(a.lat), frame.x(b.lng), frame.y(b.lat), colorOf(b), ib == ia + 1 && isGap(a, b))
        }
    }

    /** Beyaz kenarli kalin cizgi + kesik gri GPS kesintileri + yon oklari. */
    private fun drawTrack(cv: Canvas, segs: List<Seg>, width: Float = 3.6f, gapColor: Int = COLOR_GAP, arrows: Int = -1) {
        if (segs.isEmpty()) return
        val casing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0xFFFFFFFF.toInt()
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        for (sg in segs) {
            casing.strokeWidth = if (sg.gap) 3.4f else width + 2.8f
            cv.drawLine(sg.ax, sg.ay, sg.bx, sg.by, casing)
        }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        // Ayni renkteki ardisik parcalar tek Path (duzgun birlesim).
        var path: Path? = null
        var pathColor = 0
        fun flush() {
            path?.let {
                line.color = pathColor
                cv.drawPath(it, line)
            }
            path = null
        }
        for (sg in segs) {
            if (sg.gap) {
                flush()
                continue
            }
            val p = path
            if (p == null || pathColor != sg.color) {
                flush()
                pathColor = sg.color
                path = Path().apply {
                    moveTo(sg.ax, sg.ay)
                    lineTo(sg.bx, sg.by)
                }
            } else {
                p.lineTo(sg.bx, sg.by)
            }
        }
        flush()
        val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            color = gapColor
            pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
        }
        for (sg in segs) if (sg.gap) cv.drawLine(sg.ax, sg.ay, sg.bx, sg.by, dashed)

        // Yon oklari: cizgi boyunca esit aralikli.
        val solid = segs.filter { !it.gap }
        val lens = solid.map { hypot(it.bx - it.ax, it.by - it.ay) }
        val total = lens.sum()
        if (total < 60f) return
        val n = if (arrows >= 0) arrows else (total / 110f).toInt().coerceIn(2, 8)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.1f
            strokeJoin = Paint.Join.ROUND
        }
        var idx = 0
        var acc = 0f
        for (j in 0 until n) {
            val target = total * (j + 0.5f) / n
            while (idx < solid.size - 1 && acc + lens[idx] < target) {
                acc += lens[idx]
                idx++
            }
            val sg = solid[idx]
            val len = lens[idx]
            if (len < 0.5f) continue
            val f = ((target - acc) / len).coerceIn(0f, 1f)
            val cx = sg.ax + (sg.bx - sg.ax) * f
            val cy = sg.ay + (sg.by - sg.ay) * f
            val ux = (sg.bx - sg.ax) / len
            val uy = (sg.by - sg.ay) / len
            val tri = Path().apply {
                moveTo(cx + ux * 5f, cy + uy * 5f)
                lineTo(cx - ux * 3.5f - uy * 3.8f, cy - uy * 3.5f + ux * 3.8f)
                lineTo(cx - ux * 3.5f + uy * 3.8f, cy - uy * 3.5f - ux * 3.8f)
                close()
            }
            edge.color = sg.color
            cv.drawPath(tri, fill)
            cv.drawPath(tri, edge)
        }
    }

    private fun drawRoute(k: PdfKit, box: RectF, t: Trip, points: List<LocationPoint>, tiles: MapTiles?) {
        val cv = k.canvas
        val lats = buildList {
            points.forEach { add(it.lat) }
            t.baslangicLat?.let { if (t.baslangicLng != null) add(it) }
            t.varisLat?.let { if (t.varisLng != null) add(it) }
            t.bitisLat?.let { if (t.bitisLng != null) add(it) }
        }
        val lngs = buildList {
            points.forEach { add(it.lng) }
            t.baslangicLng?.let { if (t.baslangicLat != null) add(it) }
            t.varisLng?.let { if (t.varisLat != null) add(it) }
            t.bitisLng?.let { if (t.bitisLat != null) add(it) }
        }
        val frame = MapFrame.fit(box, lats, lngs)
        if (frame == null) {
            k.box(box.left, box.top, box.width(), box.height(), 0xFFEEF1F5.toInt())
            val msg = "Bu sefer için konum kaydı yok"
            cv.drawText(msg, box.centerX() - k.body.measureText(msg) / 2, box.centerY(), k.body)
            return
        }
        val mapOk = frame.drawBase(cv, tiles)
        cv.save()
        cv.clipRect(box)
        drawTrack(cv, segments(frame, points, { phaseColor(it.faz) }, THIN_M))

        fun marker(lat: Double?, lng: Double?, color: Int, letter: String, label: String, below: Boolean) {
            if (lat == null || lng == null) return
            val x = frame.x(lng)
            val y = frame.y(lat)
            cv.drawCircle(x, y, 9f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt() })
            cv.drawCircle(x, y, 7.6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
            val tp = PdfKit.paint(8f, bold = true, color = 0xFFFFFFFF.toInt())
            cv.drawText(letter, x - tp.measureText(letter) / 2, y + 3f, tp)
            frame.label(cv, label, x, y, below)
        }
        val first = points.firstOrNull()
        val last = points.lastOrNull()
        marker(t.baslangicLat ?: first?.lat, t.baslangicLng ?: first?.lng, COLOR_GIDIS, "Ç", "Çıkış ${TrFormat.time(t.baslangicZamani)}", false)
        marker(t.bitisLat ?: last?.lat, t.bitisLng ?: last?.lng, 0xFFD64545.toInt(), "B", "Bitiş ${TrFormat.time(t.bitisZamani)}", true)
        marker(t.varisLat, t.varisLng, COLOR_LIMAN, "L", "${t.hedefAdi} ${TrFormat.time(t.varisZamani)}", false)
        cv.restore()
        frame.drawDecorations(cv, mapOk, showNote = !k.isDryRun)
    }

    // ---------------- Haftalik guzergah ozeti ----------------

    private fun drawWeekOverview(
        k: PdfKit,
        trips: List<Trip>,
        pts: Map<Long, List<LocationPoint>>,
        s: AppSettings,
        range: String,
        tiles: MapTiles,
    ) {
        k.newPage()
        header(k, "Haftalık Güzergah Özeti", range, s)
        k.y += 4f
        val rows = (trips.size + 1) / 2
        val legendH = 30f + rows * 14f
        val mapH = (k.bottom - k.y - legendH).coerceIn(260f, OVERVIEW_MAP_H)
        val box = RectF(k.m, k.y, k.w - k.m, k.y + mapH)
        val cv = k.canvas
        val tripPts = trips.map { t -> pts[t.id].orEmpty() }
        val lats = buildList {
            trips.forEachIndexed { i, t ->
                tripPts[i].forEach { add(it.lat) }
                if (t.varisLat != null && t.varisLng != null) add(t.varisLat)
            }
        }
        val lngs = buildList {
            trips.forEachIndexed { i, t ->
                tripPts[i].forEach { add(it.lng) }
                if (t.varisLat != null && t.varisLng != null) add(t.varisLng)
            }
        }
        try {
            val frame = MapFrame.fit(box, lats, lngs)
            if (frame == null) {
                k.box(box.left, box.top, box.width(), box.height(), 0xFFEEF1F5.toInt())
                val msg = "Bu hafta için konum kaydı yok"
                cv.drawText(msg, box.centerX() - k.body.measureText(msg) / 2, box.centerY(), k.body)
            } else {
                val mapOk = frame.drawBase(cv, tilesFor(k, tiles))
                cv.save()
                cv.clipRect(box)
                trips.forEachIndexed { i, t ->
                    val color = TRIP_COLORS[i % TRIP_COLORS.size]
                    drawTrack(cv, segments(frame, tripPts[i], { color }, THIN_OVERVIEW_M), width = 3f, gapColor = color, arrows = 0)
                }
                // Liman noktalari
                for (t in trips) {
                    val la = t.varisLat ?: continue
                    val lo = t.varisLng ?: continue
                    val x = frame.x(lo)
                    val y = frame.y(la)
                    cv.drawCircle(x, y, 4.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
                    cv.drawCircle(x, y, 3.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_LIMAN })
                }
                // Numaralar: her seferin rotasi uzerinde farkli bir noktada (ust uste binmesin)
                trips.forEachIndexed { i, t ->
                    val p = tripPts[i]
                    val (la, lo) = when {
                        p.isNotEmpty() -> {
                            val f = 0.12 + 0.76 * (if (trips.size <= 1) 0.5 else i.toDouble() / (trips.size - 1))
                            val q = p[(f * (p.size - 1)).toInt().coerceIn(0, p.size - 1)]
                            q.lat to q.lng
                        }
                        t.varisLat != null && t.varisLng != null -> t.varisLat to t.varisLng
                        else -> return@forEachIndexed
                    }
                    val x = frame.x(lo)
                    val y = frame.y(la)
                    val color = TRIP_COLORS[i % TRIP_COLORS.size]
                    cv.drawCircle(x, y, 8.6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt() })
                    cv.drawCircle(x, y, 7.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
                    val num = "${i + 1}"
                    val tp = PdfKit.paint(if (num.length > 1) 7f else 8f, bold = true, color = 0xFFFFFFFF.toInt())
                    cv.drawText(num, x - tp.measureText(num) / 2, y + 3f, tp)
                }
                cv.restore()
                frame.drawDecorations(cv, mapOk, showNote = !k.isDryRun)
            }
        } catch (e: Exception) {
            AppLog.w("Report", "Haftalik ozet haritasi cizilemedi", e)
        }
        k.y = box.bottom + 6f
        val totalKm = trips.sumOf { it.totalDistanceM }
        k.canvas.drawText(
            k.ellipsize("Toplam ${trips.size} sefer · ${TrFormat.km(totalKm)} · Her renk bir sefer; numaralar rota üzerindedir. Ayrıntılar sonraki sayfalarda.", k.small, k.contentWidth),
            k.m, k.y + 8f, k.small,
        )
        k.y += 12f
        // Numarali aciklama (2 sutun)
        val colW = (k.contentWidth - 16f) / 2
        trips.chunked(2).forEachIndexed { r, pair ->
            k.ensure(14f)
            k.y += 11f
            pair.forEachIndexed { col, t ->
                val i = r * 2 + col
                val x0 = k.m + col * (colW + 16f)
                val color = TRIP_COLORS[i % TRIP_COLORS.size]
                val sw = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    strokeWidth = 3.4f
                    strokeCap = Paint.Cap.ROUND
                }
                k.canvas.drawLine(x0, k.y - 3f, x0 + 12f, k.y - 3f, sw)
                val d = WorkDay.dateOf(t.baslangicZamani, s.gunBaslangicSaati)
                val gun = TrFormat.GUNLER_KISA[d.dayOfWeek.value - 1]
                val gps = if (tripPts[i].isEmpty()) " · GPS yok" else ""
                val txt = "${i + 1} · $gun · ${t.hedefAdi} · ${TrFormat.time(t.baslangicZamani)}–${TrFormat.time(t.bitisZamani)} · ${TrFormat.km(t.totalDistanceM)}$gps"
                k.canvas.drawText(k.ellipsize(txt, k.body, colW - 18f), x0 + 17f, k.y, k.body)
            }
            k.y += 3f
        }
    }

    // ---------------- Aylik ----------------

    suspend fun monthly(monthStart: LocalDate): ReportFile = withContext(Dispatchers.IO) {
        val s = c.settings.get()
        val start = monthStart.withDayOfMonth(1)
        val sum = c.earnings.load(start, start.plusMonths(1), s.gunBaslangicSaati)
        val f = render("Aylik_Ozet_${start.year}-${start.monthValue.toString().padStart(2, '0')}.pdf") { k ->
            k.newPage()
            header(k, "Aylık Özet ve Kazanç", TrFormat.monthYear(start), s)
            // Ozet kutulari 2 x 4
            val cells = listOf(
                "Toplam sefer" to "${sum.trips.size}",
                "Toplam km" to TrFormat.km(sum.totalDistanceM),
                "Limanda bekleme" to TrFormat.duration(sum.totalWaitMs),
                "Bu ay kazanç" to Money.format(sum.earned),
                "Devreden alacak" to Money.format(sum.carriedOver),
                "Bu ay alınan" to Money.format(sum.received),
                "Kalan alacak" to Money.format(sum.remaining),
                "Sefer başı ort." to if (sum.trips.isEmpty()) "—" else Money.format(sum.earned / sum.trips.size),
            )
            val cw = (k.contentWidth - 3 * 8f) / 4
            for (r in 0 until 2) {
                for (col in 0 until 4) {
                    val (label, value) = cells[r * 4 + col]
                    val x = k.m + col * (cw + 8f)
                    k.box(x, k.y, cw, 42f)
                    k.canvas.drawText(label, x + 8, k.y + 15f, k.small)
                    k.canvas.drawText(k.ellipsize(value, k.h2, cw - 12), x + 8, k.y + 33f, k.h2)
                }
                k.y += 50f
            }
            // Gunluk cubuk grafik
            k.heading("Günlük kazanç")
            val chartH = 110f
            k.ensure(chartH + 20f)
            val top = k.y
            val maxV = max(sum.daily.maxOfOrNull { it.second } ?: 0L, 1L)
            val n = sum.daily.size
            val bw = k.contentWidth / n
            val bar = Paint().apply { color = 0xFFE5A000.toInt() }
            sum.daily.forEachIndexed { i, (d, v) ->
                val bh = (v.toFloat() / maxV) * (chartH - 16f)
                val x = k.m + i * bw
                if (v > 0) k.canvas.drawRect(x + bw * 0.15f, top + chartH - bh, x + bw * 0.85f, top + chartH, bar)
                if (d.dayOfMonth == 1 || d.dayOfMonth % 5 == 0) k.canvas.drawText("${d.dayOfMonth}", x + bw * 0.2f, top + chartH + 10f, k.small)
            }
            k.canvas.drawLine(k.m, top + chartH, k.w - k.m, top + chartH, k.line)
            k.canvas.drawText("En yüksek: ${Money.format(maxV)}", k.m, top + 8f, k.small)
            k.y = top + chartH + 16f

            // Gunluk tablo
            k.heading("Günlük döküm")
            val cols = listOf(
                PdfKit.Col("Tarih", 110f),
                PdfKit.Col("Sefer", 60f, right = true),
                PdfKit.Col("Km", 100f, right = true),
                PdfKit.Col("Bekleme", 120f, right = true),
                PdfKit.Col("Ücret", 141f, right = true),
            )
            k.tableHeader(cols)
            val s2 = s.gunBaslangicSaati
            val byDay = sum.trips.groupBy { WorkDay.dateOf(it.baslangicZamani, s2) }
            var zebra = false
            for ((d, list) in byDay.toSortedMap()) {
                k.tableRow(
                    cols,
                    listOf(
                        TrFormat.dayShort(d),
                        "${list.size}",
                        TrFormat.km(list.sumOf { it.totalDistanceM }),
                        TrFormat.duration(list.sumOf { it.beklemeMs ?: 0L }),
                        Money.format(list.sumOf { it.ucretKurus ?: 0L }),
                    ),
                    zebra,
                )
                zebra = !zebra
            }
            if (byDay.isEmpty()) k.tableRow(cols, listOf("Bu ay sefer yok", "", "", "", ""), false)

            // Liman dagilimi
            k.heading("Liman dağılımı (sadece gidilenler)")
            val pc = listOf(
                PdfKit.Col("Liman", 230f),
                PdfKit.Col("Sefer", 80f, right = true),
                PdfKit.Col("Ort. bekleme", 110f, right = true),
                PdfKit.Col("Ort. yol", 111f, right = true),
            )
            k.tableHeader(pc)
            val byPort = sum.trips.groupBy { it.hedefAdi }.toList().sortedByDescending { it.second.size }
            byPort.forEachIndexed { i, (port, list) ->
                val waits = list.mapNotNull { it.beklemeMs }
                val roads = list.mapNotNull { it.yolSuresiMs }
                k.tableRow(
                    pc,
                    listOf(
                        port, "${list.size}",
                        if (waits.isEmpty()) "—" else TrFormat.duration(waits.average().toLong()),
                        if (roads.isEmpty()) "—" else TrFormat.duration(roads.average().toLong()),
                    ),
                    i % 2 == 1,
                )
            }
            if (byPort.isEmpty()) k.tableRow(pc, listOf("—", "", "", ""), false)
            accountBlock(k, sum, "ay")
            k.signatureLines("Sürücü imza", "Firma onayı")
        }
        save(f)
    }

    // ---------------- Paylas / yazdir ----------------

    fun share(activityCtx: Context, file: File, whatsapp: Boolean) {
        val uri = FileProvider.getUriForFile(activityCtx, "${activityCtx.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension.replace('_', ' '))
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (whatsapp) {
            for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
                try {
                    activityCtx.startActivity(Intent(send).setPackage(pkg))
                    return
                } catch (_: ActivityNotFoundException) {
                }
            }
        }
        activityCtx.startActivity(Intent.createChooser(send, "Paylaş").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    fun shareFile(activityCtx: Context, file: File, mime: String) {
        val uri = FileProvider.getUriForFile(activityCtx, "${activityCtx.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        activityCtx.startActivity(Intent.createChooser(send, "Paylaş").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    /** Sistem yazdirma ekrani (Activity context gerekir). */
    fun print(activityCtx: Context, file: File) {
        val pm = activityCtx.getSystemService(Context.PRINT_SERVICE) as PrintManager
        pm.print(
            file.nameWithoutExtension,
            PdfFileAdapter(file),
            PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build(),
        )
    }
}

private class PdfFileAdapter(private val file: File) : PrintDocumentAdapter() {
    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes?,
        cancellationSignal: CancellationSignal?,
        callback: PrintDocumentAdapter.LayoutResultCallback?,
        extras: Bundle?,
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback?.onLayoutCancelled()
            return
        }
        val info = PrintDocumentInfo.Builder(file.name)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .build()
        callback?.onLayoutFinished(info, true)
    }

    override fun onWrite(
        pages: Array<out PageRange>?,
        destination: ParcelFileDescriptor?,
        cancellationSignal: CancellationSignal?,
        callback: PrintDocumentAdapter.WriteResultCallback?,
    ) {
        try {
            FileInputStream(file).use { input ->
                FileOutputStream(destination!!.fileDescriptor).use { out -> input.copyTo(out) }
            }
            callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (e: Exception) {
            callback?.onWriteFailed(e.message)
        }
    }
}
