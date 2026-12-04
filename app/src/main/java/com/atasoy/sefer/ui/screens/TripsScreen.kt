package com.atasoy.sefer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.atasoy.sefer.container
import com.atasoy.sefer.core.Money
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.AppSettings
import com.atasoy.sefer.data.Trip
import com.atasoy.sefer.data.beklemeMs
import com.atasoy.sefer.data.counted
import com.atasoy.sefer.data.totalDistanceM
import com.atasoy.sefer.data.yolSuresiMs
import com.atasoy.sefer.domain.EventType
import com.atasoy.sefer.domain.TripStatus
import com.atasoy.sefer.domain.WorkDay
import com.atasoy.sefer.map.MapMarker
import com.atasoy.sefer.map.OsmRouteMap
import com.atasoy.sefer.ui.AppTextField
import com.atasoy.sefer.ui.BackTopBar
import com.atasoy.sefer.ui.Card
import com.atasoy.sefer.ui.ConfirmDialog
import com.atasoy.sefer.ui.InfoRow
import com.atasoy.sefer.ui.Routes
import com.atasoy.sefer.ui.ScreenTitle
import com.atasoy.sefer.ui.SecondaryButton
import com.atasoy.sefer.ui.SectionLabel
import com.atasoy.sefer.ui.theme.C
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripsScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val c = ctx.container
    val scope = rememberCoroutineScope()
    val trips by remember { c.trips.history(1000) }.collectAsStateWithLifecycle(emptyList())
    val photoCounts by c.photos.counts.collectAsStateWithLifecycle(emptyMap())
    val settings by c.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val grouped = remember(trips, settings.gunBaslangicSaati) {
        trips.groupBy { WorkDay.dateOf(it.baslangicZamani, settings.gunBaslangicSaati) }
    }
    var menuFor by remember { mutableStateOf<Trip?>(null) }
    var deleteFor by remember { mutableStateOf<Trip?>(null) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "title") { ScreenTitle("Seferler") }
        if (trips.isEmpty()) {
            item(key = "empty") {
                Column {
                    Spacer(Modifier.height(40.dp))
                    EmptyState("Henüz sefer yok", "Ana sayfadan bir liman seçerek ilk seferinizi başlatın.")
                }
            }
        } else {
            item(key = "hint") {
                Text("Silmek için kaydı sola kaydırın veya basılı tutun.", color = C.Muted, fontSize = 12.sp)
            }
        }
        grouped.forEach { (day, list) ->
            item(key = "h$day") {
                val total = list.filter { it.counted }.sumOf { it.ucretKurus ?: 0L }
                val n = list.count { it.counted }
                Row(Modifier.padding(top = 10.dp)) {
                    SectionLabel(TrFormat.dayShort(day) + " ${day.year}", Modifier.weight(1f))
                    Text("$n sefer · ${Money.format(total)}", color = C.Muted, fontSize = 12.sp)
                }
            }
            items(list, key = { "t${it.id}" }) { t ->
                val dismiss = rememberSwipeToDismissBoxState(
                    confirmValueChange = { v ->
                        if (v == SwipeToDismissBoxValue.EndToStart) deleteFor = t
                        false // satir yerine geri doner; silme onay diyalogundan sonra yapilir
                    },
                )
                SwipeToDismissBox(
                    state = dismiss,
                    enableDismissFromStartToEnd = false,
                    backgroundContent = {
                        Row(
                            Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(16.dp))
                                .background(C.RedBg)
                                .padding(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Sil", color = C.Red, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Filled.Delete, null, tint = C.Red)
                        }
                    },
                ) {
                    TripRow(
                        t,
                        photoCount = photoCounts[t.id] ?: 0,
                        onClick = { nav.navigate(if (t.durum.isActive) Routes.ACTIVE else Routes.trip(t.id)) { launchSingleTop = true } },
                        onLongClick = { menuFor = t },
                    )
                }
            }
        }
    }

    menuFor?.let { t ->
        AlertDialog(
            onDismissRequest = { menuFor = null },
            containerColor = C.Surface,
            title = { Text(t.hedefAdi) },
            text = { Text("${TrFormat.dateTime(t.baslangicZamani)} · ${t.durum.label}", color = C.Muted) },
            confirmButton = {
                TextButton(onClick = {
                    menuFor = null
                    deleteFor = t
                }) { Text("Sil", color = C.Red, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    menuFor = null
                    nav.navigate(if (t.durum.isActive) Routes.ACTIVE else Routes.trip(t.id)) { launchSingleTop = true }
                }) { Text("Aç", color = C.Amber) }
            },
        )
    }
    deleteFor?.let { t ->
        ConfirmDialog(
            "Bu kaydı silmek istiyor musun? Geri alınamaz.",
            "${t.hedefAdi} · ${TrFormat.dateTime(t.baslangicZamani)}\nAynı dönemdeki seferlerin ücret sırası yeniden hesaplanır.",
            "Sil",
            onConfirm = {
                scope.launch {
                    try {
                        c.trips.deleteTrip(t.id)
                        ctx.toast("Sefer silindi.")
                    } catch (e: Exception) {
                        ctx.toast("Silinemedi: ${e.message}")
                    }
                }
            },
            onDismiss = { deleteFor = null },
            destructive = true,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TripRow(t: Trip, photoCount: Int, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(C.Surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(t.hedefAdi, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val times = "${TrFormat.time(t.baslangicZamani)} → ${TrFormat.time(t.varisZamani)} · bekleme ${TrFormat.duration(t.beklemeMs)}"
            Text(times, color = C.Muted, fontSize = 12.sp)
            val extra = listOfNotNull(t.konteynerNo, if (photoCount > 0) "📷 $photoCount" else null)
            if (extra.isNotEmpty()) Text(extra.joinToString(" · "), color = C.Muted, fontSize = 12.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            when {
                t.durum.isActive -> Text(t.durum.label, color = C.Amber, fontWeight = FontWeight.Bold)
                t.durum == TripStatus.IPTAL -> Text("İptal", color = C.Red, fontWeight = FontWeight.SemiBold)
                t.counted -> Text(Money.format(t.ucretKurus ?: 0), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                else -> Text("Ücrete dahil değil", color = C.Muted, fontSize = 12.sp)
            }
            Text(TrFormat.km(t.totalDistanceM), color = C.Muted, fontSize = 12.sp)
        }
    }
}

@Composable
fun TripDetailScreen(id: Long, nav: NavHostController) {
    val ctx = LocalContext.current
    val c = ctx.container
    val scope = rememberCoroutineScope()
    val trip by remember(id) { c.trips.observe(id) }.collectAsStateWithLifecycle(null)
    val points by remember(id) { c.trips.points(id) }.collectAsStateWithLifecycle(emptyList())
    val events by remember(id) { c.trips.events(id) }.collectAsStateWithLifecycle(emptyList())
    var editInfo by remember { mutableStateOf(false) }
    var editPrice by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        BackTopBar("Sefer detayı") { nav.popBackStack() }
        val t = trip ?: return@Column
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(t.hedefAdi, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("${TrFormat.longDate(WorkDay.dateOf(t.baslangicZamani, 0))} · ${t.durum.label}", color = C.Muted)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(20.dp)),
            ) {
                val markers = buildList {
                    val first = points.firstOrNull()
                    val last = points.lastOrNull()
                    val sLat = t.baslangicLat ?: first?.lat
                    val sLng = t.baslangicLng ?: first?.lng
                    if (sLat != null && sLng != null) add(MapMarker(sLat, sLng, "Çıkış", 0xFF3DDC97.toInt()))
                    if (t.varisLat != null && t.varisLng != null) add(MapMarker(t.varisLat, t.varisLng, "Varış", 0xFF4EA8FF.toInt()))
                    val eLat = t.bitisLat ?: last?.lat
                    val eLng = t.bitisLng ?: last?.lng
                    if (eLat != null && eLng != null) add(MapMarker(eLat, eLng, "Bitiş", 0xFFFF5D5D.toInt()))
                }
                OsmRouteMap(points.map { GeoPoint(it.lat, it.lng) }, markers, Modifier.fillMaxSize())
                if (points.isEmpty() && markers.isEmpty()) {
                    Text("Konum kaydı yok", color = C.Muted, modifier = Modifier.align(Alignment.Center))
                }
            }
            Card {
                InfoRow("Çıkış", TrFormat.time(t.baslangicZamani))
                InfoRow("Limana varış", TrFormat.time(t.varisZamani))
                InfoRow("Limandan çıkış", TrFormat.time(t.limanCikisZamani))
                InfoRow("Sefer bitişi", TrFormat.time(t.bitisZamani))
                InfoRow("Yol süresi", TrFormat.duration(t.yolSuresiMs))
                InfoRow("Limanda bekleme", TrFormat.duration(t.beklemeMs), valueColor = C.Blue)
                InfoRow("Toplam süre", TrFormat.duration(t.bitisZamani?.let { it - t.baslangicZamani }))
                InfoRow("Gidiş / dönüş", "${TrFormat.km(t.gidisMesafeM)} / ${TrFormat.km(t.donusMesafeM)}")
                if (t.kesintiSayisi > 0) InfoRow("Kayıt kesintisi", "${t.kesintiSayisi} kez", valueColor = C.Amber)
            }
            Card {
                InfoRow(
                    "Ücret",
                    when {
                        t.durum != TripStatus.TAMAMLANDI -> "—"
                        !t.ucreteDahil -> "dahil değil"
                        else -> Money.format(t.ucretKurus ?: 0) + (if (t.ucretManuel) " (elle)" else " · ${t.donemSirasi ?: "-"}. sefer")
                    },
                    valueColor = C.Amber,
                    onClick = if (t.durum == TripStatus.TAMAMLANDI) ({ editPrice = true }) else null,
                )
                if (t.durum == TripStatus.TAMAMLANDI) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Ücrete dahil", color = C.Muted, modifier = Modifier.weight(1f))
                        Switch(
                            checked = t.ucreteDahil,
                            onCheckedChange = { v -> scope.launch { c.trips.setIncluded(t.id, v) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = C.Bg, checkedTrackColor = C.Amber),
                        )
                    }
                }
                InfoRow("Konteyner no", t.konteynerNo ?: "—", onClick = { editInfo = true })
                InfoRow("Not", t.notMetni ?: "—", onClick = { editInfo = true })
                t.hedefAciklama?.let { InfoRow("Açıklama", it) }
            }
            TripPhotosSection(t.id, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Düzenle", { editInfo = true }, Modifier.weight(1f), icon = Icons.Filled.Edit)
                SecondaryButton(
                    if (busy) "Hazırlanıyor…" else "Güzergah PDF",
                    {
                        busy = true
                        scope.launch {
                            try {
                                val r = c.reports.routeSingle(t.id)
                                c.reports.share(ctx, r.file, whatsapp = false)
                            } catch (e: Exception) {
                                ctx.toast("PDF oluşturulamadı: ${e.message}")
                            } finally {
                                busy = false
                            }
                        }
                    },
                    Modifier.weight(1f),
                    enabled = !busy,
                    icon = Icons.Filled.PictureAsPdf,
                )
            }
            if (events.isNotEmpty()) {
                SectionLabel("Zaman çizelgesi")
                Card {
                    events.forEach { e ->
                        Row {
                            Text(TrFormat.time(e.zaman), color = C.Muted, fontSize = 13.sp, modifier = Modifier.width(56.dp))
                            Text(eventLabel(e.tip), fontSize = 13.sp)
                        }
                    }
                }
            }
            SecondaryButton("Sefer kaydını sil", { confirmDelete = true }, Modifier.fillMaxWidth(), color = C.Red, icon = Icons.Filled.Delete)
            Spacer(Modifier.height(16.dp))
        }

        if (editInfo) {
            EditInfoDialog(t.konteynerNo ?: "", t.notMetni ?: "", onDismiss = { editInfo = false }) { k, n ->
                scope.launch { c.trips.updateInfo(t.id, k, n) }
            }
        }
        if (editPrice) {
            PriceDialog(
                current = t.ucretKurus,
                onDismiss = { editPrice = false },
                onAuto = { scope.launch { c.trips.setManualPrice(t.id, null) } },
                onSave = { k -> scope.launch { c.trips.setManualPrice(t.id, k) } },
            )
        }
        if (confirmDelete) {
            ConfirmDialog(
                "Bu kaydı silmek istiyor musun? Geri alınamaz.",
                "Sefer listeden kaldırılır ve aynı dönemdeki seferlerin ücret sırası yeniden hesaplanır.",
                "Sil",
                onConfirm = {
                    scope.launch {
                        try {
                            c.trips.deleteTrip(t.id)
                            ctx.toast("Sefer silindi.")
                            nav.popBackStack()
                        } catch (e: Exception) {
                            ctx.toast("Silinemedi: ${e.message}")
                        }
                    }
                },
                onDismiss = { confirmDelete = false },
                destructive = true,
            )
        }
    }
}

private fun eventLabel(t: EventType): String = when (t) {
    EventType.OLUSTURULDU -> "Sefer başladı"
    EventType.BASLANGIC_KONUMU -> "Başlangıç konumu alındı"
    EventType.VARILDI -> "Limana varıldı"
    EventType.LIMANDAN_CIKILDI -> "Limandan çıkıldı"
    EventType.BITIRILDI -> "Sefer bitirildi"
    EventType.IPTAL_EDILDI -> "İptal edildi"
    EventType.SILINDI -> "Silindi"
    EventType.SERVIS_KESINTISI -> "Kayıt kesintisi"
    EventType.BILGI_DEGISTI -> "Bilgi düzenlendi"
    EventType.UCRET_DEGISTIRILDI -> "Ücret değiştirildi"
    EventType.GERI_ALINDI -> "Son adım geri alındı"
}

@Composable
private fun EditInfoDialog(k0: String, n0: String, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var k by remember { mutableStateOf(k0) }
    var n by remember { mutableStateOf(n0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text("Sefer bilgileri") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(k, { k = it }, "Konteyner no")
                AppTextField(n, { n = it }, "Not", singleLine = false)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(k, n)
                onDismiss()
            }) { Text("Kaydet", color = C.Amber, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç", color = C.Muted) } },
    )
}

@Composable
private fun PriceDialog(current: Long?, onDismiss: () -> Unit, onAuto: () -> Unit, onSave: (Long) -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(current?.let { Money.format(it, suffix = "") } ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text("Sefer ücreti") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(text, { text = it }, "Ücret (TL)", keyboard = KeyboardType.Decimal)
                Text("Elle girilen ücret otomatik hesaplamada değişmez.", color = C.Muted, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val k = Money.parse(text)
                if (k == null) {
                    ctx.toast("Geçerli bir tutar yazın.")
                } else {
                    onSave(k)
                    onDismiss()
                }
            }) { Text("Kaydet", color = C.Amber, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = {
                onAuto()
                onDismiss()
            }) { Text("Otomatiğe dön", color = C.Muted) }
        },
    )
}
