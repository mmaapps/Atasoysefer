package com.atasoy.sefer.report

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument

/** A4 dikey (595 x 842 pt) PDF yazimi icin ortak yardimcilar: sayfalama, tablo, alt bilgi. */
class PdfKit(
    private val doc: PdfDocument,
    private val totalPages: Int,
    private val footer: String,
    /** Renkli uygulama logosu (her sayfa basliginda). */
    val logo: Bitmap? = null,
) {
    val w = 595
    val h = 842
    val m = 32f
    val contentWidth = w - 2 * m
    /** Icerigin inebilecegi en alt y (alt bilginin ustu). */
    val bottom = h - m - 22f

    /** Ilk (sayfa sayma) gecisi mi? Bu geciste agir isler (harita karolari) atlanabilir; yerlesim ayni kalmali. */
    val isDryRun: Boolean get() = totalPages <= 0

    private var page: PdfDocument.Page? = null
    lateinit var canvas: Canvas
        private set
    var y = m
    var pageNo = 0
        private set

    /** Yeni sayfada tekrar cizilecek baslik (ör. tablo basligi). */
    var onNewPage: (() -> Unit)? = null

    val title = paint(18f, bold = true)
    val h2 = paint(12f, bold = true)
    val body = paint(9.5f)
    val bodyBold = paint(9.5f, bold = true)
    val small = paint(8f, color = 0xFF5A6472.toInt())
    val accent = paint(10f, bold = true, color = 0xFF8A5A00.toInt())
    val line = Paint().apply {
        color = 0xFFD5D9E0.toInt()
        strokeWidth = 0.8f
    }
    val strongLine = Paint().apply {
        color = 0xFF111418.toInt()
        strokeWidth = 1.2f
    }
    val fill = Paint().apply { style = Paint.Style.FILL }

    companion object {
        const val WEBSITE = "www.atasoyyazilim.com"

        fun paint(size: Float, bold: Boolean = false, color: Int = 0xFF111418.toInt()): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
        }
    }

    fun newPage() {
        finishPage()
        pageNo++
        val p = doc.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create())
        page = p
        canvas = p.canvas
        y = m
        onNewPage?.invoke()
    }

    private val webPaint = paint(8.5f, bold = true, color = 0xFF8A5A00.toInt())

    fun finishPage() {
        val p = page ?: return
        // Alt bilgi: solda olusturma bilgisi, ortada web adresi, sagda sayfa numarasi (her sayfada).
        val pageTxt = if (totalPages > 0) "Sayfa $pageNo / $totalPages" else "Sayfa $pageNo"
        canvas.drawLine(m, h - m - 12f, w - m, h - m - 12f, line)
        canvas.drawText(ellipsize(footer, small, contentWidth / 2 - 70f), m, h - m, small)
        val web = WEBSITE
        canvas.drawText(web, (w - webPaint.measureText(web)) / 2f, h - m, webPaint)
        textRight(pageTxt, w - m, h - m, small)
        doc.finishPage(p)
        page = null
    }

    /** Logoyu (varsa) [left],[top] noktasina [size] boyutunda cizer. */
    fun drawLogo(left: Float, top: Float, size: Float) {
        val b = logo ?: return
        canvas.drawBitmap(b, null, RectF(left, top, left + size, top + size), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }

    /** [height] kadar yer yoksa yeni sayfaya gecer. */
    fun ensure(height: Float) {
        if (page == null || y + height > bottom) newPage()
    }

    fun ellipsize(text: String, p: Paint, width: Float): String {
        if (p.measureText(text) <= width) return text
        val n = p.breakText(text, true, width - p.measureText("…"), null)
        return text.take(n.coerceAtLeast(0)) + "…"
    }

    fun textRight(text: String, right: Float, baseline: Float, p: Paint) {
        canvas.drawText(text, right - p.measureText(text), baseline, p)
    }

    /** Basit satir: sol etiket, sag deger. */
    fun row(label: String, value: String, lp: Paint = body, vp: Paint = bodyBold, x0: Float = m, x1: Float = w - m) {
        ensure(16f)
        y += 13f
        canvas.drawText(label, x0, y, lp)
        textRight(value, x1, y, vp)
        y += 3f
    }

    fun gap(v: Float) {
        y += v
    }

    fun heading(text: String) {
        ensure(28f)
        y += 18f
        canvas.drawText(text, m, y, h2)
        y += 6f
    }

    data class Col(val title: String, val width: Float, val right: Boolean = false)

    fun tableHeader(cols: List<Col>) {
        ensure(22f)
        y += 14f
        var x = m
        for (c in cols) {
            val t = ellipsize(c.title, bodyBold, c.width - 6)
            if (c.right) textRight(t, x + c.width - 3, y, bodyBold) else canvas.drawText(t, x + 3, y, bodyBold)
            x += c.width
        }
        y += 5f
        canvas.drawLine(m, y, m + cols.sumOf { it.width.toDouble() }.toFloat(), y, strongLine)
    }

    fun tableRow(cols: List<Col>, values: List<String>, zebra: Boolean, bold: Boolean = false) {
        val rowH = 17f
        if (page == null || y + rowH > bottom) {
            newPage()
            tableHeader(cols)
        }
        val total = cols.sumOf { it.width.toDouble() }.toFloat()
        if (zebra) {
            fill.color = 0xFFF4F6F9.toInt()
            canvas.drawRect(RectF(m, y, m + total, y + rowH), fill)
        }
        val base = y + 12f
        var x = m
        val p = if (bold) bodyBold else body
        for ((i, c) in cols.withIndex()) {
            val t = ellipsize(values.getOrElse(i) { "" }, p, c.width - 6)
            if (c.right) textRight(t, x + c.width - 3, base, p) else canvas.drawText(t, x + 3, base, p)
            x += c.width
        }
        y += rowH
        canvas.drawLine(m, y, m + total, y, line)
    }

    fun signatureLines(left: String, right: String) {
        ensure(70f)
        y += 50f
        val half = contentWidth / 2
        canvas.drawLine(m, y, m + half - 30, y, strongLine)
        canvas.drawLine(m + half + 30, y, w - m, y, strongLine)
        y += 12f
        canvas.drawText(left, m, y, small)
        canvas.drawText(right, m + half + 30, y, small)
        y += 4f
    }

    fun box(left: Float, top: Float, width: Float, height: Float, bg: Int = 0xFFF4F6F9.toInt()) {
        fill.color = bg
        canvas.drawRoundRect(RectF(left, top, left + width, top + height), 6f, 6f, fill)
    }

    fun finish() = finishPage()
}
