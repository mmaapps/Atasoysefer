package com.atasoy.sefer.report

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.atasoy.sefer.core.Money
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.AppSettings
import com.atasoy.sefer.data.PeriodSummary
import com.atasoy.sefer.domain.Delta
import com.atasoy.sefer.domain.Insights
import com.atasoy.sefer.domain.Trend
import kotlin.math.max

/**
 * 1.2.0 "premium" PDF stili (haftalik + aylik rapor). Yazdirilabilir: acik zemin, koyu metin, renkler gri
 * tonlarda da ayirt edilir. A4 (595 x 842 pt), sayfa tasmasi her yardimcida [PdfKit.ensure] / [PdfTable] ile.
 * Guzergah PDF'leri eski basligi ([ReportManager] icindeki header) kullanmaya devam eder.
 */
object PdfColors {
    val INK = 0xFF111418.toInt()
    val MUTED = 0xFF5A6472.toInt()
    val LINE = 0xFFD5D9E0.toInt()
    val CARD_BORDER = 0xFFD3D9E1.toInt()
    val BAND = 0xFF263142.toInt()
    val BAND_TEXT = 0xFFFFFFFF.toInt()
    val SECTION_BG = 0xFFF1F4F8.toInt()
    val DAY_BG = 0xFFEAEFF5.toInt()
    val ZEBRA = 0xFFF8FAFC.toInt()
    val TRACK = 0xFFEDF0F4.toInt()
    val AMBER = 0xFFE5A000.toInt()
    val AMBER_DARK = 0xFF8A5A00.toInt()
    val AMBER_SOFT = 0xFFFFF4DA.toInt()
    val GREEN = 0xFF1E8E5A.toInt()
    val RED = 0xFFC62828.toInt()
    val BLUE = 0xFF2F6FC0.toInt()
    val WHITE = 0xFFFFFFFF.toInt()
}

/** Ozet karti: etiket, buyuk deger, istege bagli alt satir. [highlight] = amber zeminli (ör. kalan alacak). */
data class PdfStat(
    val label: String,
    val value: String,
    val sub: String? = null,
    val accent: Int = PdfColors.AMBER,
    val highlight: Boolean = false,
)

/** Karsilastirma hucresi: [value] bu donem, [text] fark metni (TrFormat.delta). */
data class PdfCompare(val label: String, val value: String, val delta: Delta, val text: String)

/** Yatay cubuk satiri: [fraction] 0..1 (en buyuge gore), sagda [right] metni. */
data class PdfBar(val label: String, val fraction: Float, val right: String, val color: Int = PdfColors.AMBER)

private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

private fun PdfKit.fillRect(l: Float, t: Float, r: Float, b: Float, color: Int, radius: Float = 0f) {
    solid.color = color
    if (radius > 0f) canvas.drawRoundRect(RectF(l, t, r, b), radius, radius, solid) else canvas.drawRect(l, t, r, b, solid)
}

private fun PdfKit.strokeRect(l: Float, t: Float, r: Float, b: Float, color: Int, width: Float = 0.8f, radius: Float = 6f) {
    stroke.color = color
    stroke.strokeWidth = width
    canvas.drawRoundRect(RectF(l, t, r, b), radius, radius, stroke)
}

private fun PdfKit.hLine(x0: Float, x1: Float, yy: Float, color: Int, width: Float) {
    solid.color = color
    canvas.drawRect(x0, yy - width / 2, x1, yy + width / 2, solid)
}

/** Kucuk yon ucgeni (yukari / asagi) ya da esitlik cizgisi; [cx],[cy] merkez. */
fun PdfKit.trendMark(cx: Float, cy: Float, trend: Trend, size: Float = 4.2f) {
    when (trend) {
        Trend.SAME -> hLine(cx - size, cx + size, cy, PdfColors.MUTED, 1.4f)
        Trend.UP, Trend.DOWN -> {
            solid.color = if (trend == Trend.UP) PdfColors.GREEN else PdfColors.RED
            val d = if (trend == Trend.UP) -1f else 1f
            val p = Path().apply {
                moveTo(cx, cy + d * size)
                lineTo(cx - size, cy - d * size * 0.7f)
                lineTo(cx + size, cy - d * size * 0.7f)
                close()
            }
            canvas.drawPath(p, solid)
        }
    }
}

/**
 * Ilk sayfa marka basligi: solda logo + "Atasoy Sefer" + web adresi, sagda rapor basligi ve donem,
 * altinda amber cizgi ve surucu / plaka / firma seridi. ~80 pt.
 */
fun PdfKit.brandHeader(title: String, subtitle: String, s: AppSettings) {
    ensure(84f)
    val top = y
    val logoSize = 36f
    drawLogo(m, top, logoSize)
    val tx = if (logo != null) m + logoSize + 9f else m
    canvas.drawText("Atasoy Sefer", tx, top + 16f, PdfKit.paint(14f, bold = true))
    canvas.drawText(PdfKit.WEBSITE, tx, top + 29f, PdfKit.paint(8.5f, bold = true, color = PdfColors.AMBER_DARK))
    val tp = PdfKit.paint(17f, bold = true)
    textRight(ellipsize(title, tp, contentWidth * 0.58f), w - m, top + 16f, tp)
    val sp = PdfKit.paint(10f, color = PdfColors.MUTED)
    textRight(ellipsize(subtitle, sp, contentWidth * 0.58f), w - m, top + 30f, sp)
    y = top + logoSize + 6f
    hLine(m, w - m, y, PdfColors.AMBER, 2f)
    y += 6f
    val info = listOfNotNull(
        "Sürücü: ${s.surucuAdi.ifBlank { "—" }}",
        "Plaka: ${s.plaka.ifBlank { "—" }}",
        s.firmaAdi.takeIf { it.isNotBlank() }?.let { "Firma: $it" },
    ).joinToString("   ·   ")
    fillRect(m, y, w - m, y + 20f, PdfColors.SECTION_BG, 5f)
    val ip = PdfKit.paint(9f, bold = true)
    canvas.drawText(ellipsize(info, ip, contentWidth - 16f), m + 8f, y + 13.5f, ip)
    y += 28f
}

/** Devam sayfalarinda kucuk marka basligi (logo + Atasoy Sefer, sagda rapor adi). ~28 pt. */
fun PdfKit.continuationHeader(title: String, subtitle: String) {
    val top = y
    drawLogo(m, top, 16f)
    val tx = if (logo != null) m + 21f else m
    canvas.drawText("Atasoy Sefer", tx, top + 12f, PdfKit.paint(10f, bold = true))
    val sp = PdfKit.paint(8.5f, color = PdfColors.MUTED)
    textRight(ellipsize("$title · $subtitle (devam)", sp, contentWidth * 0.65f), w - m, top + 12f, sp)
    y = top + 19f
    hLine(m, w - m, y, PdfColors.AMBER, 1.2f)
    y += 9f
}

/**
 * Bolum basligi bandi: acik gri serit + solda amber cubuk, sagda istege bagli ozet.
 * [keep] = bandin altina gelecek icerigin en az yuksekligi (sayfa sonunda yalniz baslik kalmasin).
 */
fun PdfKit.sectionBand(title: String, right: String? = null, keep: Float = 40f) {
    ensure(32f + keep)
    y += 8f
    fillRect(m, y, w - m, y + 20f, PdfColors.SECTION_BG, 4f)
    fillRect(m, y, m + 3.5f, y + 20f, PdfColors.AMBER)
    val tp = PdfKit.paint(10.5f, bold = true)
    canvas.drawText(title, m + 10f, y + 14f, tp)
    if (right != null) {
        val avail = contentWidth - tp.measureText(title) - 30f
        textRight(ellipsize(right, small, avail), w - m - 8f, y + 14f, small)
    }
    y += 26f
}

/** Yan yana ozet kartlari (satir basina [perRow]); gerekirse birden cok satir. */
fun PdfKit.statCards(stats: List<PdfStat>, perRow: Int = 4, height: Float = 52f) {
    val gap = 8f
    val cw = (contentWidth - (perRow - 1) * gap) / perRow
    val labelP = PdfKit.paint(8f, color = PdfColors.MUTED)
    val subP = PdfKit.paint(7.5f, color = PdfColors.MUTED)
    stats.chunked(perRow).forEach { row ->
        ensure(height + gap)
        row.forEachIndexed { i, st ->
            val l = m + i * (cw + gap)
            val r = l + cw
            val t = y
            val b = y + height
            fillRect(l, t, r, b, if (st.highlight) PdfColors.AMBER_SOFT else PdfColors.WHITE, 6f)
            strokeRect(l, t, r, b, if (st.highlight) PdfColors.AMBER else PdfColors.CARD_BORDER, if (st.highlight) 1.2f else 0.8f)
            fillRect(l + 1f, t + 8f, l + 4f, b - 8f, st.accent, 1.5f)
            canvas.drawText(ellipsize(st.label, labelP, cw - 16f), l + 10f, t + 14f, labelP)
            val vp = PdfKit.paint(if (height >= 48f) 14f else 12f, bold = true, color = if (st.highlight) PdfColors.AMBER_DARK else PdfColors.INK)
            canvas.drawText(ellipsize(st.value, vp, cw - 16f), l + 10f, t + if (height >= 48f) 32f else 27f, vp)
            st.sub?.let { canvas.drawText(ellipsize(it, subP, cw - 16f), l + 10f, b - 7f, subP) }
        }
        y += height + gap
    }
}

/** Uc hucreli karsilastirma karti (ör. sefer / km / kazanc): deger + yon ucgeni + fark metni. */
fun PdfKit.comparisonCards(items: List<PdfCompare>) {
    val height = 46f
    ensure(height + 8f)
    val gap = 8f
    val n = items.size.coerceAtLeast(1)
    val cw = (contentWidth - (n - 1) * gap) / n
    val labelP = PdfKit.paint(8f, color = PdfColors.MUTED)
    val vp = PdfKit.paint(12.5f, bold = true)
    items.forEachIndexed { i, (label, value, delta, text) ->
        val l = m + i * (cw + gap)
        fillRect(l, y, l + cw, y + height, PdfColors.WHITE, 6f)
        strokeRect(l, y, l + cw, y + height, PdfColors.CARD_BORDER)
        canvas.drawText(label, l + 10f, y + 14f, labelP)
        canvas.drawText(ellipsize(value, vp, cw - 20f), l + 10f, y + 30f, vp)
        trendMark(l + 14f, y + 38.5f, delta.trend, 3.6f)
        val color = when (delta.trend) {
            Trend.UP -> PdfColors.GREEN
            Trend.DOWN -> PdfColors.RED
            Trend.SAME -> PdfColors.MUTED
        }
        val dp = PdfKit.paint(8f, bold = true, color = color)
        canvas.drawText(ellipsize(text, dp, cw - 30f), l + 22f, y + 41.5f, dp)
    }
    y += height + gap
}

/**
 * Dikey cubuk grafik: sol eksende 0 / yarim / ust sinir (TL), kilavuz cizgileri, amber cubuklar.
 * [labels] her cubugun altindaki metin (null = bos). [highlight] koyu amber cizilir.
 * [showValues] cubuk ustunde tutar (az cubuk icin).
 */
fun PdfKit.barChart(
    values: List<Long>,
    labels: List<String?>,
    chartH: Float = 120f,
    highlight: Set<Int> = emptySet(),
    showValues: Boolean = false,
) {
    ensure(chartH + 26f)
    val axisW = 44f
    val left = m + axisW
    val right = w - m
    val top = y + 6f
    val base = top + chartH
    val maxV = Insights.niceCeil(max(values.maxOrNull() ?: 0L, 1L))
    val axisP = PdfKit.paint(7f, color = PdfColors.MUTED)
    // Kilavuz cizgileri + eksen etiketleri
    for (f in listOf(0f, 0.5f, 1f)) {
        val gy = base - f * chartH
        hLine(left, right, gy, if (f == 0f) PdfColors.MUTED else PdfColors.LINE, if (f == 0f) 0.8f else 0.5f)
        val v = (maxV * f).toLong()
        textRight(Money.format(v - v % 100, suffix = ""), left - 4f, gy + 2.5f, axisP)
    }
    canvas.drawText("TL", m, top - 1f, axisP)
    val n = values.size.coerceAtLeast(1)
    val slot = (right - left) / n
    val bw = slot * if (n <= 8) 0.5f else 0.66f
    val valP = PdfKit.paint(7f, bold = true, color = PdfColors.INK)
    val labP = PdfKit.paint(if (n > 20) 6.5f else 7.5f, color = PdfColors.MUTED)
    values.forEachIndexed { i, v ->
        val cx = left + slot * i + slot / 2
        if (v > 0) {
            val bh = (v.toFloat() / maxV * chartH).coerceAtLeast(1.5f)
            fillRect(cx - bw / 2, base - bh, cx + bw / 2, base, if (i in highlight) PdfColors.AMBER_DARK else PdfColors.AMBER, 1.5f)
            if (showValues) {
                val t = Money.format(v, suffix = "")
                canvas.drawText(t, cx - valP.measureText(t) / 2, base - bh - 3f, valP)
            }
        } else {
            hLine(cx - bw / 2, cx + bw / 2, base - 0.8f, PdfColors.LINE, 1.6f)
        }
        labels.getOrNull(i)?.let { lb ->
            canvas.drawText(lb, cx - labP.measureText(lb) / 2, base + 10f, labP)
        }
    }
    y = base + 18f
}

/** Yatay cubuklar (liman dagilimi, haftalar): solda etiket, ortada iz + dolgu, sagda metin. */
fun PdfKit.hBars(items: List<PdfBar>, labelW: Float = 150f, rightW: Float = 150f) {
    val rowH = 17f
    val trackL = m + labelW + 8f
    val trackR = w - m - rightW - 8f
    val lp = PdfKit.paint(9f, bold = true)
    for (bar in items) {
        ensure(rowH)
        val cy = y + rowH / 2
        canvas.drawText(ellipsize(bar.label, lp, labelW), m, cy + 3.2f, lp)
        fillRect(trackL, cy - 4f, trackR, cy + 4f, PdfColors.TRACK, 4f)
        val f = bar.fraction.coerceIn(0f, 1f)
        if (f > 0f) fillRect(trackL, cy - 4f, trackL + max(8f, (trackR - trackL) * f), cy + 4f, bar.color, 4f)
        textRight(ellipsize(bar.right, body, rightW), w - m, cy + 3.2f, body)
        y += rowH
    }
}

/** Hesap karti: devreden / + eklenen / − alinan (+ odeme satirlari) / = kalan alacak (amber serit). */
fun PdfKit.accountCard(sum: PeriodSummary, periodWord: String) {
    val maxPayments = 20
    val shown = sum.payments.take(maxPayments)
    val more = sum.payments.size - shown.size
    val payLines = shown.size + if (more > 0) 1 else 0
    val height = 10f + 3 * 17f + payLines * 13f + 8f + 30f + 8f
    ensure(height)
    val top = y
    val l = m
    val r = w - m
    fillRect(l, top, r, top + height, PdfColors.WHITE, 8f)
    strokeRect(l, top, r, top + height, PdfColors.CARD_BORDER, 0.9f, 8f)
    val x0 = l + 14f
    val x1 = r - 14f
    var yy = top + 10f
    fun line(label: String, value: String, vColor: Int = PdfColors.INK) {
        yy += 13f
        canvas.drawText(label, x0, yy, body)
        textRight(value, x1, yy, PdfKit.paint(9.5f, bold = true, color = vColor))
        yy += 4f
    }
    line("Devreden alacak (önceki dönemlerden)", Money.format(sum.carriedOver, true))
    line("+ Bu $periodWord eklenen (${sum.trips.size} sefer)", Money.format(sum.earned, true))
    line("− Bu $periodWord alınan ödemeler", Money.format(sum.received, true), PdfColors.GREEN)
    for (p in shown) {
        yy += 10f
        canvas.drawText(
            ellipsize("      ${TrFormat.date(p.zaman)}${p.aciklama?.let { " · $it" } ?: ""}", small, x1 - x0 - 100f),
            x0, yy, small,
        )
        textRight(Money.format(p.tutarKurus, true), x1, yy, small)
        yy += 3f
    }
    if (more > 0) {
        yy += 10f
        canvas.drawText("      … ve $more ödeme daha", x0, yy, small)
        yy += 3f
    }
    yy += 8f
    fillRect(l + 6f, yy, r - 6f, yy + 30f, PdfColors.AMBER_SOFT, 6f)
    fillRect(l + 6f, yy, l + 9.5f, yy + 30f, PdfColors.AMBER)
    canvas.drawText("= Kalan alacak", x0 + 2f, yy + 19.5f, PdfKit.paint(11f, bold = true))
    textRight(Money.format(sum.remaining, true), x1, yy + 20.5f, PdfKit.paint(15f, bold = true, color = PdfColors.AMBER_DARK))
    y = top + height + 4f
}

/**
 * Renkli baslik bandli tablo: sayfa sonunda yeni sayfa + ([PdfKit.onNewPage] ile devam basligi) + tablo basligi
 * tekrar cizilir. Gun basligi satiri ilk sefer satiriyla ayni sayfada tutulur.
 */
class PdfTable(private val k: PdfKit, private val cols: List<PdfKit.Col>) {
    private val total = cols.sumOf { it.width.toDouble() }.toFloat()
    private val headP = PdfKit.paint(8.5f, bold = true, color = PdfColors.BAND_TEXT)
    private val rowH = 17f

    fun header() {
        k.ensure(20f + 18f + rowH)
        drawHeader()
    }

    private fun drawHeader() {
        val c = k.canvas
        solid.color = PdfColors.BAND
        c.drawRoundRect(RectF(k.m, k.y, k.m + total, k.y + 20f), 4f, 4f, solid)
        var x = k.m
        for (col in cols) {
            val t = k.ellipsize(col.title, headP, col.width - 8)
            if (col.right) k.textRight(t, x + col.width - 5, k.y + 13.5f, headP) else c.drawText(t, x + 5, k.y + 13.5f, headP)
            x += col.width
        }
        k.y += 20f
    }

    private fun room(h: Float) {
        if (k.y + h > k.bottom) {
            k.newPage()
            drawHeader()
        }
    }

    /** Gun basligi (ör. "Pazartesi 1 Aralık"), sagda gunun ozeti. */
    fun dayRow(title: String, right: String) {
        room(18f + rowH)
        val c = k.canvas
        k.fillRect(k.m, k.y, k.m + total, k.y + 18f, PdfColors.DAY_BG)
        k.fillRect(k.m, k.y, k.m + 3f, k.y + 18f, PdfColors.AMBER_DARK)
        c.drawText(title, k.m + 9f, k.y + 12.5f, k.bodyBold)
        k.textRight(right, k.m + total - 5f, k.y + 12.5f, PdfKit.paint(8.5f, bold = true, color = PdfColors.MUTED))
        k.y += 18f
    }

    /** [colColors]: sutun indeksi -> metin rengi (ör. "dahil değil" gri). */
    fun row(values: List<String>, zebra: Boolean, colColors: Map<Int, Int> = emptyMap()) {
        room(rowH)
        val c = k.canvas
        if (zebra) k.fillRect(k.m, k.y, k.m + total, k.y + rowH, PdfColors.ZEBRA)
        var x = k.m
        for ((i, col) in cols.withIndex()) {
            val p = colColors[i]?.let { PdfKit.paint(9.5f, color = it) } ?: k.body
            val t = k.ellipsize(values.getOrElse(i) { "" }, p, col.width - 10)
            if (col.right) k.textRight(t, x + col.width - 5, k.y + 12f, p) else c.drawText(t, x + 5, k.y + 12f, p)
            x += col.width
        }
        k.y += rowH
        k.hLine(k.m, k.m + total, k.y, PdfColors.LINE, 0.6f)
    }

    fun totalRow(values: List<String>) {
        room(22f)
        val c = k.canvas
        k.y += 2f
        k.fillRect(k.m, k.y, k.m + total, k.y + 20f, PdfColors.AMBER_SOFT, 4f)
        k.hLine(k.m, k.m + total, k.y, PdfColors.AMBER, 1.2f)
        var x = k.m
        for ((i, col) in cols.withIndex()) {
            val t = k.ellipsize(values.getOrElse(i) { "" }, k.bodyBold, col.width - 10)
            if (col.right) k.textRight(t, x + col.width - 5, k.y + 13.5f, k.bodyBold) else c.drawText(t, x + 5, k.y + 13.5f, k.bodyBold)
            x += col.width
        }
        k.y += 22f
    }

    fun emptyRow(text: String) {
        room(rowH + 6f)
        k.canvas.drawText(text, k.m + 8f, k.y + 14f, k.small)
        k.y += rowH + 6f
    }
}
