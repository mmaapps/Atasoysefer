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
import android.widget.Toast
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.data.TripException
import com.atasoy.sefer.location.LiveLocation
import com.atasoy.sefer.location.LocationHelper
import com.atasoy.sefer.widget.TripWidget
import kotlinx.coroutines.CancellationException
import com.atasoy.sefer.service.Notif
import com.atasoy.sefer.service.ServiceStarter
import com.atasoy.sefer.ui.AppNav
import com.atasoy.sefer.ui.SplashScreen
import com.atasoy.sefer.ui.theme.AtasoyTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val openRequest = mutableStateOf<String?>(null)

    /** Widget liman butonundan gelen, henuz islenmemis sefer baslatma istegi (onResume'da, on planda islenir). */
    private var pendingWidgetPort: Long? = null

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
        // Dondurme/yeniden olusturma (savedInstanceState != null) ve "son uygulamalar"dan acilista widget istegi
        // TEKRAR islenmez.
        if (savedInstanceState == null) takeWidgetStart(intent)
        // Bildirimden / widget'tan acilista (ör. VARDIM icin) acilis animasyonu kisa tutulur.
        val splashMs = if (openRequest.value != null || pendingWidgetPort != null) 800L else 3000L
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
        takeWidgetStart(intent)
    }

    /** Widget extra'sini alir ve intent'ten siler (ayni istek ikinci kez islenmesin). */
    private fun takeWidgetStart(i: Intent?) {
        if (i == null || !i.hasExtra(TripWidget.EXTRA_START_PORT)) return
        val fromHistory = (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        val id = i.getLongExtra(TripWidget.EXTRA_START_PORT, -1L)
        i.removeExtra(TripWidget.EXTRA_START_PORT)
        if (!fromHistory && id > 0) pendingWidgetPort = id
    }

    /**
     * Widget'tan liman secildi: ana sayfadaki liman butonuyla AYNI yol (TripRepository.startTrip -> hooks ->
     * ServiceStarter.start). onResume'da cagrilir: Activity gorunur oldugu icin (AppVisibility) Android 14+'da
     * konum on plan servisi baslatilabilir.
     */
    private fun handleWidgetStart() {
        val portId = pendingWidgetPort ?: return
        pendingWidgetPort = null
        val c = container
        lifecycleScope.launch {
            try {
                val fix = LiveLocation.lastFix.value?.takeIf { System.currentTimeMillis() - it.time < 60_000 }
                val t = c.trips.startTrip(portId, fix = fix)
                Toast.makeText(this@MainActivity, "${t.hedefAdi} seferi başladı.", Toast.LENGTH_SHORT).show()
                // Konum izni yoksa (ana sayfadaki gibi) sefer saatlerle kaydedilir; izin ekranina yonlendir.
                openRequest.value = if (LocationHelper.hasFine(this@MainActivity)) Notif.OPEN_ACTIVE else Notif.OPEN_PERMISSIONS
            } catch (e: CancellationException) {
                throw e
            } catch (e: TripException) {
                Toast.makeText(this@MainActivity, e.message ?: "Hata", Toast.LENGTH_SHORT).show()
                if (c.trips.getActive() != null) openRequest.value = Notif.OPEN_ACTIVE
            } catch (e: Exception) {
                AppLog.w("Main", "Widget'tan sefer baslatilamadi", e)
                Toast.makeText(
                    this@MainActivity,
                    "Sefer başlatılamadı: ${e.message ?: e.javaClass.simpleName}",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        handleWidgetStart()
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
