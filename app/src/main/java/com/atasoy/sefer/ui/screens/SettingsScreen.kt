package com.atasoy.sefer.ui.screens

import android.content.Context
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.atasoy.sefer.BuildConfig
import com.atasoy.sefer.container
import com.atasoy.sefer.core.Money
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.AppSettings
import com.atasoy.sefer.data.learned
import com.atasoy.sefer.domain.PayPeriod
import com.atasoy.sefer.domain.TariffDef
import com.atasoy.sefer.domain.TierDef
import com.atasoy.sefer.location.LocationHelper
import com.atasoy.sefer.service.ServiceStarter
import com.atasoy.sefer.ui.AppTextField
import com.atasoy.sefer.ui.Card
import com.atasoy.sefer.ui.ConfirmDialog
import com.atasoy.sefer.ui.InfoRow
import com.atasoy.sefer.ui.Routes
import com.atasoy.sefer.ui.ScreenTitle
import com.atasoy.sefer.ui.SecondaryButton
import com.atasoy.sefer.ui.SectionLabel
import com.atasoy.sefer.ui.TextInputDialog
import com.atasoy.sefer.ui.theme.C
import kotlinx.coroutines.launch

private enum class Dlg { NONE, TARIFF, PERIOD, DAYSTART, RADIUS, DRIVER, PLATE, FIRM }

fun isIgnoringBattery(ctx: Context): Boolean = try {
    (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
} catch (e: Exception) {
    false
}

@Composable
fun SettingsScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val c = ctx.container
    val scope = rememberCoroutineScope()
    val s by c.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val tariff by c.tariffs.current.collectAsStateWithLifecycle(null)
    val ports by c.ports.ports.collectAsStateWithLifecycle(emptyList())
    var dlg by remember { mutableStateOf(Dlg.NONE) }
    var busy by remember { mutableStateOf<String?>(null) }
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var tick by remember { mutableIntStateOf(0) }

    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restoreUri = uri
    }

    fun save(f: (AppSettings) -> AppSettings) {
        scope.launch {
            try {
                c.settings.update(f)
            } catch (e: Exception) {
                ctx.toast("Kaydedilemedi: ${e.message}")
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenTitle("Ayarlar")
        UpdateBanner()

        val t = tariff
        SectionLabel("Ücret tarifesi")
        Card(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            val tiers = t?.tiers?.sortedBy { it.fromSira }.orEmpty()
            val first = tiers.getOrNull(0)
            val second = tiers.getOrNull(1)
            if (first != null && second != null) {
                InfoRow(if (second.fromSira == 3) "1. ve 2. sefer" else "1.–${second.fromSira - 1}. sefer", Money.format(first.kurus), onClick = { dlg = Dlg.TARIFF })
                InfoRow("${second.fromSira}. sefer ve sonrası", Money.format(second.kurus), onClick = { dlg = Dlg.TARIFF })
            } else if (first != null) {
                InfoRow("Her sefer", Money.format(first.kurus), onClick = { dlg = Dlg.TARIFF })
            }
            InfoRow("Sayaç sıfırlanır", t?.period?.label ?: "—", onClick = { dlg = Dlg.TARIFF })
            InfoRow("Gün başlangıç saati", "%02d:00".format(s.gunBaslangicSaati), onClick = { dlg = Dlg.DAYSTART })
        }
        Text("Gece seferleri için: gün başlangıcı 04:00 ise 03:30'da başlayan sefer önceki güne sayılır.", color = C.Muted, fontSize = 12.sp)

        SectionLabel("Arka planda çalışma")
        val resumeTick = rememberResumeTick()
        Card(onClick = { nav.navigate(Routes.PERMISSIONS) }, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            CheckRow("Konum izni: Her zaman", LocationHelper.hasFine(ctx) && LocationHelper.hasBackground(ctx))
            CheckRow("Pil kısıtlaması kapalı", isIgnoringBattery(ctx))
            CheckRow("Uyutulmayan uygulamalarda (elle kontrol)", c.prefs.oemGuideSeen)
            CheckRow("Telefon açılınca başlat", true)
            Text("İzinler ve pil ayarları için dokunun", color = C.Amber, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
            if (resumeTick < 0) Text("")
        }

        SectionLabel("Limanlar ve sürücü")
        Card(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            InfoRow("Limanları yönet", "${ports.count { it.learned }} / ${ports.count { !it.gizli }} öğrenildi", onClick = { nav.navigate(Routes.PORTS) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = C.Muted)
            }
            InfoRow("Varış algılama alanı", "${s.varsayilanYaricapM} m", onClick = { dlg = Dlg.RADIUS })
            SwitchRow("Otomatik varış", s.otomatikVaris) { v -> save { it.copy(otomatikVaris = v) } }
            SwitchRow("Limandan çıkışı otomatik kaydet", s.otomatikLimanCikis) { v -> save { it.copy(otomatikLimanCikis = v) } }
            SwitchRow("Sesli uyarı", s.sesliUyari) { v -> save { it.copy(sesliUyari = v) } }
            InfoRow("Sürücü", s.surucuAdi.ifBlank { "—" }, onClick = { dlg = Dlg.DRIVER })
            InfoRow("Plaka", s.plaka.ifBlank { "Ekle" }, onClick = { dlg = Dlg.PLATE })
            InfoRow("Firma (raporda)", s.firmaAdi.ifBlank { "—" }, onClick = { dlg = Dlg.FIRM })
        }

        SectionLabel("Yedekleme")
        val lastBackup by c.backup.lastBackup.collectAsStateWithLifecycle()
        val lastErr by c.backup.lastError.collectAsStateWithLifecycle()
        Card {
            Text(
                if (lastBackup > 0) "Son yedek: ${TrFormat.dateTime(lastBackup)}" else "Henüz yedek alınmadı",
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Her 30 dakikada bir ve her sefer/ödeme değişikliğinden sonra otomatik yedek. Hep aynı dosyanın üzerine yazılır: " +
                    "${com.atasoy.sefer.backup.BackupManager.DISPLAY_PATH} (uygulama silinse de kalır).",
                color = C.Muted, fontSize = 12.sp,
            )
            lastErr?.let { Text("Son yedek hatası: $it", color = C.Red, fontSize = 12.sp) }
            SecondaryButton(if (busy == "b") "Yedekleniyor…" else "Şimdi yedekle", {
                if (busy == null) {
                    busy = "b"
                    scope.launch {
                        try {
                            c.backup.backupNow()
                            ctx.toast("Yedek alındı: ${com.atasoy.sefer.backup.BackupManager.DISPLAY_PATH}")
                        } catch (e: Exception) {
                            ctx.toast("Yedek alınamadı: ${e.message}", true)
                        } finally {
                            busy = null
                            tick++
                        }
                    }
                }
            }, Modifier.fillMaxWidth(), enabled = busy == null)
            SecondaryButton("Yedeği paylaş (WhatsApp, e-posta)", {
                if (busy == null) {
                    busy = "s"
                    scope.launch {
                        try {
                            val f = c.backup.exportForShare()
                            c.reports.shareFile(ctx, f, "application/zip")
                        } catch (e: Exception) {
                            ctx.toast("Hata: ${e.message}")
                        } finally {
                            busy = null
                        }
                    }
                }
            }, Modifier.fillMaxWidth(), enabled = busy == null)
            SecondaryButton(if (busy == "r") "Geri yükleniyor…" else "Yedekten geri yükle", {
                restorePicker.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed", "*/*"))
            }, Modifier.fillMaxWidth(), enabled = busy == null, color = C.Amber)
        }

        SectionLabel("Hata kayıtları")
        Card(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            InfoRow("Hata kayıtları", "Görüntüle / paylaş / sil", onClick = { nav.navigate(Routes.LOGS) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = C.Muted)
            }
        }

        SectionLabel("Sürüm ve güncelleme")
        Card {
            InfoRow("Sürüm", "${BuildConfig.VERSION_NAME} (kod ${BuildConfig.VERSION_CODE})")
            if (!BuildConfig.AUTO_UPDATE) {
                Text("Bu bir test (debug) sürümüdür; otomatik güncelleme yalnızca imzalı sürümde çalışır. İmzalı sürüm ayrı uygulama olarak kurulur, verileri yedekle → geri yükle ile taşıyın.", color = C.Muted, fontSize = 12.sp)
            }
            SecondaryButton("Güncellemeleri denetle", {
                scope.launch { c.updates.check(notify = false) }
            }, Modifier.fillMaxWidth())
            UpdateBanner(showUpToDate = true)
        }
        Spacer(Modifier.height(12.dp))
    }

    when (dlg) {
        Dlg.TARIFF -> TariffDialog(tariff, onDismiss = { dlg = Dlg.NONE }) { tiers, period, past ->
            scope.launch {
                try {
                    val from = c.tariffs.save(tiers, period, past)
                    c.trips.recalcFrom(from)
                    ctx.toast(if (past) "Tarife tüm seferlere uygulandı." else "Yeni tarife bugünden itibaren geçerli.")
                } catch (e: Exception) {
                    ctx.toast("Tarife kaydedilemedi: ${e.message}")
                }
            }
        }
        Dlg.DAYSTART -> ChoiceDialog("Gün başlangıç saati", (0..8).map { "%02d:00".format(it) }, s.gunBaslangicSaati, { dlg = Dlg.NONE }) { i ->
            save { it.copy(gunBaslangicSaati = i) }
        }
        Dlg.RADIUS -> RadiusDialog(s.varsayilanYaricapM, { dlg = Dlg.NONE }) { r -> save { it.copy(varsayilanYaricapM = r) } }
        Dlg.DRIVER -> TextInputDialog("Sürücü adı", "Ad soyad", s.surucuAdi, { dlg = Dlg.NONE }) { v -> save { it.copy(surucuAdi = v.trim()) } }
        Dlg.PLATE -> TextInputDialog("Plaka", "ör. 34 ABC 123", s.plaka, { dlg = Dlg.NONE }) { v -> save { it.copy(plaka = v.trim().uppercase()) } }
        Dlg.FIRM -> TextInputDialog("Firma adı", "Raporda görünür", s.firmaAdi, { dlg = Dlg.NONE }) { v -> save { it.copy(firmaAdi = v.trim()) } }
        else -> Unit
    }

    restoreUri?.let { uri ->
        ConfirmDialog(
            "Yedekten geri yüklensin mi?",
            "Telefondaki mevcut tüm sefer, ödeme ve liman verileri seçilen yedektekilerle değiştirilecek. Önce mevcut verinin güvenlik yedeği alınır.",
            "Geri yükle",
            onConfirm = {
                busy = "r"
                c.appScope.launch {
                    val msg = try {
                        val r = c.backup.restore(uri)
                        ServiceStarter.ensureRunning(ctx)
                        "Geri yüklendi: ${r.trips} sefer, ${r.points} konum noktası."
                    } catch (e: Exception) {
                        "Geri yükleme başarısız: ${e.message}"
                    }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        ctx.toast(msg, true)
                        busy = null
                        tick++
                    }
                }
            },
            onDismiss = { restoreUri = null },
        )
    }
}

@Composable
private fun CheckRow(label: String, ok: Boolean) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 14.sp)
        Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.Error, null, tint = if (ok) C.Green else C.Red)
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = C.Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedThumbColor = C.Bg, checkedTrackColor = C.Amber))
    }
}

@Composable
private fun ChoiceDialog(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { i, o ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                onPick(i)
                                onDismiss()
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(i == selected, {
                            onPick(i)
                            onDismiss()
                        }, colors = RadioButtonDefaults.colors(selectedColor = C.Amber))
                        Text(o)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Kapat", color = C.Muted) } },
    )
}

@Composable
private fun RadiusDialog(current: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var v by remember { mutableFloatStateOf(current.toFloat()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text("Varış algılama alanı") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${(v / 50).toInt() * 50} m", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.Amber)
                Slider(
                    value = v, onValueChange = { v = it }, valueRange = 200f..1500f, steps = 25,
                    colors = SliderDefaults.colors(thumbColor = C.Amber, activeTrackColor = C.Amber),
                )
                Text("Liman merkezine bu mesafeden yakın olunca varış otomatik kaydedilir. Önerilen: 400–800 m.", color = C.Muted, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave((v / 50).toInt() * 50)
                onDismiss()
            }) { Text("Kaydet", color = C.Amber, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç", color = C.Muted) } },
    )
}

@Composable
private fun TariffDialog(current: TariffDef?, onDismiss: () -> Unit, onSave: (List<TierDef>, PayPeriod, Boolean) -> Unit) {
    val ctx = LocalContext.current
    val tiers = current?.tiers?.sortedBy { it.fromSira }.orEmpty()
    var low by remember { mutableStateOf(Money.format(tiers.getOrNull(0)?.kurus ?: 51000L, suffix = "")) }
    var high by remember { mutableStateOf(Money.format(tiers.getOrNull(1)?.kurus ?: tiers.getOrNull(0)?.kurus ?: 102000L, suffix = "")) }
    var from by remember { mutableStateOf((tiers.getOrNull(1)?.fromSira ?: 3).toString()) }
    var period by remember { mutableStateOf(current?.period ?: PayPeriod.GUNLUK) }
    var past by remember { mutableStateOf(false) }
    var confirmPast by remember { mutableStateOf(false) }

    fun submit() {
        val l = Money.parse(low)
        val hgh = Money.parse(high)
        val f = from.trim().toIntOrNull()
        if (l == null || hgh == null || f == null || f < 1 || f > 50) {
            ctx.toast("Tutarları ve sefer sırasını kontrol edin.")
            return
        }
        val list = if (f <= 1) listOf(TierDef(1, hgh)) else listOf(TierDef(1, l), TierDef(f, hgh))
        onSave(list, period, past)
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text("Ücret tarifesi") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(low, { low = it }, "İlk seferlerin ücreti (TL)", keyboard = KeyboardType.Decimal)
                AppTextField(from, { from = it }, "Yüksek ücret kaçıncı seferden itibaren", keyboard = KeyboardType.Number)
                AppTextField(high, { high = it }, "Yüksek ücret (TL)", keyboard = KeyboardType.Decimal)
                Text("Sayaç sıfırlanma periyodu", color = C.Muted, fontSize = 13.sp)
                PayPeriod.entries.forEach { p ->
                    Row(Modifier.fillMaxWidth().clickable { period = p }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(period == p, { period = p }, colors = RadioButtonDefaults.colors(selectedColor = C.Amber))
                        Text(
                            when (p) {
                                PayPeriod.GUNLUK -> "Günlük (her gün sıfırlanır)"
                                PayPeriod.HAFTALIK -> "Haftalık (Pazartesi sıfırlanır)"
                                PayPeriod.YILLIK -> "Yıllık"
                            },
                        )
                    }
                }
                HorizontalDivider(color = C.Border)
                Row(Modifier.fillMaxWidth().clickable { past = !past }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(past, { past = it }, colors = CheckboxDefaults.colors(checkedColor = C.Amber, checkmarkColor = C.Bg))
                    Text("Geçmiş seferlere de uygula", fontSize = 14.sp)
                }
                Text(
                    if (past) "Tüm eski seferlerin ücreti yeniden hesaplanır." else "Yeni tarife bugünden itibaren geçerli olur; eski seferler eski fiyatını korur.",
                    color = C.Muted, fontSize = 12.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (past) confirmPast = true else submit() }) { Text("Kaydet", color = C.Amber, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç", color = C.Muted) } },
    )
    if (confirmPast) {
        ConfirmDialog(
            "Geçmiş seferler değişecek",
            "Tüm eski seferlerin ücreti bu tarifeyle yeniden hesaplanacak. Emin misiniz?",
            "Uygula",
            onConfirm = { submit() },
            onDismiss = { confirmPast = false },
        )
    }
}
