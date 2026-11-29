package com.atasoy.sefer.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.atasoy.sefer.container
import com.atasoy.sefer.core.Money
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.AppSettings
import com.atasoy.sefer.data.Port
import com.atasoy.sefer.data.Trip
import com.atasoy.sefer.data.TripException
import com.atasoy.sefer.data.learned
import com.atasoy.sefer.data.totalDistanceM
import com.atasoy.sefer.domain.PortRegion
import com.atasoy.sefer.domain.TripStatus
import com.atasoy.sefer.domain.WorkDay
import com.atasoy.sefer.location.LiveLocation
import com.atasoy.sefer.location.LocationHelper
import com.atasoy.sefer.service.ServiceStarter
import com.atasoy.sefer.ui.AppTextField
import com.atasoy.sefer.ui.BigButton
import com.atasoy.sefer.ui.Card
import com.atasoy.sefer.ui.Routes
import com.atasoy.sefer.ui.SectionLabel
import com.atasoy.sefer.ui.StatTile
import com.atasoy.sefer.ui.StatusPill
import com.atasoy.sefer.ui.rememberNow
import com.atasoy.sefer.ui.theme.C
import kotlinx.coroutines.launch

private data class StartRequest(val portId: Long?, val ad: String? = null, val desc: String? = null, val save: Boolean = false)

@Composable
fun HomeScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val c = ctx.container
    val scope = rememberCoroutineScope()
    val ports by c.ports.ports.collectAsStateWithLifecycle(emptyList())
    val active by c.trips.active.collectAsStateWithLifecycle(null)
    val settings by c.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val next by remember { c.tariffs.nextPrice() }.collectAsStateWithLifecycle(null)
    val running by LiveLocation.serviceRunning.collectAsStateWithLifecycle()
    val now = rememberNow(30_000)
    val today = WorkDay.dateOf(now, settings.gunBaslangicSaati)
    val summary by remember(today, settings.gunBaslangicSaati) {
        c.earnings.observe(today, today.plusDays(1), settings.gunBaslangicSaati)
    }.collectAsStateWithLifecycle(null)

    var showOther by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<StartRequest?>(null) }

    fun doStart(r: StartRequest) {
        scope.launch {
            try {
                val fix = LiveLocation.lastFix.value?.takeIf { System.currentTimeMillis() - it.time < 60_000 }
                c.trips.startTrip(r.portId, r.ad, r.desc, r.save, fix)
                nav.navigate(Routes.ACTIVE) { launchSingleTop = true }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: TripException) {
                ctx.toast(e.message ?: "Hata")
            } catch (e: Exception) {
                com.atasoy.sefer.core.AppLog.w("Home", "Sefer baslatilamadi", e)
                ctx.toast("Sefer başlatılamadı: ${e.message ?: e.javaClass.simpleName}", true)
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        pending?.let { doStart(it) }
        pending = null
        if (!LocationHelper.hasAnyLocation(ctx)) ctx.toast("Konum izni olmadan sadece saatler kaydedilir, rota ve liman konumu kaydı çalışmaz.", true)
    }

    fun requestStart(r: StartRequest) {
        if (active != null) {
            ctx.toast("Önce mevcut seferi bitirin.")
            return
        }
        if (!LocationHelper.hasFine(ctx)) {
            pending = r
            permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        } else {
            doStart(r)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Baslik
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(C.Amber),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.LocalShipping, null, tint = C.Bg) }
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text("Atasoy Sefer", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                Text(TrFormat.longDate(WorkDay.dateOf(now, 0)), fontSize = 12.sp, color = C.Muted)
            }
            val a = active
            when {
                !LocationHelper.hasFine(ctx) -> Box(Modifier.clickable { nav.navigate(Routes.PERMISSIONS) }) { StatusPill("İzin gerekli", C.Amber, C.AmberBg) }
                a != null && running -> StatusPill("Kayıt sürüyor", C.Green, C.GreenBg)
                a != null -> Box(Modifier.clickable { ServiceStarter.start(ctx) }) { StatusPill("Kayıt başlat", C.Red, C.RedBg) }
                else -> StatusPill("Kayıt hazır", C.Green, C.GreenBg)
            }
        }

        UpdateBanner()

        val a = active
        if (a != null) ActiveTripCard(a, now) { nav.navigate(Routes.ACTIVE) { launchSingleTop = true } }

        // Bugunun ozeti
        Card {
            val sum = summary
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text("Bugün", fontSize = 12.sp, color = C.Muted)
                    Text(Money.format(sum?.earned ?: 0), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                }
                Text("${sum?.trips?.size ?: 0} sefer tamam", fontSize = 13.sp, color = C.Muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val done = sum?.trips.orEmpty().sortedBy { it.baslangicZamani }.takeLast(2)
                done.forEach { t ->
                    StatTile("${t.donemSirasi ?: "-"}. sefer", Money.format(t.ucretKurus ?: 0), Modifier.weight(1f))
                }
                val n = next
                if (n != null) {
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(C.AmberBg)
                            .border(1.dp, C.Amber, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(if (active != null) "Bu sefer" else "Sıradaki", fontSize = 11.sp, color = C.AmberSoft)
                        Text(Money.format(n.kurus), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = C.Amber)
                    }
                }
                repeat((2 - done.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
            }
        }

        // Liman izgarasi
        Text("Nereye gidiyorsun?", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        val visible = ports.filter { !it.gizli }
        val groups = listOf(
            PortRegion.ISTANBUL to "İstanbul · Ambarlı",
            PortRegion.TEKIRDAG to "Tekirdağ",
            PortRegion.DIGER to "Diğer yerler",
        )
        val disabled = active != null
        for ((region, label) in groups) {
            val list = visible.filter { it.bolge == region }
            if (list.isNotEmpty()) {
                SectionLabel(label)
                PortGrid(list, disabled, showOtherTile = false, onPort = { requestStart(StartRequest(it.id)) }, onOther = {})
            }
        }
        // "Diger yer" her zaman en altta
        PortGrid(emptyList(), disabled, showOtherTile = true, onPort = {}, onOther = {
            if (active != null) ctx.toast("Önce mevcut seferi bitirin.") else showOther = true
        })
        Spacer(Modifier.height(8.dp))
    }

    if (showOther) {
        OtherPlaceDialog(onDismiss = { showOther = false }) { ad, desc, save ->
            showOther = false
            requestStart(StartRequest(null, ad, desc, save))
        }
    }
}

@Composable
private fun PortGrid(ports: List<Port>, disabled: Boolean, showOtherTile: Boolean, onPort: (Port) -> Unit, onOther: () -> Unit) {
    val cells: List<Port?> = if (showOtherTile) ports + listOf(null) else ports
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cells.chunked(2).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { p ->
                    if (p != null) {
                        PortTile(p, disabled, Modifier.weight(1f)) { onPort(p) }
                    } else {
                        Row(
                            Modifier
                                .weight(1f)
                                .height(64.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .dashedBorder(C.BorderDashed, 14.dp)
                                .clickable(onClick = onOther)
                                .alpha(if (disabled) 0.4f else 1f)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Add, null, tint = C.Amber)
                            Text("Diğer yer", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PortTile(p: Port, disabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .height(64.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(C.Surface)
            .border(1.dp, C.Border, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .alpha(if (disabled) 0.4f else 1f)
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(p.ad, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.learned) {
            Text("Konum öğrenildi", fontSize = 11.sp, color = C.Green)
        } else {
            Text("VARDIM ile kaydedilir", fontSize = 11.sp, color = C.Muted)
        }
    }
}

@Composable
private fun ActiveTripCard(t: Trip, now: Long, onOpen: () -> Unit) {
    val (label, color) = when (t.durum) {
        TripStatus.YOLDA -> "YOLDA" to C.Amber
        TripStatus.LIMANDA -> "LİMANDA" to C.Blue
        TripStatus.DONUSTE -> "DÖNÜŞTE" to C.Green
        else -> t.durum.label to C.Muted
    }
    Card(bg = C.Surface, border = color, onClick = onOpen) {
        Text("AKTİF SEFER · $label", color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text(t.hedefAdi, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Çıkış", TrFormat.time(t.baslangicZamani), Modifier.weight(1f))
            StatTile("Süre", TrFormat.duration(now - t.baslangicZamani), Modifier.weight(1f))
            StatTile("Km", TrFormat.km(t.totalDistanceM), Modifier.weight(1f))
        }
        BigButton(
            when (t.durum) {
                TripStatus.YOLDA -> "Sefer ekranı · VARDIM"
                TripStatus.LIMANDA -> "Sefer ekranı · Limandan çıktım"
                else -> "Sefer ekranı · Seferi bitir"
            },
            onClick = onOpen,
            color = color,
            height = 56,
        )
    }
}

@Composable
private fun OtherPlaceDialog(onDismiss: () -> Unit, onStart: (String, String, Boolean) -> Unit) {
    val ctx = LocalContext.current
    var ad by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var save by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text("Diğer yer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(ad, { ad = it }, "Yer adı (zorunlu)")
                AppTextField(desc, { desc = it }, "Açıklama (ör. firma, depo)", singleLine = false)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { save = !save }) {
                    Checkbox(save, { save = it }, colors = CheckboxDefaults.colors(checkedColor = C.Amber, checkmarkColor = C.Bg))
                    Text("Bu yeri liman listesine ekle", fontSize = 14.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (ad.isBlank()) ctx.toast("Yer adını yazın.") else onStart(ad, desc, save)
            }) { Text("Seferi başlat", color = C.Amber, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç", color = C.Muted) } },
    )
}
