package com.atasoy.sefer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.atasoy.sefer.container
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.core.Money
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.AppSettings
import com.atasoy.sefer.data.NextPrice
import com.atasoy.sefer.data.Port
import com.atasoy.sefer.data.TripException
import com.atasoy.sefer.data.learned
import com.atasoy.sefer.data.totalDistanceM
import com.atasoy.sefer.domain.EventSource
import com.atasoy.sefer.domain.PayPeriod
import com.atasoy.sefer.domain.TripStatus
import com.atasoy.sefer.location.LiveLocation
import com.atasoy.sefer.location.LocationHelper
import com.atasoy.sefer.map.MapCircle
import com.atasoy.sefer.map.MapMarker
import com.atasoy.sefer.map.OsmRouteMap
import com.atasoy.sefer.ui.BigButton
import com.atasoy.sefer.ui.Card
import com.atasoy.sefer.ui.ConfirmDialog
import com.atasoy.sefer.ui.Routes
import com.atasoy.sefer.ui.SecondaryButton
import com.atasoy.sefer.ui.StatTile
import com.atasoy.sefer.ui.StatusPill
import com.atasoy.sefer.ui.TextInputDialog
import com.atasoy.sefer.ui.rememberNow
import com.atasoy.sefer.ui.theme.C
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint

private data class ActiveHolder(val trip: com.atasoy.sefer.data.Trip?)

@Composable
fun ActiveTripScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val c = ctx.container
    fun returnHome() {
        nav.navigate(Routes.HOME) {
            popUpTo(Routes.HOME) { inclusive = false }
            launchSingleTop = true
        }
    }

    val scope = rememberCoroutineScope()
    // null = henuz yuklenmedi (ilk karede "Aktif sefer yok" yanip sonmesin diye)
    val loaded by remember { c.trips.active.map { ActiveHolder(it) } }.collectAsStateWithLifecycle(null)
    val settings by c.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val period by c.tariffs.current.collectAsStateWithLifecycle(null)
    val live by LiveLocation.lastFix.collectAsStateWithLifecycle()
    val now = rememberNow(1000)
    var busy by remember { mutableStateOf(false) }
    var confirmFinishNoArrival by remember { mutableStateOf(false) }
    var confirmCancel by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmUndo by remember { mutableStateOf(false) }
    var editContainer by remember { mutableStateOf(false) }
    var editNote by remember { mutableStateOf(false) }

    val holder = loaded
    if (holder == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.Amber) }
        return
    }
    val trip = holder.trip
    if (trip == null) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EmptyState("Aktif sefer yok", "Ana sayfadan liman seçerek yeni sefer başlatın.")
            BigButton("Ana sayfa", onClick = { returnHome() })
        }
        return
    }

    val points by remember(trip.id) { c.trips.points(trip.id) }.collectAsStateWithLifecycle(emptyList())
    val port by produceState<Port?>(null, trip.portId, trip.durum) {
        value = try {
            trip.portId?.let { c.ports.get(it) }
        } catch (e: Exception) {
            AppLog.w("ActiveTrip", "port", e)
            null
        }
    }
    val estimate by produceState<NextPrice?>(null, trip.id, trip.durum) {
        value = try {
            c.trips.estimate(trip)
        } catch (e: Exception) {
            AppLog.w("ActiveTrip", "estimate", e)
            null
        }
    }

    fun act(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: TripException) {
                ctx.toast(e.message ?: "Hata")
            } catch (e: Exception) {
                AppLog.w("ActiveTrip", "islem hatasi", e)
                ctx.toast("İşlem yapılamadı: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                busy = false
            }
        }
    }

    fun arrive() = act {
        val fix = LocationHelper.currentFix(ctx, 12_000)
        val out = c.trips.markArrived(EventSource.MANUEL, fix)
        ctx.toast(learnMessage(out.trip.hedefAdi, out.learn), long = true)
    }

    fun leave() = act {
        val fix = LocationHelper.currentFix(ctx, 8_000)
        c.trips.markLeftPort(EventSource.MANUEL, fix)
    }

    fun finish() = act {
        val fix = LocationHelper.currentFix(ctx, 8_000)
        val t = c.trips.finishTrip(EventSource.MANUEL, fix)
        ctx.toast("Sefer tamamlandı · ${t.ucretKurus?.let { Money.format(it) } ?: ""}")
        returnHome()
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Harita
        Box(
            Modifier
                .fillMaxWidth()
                .height(300.dp),
        ) {
            val geo = remember(points) { points.map { GeoPoint(it.lat, it.lng) } }
            val markers = buildList {
                val sLat = trip.baslangicLat
                val sLng = trip.baslangicLng
                if (sLat != null && sLng != null) add(MapMarker(sLat, sLng, "Çıkış", 0xFF3DDC97.toInt()))
                val vLat = trip.varisLat
                val vLng = trip.varisLng
                if (vLat != null && vLng != null) add(MapMarker(vLat, vLng, "Varış", 0xFF4EA8FF.toInt()))
                live?.let { add(MapMarker(it.lat, it.lng, "Şu an", 0xFFFFB020.toInt())) }
            }
            val p = port
            val pLat = p?.merkezLat
            val pLng = p?.merkezLng
            val circles = if (p != null && pLat != null && pLng != null) {
                listOf(MapCircle(pLat, pLng, (p.yaricapM ?: settings.varsayilanYaricapM).toDouble(), 0xFF4EA8FF.toInt()))
            } else {
                emptyList()
            }
            OsmRouteMap(points = geo, markers = markers, circles = circles, follow = true, modifier = Modifier.fillMaxSize())
            Box(Modifier.padding(12.dp)) {
                StatusPill(if (LiveLocation.serviceRunning.collectAsStateWithLifecycle().value) "Canlı kayıt" else "Kayıt bekleniyor", C.Green, C.GreenBg)
            }
            Text(
                "© OpenStreetMap katkıcıları",
                fontSize = 10.sp,
                color = C.Muted,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .background(C.Bg.copy(alpha = 0.7f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }

        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val periodWord = when (period?.period) {
                PayPeriod.HAFTALIK -> "BU HAFTANIN"
                PayPeriod.YILLIK -> "BU YILIN"
                else -> "BUGÜNÜN"
            }
            val (stateLabel, stateColor) = when (trip.durum) {
                TripStatus.YOLDA -> "YOLDA" to C.Amber
                TripStatus.LIMANDA -> "VARILDI · ${TrFormat.time(trip.varisZamani)}" to C.Green
                TripStatus.DONUSTE -> "DÖNÜŞ YOLUNDA" to C.Blue
                else -> trip.durum.label to C.Muted
            }
            Text(
                "$stateLabel · $periodWord ${estimate?.sira ?: "-"}. SEFERİ",
                color = stateColor, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (trip.durum == TripStatus.LIMANDA) "${trip.hedefAdi}'a vardın" else trip.hedefAdi,
                        fontSize = 28.sp, fontWeight = FontWeight.Bold,
                    )
                    trip.hedefAciklama?.let { Text(it, color = C.Muted, fontSize = 14.sp) }
                }
                estimate?.let {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(C.AmberBg)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) { Text(Money.format(it.kurus), color = C.Amber, fontWeight = FontWeight.Bold, fontSize = 17.sp) }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Çıkış", TrFormat.time(trip.baslangicZamani), Modifier.weight(1f))
                when (trip.durum) {
                    TripStatus.YOLDA -> StatTile("Süre", TrFormat.duration(now - trip.baslangicZamani), Modifier.weight(1f))
                    TripStatus.LIMANDA -> StatTile("Bekleme", TrFormat.clock(now - (trip.varisZamani ?: now)), Modifier.weight(1f), valueColor = C.Blue)
                    else -> StatTile("Bekleme", TrFormat.duration((trip.limanCikisZamani ?: now) - (trip.varisZamani ?: now)), Modifier.weight(1f))
                }
                StatTile("Km", TrFormat.km(trip.totalDistanceM), Modifier.weight(1f))
            }
            if (trip.durum != TripStatus.YOLDA) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Varış", TrFormat.time(trip.varisZamani), Modifier.weight(1f))
                    StatTile("Yol süresi", TrFormat.duration(trip.varisZamani?.let { it - trip.baslangicZamani }), Modifier.weight(1f))
                    StatTile("Limandan çıkış", TrFormat.time(trip.limanCikisZamani), Modifier.weight(1f))
                }
            }

            val info = when {
                !LocationHelper.hasAnyLocation(ctx) -> "Konum izni yok: sadece saatler kaydediliyor. Ayarlar › İzinler'den açın."
                trip.durum == TripStatus.YOLDA && port?.learned == true -> "Uygulama kapansa da kayıt sürer. Limana girince otomatik \"Varıldı\" der."
                trip.durum == TripStatus.YOLDA && trip.portId != null -> "Bu limanın konumu ilk VARDIM'da öğrenilecek. Sonraki seferlerde varış otomatik algılanır."
                trip.durum == TripStatus.YOLDA -> "Vardığınızda VARDIM'a basın."
                trip.durum == TripStatus.LIMANDA -> "Limandan çıkınca bekleme süresi de yazılacak."
                else -> "Garaja / başlangıç noktasına dönünce seferi bitirin."
            }
            Text(info, color = C.Muted, fontSize = 13.sp)
            live?.let { Text("GPS doğruluğu: ±${it.accuracyM.toInt()} m", color = C.Muted, fontSize = 12.sp) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(trip.konteynerNo ?: "Konteyner no", { editContainer = true }, Modifier.weight(1f), icon = Icons.Filled.Inventory2)
                SecondaryButton(if (trip.notMetni != null) "Notu düzenle" else "Not ekle", { editNote = true }, Modifier.weight(1f), icon = Icons.Filled.Edit)
            }

            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(color = C.Amber)
                    Text("Konum alınıyor…", color = C.Muted)
                }
            }
            when (trip.durum) {
                TripStatus.YOLDA -> {
                    BigButton("VARDIM", onClick = { arrive() }, enabled = !busy, icon = Icons.Filled.Place, height = 76)
                    SecondaryButton("Seferi bitir (varış olmadan)", { confirmFinishNoArrival = true }, Modifier.fillMaxWidth(), color = C.Muted)
                }
                TripStatus.LIMANDA -> {
                    BigButton("Limandan çıktım, dönüş", onClick = { leave() }, enabled = !busy, color = C.Blue, height = 72)
                    SecondaryButton("Seferi bitir", { finish() }, Modifier.fillMaxWidth(), enabled = !busy, icon = Icons.Filled.CheckCircle)
                }
                TripStatus.DONUSTE -> {
                    BigButton("Seferi bitir", onClick = { finish() }, enabled = !busy, color = C.Green, icon = Icons.Filled.CheckCircle, height = 76)
                }
                else -> Unit
            }
            // Yanlis kayitlari duzeltme
            when (trip.durum) {
                TripStatus.LIMANDA -> SecondaryButton(
                    "Yanlış varış — geri al",
                    { confirmUndo = true },
                    Modifier.fillMaxWidth(),
                    enabled = !busy,
                    color = C.Amber,
                    icon = Icons.AutoMirrored.Filled.Undo,
                )
                TripStatus.DONUSTE -> SecondaryButton(
                    "Yanlış çıkış — geri al",
                    { confirmUndo = true },
                    Modifier.fillMaxWidth(),
                    enabled = !busy,
                    color = C.Amber,
                    icon = Icons.AutoMirrored.Filled.Undo,
                )
                else -> Unit
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { confirmCancel = true }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text("Seferi iptal et", color = C.Red)
                }
                TextButton(onClick = { confirmDelete = true }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text("Seferi sil", color = C.Red)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (confirmFinishNoArrival) {
        ConfirmDialog(
            "Varış kaydı yok",
            "Limana varış kaydedilmedi. Sefer yine de bitirilsin mi?",
            "Bitir",
            onConfirm = { finish() },
            onDismiss = { confirmFinishNoArrival = false },
        )
    }
    if (confirmUndo) {
        val undoText = if (trip.durum == TripStatus.LIMANDA) {
            "Varış kaydı silinir ve sefer tekrar \"Yolda\" olur. Bu varıştan öğrenilen liman konumu da geri alınır. " +
                "Siz liman alanından çıkana kadar otomatik varış çalışmaz."
        } else {
            "Limandan çıkış kaydı silinir ve sefer tekrar \"Limanda\" olur."
        }
        ConfirmDialog(
            if (trip.durum == TripStatus.LIMANDA) "Yanlış varış geri alınsın mı?" else "Yanlış çıkış geri alınsın mı?",
            undoText,
            "Geri al",
            onConfirm = {
                act {
                    // Once susturma (servis arada otomatik varis yapmasin), sonra geri al.
                    c.prefs.undoSuppressTripId = trip.id
                    val t = c.trips.undoLastStep()
                    ctx.toast(if (t.durum == TripStatus.YOLDA) "Varış geri alındı. Sefer yolda." else "Çıkış geri alındı. Sefer limanda.")
                }
            },
            onDismiss = { confirmUndo = false },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            "Bu kaydı silmek istiyor musun? Geri alınamaz.",
            "Aktif sefer tamamen silinir; listede görünmez ve ücrete dahil edilmez.",
            "Sil",
            onConfirm = {
                act {
                    c.trips.deleteTrip(trip.id)
                    ctx.toast("Sefer silindi.")
                    returnHome()
                }
            },
            onDismiss = { confirmDelete = false },
            destructive = true,
        )
    }
    if (confirmCancel) {
        ConfirmDialog(
            "Sefer iptal edilsin mi?",
            "Bu sefer ücrete dahil edilmez ve listede \"İptal\" olarak görünür.",
            "İptal et",
            onConfirm = {
                act {
                    c.trips.cancelTrip()
                    returnHome()
                }
            },
            onDismiss = { confirmCancel = false },
            destructive = true,
        )
    }
    if (editContainer) {
        TextInputDialog("Konteyner no", "ör. MSKU1234567", trip.konteynerNo ?: "", onDismiss = { editContainer = false }) { v ->
            act { c.trips.updateInfo(trip.id, v, trip.notMetni) }
        }
    }
    if (editNote) {
        TextInputDialog("Not / masraf notu", "Not", trip.notMetni ?: "", onDismiss = { editNote = false }) { v ->
            act { c.trips.updateInfo(trip.id, trip.konteynerNo, v) }
        }
    }
}
