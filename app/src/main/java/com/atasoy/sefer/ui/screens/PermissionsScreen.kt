package com.atasoy.sefer.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atasoy.sefer.container
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.location.LocationHelper
import com.atasoy.sefer.service.Notif
import com.atasoy.sefer.ui.BackTopBar
import com.atasoy.sefer.ui.BigButton
import com.atasoy.sefer.ui.Card
import com.atasoy.sefer.ui.SecondaryButton
import com.atasoy.sefer.ui.theme.C

private enum class Oem { SAMSUNG, TRANSSION, OTHER }

private fun oem(): Oem {
    val m = (Build.MANUFACTURER ?: "").lowercase()
    return when {
        m.contains("samsung") -> Oem.SAMSUNG
        m.contains("tecno") || m.contains("infinix") || m.contains("itel") || m.contains("transsion") -> Oem.TRANSSION
        else -> Oem.OTHER
    }
}

private fun openAppDetails(ctx: Context) {
    try {
        ctx.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (e: Exception) {
        AppLog.w("Perm", "Uygulama ayarlari acilamadi", e)
    }
}

/** Uretici pil/otomatik baslatma ekranlarini dener; olmazsa uygulama ayrintilarina duser. */
private fun openOemBattery(ctx: Context) {
    val candidates = when (oem()) {
        Oem.SAMSUNG -> listOf(
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
            ComponentName("com.samsung.android.sm", "com.samsung.android.sm.ui.battery.BatteryActivity"),
        )
        Oem.TRANSSION -> listOf(
            ComponentName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
            ComponentName("com.transsion.phonemaster", "com.cyin.himgr.widget.activity.MainSettingGpActivity"),
        )
        Oem.OTHER -> emptyList()
    }
    for (cn in candidates) {
        try {
            val i = Intent().setComponent(cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (i.resolveActivity(ctx.packageManager) != null) {
                ctx.startActivity(i)
                return
            }
        } catch (_: Exception) {
        }
    }
    openAppDetails(ctx)
}

@SuppressLint("BatteryLife")
private fun requestIgnoreBattery(ctx: Context) {
    try {
        ctx.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (e: Exception) {
        try {
            ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            openAppDetails(ctx)
        }
    }
}

@Composable
fun PermissionsScreen(first: Boolean, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.container
    val tick = rememberResumeTick()
    var oemDone by remember { mutableStateOf(c.prefs.oemGuideSeen) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) openAppDetails(ctx)
    }

    val notifOk = Notif.canPost(ctx)
    val fineOk = LocationHelper.hasFine(ctx)
    val bgOk = LocationHelper.hasBackground(ctx)
    val batteryOk = isIgnoringBattery(ctx)

    Column(Modifier.fillMaxSize()) {
        if (!first) BackTopBar("İzinler ve pil") { onDone() }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (first) {
                Text("Hoş geldin", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Seferlerin arka planda kesintisiz kaydedilmesi için aşağıdaki izinleri bir kez ver. Hepsi yeşil olunca hazırsın.",
                    color = C.Muted, fontSize = 14.sp,
                )
            }
            if (tick < 0) Text("")

            PermCard(
                "1. Bildirim izni",
                "Sefer sürerken kalıcı bildirim ve varış uyarısı (sesli) için.",
                ok = notifOk,
                action = "İzin ver",
            ) {
                if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else openAppDetails(ctx)
            }
            PermCard(
                "2. Konum izni (hassas)",
                "Rota, km ve liman konumu kaydı için. \"Hassas konum\" açık olmalı.",
                ok = fineOk,
                action = "İzin ver",
            ) {
                locLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
            PermCard(
                "3. Arka planda konum: \"Her zaman izin ver\"",
                "Ekran kapalıyken ve uygulama kapalıyken kayıt sürsün diye. Açılan ekranda \"Her zaman izin ver\"i seçin.",
                ok = bgOk,
                action = "Her zaman izin ver",
                enabled = fineOk,
            ) {
                if (Build.VERSION.SDK_INT >= 29) bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }
            PermCard(
                "4. Pil optimizasyonu kapalı",
                "Telefonun uygulamayı uyutmaması için \"İzin ver\" deyin.",
                ok = batteryOk,
                action = "Pil kısıtlamasını kaldır",
            ) { requestIgnoreBattery(ctx) }

            Card {
                Text("5. Telefona özel ayarlar", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                when (oem()) {
                    Oem.SAMSUNG -> {
                        Text("Samsung (One UI)", color = C.Amber, fontWeight = FontWeight.SemiBold)
                        Step("Ayarlar › Uygulamalar › Atasoy Sefer › Pil › \"Kısıtlanmamış\" seçin.")
                        Step("Ayarlar › Pil › Arka plan kullanım sınırları › \"Uyutulmayan uygulamalar\" listesine Atasoy Sefer'i ekleyin.")
                        Step("\"Kullanılmayan uygulamaları uyku moduna al\" kapalı olsun; uygulama \"Uyuyan / Derin uyuyan\" listesinde olmasın.")
                    }
                    Oem.TRANSSION -> {
                        Text("Tecno / HiOS", color = C.Amber, fontWeight = FontWeight.SemiBold)
                        Step("Phone Master veya Ayarlar › Uygulama yönetimi › \"Otomatik başlatma\" › Atasoy Sefer açık.")
                        Step("Ayarlar › Pil › Uygulama pil yönetimi › Atasoy Sefer › \"Kısıtlama yok / Arka planda çalışmaya izin ver\".")
                        Step("Son uygulamalar ekranında Atasoy Sefer kartını aşağı çekip kilitleyin (arka plan kilidi).")
                        Step("\"Akıllı güç tasarrufu / Uygulama dondurma\" listesinden çıkarın.")
                    }
                    Oem.OTHER -> {
                        Step("Ayarlar › Uygulamalar › Atasoy Sefer › Pil › \"Kısıtlama yok\".")
                        Step("Varsa \"Otomatik başlatma\" iznini açın.")
                    }
                }
                Step("Önemli: Uygulama bilgisinde \"Durmaya zorla\"ya basmayın; basarsanız uygulamayı bir kez açana kadar kayıt durur.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Pil ayarları", { openOemBattery(ctx) }, Modifier.weight(1f))
                    SecondaryButton("Uygulama ayarları", { openAppDetails(ctx) }, Modifier.weight(1f))
                }
                SecondaryButton(if (oemDone) "Yaptım ✓" else "Bu adımları yaptım", {
                    c.prefs.oemGuideSeen = true
                    oemDone = true
                }, Modifier.fillMaxWidth(), color = if (oemDone) C.Green else C.Text)
            }

            BigButton(
                if (first) "Başla" else "Tamam",
                onClick = { onDone() },
                color = if (notifOk && fineOk && bgOk && batteryOk) C.Green else C.Amber,
            )
            if (first) {
                Text("İzinleri sonradan Ayarlar › Arka planda çalışma'dan da verebilirsin.", color = C.Muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun Step(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("•", color = C.Amber)
        Text(text, fontSize = 14.sp)
    }
}

@Composable
private fun PermCard(title: String, text: String, ok: Boolean, action: String, enabled: Boolean = true, onClick: () -> Unit) {
    Card(border = if (ok) C.Green else C.Border) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Icon(
                if (ok) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                null,
                tint = if (ok) C.Green else C.Muted,
            )
        }
        Text(text, color = C.Muted, fontSize = 13.sp)
        if (!ok) SecondaryButton(action, onClick, Modifier.fillMaxWidth(), enabled = enabled, color = C.Amber)
    }
}
