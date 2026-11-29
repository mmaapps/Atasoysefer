package com.atasoy.sefer.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atasoy.sefer.container
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.AppSettings
import com.atasoy.sefer.domain.TripStatus
import com.atasoy.sefer.domain.WorkDay
import com.atasoy.sefer.report.ReportFile
import com.atasoy.sefer.ui.BigButton
import com.atasoy.sefer.ui.Card
import com.atasoy.sefer.ui.ScreenTitle
import com.atasoy.sefer.ui.SecondaryButton
import com.atasoy.sefer.ui.rememberNow
import com.atasoy.sefer.ui.theme.C
import kotlinx.coroutines.launch

@Composable
fun ReportsScreen() {
    val ctx = LocalContext.current
    val c = ctx.container
    val scope = rememberCoroutineScope()
    val settings by c.settings.settings.collectAsStateWithLifecycle(AppSettings())
    var weekOffset by rememberSaveable { mutableIntStateOf(0) }
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var backupTick by remember { mutableIntStateOf(0) }
    val now = rememberNow(60_000)
    val h = settings.gunBaslangicSaati
    val today = WorkDay.dateOf(now, h)
    val week = WorkDay.weekStart(today).plusWeeks(weekOffset.toLong())
    val month = WorkDay.monthStart(today).plusMonths(monthOffset.toLong())
    val weekSum by remember(week, h) { c.earnings.observe(week, week.plusDays(7), h) }.collectAsStateWithLifecycle(null)
    val monthSum by remember(month, h) { c.earnings.observe(month, month.plusMonths(1), h) }.collectAsStateWithLifecycle(null)

    fun gen(tag: String, make: suspend () -> ReportFile, then: (ReportFile) -> Unit) {
        if (busy != null) return
        busy = tag
        scope.launch {
            try {
                val r = make()
                if (r.savedPath != null) ctx.toast("Kaydedildi: ${r.savedPath}")
                then(r)
            } catch (e: Exception) {
                ctx.toast("PDF oluşturulamadı: ${e.message}", true)
            } finally {
                busy = null
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenTitle("Raporlar")
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { weekOffset-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Önceki hafta", tint = C.Text) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(TrFormat.weekRange(week), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, textAlign = TextAlign.Center)
                    Text(if (weekOffset == 0) "Bu hafta" else "Hafta seç", color = C.Muted, fontSize = 12.sp)
                }
                IconButton(onClick = { weekOffset++ }, enabled = weekOffset < 0) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Sonraki hafta", tint = if (weekOffset < 0) C.Text else C.Border)
                }
            }
        }

        val ws = weekSum
        val done = ws?.allTrips?.count { it.durum == TripStatus.TAMAMLANDI } ?: 0
        Card {
            Text("Haftalık sefer raporu", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("$done sefer · yalnızca gidilen ${ws?.portCounts?.size ?: 0} liman", color = C.Muted, fontSize = 13.sp)
            BigButton(
                if (busy == "w") "Hazırlanıyor…" else "PDF oluştur",
                onClick = { gen("w", { c.reports.weekly(week) }) { c.reports.share(ctx, it.file, whatsapp = false) } },
                enabled = busy == null,
                icon = Icons.Filled.PictureAsPdf,
                height = 56,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("WhatsApp'ta paylaş", { gen("w", { c.reports.weekly(week) }) { c.reports.share(ctx, it.file, whatsapp = true) } }, Modifier.weight(1f), enabled = busy == null, icon = Icons.AutoMirrored.Filled.Send)
                SecondaryButton("Yazdır", { gen("w", { c.reports.weekly(week) }) { c.reports.print(ctx, it.file) } }, Modifier.weight(1f), enabled = busy == null, icon = Icons.Filled.Print)
            }
        }

        Card {
            Text("Güzergah haritası", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("Her seferin yolu ayrı sayfada · ${TrFormat.weekRange(week)}", color = C.Muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    if (busy == "r") "Hazırlanıyor…" else "PDF oluştur",
                    { gen("r", { c.reports.route(week) }) { c.reports.share(ctx, it.file, whatsapp = false) } },
                    Modifier.weight(1f), enabled = busy == null, icon = Icons.Filled.Map,
                )
                SecondaryButton("Yazdır", { gen("r", { c.reports.route(week) }) { c.reports.print(ctx, it.file) } }, Modifier.weight(1f), enabled = busy == null, icon = Icons.Filled.Print)
            }
        }

        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Aylık özet ve kazanç", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("${TrFormat.monthYear(month)} · ${monthSum?.trips?.size ?: 0} sefer", color = C.Muted, fontSize = 13.sp)
                }
                IconButton(onClick = { monthOffset-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Önceki ay", tint = C.Text) }
                IconButton(onClick = { monthOffset++ }, enabled = monthOffset < 0) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Sonraki ay", tint = if (monthOffset < 0) C.Text else C.Border)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    if (busy == "m") "Hazırlanıyor…" else "PDF oluştur",
                    { gen("m", { c.reports.monthly(month) }) { c.reports.share(ctx, it.file, whatsapp = false) } },
                    Modifier.weight(1f), enabled = busy == null, icon = Icons.Filled.PictureAsPdf,
                )
                SecondaryButton("WhatsApp", { gen("m", { c.reports.monthly(month) }) { c.reports.share(ctx, it.file, whatsapp = true) } }, Modifier.weight(1f), enabled = busy == null, icon = Icons.AutoMirrored.Filled.Send)
            }
        }

        if (busy != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(color = C.Amber)
                Text("PDF hazırlanıyor…", color = C.Muted)
            }
        }

        // Yedek bilgisi
        val lastBackup = remember(backupTick) { c.prefs.lastBackupTime }
        val lastName = remember(backupTick) { c.prefs.lastBackupName }
        val lastErr = remember(backupTick) { c.prefs.lastBackupError }
        Card {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.Backup, null, tint = C.Green)
                Column(Modifier.weight(1f)) {
                    Text(
                        if (lastBackup > 0) "Son yedek: ${TrFormat.dateTime(lastBackup)}" else "Henüz yedek alınmadı",
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text("Belgeler/AtasoySefer · uygulama silinse de kalır", color = C.Muted, fontSize = 12.sp)
                    lastErr?.let { Text("Son hata: $it", color = C.Red, fontSize = 12.sp) }
                    if (lastName != null && lastErr == null) Text(lastName, color = C.Muted, fontSize = 11.sp)
                }
            }
            SecondaryButton(if (busy == "b") "Yedekleniyor…" else "Şimdi yedekle", {
                if (busy == null) {
                    busy = "b"
                    scope.launch {
                        try {
                            val p = c.backup.backupNow()
                            ctx.toast("Yedek alındı: $p")
                        } catch (e: Exception) {
                            ctx.toast("Yedek alınamadı: ${e.message}", true)
                        } finally {
                            busy = null
                            backupTick++
                        }
                    }
                }
            }, Modifier.fillMaxWidth(), enabled = busy == null)
        }
        Spacer(Modifier.height(8.dp))
    }
}
