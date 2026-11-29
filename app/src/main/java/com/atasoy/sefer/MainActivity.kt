package com.atasoy.sefer

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import com.atasoy.sefer.service.Notif
import com.atasoy.sefer.service.ServiceStarter
import com.atasoy.sefer.ui.AppNav
import com.atasoy.sefer.ui.theme.AtasoyTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val openRequest = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        openRequest.value = intent?.getStringExtra(Notif.EXTRA_OPEN)
        setContent {
            AtasoyTheme {
                AppNav(openRequest = openRequest.value, onOpenConsumed = { openRequest.value = null })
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
        lifecycleScope.launch { ServiceStarter.ensureRunning(this@MainActivity) }
    }
}
