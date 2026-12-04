package com.atasoy.sefer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.atasoy.sefer.AppContainer
import com.atasoy.sefer.MainActivity
import com.atasoy.sefer.R
import com.atasoy.sefer.container
import com.atasoy.sefer.core.AppLog
import com.atasoy.sefer.core.CrashLog
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.Port
import com.atasoy.sefer.data.Trip
import com.atasoy.sefer.domain.TripStatus
import com.atasoy.sefer.service.Notif
import com.atasoy.sefer.service.NotificationActionReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

/**
 * Ana ekran widget'i (klasik AppWidgetProvider + RemoteViews, yeni bagimlilik yok).
 *
 * - Sefer yok: logo + ad, en cok 4 liman butonu (ana sayfayla ayni sira, [WidgetPorts]) + "Diger" (uygulamayi acar).
 *   Liman butonu MainActivity'yi [EXTRA_START_PORT] ile acar; sefer ORADA, uygulama on plandayken baslatilir
 *   (Android 14+ arka plandan konum FGS baslatmayi yasaklar). Bkz. MainActivity.handleWidgetIntent.
 * - Sefer var: durum (Yolda/Limanda/Donuste), hedef, cikis/varis saati, gecen sure (Chronometer, base = sefer baslangici),
 *   bildirimle AYNI aksiyonlar (ayni PendingIntent'ler: Notif.action + NotificationActionReceiver).
 * - Yenileme: [observe] (uygulama acilisi + aktif sefer / liman listesi degisince) ve sistem onUpdate.
 */
object TripWidget {
    /** MainActivity extra'si: widget'tan sefer baslatilacak liman id'si. */
    const val EXTRA_START_PORT = "widget_start_port_id"
    const val ACTION_START = "com.atasoy.sefer.WIDGET_START"

    private const val TAG = "TripWidget"
    private const val REQ_PORT_BASE = 300
    private const val REQ_OPEN = 320
    private const val REQ_OTHER = 321

    private const val DARK = 0xFF0B0F14.toInt()
    private const val AMBER = 0xFFFFB020.toInt()
    private const val BLUE = 0xFF4EA8FF.toInt()
    private const val GREEN = 0xFF3DDC97.toInt()

    private val PORT_VIEWS = intArrayOf(R.id.widget_port_1, R.id.widget_port_2, R.id.widget_port_3, R.id.widget_port_4)

    fun widgetIds(ctx: Context): IntArray = try {
        AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, TripWidgetProvider::class.java))
    } catch (e: Exception) {
        AppLog.w(TAG, "widget id'leri alinamadi", e)
        IntArray(0)
    }

    /** DB'den okuyup tum widget'lari yeniler (widget yoksa hicbir sey yapmaz). */
    suspend fun refresh(ctx: Context) {
        val app = ctx.applicationContext
        val ids = widgetIds(app)
        if (ids.isEmpty()) return
        val c = app.container
        push(app, ids, c.trips.getActive(), c.db.portDao().getAll())
    }

    /**
     * Uygulama sureci boyunca aktif sefer + liman listesini izler; widget'ta gorunen bir sey degisince yeniler.
     * Ilk emisyon = uygulama acilisinda yenileme. GPS noktalari (km) widget'i yenilemez (anahtar filtresi).
     */
    fun observe(c: AppContainer) {
        val app = c.app.applicationContext
        c.appScope.launch(Dispatchers.IO + CrashLog.handler("TripWidget.observe")) {
            combine(c.trips.active, c.ports.ports) { t, p -> t to p }
                .distinctUntilChangedBy { (t, p) -> renderKey(t, p) }
                .collect { (t, p) ->
                    val ids = widgetIds(app)
                    if (ids.isNotEmpty()) push(app, ids, t, p)
                }
        }
    }

    private fun renderKey(t: Trip?, ports: List<Port>): List<Any?> = listOf(
        t?.id, t?.durum, t?.hedefAdi, t?.baslangicZamani, t?.varisZamani, t?.limanCikisZamani,
        WidgetPorts.pick(ports).map { it.id to it.ad },
    )

    fun push(ctx: Context, ids: IntArray, trip: Trip?, ports: List<Port>) {
        try {
            AppWidgetManager.getInstance(ctx).updateAppWidget(ids, build(ctx, trip, ports))
        } catch (e: Exception) {
            AppLog.w(TAG, "widget guncellenemedi", e)
        }
    }

    private fun build(ctx: Context, trip: Trip?, ports: List<Port>): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_trip)
        if (trip == null || !trip.durum.isActive) buildIdle(ctx, v, ports) else buildActive(ctx, v, trip)
        return v
    }

    private fun buildIdle(ctx: Context, v: RemoteViews, ports: List<Port>) {
        v.setViewVisibility(R.id.widget_idle, View.VISIBLE)
        v.setViewVisibility(R.id.widget_active, View.GONE)
        v.setOnClickPendingIntent(R.id.widget_root, Notif.openAppIntent(ctx, null, REQ_OPEN))
        v.setOnClickPendingIntent(R.id.widget_other, Notif.openAppIntent(ctx, null, REQ_OTHER))
        val shown = WidgetPorts.pick(ports)
        PORT_VIEWS.forEachIndexed { i, id ->
            val p = shown.getOrNull(i)
            if (p == null) {
                v.setViewVisibility(id, View.INVISIBLE)
            } else {
                v.setViewVisibility(id, View.VISIBLE)
                v.setTextViewText(id, p.ad)
                v.setOnClickPendingIntent(id, startIntent(ctx, p.id, i))
            }
        }
        v.setViewVisibility(R.id.widget_row1, if (shown.isEmpty()) View.GONE else View.VISIBLE)
        v.setViewVisibility(R.id.widget_row2, if (shown.size <= 2) View.GONE else View.VISIBLE)
        v.setViewVisibility(R.id.widget_no_ports, if (shown.isEmpty()) View.VISIBLE else View.GONE)
    }

    private fun buildActive(ctx: Context, v: RemoteViews, t: Trip) {
        v.setViewVisibility(R.id.widget_idle, View.GONE)
        v.setViewVisibility(R.id.widget_active, View.VISIBLE)
        v.setOnClickPendingIntent(R.id.widget_root, Notif.openAppIntent(ctx, Notif.OPEN_ACTIVE, 1))

        val (label, pill, color) = when (t.durum) {
            TripStatus.LIMANDA -> Triple(R.string.widget_status_limanda, R.drawable.widget_pill_blue, BLUE)
            TripStatus.DONUSTE -> Triple(R.string.widget_status_donuste, R.drawable.widget_pill_green, GREEN)
            else -> Triple(R.string.widget_status_yolda, R.drawable.widget_pill_amber, AMBER)
        }
        v.setTextViewText(R.id.widget_status, ctx.getString(label))
        v.setTextColor(R.id.widget_status, color)
        v.setInt(R.id.widget_status, "setBackgroundResource", pill)
        v.setTextViewText(R.id.widget_target, if (t.durum == TripStatus.DONUSTE) "Dönüş · ${t.hedefAdi}" else t.hedefAdi)
        val times = buildString {
            append("Çıkış ").append(TrFormat.time(t.baslangicZamani))
            t.varisZamani?.let { append(" · Varış ").append(TrFormat.time(it)) }
        }
        v.setTextViewText(R.id.widget_times, times)
        // Chronometer elapsedRealtime tabanlidir: sefer baslangicini bu saate cevir.
        val elapsed = (System.currentTimeMillis() - t.baslangicZamani).coerceAtLeast(0L)
        v.setChronometer(R.id.widget_chrono, SystemClock.elapsedRealtime() - elapsed, null, true)

        // Bildirimdeki aksiyonlarla birebir ayni (service/Notif.trackingNotification).
        val arrive = Notif.action(ctx, NotificationActionReceiver.ACTION_ARRIVE, Notif.REQ_ARRIVE)
        val leave = Notif.action(ctx, NotificationActionReceiver.ACTION_LEAVE, Notif.REQ_LEAVE)
        val finish = Notif.action(ctx, NotificationActionReceiver.ACTION_FINISH, Notif.REQ_FINISH)
        when (t.durum) {
            TripStatus.YOLDA -> {
                action(ctx, v, R.id.widget_action_1, R.string.widget_action_arrive, R.drawable.widget_btn_amber, arrive)
                v.setViewVisibility(R.id.widget_action_2, View.GONE)
            }
            TripStatus.LIMANDA -> {
                action(ctx, v, R.id.widget_action_1, R.string.widget_action_leave, R.drawable.widget_btn_blue, leave)
                action(ctx, v, R.id.widget_action_2, R.string.widget_action_finish, R.drawable.widget_btn_green, finish)
            }
            else -> {
                action(ctx, v, R.id.widget_action_1, R.string.widget_action_finish, R.drawable.widget_btn_green, finish)
                v.setViewVisibility(R.id.widget_action_2, View.GONE)
            }
        }
    }

    private fun action(ctx: Context, v: RemoteViews, id: Int, text: Int, bg: Int, pi: PendingIntent) {
        v.setViewVisibility(id, View.VISIBLE)
        v.setTextViewText(id, ctx.getString(text))
        v.setTextColor(id, DARK)
        v.setInt(id, "setBackgroundResource", bg)
        v.setOnClickPendingIntent(id, pi)
    }

    /** Liman butonu: MainActivity'yi extra ile acar (sefer on planda baslatilir). Istek kodu = buton sirasi. */
    private fun startIntent(ctx: Context, portId: Long, index: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            action = ACTION_START
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_START_PORT, portId)
        }
        return PendingIntent.getActivity(
            ctx, REQ_PORT_BASE + index, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class TripWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        refreshAsync(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        refreshAsync(context)
    }

    private fun refreshAsync(context: Context) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.handler("TripWidgetProvider")).launch {
            try {
                TripWidget.refresh(app)
            } catch (e: Exception) {
                AppLog.w("TripWidget", "onUpdate", e)
            } finally {
                pending.finish()
            }
        }
    }
}
