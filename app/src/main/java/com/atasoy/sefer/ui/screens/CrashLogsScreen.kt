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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.atasoy.sefer.core.CrashLog
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.ui.BackTopBar
import com.atasoy.sefer.ui.ConfirmDialog
import com.atasoy.sefer.ui.SecondaryButton
import com.atasoy.sefer.ui.shareCrashText
import com.atasoy.sefer.ui.theme.C
import java.io.File

/** Ayarlar > Hata kayitlari: cokme ve yakalanan hata dosyalarini goruntule / paylas / sil. */
@Composable
fun CrashLogsScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val files = remember(tick) { CrashLog.list(ctx) }
    var view by remember { mutableStateOf<File?>(null) }
    var del by remember { mutableStateOf<File?>(null) }
    var delAll by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        BackTopBar("Hata kayıtları") { nav.popBackStack() }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Uygulama çökerse rapor buraya ve Belgeler/AtasoySefer/hata_kayitlari klasörüne yazılır. " +
                    "Sorunu bildirmek için raporu paylaşın.",
                color = C.Muted, fontSize = 13.sp,
            )
            if (files.isEmpty()) {
                Spacer(Modifier.height(24.dp))
                EmptyState("Hata kaydı yok", "Uygulama şimdiye kadar sorunsuz çalıştı.")
            }
            files.forEach { f ->
                val fatal = f.name.startsWith("cokme")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(C.Surface)
                        .clickable { view = f }
                        .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(if (fatal) "Çökme" else "Yakalanan hata", fontWeight = FontWeight.SemiBold, color = if (fatal) C.Red else C.Amber)
                        Text(TrFormat.dateTime(f.lastModified()), color = C.Muted, fontSize = 12.sp)
                    }
                    IconButton(onClick = { shareCrashText(ctx, f) }) { Icon(Icons.AutoMirrored.Filled.Send, "Paylaş", tint = C.Text) }
                    IconButton(onClick = { del = f }) { Icon(Icons.Filled.Delete, "Sil", tint = C.Muted) }
                }
            }
            if (files.isNotEmpty()) {
                SecondaryButton("Tümünü sil", { delAll = true }, Modifier.fillMaxWidth(), color = C.Red, icon = Icons.Filled.Delete)
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    view?.let { f ->
        val text = remember(f) { runCatching { f.readText() }.getOrDefault("Okunamadı") }
        AlertDialog(
            onDismissRequest = { view = null },
            containerColor = C.Surface,
            title = { Text(f.name, fontSize = 14.sp) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(text, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = C.Text)
                }
            },
            confirmButton = {
                TextButton(onClick = { shareCrashText(ctx, f) }) { Text("Paylaş", color = C.Amber, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { view = null }) { Text("Kapat", color = C.Muted) } },
        )
    }
    del?.let { f ->
        ConfirmDialog(
            "Bu kaydı silmek istiyor musun?",
            "Geri alınamaz.",
            "Sil",
            onConfirm = {
                CrashLog.delete(ctx, f)
                tick++
            },
            onDismiss = { del = null },
            destructive = true,
        )
    }
    if (delAll) {
        ConfirmDialog(
            "Tüm hata kayıtları silinsin mi?",
            "Geri alınamaz.",
            "Sil",
            onConfirm = {
                CrashLog.deleteAll(ctx)
                tick++
            },
            onDismiss = { delAll = false },
            destructive = true,
        )
    }
}
