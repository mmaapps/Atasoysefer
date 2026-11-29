package com.atasoy.sefer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.atasoy.sefer.container
import com.atasoy.sefer.data.Port
import com.atasoy.sefer.data.learned
import com.atasoy.sefer.domain.PortRegion
import com.atasoy.sefer.ui.AppTextField
import com.atasoy.sefer.ui.BackTopBar
import com.atasoy.sefer.ui.BigButton
import com.atasoy.sefer.ui.ConfirmDialog
import com.atasoy.sefer.ui.theme.C
import kotlinx.coroutines.launch

@Composable
fun PortsScreen(nav: NavHostController) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val ports by c.ports.ports.collectAsStateWithLifecycle(emptyList())
    var edit by remember { mutableStateOf<Port?>(null) }
    var adding by remember { mutableStateOf(false) }
    var resetPort by remember { mutableStateOf<Port?>(null) }
    var deletePort by remember { mutableStateOf<Port?>(null) }
    val ctx = LocalContext.current

    Column(Modifier.fillMaxSize()) {
        BackTopBar("Limanlar") { nav.popBackStack() }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Limanların konumu ilk \"VARDIM\" ile öğrenilir ve her varışta hassaslaşır. Dokunarak adını değiştirin, gizleyin, öğrenilen konumu silin veya sonradan eklediğiniz bir limanı silin.",
                color = C.Muted, fontSize = 13.sp,
            )
            ports.forEachIndexed { i, p ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(C.Surface)
                        .clickable { edit = p }
                        .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp)
                        .alpha(if (p.gizli) 0.5f else 1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.ad + if (p.gizli) " (gizli)" else "", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(
                            "${p.bolge.label}${p.altBaslik?.let { " · $it" } ?: ""}",
                            color = C.Muted, fontSize = 12.sp,
                        )
                        Text(
                            if (p.learned) "Konum öğrenildi · ${p.ornekSayisi} varış" else "İlk varışta öğrenilir",
                            color = if (p.learned) C.Green else C.Muted, fontSize = 12.sp,
                        )
                    }
                    IconButton(onClick = { scope.launch { c.ports.move(p.id, up = true) } }, enabled = i > 0) {
                        Icon(Icons.Filled.KeyboardArrowUp, "Yukarı", tint = if (i > 0) C.Text else C.Border)
                    }
                    IconButton(onClick = { scope.launch { c.ports.move(p.id, up = false) } }, enabled = i < ports.size - 1) {
                        Icon(Icons.Filled.KeyboardArrowDown, "Aşağı", tint = if (i < ports.size - 1) C.Text else C.Border)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            BigButton("Yeni liman / yer ekle", onClick = { adding = true }, icon = Icons.Filled.Add, height = 56)
            Spacer(Modifier.height(12.dp))
        }
    }

    edit?.let { p ->
        PortEditDialog(
            p,
            onDismiss = { edit = null },
            onSave = { ad, alt, region ->
                scope.launch {
                    c.ports.rename(p.id, ad, alt)
                    c.ports.setRegion(p.id, region)
                }
            },
            onToggleHidden = { scope.launch { c.ports.setHidden(p.id, !p.gizli) } },
            onReset = { resetPort = p },
            onDelete = { deletePort = p },
        )
    }
    if (adding) {
        PortEditDialog(null, onDismiss = { adding = false }, onSave = { ad, alt, region ->
            scope.launch { c.ports.add(ad, region, alt) }
        }, onToggleHidden = {}, onReset = {}, onDelete = {})
    }
    deletePort?.let { p ->
        ConfirmDialog(
            "Bu kaydı silmek istiyor musun? Geri alınamaz.",
            "${p.ad} liman listesinden silinir. Eski seferler adıyla birlikte kalır.",
            "Sil",
            onConfirm = {
                scope.launch {
                    val ok = try {
                        c.ports.delete(p.id)
                    } catch (e: Exception) {
                        false
                    }
                    ctx.toast(if (ok) "${p.ad} silindi." else "Silinemedi (aktif seferin hedefi olabilir).")
                }
            },
            onDismiss = { deletePort = null },
            destructive = true,
        )
    }
    resetPort?.let { p ->
        ConfirmDialog(
            "${p.ad} konumu sıfırlansın mı?",
            "Öğrenilen konum silinir (geri alınamaz). Bir sonraki \"VARDIM\" ile yeniden öğrenilir.",
            "Sıfırla",
            onConfirm = { scope.launch { c.ports.resetLocation(p.id) } },
            onDismiss = { resetPort = null },
            destructive = true,
        )
    }
}

@Composable
private fun PortEditDialog(
    port: Port?,
    onDismiss: () -> Unit,
    onSave: (String, String?, PortRegion) -> Unit,
    onToggleHidden: () -> Unit,
    onReset: () -> Unit,
    onDelete: () -> Unit,
) {
    val ctx = LocalContext.current
    var ad by remember { mutableStateOf(port?.ad ?: "") }
    var alt by remember { mutableStateOf(port?.altBaslik ?: "") }
    var region by remember { mutableStateOf(port?.bolge ?: PortRegion.ISTANBUL) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text(if (port == null) "Yeni liman" else port.ad) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTextField(ad, { ad = it }, "Ad")
                AppTextField(alt, { alt = it }, "Alt başlık (ör. Ambarlı)")
                Text("Grup", color = C.Muted, fontSize = 13.sp)
                PortRegion.entries.forEach { r ->
                    Row(Modifier.fillMaxWidth().clickable { region = r }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(region == r, { region = r }, colors = RadioButtonDefaults.colors(selectedColor = C.Amber))
                        Text(r.label)
                    }
                }
                if (port != null) {
                    TextButton(onClick = {
                        onToggleHidden()
                        onDismiss()
                    }) { Text(if (port.gizli) "Ana sayfada göster" else "Ana sayfada gizle", color = C.Amber) }
                    if (port.learned) {
                        TextButton(onClick = {
                            onReset()
                            onDismiss()
                        }) { Text("Öğrenilen konumu sil / sıfırla", color = C.Red) }
                    }
                    if (!port.varsayilan) {
                        TextButton(onClick = {
                            onDelete()
                            onDismiss()
                        }) { Text("Bu limanı sil", color = C.Red) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (ad.isBlank()) {
                    ctx.toast("Ad boş olamaz.")
                } else {
                    onSave(ad, alt.ifBlank { null }, region)
                    onDismiss()
                }
            }) { Text("Kaydet", color = C.Amber, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç", color = C.Muted) } },
    )
}
