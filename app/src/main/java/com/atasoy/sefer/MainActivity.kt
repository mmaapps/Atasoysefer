package com.atasoy.sefer

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.service.Notif
import com.atasoy.sefer.service.ServiceStarter
import com.atasoy.sefer.ui.AppNav
import com.atasoy.sefer.ui.SplashScreen
import com.atasoy.sefer.ui.theme.AtasoyTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val openRequest = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Sistem acilis ekrani (koyu zemin + simge); hemen Compose acilis animasyonuna gecer.
        try {
            installSplashScreen()
        } catch (e: Exception) {
            AppLog.w("Main", "installSplashScreen", e)
            setTheme(R.style.Theme_AtasoySefer)
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        openRequest.value = intent?.getStringExtra(Notif.EXTRA_OPEN)
        // Bildirimden acilista (ör. VARDIM icin) acilis animasyonu kisa tutulur.
        val splashMs = if (openRequest.value != null) 800L else 3000L
        setContent {
            AtasoyTheme {
                var showSplash by rememberSaveable { mutableStateOf(savedInstanceState == null) }
                LaunchedEffect(Unit) {
                    if (showSplash) {
                        delay(splashMs)
                        showSplash = false
                    }
                }
                Crossfade(targetState = showSplash, label = "splash") { splash ->
                    if (splash) {
                        SplashScreen()
                    } else {
                        AppNav(openRequest = openRequest.value, onOpenConsumed = { openRequest.value = null })
                    }
                }
            }
        }
        if (BuildConfig.AUTO_UPDATE) {
            val c = container
            if (System.currentTimeMillis() - c.prefs.lastUpdateCheck > 3 * 60 * 60 * 1000L) {
                c.appScope.launch { c.updates.check(notify = false) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(Notif.EXTRA_OPEN)?.let { openRequest.value = it }
    }

    override fun onResume() {
        super.onResume()
        // On planda servis baslatma her zaman izinlidir: aktif sefer varsa kaydi garantiye al.
        lifecycleScope.launch {
            try {
                ServiceStarter.ensureRunning(this@MainActivity)
            } catch (e: Exception) {
                AppLog.w("Main", "ensureRunning", e)
            }
        }
    }
}
