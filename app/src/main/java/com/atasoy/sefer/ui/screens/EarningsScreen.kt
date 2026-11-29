package com.atasoy.sefer.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atasoy.sefer.container
import com.atasoy.sefer.core.Money
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.AppSettings
import com.atasoy.sefer.data.Payment
import com.atasoy.sefer.data.PeriodSummary
import com.atasoy.sefer.domain.PayPeriod
import com.atasoy.sefer.domain.TariffDef
import com.atasoy.sefer.domain.WorkDay
import com.atasoy.sefer.ui.AppTextField
import com.atasoy.sefer.ui.BigButton
import com.atasoy.sefer.ui.Card
import com.atasoy.sefer.ui.ConfirmDialog
import com.atasoy.sefer.ui.InfoRow
import com.atasoy.sefer.ui.ScreenTitle
import com.atasoy.sefer.ui.Segmented
import com.atasoy.sefer.ui.SectionLabel
import com.atasoy.sefer.ui.rememberNow
import com.atasoy.sefer.ui.theme.C
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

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
    val sum by remember(start, end, h) { c.earnings.observe(start, end, h) }.collectAsStateWithLifecycle(null)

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
        val s = sum
        if (s != null) {
            val word = when (mode) {
                0 -> if (offset == 0) "Bugün" else "O gün"
                1 -> "Bu hafta"
                else -> "Bu ay"
            }
            Card {
                Text("$word eklenen", color = C.Muted, fontSize = 13.sp)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(Money.format(s.earned), fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("${s.trips.size} sefer", color = C.Muted, fontSize = 14.sp)
                }
                if (mode != 0) BarChart(s, mode)
                if (mode == 0) {
                    s.trips.sortedBy { it.baslangicZamani }.forEach { t ->
                        InfoRow("${t.donemSirasi ?: "-"}. ${t.hedefAdi} · ${TrFormat.time(t.baslangicZamani)}", Money.format(t.ucretKurus ?: 0))
                    }
                    if (s.trips.isEmpty()) Text("Bu gün tamamlanan sefer yok.", color = C.Muted, fontSize = 13.sp)
                }
            }
            AccountCard(s, word.lowercase())
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$word alınan ödemeler", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(Money.format(s.received), fontWeight = FontWeight.Bold, color = C.Green)
                }
                if (s.payments.isEmpty()) Text("Bu dönemde ödeme kaydı yok.", color = C.Muted, fontSize = 13.sp)
                s.payments.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(TrFormat.longDate(Instant.ofEpochMilli(p.zaman).atZone(com.atasoy.sefer.domain.ISTANBUL).toLocalDate()), fontSize = 14.sp)
                            p.aciklama?.let { Text(it, color = C.Muted, fontSize = 12.sp) }
                        }
                        Text(Money.format(p.tutarKurus), fontWeight = FontWeight.SemiBold)
                        IconButton(onClick = { deletePayment = p }) { Icon(Icons.Filled.Delete, "Sil", tint = C.Muted) }
                    }
                }
                BigButton("Ödeme aldım", onClick = { showPayment = true }, color = C.Green, icon = Icons.Filled.Add, height = 56)
            }
            if (s.portCounts.isNotEmpty()) {
                Card {
                    SectionLabel("Limanlara göre sefer")
                    s.portCounts.forEach { (port, n) -> InfoRow(port, "$n sefer") }
                }
            }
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

@Composable
private fun AccountCard(s: PeriodSummary, word: String) {
    Card(bg = C.Surface) {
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

/** Canvas ile cizilen gunluk cubuk grafik (hafta: 7 gun, ay: ayin gunleri). */
@Composable
private fun BarChart(s: PeriodSummary, mode: Int) {
    val values = s.daily.map { it.second }
    val maxV = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val today = WorkDay.dateOf(System.currentTimeMillis(), 0)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (mode == 1) {
            Row(Modifier.fillMaxWidth()) {
                s.daily.forEach { (_, v) ->
                    Text(
                        Money.format(v, suffix = ""),
                        modifier = Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 10.sp, color = C.Muted,
                    )
                }
            }
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(if (mode == 1) 110.dp else 90.dp),
        ) {
            val n = values.size.coerceAtLeast(1)
            val slot = size.width / n
            val bw = slot * if (mode == 1) 0.6f else 0.7f
            s.daily.forEachIndexed { i, (d, v) ->
                val bh = (v.toFloat() / maxV) * (size.height - 4f)
                val x = i * slot + (slot - bw) / 2
                val color = when {
                    d == today -> C.Amber
                    v > 0 -> Color(0xFFB27A12)
                    else -> C.Surface2
                }
                val hh = if (v > 0) bh.coerceAtLeast(4f) else 4f
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, size.height - hh),
                    size = Size(bw, hh),
                    cornerRadius = CornerRadius(6f, 6f),
                )
            }
        }
        if (mode == 1) {
            Row(Modifier.fillMaxWidth()) {
                s.daily.forEach { (d, _) ->
                    Text(TrFormat.GUNLER_KISA[d.dayOfWeek.value - 1], modifier = Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp, color = C.Muted)
                }
            }
        } else {
            Row(Modifier.fillMaxWidth()) {
                Text("1", fontSize = 10.sp, color = C.Muted, modifier = Modifier.weight(1f))
                Text("${s.daily.size}", fontSize = 10.sp, color = C.Muted)
            }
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
