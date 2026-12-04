package com.atasoy.sefer.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atasoy.sefer.container
import com.atasoy.sefer.core.Money
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.AppSettings
import com.atasoy.sefer.data.EarningsView
import com.atasoy.sefer.data.Payment
import com.atasoy.sefer.data.PeriodSummary
import com.atasoy.sefer.domain.Delta
import com.atasoy.sefer.domain.ISTANBUL
import com.atasoy.sefer.domain.Insights
import com.atasoy.sefer.domain.PayPeriod
import com.atasoy.sefer.domain.PortShare
import com.atasoy.sefer.domain.TariffDef
import com.atasoy.sefer.domain.Trend
import com.atasoy.sefer.domain.WeekBucket
import com.atasoy.sefer.domain.WorkDay
import com.atasoy.sefer.ui.AppTextField
import com.atasoy.sefer.ui.BigButton
import com.atasoy.sefer.ui.Card
import com.atasoy.sefer.ui.ConfirmDialog
import com.atasoy.sefer.ui.InfoRow
import com.atasoy.sefer.ui.ScreenTitle
import com.atasoy.sefer.ui.SectionLabel
import com.atasoy.sefer.ui.Segmented
import com.atasoy.sefer.ui.rememberNow
import com.atasoy.sefer.ui.theme.C
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Kazanc ekrani (1.2.0 premium): Gun / Hafta / Ay. Tum toplamlar [com.atasoy.sefer.data.EarningsRepository.observeView]
 * ile Dispatchers.Default'ta hesaplanir; burada yalnizca hazir listeler cizilir.
 */
@Composable
fun EarningsScreen() {
    val ctx = LocalContext.current
    val c = ctx.container
    val scope = rememberCoroutineScope()
    val settings by c.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val tariff by c.tariffs.current.collectAsStateWithLifecycle(null)
    var mode by rememberSaveable { mutableIntStateOf(1) } // 0 gun, 1 hafta, 2 ay
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var showPayment by remember { mutableStateOf(false) }
    var deletePayment by remember { mutableStateOf<Payment?>(null) }
    val now = rememberNow(60_000)
    val h = settings.gunBaslangicSaati
    val today = WorkDay.dateOf(now, h)
    val (start, end) = when (mode) {
        0 -> today.plusDays(offset.toLong()).let { it to it.plusDays(1) }
        1 -> WorkDay.weekStart(today).plusWeeks(offset.toLong()).let { it to it.plusDays(7) }
        else -> WorkDay.monthStart(today).plusMonths(offset.toLong()).let { it to it.plusMonths(1) }
    }
    val prevStart = when (mode) {
        0 -> start.minusDays(1)
        1 -> start.minusWeeks(1)
        else -> start.minusMonths(1)
    }
    val current by remember(start, end, h) { c.earnings.observeView(start, end, prevStart, h) }.collectAsStateWithLifecycle(null)
    // Donem degisirken yeni veri gelene kadar ayni moddaki son gorunum kalir (bos ekran / ziplama olmaz).
    var last by remember { mutableStateOf<Pair<Int, EarningsView>?>(null) }
    LaunchedEffect(current, mode) { current?.let { last = mode to it } }
    val view = current ?: last?.takeIf { it.first == mode }?.second

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenTitle("Kazanç")
        Segmented(listOf("Gün", "Hafta", "Ay"), mode, {
            mode = it
            offset = 0
        })
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { offset-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Önceki", tint = C.Text) }
            val label = when (mode) {
                0 -> TrFormat.longDate(start)
                1 -> TrFormat.weekRange(start)
                else -> TrFormat.monthYear(start)
            }
            Text(label, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            IconButton(onClick = { offset++ }, enabled = offset < 0) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Sonraki", tint = if (offset < 0) C.Text else C.Border)
            }
        }
        if (view != null) {
            val s = view.sum
            val word = when (mode) {
                0 -> if (offset == 0) "Bugün" else "O gün"
                1 -> if (offset == 0) "Bu hafta" else "O hafta"
                else -> if (offset == 0) "Bu ay" else "O ay"
            }
            HeroCard(s, word, mode)
            ComparisonCard(view, mode)
            if (mode != 0) {
                DailyChartCard(s, mode, today, animKey = start)
                if (mode == 2 && s.weeks.size > 1) WeeksCard(s.weeks, today, animKey = start)
            }
            if (view.ports.isNotEmpty()) PortsCard(view.ports)
            AccountCard(s, word.lowercase(java.util.Locale.forLanguageTag("tr")))
            PaymentsCard(s, word, onAdd = { showPayment = true }, onDelete = { deletePayment = it })
            tariff?.let { Text(tariffText(it), color = C.Muted, fontSize = 12.sp) }
        }
        Spacer(Modifier.height(8.dp))
    }

    if (showPayment) {
        PaymentDialog(today, onDismiss = { showPayment = false }) { kurus, date, note ->
            scope.launch {
                try {
                    c.earnings.addPayment(kurus, date, note)
                    ctx.toast("Ödeme kaydedildi: ${Money.format(kurus)}")
                } catch (e: Exception) {
                    ctx.toast("Ödeme kaydedilemedi: ${e.message}")
                }
            }
        }
    }
    deletePayment?.let { p ->
        ConfirmDialog(
            "Bu kaydı silmek istiyor musun? Geri alınamaz.",
            "Ödeme: ${TrFormat.date(p.zaman)} · ${Money.format(p.tutarKurus)}${p.aciklama?.let { " · $it" } ?: ""}\nKalan alacak yeniden hesaplanır.",
            "Sil",
            onConfirm = {
                scope.launch {
                    try {
                        c.earnings.deletePayment(p.id)
                        ctx.toast("Ödeme silindi.")
                    } catch (e: Exception) {
                        ctx.toast("Silinemedi: ${e.message}")
                    }
                }
            },
            onDismiss = { deletePayment = null },
            destructive = true,
        )
    }
}

/** Buyuk kazanc karti: donem kazanci, sefer / km / ortalama, vurgulu kalan alacak. */
@Composable
private fun HeroCard(s: PeriodSummary, word: String, mode: Int) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF2B2312), C.Surface, Color(0xFF121A24))))
            .border(1.dp, C.Amber.copy(alpha = 0.28f), shape)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionLabel("$word kazanç")
        Text(Money.format(s.earned), fontSize = 38.sp, fontWeight = FontWeight.Bold, color = C.Text, maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HeroChip("${s.trips.size} sefer", Modifier.weight(1f))
            HeroChip(TrFormat.km(s.totalDistanceM), Modifier.weight(1f))
            HeroChip(
                if (s.trips.isEmpty()) "ort. —" else "ort. ${Money.format(s.earned / s.trips.size)}",
                Modifier.weight(1.2f),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(C.AmberBg)
                .border(1.dp, C.Amber.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Kalan alacak", color = C.AmberSoft, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text("devreden + eklenen − alınan", color = C.Muted, fontSize = 11.sp)
            }
            Text(Money.format(s.remaining), color = C.Amber, fontWeight = FontWeight.Bold, fontSize = 26.sp, maxLines = 1)
        }
        if (mode == 0) {
            val list = s.trips.sortedBy { it.baslangicZamani }
            if (list.isEmpty()) {
                Text("Bu gün tamamlanan sefer yok.", color = C.Muted, fontSize = 13.sp)
            } else {
                HorizontalDivider(color = C.Border)
                list.forEach { t ->
                    InfoRow("${t.donemSirasi ?: "-"}. ${t.hedefAdi} · ${TrFormat.time(t.baslangicZamani)}", Money.format(t.ucretKurus ?: 0))
                }
            }
        }
    }
}

@Composable
private fun HeroChip(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(C.Surface2.copy(alpha = 0.85f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Onceki donemle karsilastirma: sefer / km / kazanc, yesil yukari / kirmizi asagi, onceki 0 ise "yeni". */
@Composable
private fun ComparisonCard(v: EarningsView, mode: Int) {
    val prev = v.previous
    val (title, prevLabel) = when (mode) {
        0 -> "Önceki güne göre" to TrFormat.longDate(prev.startDate)
        1 -> "Geçen haftaya göre" to TrFormat.weekRange(prev.startDate)
        else -> "Geçen aya göre" to TrFormat.monthYear(prev.startDate)
    }
    val cmp = v.comparison
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(title, Modifier.weight(1f))
            Text(prevLabel, color = C.Muted, fontSize = 12.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DeltaTile("Sefer", "${v.sum.trips.size}", cmp.trips, "önceki ${prev.trips.size}", Modifier.weight(1f)) { "$it" }
            DeltaTile("Km", TrFormat.km(v.sum.totalDistanceM).removeSuffix(" km"), cmp.distanceM, "önceki ${TrFormat.km(prev.totalDistanceM).removeSuffix(" km")}", Modifier.weight(1f)) {
                TrFormat.km(it.toDouble()).removeSuffix(" km")
            }
            DeltaTile("Kazanç", Money.format(v.sum.earned, suffix = ""), cmp.kurus, "önceki ${Money.format(prev.earned, suffix = "")}", Modifier.weight(1.25f)) {
                Money.format(it, suffix = "")
            }
        }
    }
}

private fun trendColor(t: Trend): Color = when (t) {
    Trend.UP -> C.Green
    Trend.DOWN -> C.Red
    Trend.SAME -> C.Muted
}

private fun trendIcon(t: Trend): ImageVector = when (t) {
    Trend.UP -> Icons.Filled.ArrowUpward
    Trend.DOWN -> Icons.Filled.ArrowDownward
    Trend.SAME -> Icons.Filled.Remove
}

@Composable
private fun DeltaTile(label: String, value: String, d: Delta, prevText: String, modifier: Modifier, fmt: (Long) -> String) {
    val color = trendColor(d.trend)
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(C.Surface2)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(label, fontSize = 11.sp, color = C.Muted, maxLines = 1)
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(trendIcon(d.trend), null, tint = color, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(3.dp))
            Text(TrFormat.delta(d, fmt), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(prevText, fontSize = 10.sp, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Gunluk kazanc grafigi (hafta: 7 gun + tutarlar, ay: ayin gunleri). Bugun amber. */
@Composable
private fun DailyChartCard(s: PeriodSummary, mode: Int, today: LocalDate, animKey: Any) {
    val days = s.days
    val best = remember(days) { Insights.bestDay(days) }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Günlük kazanç", Modifier.weight(1f))
            best?.let { Text("En yüksek: ${it.date.dayOfMonth} ${TrFormat.AYLAR[it.date.monthValue - 1]} · ${Money.format(it.kurus)}", color = C.Muted, fontSize = 12.sp) }
        }
        val labels = remember(days, mode) {
            days.mapIndexed { i, d ->
                if (mode == 1) {
                    TrFormat.GUNLER_KISA[d.date.dayOfWeek.value - 1]
                } else {
                    val n = d.date.dayOfMonth
                    if (n == 1 || n % 5 == 0 || i == days.lastIndex) "$n" else ""
                }
            }
        }
        val valueLabels = remember(days, mode) { if (mode == 1) days.map { if (it.kurus > 0) Money.format(it.kurus, suffix = "") else "" } else null }
        val highlight = days.indexOfFirst { it.date == today }
        BarChartCanvas(
            values = days.map { it.kurus },
            labels = labels,
            valueLabels = valueLabels,
            highlight = highlight,
            height = if (mode == 1) 170 else 150,
            animKey = animKey,
        )
        if (mode == 2) {
            val avg = remember(days) { Insights.averagePerActiveDay(days) }
            val active = days.count { it.trips > 0 }
            Text("$active gün seferli · seferli gün ortalaması ${Money.format(avg)}", color = C.Muted, fontSize = 12.sp)
        }
    }
}

/** Ay icindeki haftalarin karsilastirmasi (Pazartesi baslar, aya kirpilir). Icinde bulunulan hafta amber. */
@Composable
private fun WeeksCard(weeks: List<WeekBucket>, today: LocalDate, animKey: Any) {
    Card {
        SectionLabel("Haftalara göre")
        val labels = remember(weeks) { weeks.map { if (it.start == it.end) "${it.start.dayOfMonth}" else "${it.start.dayOfMonth}–${it.end.dayOfMonth}" } }
        val valueLabels = remember(weeks) { weeks.map { if (it.kurus > 0) Money.format(it.kurus, suffix = "") else "" } }
        BarChartCanvas(
            values = weeks.map { it.kurus },
            labels = labels,
            valueLabels = valueLabels,
            highlight = weeks.indexOfFirst { it.contains(today) },
            height = 150,
            barColor = C.Blue.copy(alpha = 0.55f),
            animKey = animKey,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            weeks.forEach { w ->
                Text(
                    "${w.trips} sefer",
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontSize = 11.sp,
                    color = C.Muted,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Canvas cubuk grafik: ust sinir Insights.niceCeil, yarim cizgisi kesikli, sifir gunleri ince cizgi.
 * Etiketler TextMeasurer ile bir kez olculur; donem degisince cubuklar 450 ms'de buyur.
 */
@Composable
private fun BarChartCanvas(
    values: List<Long>,
    labels: List<String>,
    valueLabels: List<String>?,
    highlight: Int,
    height: Int,
    animKey: Any,
    barColor: Color = Color(0xFFB27A12),
) {
    val tm = rememberTextMeasurer()
    val labelStyle = TextStyle(color = C.Muted, fontSize = 10.sp)
    val labelHi = TextStyle(color = C.Amber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    val valueStyle = TextStyle(color = C.Text, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
    val axisStyle = TextStyle(color = C.Muted, fontSize = 9.sp)
    val maxV = remember(values) { Insights.niceCeil((values.maxOrNull() ?: 0L).coerceAtLeast(1L)) }
    val labelLayouts = remember(labels, highlight) { labels.mapIndexed { i, l -> if (l.isEmpty()) null else tm.measure(l, if (i == highlight) labelHi else labelStyle) } }
    val valueLayouts = remember(valueLabels) { valueLabels?.map { if (it.isEmpty()) null else tm.measure(it, valueStyle) } }
    val axisLayout = remember(maxV) { tm.measure(Money.format(maxV, suffix = " TL"), axisStyle) }
    val progress = remember(animKey) { Animatable(0f) }
    LaunchedEffect(animKey) { progress.animateTo(1f, tween(450, easing = FastOutSlowInEasing)) }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(height.dp),
    ) {
        val labelH = 16.dp.toPx()
        val topPad = (if (valueLayouts != null) 16.dp else 14.dp).toPx()
        val chartH = size.height - labelH - topPad
        val base = topPad + chartH
        val n = values.size.coerceAtLeast(1)
        val slot = size.width / n
        val bw = slot * if (n <= 8) 0.56f else 0.66f
        // Kilavuz: ust sinir + yarim (kesikli)
        val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        drawLine(C.Border, Offset(0f, topPad), Offset(size.width, topPad), strokeWidth = 1f, pathEffect = dash)
        drawLine(C.Border, Offset(0f, topPad + chartH / 2), Offset(size.width, topPad + chartH / 2), strokeWidth = 1f, pathEffect = dash)
        drawLine(C.Border, Offset(0f, base), Offset(size.width, base), strokeWidth = 1.5f)
        drawText(axisLayout, topLeft = Offset(size.width - axisLayout.size.width, topPad - axisLayout.size.height - 1f))
        val p = progress.value
        values.forEachIndexed { i, v ->
            val cx = i * slot + slot / 2
            val left = cx - bw / 2
            if (v > 0) {
                val bh = ((v.toFloat() / maxV) * chartH * p).coerceAtLeast(3f)
                drawRoundRect(
                    color = if (i == highlight) C.Amber else barColor,
                    topLeft = Offset(left, base - bh),
                    size = Size(bw, bh),
                    cornerRadius = CornerRadius(bw.coerceAtMost(14f) / 3f),
                )
                valueLayouts?.getOrNull(i)?.let { tl ->
                    if (p > 0.95f) drawText(tl, topLeft = Offset(cx - tl.size.width / 2f, base - bh - tl.size.height - 1f))
                }
            } else {
                drawRoundRect(C.Surface2, Offset(left, base - 3f), Size(bw, 3f), CornerRadius(2f))
            }
            if (i == highlight) {
                drawCircle(C.Amber, radius = 2.5.dp.toPx(), center = Offset(cx, base + labelH - 2.dp.toPx()))
            }
            labelLayouts.getOrNull(i)?.let { tl ->
                val x = (cx - tl.size.width / 2f).coerceIn(0f, size.width - tl.size.width)
                drawText(tl, topLeft = Offset(x, base + 2f))
            }
        }
    }
}

private val PORT_COLORS = listOf(
    Color(0xFFFFB020), Color(0xFF4EA8FF), Color(0xFF3DDC97), Color(0xFFB98CFF),
    Color(0xFFFF8A65), Color(0xFF4DD0E1), Color(0xFFF06292), Color(0xFFAED581),
)

/** Liman dagilimi: renkli yatay cubuklar, sefer sayisi ve yuzde. */
@Composable
private fun PortsCard(ports: List<PortShare>) {
    val maxN = ports.maxOf { it.trips }.coerceAtLeast(1)
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Liman dağılımı", Modifier.weight(1f))
            Text("${ports.sumOf { it.trips }} sefer", color = C.Muted, fontSize = 12.sp)
        }
        ports.forEachIndexed { i, p ->
            val color = PORT_COLORS[i % PORT_COLORS.size]
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(color),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(p.port, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${p.trips} sefer", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("  %${(p.share * 100).toInt()}", fontSize = 12.sp, color = C.Muted)
                }
                val frac = p.trips.toFloat() / maxN
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp),
                ) {
                    val r = CornerRadius(size.height / 2)
                    drawRoundRect(C.Surface2, cornerRadius = r)
                    drawRoundRect(color, size = Size((size.width * frac).coerceAtLeast(size.height), size.height), cornerRadius = r)
                }
            }
        }
    }
}

@Composable
private fun AccountCard(s: PeriodSummary, word: String) {
    Card(bg = C.Surface) {
        SectionLabel("Hesap")
        InfoRow("Devreden alacak", Money.format(s.carriedOver))
        InfoRow("+ $word eklenen", Money.format(s.earned), valueColor = C.Text)
        InfoRow("− $word alınan", Money.format(s.received), valueColor = C.Green)
        HorizontalDivider(color = C.Border)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Kalan alacak", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(Money.format(s.remaining), fontWeight = FontWeight.Bold, fontSize = 24.sp, color = C.Amber)
        }
    }
}

/** Alinan odemeler: tarih, not, tutar, silme + "Odeme aldim". */
@Composable
private fun PaymentsCard(s: PeriodSummary, word: String, onAdd: () -> Unit, onDelete: (Payment) -> Unit) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionLabel("$word alınan ödemeler")
                Text("${s.payments.size} ödeme", color = C.Muted, fontSize = 12.sp)
            }
            Text(Money.format(s.received), fontWeight = FontWeight.Bold, fontSize = 20.sp, color = C.Green)
        }
        if (s.payments.isEmpty()) Text("Bu dönemde ödeme kaydı yok.", color = C.Muted, fontSize = 13.sp)
        s.payments.sortedByDescending { it.zaman }.forEach { p ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(C.Surface2)
                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(C.GreenBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Payments, null, tint = C.Green, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(TrFormat.longDate(Instant.ofEpochMilli(p.zaman).atZone(ISTANBUL).toLocalDate()), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    p.aciklama?.let { Text(it, color = C.Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                Text(Money.format(p.tutarKurus), fontWeight = FontWeight.Bold, color = C.Green)
                IconButton(onClick = { onDelete(p) }) { Icon(Icons.Filled.Delete, "Sil", tint = C.Muted) }
            }
        }
        BigButton("Ödeme aldım", onClick = onAdd, color = C.Green, icon = Icons.Filled.Add, height = 56)
    }
}

fun tariffText(t: TariffDef): String {
    val tiers = t.tiers.sortedBy { it.fromSira }
    val per = when (t.period) {
        PayPeriod.GUNLUK -> "her gün"
        PayPeriod.HAFTALIK -> "her hafta"
        PayPeriod.YILLIK -> "her yıl"
    }
    return when (tiers.size) {
        0 -> "Tarife tanımlı değil."
        1 -> "Tarife: her sefer ${Money.format(tiers[0].kurus)}."
        else -> {
            val first = tiers[0]
            val second = tiers[1]
            "Tarife: $per ilk ${second.fromSira - 1} sefer ${Money.format(first.kurus)}, ${second.fromSira}. seferden itibaren ${Money.format(second.kurus)}. Ayarlardan değiştirilebilir."
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaymentDialog(today: LocalDate, onDismiss: () -> Unit, onSave: (Long, LocalDate, String?) -> Unit) {
    val ctx = LocalContext.current
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(today) }
    var pickDate by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text("Ödeme aldım") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(amount, { amount = it }, "Tutar (TL)", keyboard = KeyboardType.Decimal)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { pickDate = true }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.CalendarMonth, null, tint = C.Amber)
                    Box(Modifier.size(10.dp))
                    Column {
                        Text("Alındığı tarih", color = C.Muted, fontSize = 12.sp)
                        Text(TrFormat.longDate(date), fontWeight = FontWeight.SemiBold)
                    }
                }
                AppTextField(note, { note = it }, "Not (ör. avans, havale)")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val k = Money.parse(amount)
                if (k == null || k == 0L) {
                    ctx.toast("Geçerli bir tutar yazın.")
                } else {
                    onSave(k, date, note)
                    onDismiss()
                }
            }) { Text("Kaydet", color = C.Amber, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç", color = C.Muted) } },
    )
    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text("Tamam", color = C.Amber) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Vazgeç", color = C.Muted) } },
            colors = DatePickerDefaults.colors(containerColor = C.Surface),
        ) {
            DatePicker(state = state)
        }
    }
}
