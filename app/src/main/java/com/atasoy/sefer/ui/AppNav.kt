package com.atasoy.sefer.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.atasoy.sefer.container
import com.atasoy.sefer.core.CrashLog
import com.atasoy.sefer.ui.screens.CrashLogsScreen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import com.atasoy.sefer.service.Notif
import com.atasoy.sefer.ui.screens.ActiveTripScreen
import com.atasoy.sefer.ui.screens.EarningsScreen
import com.atasoy.sefer.ui.screens.HomeScreen
import com.atasoy.sefer.ui.screens.PermissionsScreen
import com.atasoy.sefer.ui.screens.PortsScreen
import com.atasoy.sefer.ui.screens.ReportsScreen
import com.atasoy.sefer.ui.screens.SettingsScreen
import com.atasoy.sefer.ui.screens.TripDetailScreen
import com.atasoy.sefer.ui.screens.TripsScreen
import com.atasoy.sefer.ui.theme.C

object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val TRIPS = "trips"
    const val EARNINGS = "earnings"
    const val REPORTS = "reports"
    const val SETTINGS = "settings"
    const val ACTIVE = "active"
    const val PORTS = "ports"
    const val PERMISSIONS = "permissions"
    const val LOGS = "logs"
    const val TRIP = "trip/{id}"
    fun trip(id: Long) = "trip/$id"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Ana sayfa", Icons.Filled.Home),
    Tab(Routes.TRIPS, "Seferler", Icons.AutoMirrored.Filled.List),
    Tab(Routes.EARNINGS, "Kazanç", Icons.Filled.BarChart),
    Tab(Routes.REPORTS, "Raporlar", Icons.Filled.Description),
    Tab(Routes.SETTINGS, "Ayarlar", Icons.Filled.Settings),
)

fun NavHostController.goTab(route: String) {
    navigate(route) {
        popUpTo(Routes.HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun AppNav(openRequest: String?, onOpenConsumed: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.container
    val nav = rememberNavController()
    val start = remember { if (c.prefs.onboardingDone) Routes.HOME else Routes.ONBOARDING }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    LaunchedEffect(openRequest, route) {
        if (openRequest != null && route != null && route != Routes.ONBOARDING) {
            when (openRequest) {
                Notif.OPEN_ACTIVE -> nav.navigate(Routes.ACTIVE) { launchSingleTop = true }
                Notif.OPEN_UPDATE -> nav.goTab(Routes.SETTINGS)
                Notif.OPEN_PERMISSIONS -> nav.navigate(Routes.PERMISSIONS) { launchSingleTop = true }
            }
            onOpenConsumed()
        }
    }

    Scaffold(
        containerColor = C.Bg,
        bottomBar = {
            if (tabs.any { it.route == route }) {
                NavigationBar(containerColor = C.Nav) {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = route == t.route,
                            onClick = { if (route != t.route) nav.goTab(t.route) },
                            icon = { Icon(t.icon, contentDescription = t.label) },
                            label = { Text(t.label, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = C.Amber,
                                selectedTextColor = C.Amber,
                                indicatorColor = C.AmberBg,
                                unselectedIconColor = C.Muted,
                                unselectedTextColor = C.Muted,
                            ),
                        )
                    }
                }
            }
        },
    ) { pad ->
        NavHost(navController = nav, startDestination = start, modifier = Modifier.padding(pad)) {
            composable(Routes.ONBOARDING) {
                PermissionsScreen(first = true, onDone = {
                    c.prefs.onboardingDone = true
                    nav.navigate(Routes.HOME) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
                })
            }
            composable(Routes.PERMISSIONS) { PermissionsScreen(first = false, onDone = { nav.popBackStack() }) }
            composable(Routes.HOME) { HomeScreen(nav) }
            composable(Routes.TRIPS) { TripsScreen(nav) }
            composable(Routes.EARNINGS) { EarningsScreen() }
            composable(Routes.REPORTS) { ReportsScreen() }
            composable(Routes.SETTINGS) { SettingsScreen(nav) }
            composable(Routes.ACTIVE) { ActiveTripScreen(nav) }
            composable(Routes.PORTS) { PortsScreen(nav) }
            composable(Routes.LOGS) { CrashLogsScreen(nav) }
            composable(Routes.TRIP, arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
                TripDetailScreen(e.arguments?.getLong("id") ?: 0L, nav)
            }
        }
    }

    // Bir onceki calismada cokme olduysa bir kez sorulur.
    var crash by remember { mutableStateOf(CrashLog.pendingCrash(ctx)) }
    crash?.let { f ->
        AlertDialog(
            onDismissRequest = {
                CrashLog.clearPending(ctx)
                crash = null
            },
            containerColor = C.Surface,
            title = { Text("Uygulama beklenmedik şekilde kapandı") },
            text = {
                Text(
                    "Özür dileriz. Hata kaydı tutuldu. Sorunun çözülmesi için hata raporunu paylaşabilirsiniz " +
                        "(WhatsApp, e-posta). Sefer kayıtlarınız korunur.",
                    color = C.Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    shareCrashText(ctx, f)
                    CrashLog.clearPending(ctx)
                    crash = null
                }) { Text("Hata raporunu paylaş", color = C.Amber, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    CrashLog.clearPending(ctx)
                    crash = null
                }) { Text("Kapat", color = C.Muted) }
            },
        )
    }
}

/** Cokme raporunu duz metin olarak paylasir. */
fun shareCrashText(ctx: android.content.Context, f: java.io.File) {
    try {
        val text = f.readText().take(60_000)
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, "Atasoy Sefer hata raporu ${f.nameWithoutExtension}")
            putExtra(android.content.Intent.EXTRA_TEXT, text)
        }
        ctx.startActivity(android.content.Intent.createChooser(send, "Hata raporunu paylaş"))
    } catch (e: Exception) {
        com.atasoy.sefer.core.AppLog.w("Crash", "Paylasilamadi", e)
    }
}
