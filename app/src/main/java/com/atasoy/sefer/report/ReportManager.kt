package com.atasoy.sefer.report

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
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
import com.atasoy.sefer.domain.TripStatus
import com.atasoy.sefer.domain.WorkDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.LocalDate
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

data class ReportFile(val file: File, val savedPath: String?)

/** Haftalik sefer raporu, guzergah PDF'i ve aylik ozet. android.graphics.pdf.PdfDocument ile, ek kutuphane yok. */
class ReportManager(private val ctx: Context, private val c: AppContainer) {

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

    suspend fun weekly(weekStart: LocalDate): ReportFile = withContext(Dispatchers.IO) {
        val s = c.settings.get()
        val sum = c.earnings.load(weekStart, weekStart.plusDays(7), s.gunBaslangicSaati)
        val trips = sum.allTrips.filter { it.durum == TripStatus.TAMAMLANDI }.sortedBy { it.baslangicZamani }
        val name = "Haftalik_Sefer_Raporu_${weekStart}.pdf"
        val f = render(name) { k ->
            k.newPage()
            header(k, "Haftalık Sefer Raporu", TrFormat.weekRange(weekStart), s)
            val ports = sum.portCounts.map { it.first }
            k.canvas.drawText(k.ellipsize("Gidilen limanlar: ${if (ports.isEmpty()) "—" else ports.joinToString(", ")}", k.body, k.contentWidth), k.m, k.y + 10f, k.body)
            k.y += 18f
            val cols = listOf(
                PdfKit.Col("#", 22f),
                PdfKit.Col("Tarih", 62f),
                PdfKit.Col("Liman", 140f),
                PdfKit.Col("Çıkış", 50f),
                PdfKit.Col("Varış", 50f),
                PdfKit.Col("Bekleme", 70f),
                PdfKit.Col("Km", 50f, right = true),
                PdfKit.Col("Ücret", 87f, right = true),
            )
            k.tableHeader(cols)
            if (trips.isEmpty()) {
                k.tableRow(cols, listOf("", "", "Bu hafta tamamlanan sefer yok", "", "", "", "", ""), false)
            }
            trips.forEachIndexed { i, t ->
                val d = WorkDay.dateOf(t.baslangicZamani, s.gunBaslangicSaati)
                k.tableRow(
                    cols,
                    listOf(
                        "${i + 1}",
                        TrFormat.dayShort(d),
                        t.hedefAdi,
                        TrFormat.time(t.baslangicZamani),
                        TrFormat.time(t.varisZamani),
                        TrFormat.duration(t.beklemeMs),
                        TrFormat.km(t.totalDistanceM).removeSuffix(" km"),
                        if (t.counted) Money.format(t.ucretKurus ?: 0) else "dahil değil",
                    ),
                    zebra = i % 2 == 1,
                )
            }
            k.tableRow(
                cols,
                listOf("", "", "Toplam · ${trips.size} sefer", "", "", TrFormat.duration(sum.totalWaitMs), TrFormat.km(sum.totalDistanceM).removeSuffix(" km"), Money.format(sum.earned)),
                zebra = false,
                bold = true,
            )
            k.heading("Liman özeti")
            if (sum.portCounts.isEmpty()) k.row("—", "")
            for ((port, n) in sum.portCounts) k.row(port, "$n sefer")
            accountBlock(k, sum, "hafta")
            k.signatureLines("Sürücü imza", "Firma onayı")
        }
        save(f)
    }

    // ---------------- Guzergah ----------------

    suspend fun route(weekStart: LocalDate): ReportFile = withContext(Dispatchers.IO) {
        val s = c.settings.get()
        val sum = c.earnings.load(weekStart, weekStart.plusDays(7), s.gunBaslangicSaati)
        val trips = sum.allTrips.filter { it.durum == TripStatus.TAMAMLANDI }.sortedBy { it.baslangicZamani }
        val pts = trips.associate { it.id to c.db.locationDao().getValid(it.id) }
        val f = render("Guzergah_${weekStart}.pdf") { k -> drawRoutePages(k, trips, pts, s, TrFormat.weekRange(weekStart)) }
        save(f)
    }

    suspend fun routeSingle(tripId: Long): ReportFile = withContext(Dispatchers.IO) {
        val s = c.settings.get()
        val t = c.trips.get(tripId) ?: throw IllegalStateException("Sefer bulunamadı")
        val pts = mapOf(t.id to c.db.locationDao().getValid(t.id))
        val f = render("Guzergah_sefer_${t.id}.pdf") { k -> drawRoutePages(k, listOf(t), pts, s, TrFormat.date(t.baslangicZamani)) }
        save(f)
    }

    private fun drawRoutePages(k: PdfKit, trips: List<Trip>, pts: Map<Long, List<LocationPoint>>, s: AppSettings, range: String) {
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
            k.canvas.drawText("Sefer ${i + 1} / ${trips.size} · ${TrFormat.dayShort(WorkDay.dateOf(t.baslangicZamani, s.gunBaslangicSaati))} · ${t.hedefAdi}", k.m, k.y + 10f, k.h2)
            k.y += 20f
            val box = RectF(k.m, k.y, k.w - k.m, k.y + 400f)
            drawRoute(k, box, t, pts[t.id].orEmpty())
            k.y = box.bottom + 8f
            k.canvas.drawText("Yeşil: gidiş · Mavi: liman içi · Turuncu: dönüş · Gri kesik: GPS kesintisi. Rota telefonun GPS kaydından çizilmiştir.", k.m, k.y + 8f, k.small)
            k.y += 16f
            k.row("Çıkış", TrFormat.dateTime(t.baslangicZamani))
            k.row("Limana varış", t.varisZamani?.let { TrFormat.time(it) } ?: "—")
            k.row("Limandan çıkış", t.limanCikisZamani?.let { TrFormat.time(it) } ?: "—")
            k.row("Sefer bitişi", t.bitisZamani?.let { TrFormat.time(it) } ?: "—")
            k.row("Yol süresi (gidiş)", TrFormat.duration(t.yolSuresiMs))
            k.row("Limanda bekleme", TrFormat.duration(t.beklemeMs))
            k.row("Mesafe", "Gidiş ${TrFormat.km(t.gidisMesafeM)} · Dönüş ${TrFormat.km(t.donusMesafeM)} · Toplam ${TrFormat.km(t.totalDistanceM)}")
            k.row("Ücret", if (t.counted) "${Money.format(t.ucretKurus ?: 0)} (${t.donemSirasi ?: "-"}. sefer)" else "dahil değil")
            t.konteynerNo?.let { k.row("Konteyner no", it) }
            t.hedefAciklama?.let { k.row("Açıklama", it) }
            t.notMetni?.let { k.row("Not", it) }
            if (t.kesintiSayisi > 0) k.row("GPS/servis kesintisi", "${t.kesintiSayisi} kez")
        }
    }

    private fun drawRoute(k: PdfKit, box: RectF, t: Trip, points: List<LocationPoint>) {
        val cv = k.canvas
        k.box(box.left, box.top, box.width(), box.height(), 0xFFEEF1F5.toInt())
        val coords = buildList {
            points.forEach { add(it.lat to it.lng) }
            if (t.baslangicLat != null && t.baslangicLng != null) add(t.baslangicLat to t.baslangicLng)
            if (t.varisLat != null && t.varisLng != null) add(t.varisLat to t.varisLng)
            if (t.bitisLat != null && t.bitisLng != null) add(t.bitisLat to t.bitisLng)
        }
        if (coords.isEmpty()) {
            val msg = "Bu sefer için konum kaydı yok"
            cv.drawText(msg, box.centerX() - k.body.measureText(msg) / 2, box.centerY(), k.body)
            return
        }
        val minLat = coords.minOf { it.first }
        val maxLat = coords.maxOf { it.first }
        val minLng = coords.minOf { it.second }
        val maxLng = coords.maxOf { it.second }
        val lat0 = (minLat + maxLat) / 2
        val kx = cos(Math.toRadians(lat0))
        // Esdikdortgen projeksiyon: x = lng*cos(lat0), y = -lat
        val spanX = max((maxLng - minLng) * kx, 1e-4)
        val spanY = max(maxLat - minLat, 1e-4)
        val pad = 24f
        val scale = min((box.width() - 2 * pad) / spanX, (box.height() - 2 * pad) / spanY)
        val offX = box.left + (box.width() - spanX * scale).toFloat() / 2
        val offY = box.top + (box.height() - spanY * scale).toFloat() / 2
        fun px(lng: Double) = (offX + (lng - minLng) * kx * scale).toFloat()
        fun py(lat: Double) = (offY + (maxLat - lat) * scale).toFloat()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.6f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val gapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = 0xFF9AA7B8.toInt()
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(4f, 4f), 0f)
        }
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val gap = b.zaman - a.zaman > 5 * 60_000
            val p = if (gap) {
                gapPaint
            } else {
                paint.apply {
                    color = when (b.faz) {
                        TripPhase.GIDIS -> 0xFF1FA971.toInt()
                        TripPhase.LIMAN -> 0xFF2F7FD8.toInt()
                        TripPhase.DONUS -> 0xFFE08A00.toInt()
                    }
                }
            }
            cv.drawLine(px(a.lng), py(a.lat), px(b.lng), py(b.lat), p)
        }
        fun marker(lat: Double?, lng: Double?, color: Int, letter: String, label: String) {
            if (lat == null || lng == null) return
            val x = px(lng)
            val y = py(lat)
            val f = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
            cv.drawCircle(x, y, 8f, f)
            val tp = PdfKit.paint(8f, bold = true, color = 0xFFFFFFFF.toInt())
            cv.drawText(letter, x - tp.measureText(letter) / 2, y + 3f, tp)
            val lp = PdfKit.paint(8.5f, bold = true)
            val lx = min(x + 11f, box.right - lp.measureText(label) - 4f)
            cv.drawText(label, lx, y - 9f, lp)
        }
        val first = points.firstOrNull()
        val last = points.lastOrNull()
        marker(t.baslangicLat ?: first?.lat, t.baslangicLng ?: first?.lng, 0xFF1FA971.toInt(), "Ç", "Çıkış ${TrFormat.time(t.baslangicZamani)}")
        marker(t.varisLat, t.varisLng, 0xFF2F7FD8.toInt(), "L", "${t.hedefAdi} ${TrFormat.time(t.varisZamani)}")
        marker(t.bitisLat ?: last?.lat, t.bitisLng ?: last?.lng, 0xFFD64545.toInt(), "B", "Bitiş ${TrFormat.time(t.bitisZamani)}")

        // Olcek cubugu
        val metersPerPx = 111_320.0 / scale
        val target = metersPerPx * 100
        val nice = listOf(100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10_000.0, 20_000.0, 50_000.0).firstOrNull { it >= target * 0.6 } ?: 50_000.0
        val barPx = (nice / metersPerPx).toFloat().coerceAtMost(box.width() / 2)
        val sy = box.bottom - 12f
        val sp = Paint().apply {
            color = 0xFF111418.toInt()
            strokeWidth = 1.5f
        }
        cv.drawLine(box.left + 12f, sy, box.left + 12f + barPx, sy, sp)
        cv.drawLine(box.left + 12f, sy - 4, box.left + 12f, sy + 2, sp)
        cv.drawLine(box.left + 12f + barPx, sy - 4, box.left + 12f + barPx, sy + 2, sp)
        val lbl = if (nice >= 1000) "${(nice / 1000).toInt()} km" else "${nice.toInt()} m"
        cv.drawText(lbl, box.left + 16f + barPx, sy + 3f, k.small)
        // Kuzey oku
        val nx = box.right - 18f
        val ny = box.top + 14f
        val path = Path().apply {
            moveTo(nx, ny)
            lineTo(nx - 5f, ny + 12f)
            lineTo(nx + 5f, ny + 12f)
            close()
        }
        cv.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111418.toInt() })
        cv.drawText("K", nx - 3f, ny + 23f, k.small)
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
