package com.atasoy.sefer.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atasoy.sefer.R
import com.atasoy.sefer.ui.theme.C

/** Acilis ekrani: buyuk uygulama simgesi, amber yukleme halkasi ve "rota" noktalari. */
@Composable
fun SplashScreen() {
    val t = rememberInfiniteTransition(label = "splash")
    val pulse by t.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    val phase by t.animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "dots",
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(C.Bg),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(212.dp)) {
                CircularProgressIndicator(
                    modifier = Modifier.size(212.dp),
                    color = C.Amber,
                    trackColor = C.Surface2,
                    strokeWidth = 4.dp,
                )
                Box(
                    Modifier
                        .size(168.dp)
                        .scale(pulse)
                        .clip(RoundedCornerShape(40.dp)),
                ) {
                    // Uyarlanabilir simgenin katmanlari (108dp tuval, ortadaki ~72dp gorunur).
                    Image(
                        painterResource(R.drawable.ic_launcher_background),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().scale(1.5f),
                    )
                    Image(
                        painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = "Atasoy Sefer",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().scale(1.5f),
                    )
                }
            }
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                for (i in 0 until 3) {
                    val active = phase.toInt() == i
                    Box(
                        Modifier
                            .size(if (active) 12.dp else 9.dp)
                            .alpha(if (active) 1f else 0.35f)
                            .clip(CircleShape)
                            .background(if (i == 2) C.Green else C.Amber),
                    )
                }
            }
            Spacer(Modifier.height(28.dp))
            Text("Atasoy Sefer", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = C.Text)
        }
        Text(
            "www.atasoyyazilim.com",
            fontSize = 12.sp,
            color = C.Muted,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 36.dp),
        )
    }
}
