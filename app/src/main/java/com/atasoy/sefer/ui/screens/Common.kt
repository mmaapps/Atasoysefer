package com.atasoy.sefer.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atasoy.sefer.container
import com.atasoy.sefer.data.LearnResult
import com.atasoy.sefer.ui.BigButton
import com.atasoy.sefer.ui.Card
import com.atasoy.sefer.ui.theme.C
import com.atasoy.sefer.update.UpdateState
import kotlinx.coroutines.launch

/** Ekran her on plana geldiginde artan sayac (izin durumlarini yenilemek icin). */
@Composable
fun rememberResumeTick(): Int {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val tick = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick.intValue++
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return tick.intValue
}

fun Context.toast(msg: String, long: Boolean = false) =
    Toast.makeText(this, msg, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

fun Modifier.dashedBorder(color: Color, radius: Dp, width: Dp = 1.dp): Modifier = drawBehind {
    drawRoundRect(
        color = color,
        cornerRadius = CornerRadius(radius.toPx()),
        style = Stroke(width = width.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)),
    )
}

fun learnMessage(port: String, r: LearnResult): String = when (r) {
    LearnResult.FIRST_LEARNED -> "$port konumu öğrenildi ✓ Bir dahaki sefere varış otomatik algılanacak."
    LearnResult.REFINED -> "Varış kaydedildi. $port konumu biraz daha hassaslaştı."
    LearnResult.FAR -> "Varış kaydedildi. Bu konum kayıtlı $port konumundan uzak, konum güncellenmedi. Gerekirse Ayarlar › Limanlar'dan sıfırlayın."
    LearnResult.INACCURATE -> "Varış kaydedildi. GPS doğruluğu düşük olduğu için liman konumu öğrenilmedi."
    LearnResult.NO_FIX -> "Varış saati kaydedildi (konum alınamadı)."
    LearnResult.NOT_A_PORT -> "Varış kaydedildi."
}

/** Yeni surum bandi: indir -> kur. */
@Composable
fun UpdateBanner(showUpToDate: Boolean = false) {
    val ctx = LocalContext.current
    val c = ctx.container
    val state by c.updates.state.collectAsStateWithLifecycle()
    when (val s = state) {
        is UpdateState.Available -> Card(bg = C.AmberBg, border = C.Amber) {
            Text("Yeni sürüm var (${s.info.versionName})", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = C.Amber)
            Text("Güncelleme verilerinizi silmez.", color = C.Muted, fontSize = 13.sp)
            BigButton("İndir ve kur", onClick = {
                c.appScope.launch {
                    val f = c.updates.download(s.info)
                    if (f != null) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            if (!c.updates.install(ctx, f)) {
                                ctx.toast("\"Bilinmeyen uygulamaları yükle\" iznini açıp geri dönün, sonra Kur'a basın.", true)
                            }
                        }
                    }
                }
            }, height = 56)
        }
        is UpdateState.Downloading -> Card(bg = C.AmberBg, border = C.Amber) {
            Text("Güncelleme indiriliyor (${s.info.versionName})… %${(s.progress * 100).toInt()}", color = C.Amber, fontWeight = FontWeight.SemiBold)
            LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth(), color = C.Amber, trackColor = C.Surface2)
        }
        is UpdateState.Ready -> Card(bg = C.AmberBg, border = C.Amber) {
            Text("Güncelleme hazır (${s.info.versionName})", color = C.Amber, fontWeight = FontWeight.Bold)
            BigButton("Kur", onClick = {
                if (!c.updates.install(ctx, s.file)) {
                    ctx.toast("\"Bilinmeyen uygulamaları yükle\" iznini açıp geri dönün, sonra Kur'a basın.", true)
                }
            }, height = 56)
        }
        is UpdateState.UpToDate -> if (showUpToDate) {
            Text("Uygulama güncel.", color = C.Green, fontSize = 14.sp)
        }
        is UpdateState.Error -> if (showUpToDate) {
            Text(s.message, color = C.Red, fontSize = 14.sp)
        }
        UpdateState.Checking -> if (showUpToDate) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Denetleniyor…", color = C.Muted)
            }
        }
        UpdateState.Idle -> Unit
    }
}

@Composable
fun EmptyState(title: String, text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(text, color = C.Muted, fontSize = 14.sp)
    }
}
