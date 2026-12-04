package com.atasoy.sefer.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.atasoy.sefer.MainActivity
import com.atasoy.sefer.R
import com.atasoy.sefer.core.Money
import com.atasoy.sefer.core.TrFormat
import com.atasoy.sefer.data.Trip
import com.atasoy.sefer.data.totalDistanceM
import com.atasoy.sefer.domain.TripStatus

object Notif {
    const val CH_ACTIVE = "aktif_sefer"
    const val CH_ALERT = "varis_uyari"
    const val CH_SYSTEM = "sistem"
    const val CH_UPDATE = "guncelleme"

    const val ID_TRACKING = 1001
    const val ID_ARRIVAL = 1002
    const val ID_SUGGEST = 1003
    const val ID_SYSTEM = 1004
    const val ID_UPDATE = 1005
    const val ID_RESTART = 1006
    const val ID_PERMISSION = 1007

    const val EXTRA_OPEN = "open"
    const val OPEN_ACTIVE = "active"
    const val OPEN_UPDATE = "update"
    const val OPEN_PERMISSIONS = "permissions"

    /** Bildirim + widget aksiyon istek kodlari (ayni kod = ayni PendingIntent = ayni davranis). */
    const val REQ_ARRIVE = 11
    const val REQ_LEAVE = 12
    const val REQ_FINISH = 13

    private const val AMBER = 0xFFFFB020.toInt()

    @Volatile private var channelsReady = false

    /** Kanallari bir kez olusturur (her bildirimden once guvenle cagrilabilir). */
    fun ensureChannels(ctx: Context) {
        if (channelsReady) return
        try {
            createChannels(ctx)
        } catch (_: Exception) {
        }
    }

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CH_ACTIVE, "Aktif sefer", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Sefer sürerken kalıcı bildirim"
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERT, "Varış uyarıları", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Limana varış ve çıkış uyarıları (sesli)"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400)
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
            },
        )
        nm.createNotificationChannel(NotificationChannel(CH_SYSTEM, "Sistem", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_UPDATE, "Güncellemeler", NotificationManager.IMPORTANCE_DEFAULT))
        channelsReady = true
    }

    fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun flags() = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun openAppIntent(ctx: Context, open: String? = null, req: Int = 0): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (open != null) putExtra(EXTRA_OPEN, open)
        }
        return PendingIntent.getActivity(ctx, req, i, flags())
    }

    /** Bildirim aksiyonu (NotificationActionReceiver). Widget da AYNI PendingIntent'leri kullanir (ayni istek kodlari). */
    fun action(ctx: Context, action: String, req: Int): PendingIntent {
        val i = Intent(ctx, NotificationActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(ctx, req, i, flags())
    }

    fun trackingNotification(ctx: Context, trip: Trip?, estimateKurus: Long?, warning: String?): Notification {
        ensureChannels(ctx)
        val b = NotificationCompat.Builder(ctx, CH_ACTIVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(AMBER)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent(ctx, OPEN_ACTIVE, 1))
        if (trip == null) {
            return b.setContentTitle("Atasoy Sefer").setContentText("Sefer kaydı hazırlanıyor…").build()
        }
        val title = when (trip.durum) {
            TripStatus.YOLDA -> "${trip.hedefAdi} yolunda"
            TripStatus.LIMANDA -> "${trip.hedefAdi} limanında"
            TripStatus.DONUSTE -> "Dönüş yolunda · ${trip.hedefAdi}"
            else -> trip.hedefAdi
        }
        val now = System.currentTimeMillis()
        val parts = mutableListOf<String>()
        parts += "Çıkış ${TrFormat.time(trip.baslangicZamani)}"
        if (trip.durum == TripStatus.LIMANDA && trip.varisZamani != null) {
            parts += "Bekleme ${TrFormat.duration(now - trip.varisZamani)}"
        } else {
            parts += "Süre ${TrFormat.duration(now - trip.baslangicZamani)}"
        }
        parts += TrFormat.km(trip.totalDistanceM)
        if (estimateKurus != null) parts += Money.format(estimateKurus)
        val text = (if (warning != null) "$warning · " else "") + parts.joinToString(" · ")
        b.setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setWhen(trip.baslangicZamani)
            .setShowWhen(true)
            .setUsesChronometer(true)
        when (trip.durum) {
            TripStatus.YOLDA -> b.addAction(0, "VARDIM", action(ctx, NotificationActionReceiver.ACTION_ARRIVE, REQ_ARRIVE))
            TripStatus.LIMANDA -> {
                b.addAction(0, "Limandan çıktım", action(ctx, NotificationActionReceiver.ACTION_LEAVE, REQ_LEAVE))
                b.addAction(0, "Seferi bitir", action(ctx, NotificationActionReceiver.ACTION_FINISH, REQ_FINISH))
            }
            TripStatus.DONUSTE -> b.addAction(0, "Seferi bitir", action(ctx, NotificationActionReceiver.ACTION_FINISH, REQ_FINISH))
            else -> Unit
        }
        return b.build()
    }

    @SuppressLint("MissingPermission")
    private fun post(ctx: Context, id: Int, n: Notification) {
        if (!canPost(ctx)) return
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (e: Exception) {
            com.atasoy.sefer.core.AppLog.w("Notif", "Bildirim gosterilemedi", e)
        }
    }

    fun cancel(ctx: Context, id: Int) {
        try {
            NotificationManagerCompat.from(ctx).cancel(id)
        } catch (_: Exception) {
        }
    }

    /** Konum izni yokken sefer kaydi yalnizca saatlerle surer; kullanicidan izin istenir. */
    fun showPermissionNeeded(ctx: Context) {
        ensureChannels(ctx)
        val n = NotificationCompat.Builder(ctx, CH_ALERT)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(AMBER)
            .setContentTitle("Konum izni gerekli")
            .setContentText("Sefer saatleri kaydediliyor ama rota ve liman konumu kaydı için konum izni verin.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Sefer saatleri kaydediliyor ama rota, km ve liman konumu kaydı için konum izni gerekli. İzin vermek için dokunun."),
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx, OPEN_PERMISSIONS, 6))
            .build()
        post(ctx, ID_PERMISSION, n)
    }

    fun showAlert(ctx: Context, title: String, text: String, sound: Boolean, actionLabel: String? = null, actionName: String? = null) {
        ensureChannels(ctx)
        val b = NotificationCompat.Builder(ctx, CH_ALERT)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(AMBER)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setSilent(!sound)
            .setContentIntent(openAppIntent(ctx, OPEN_ACTIVE, 2))
        if (actionLabel != null && actionName != null) b.addAction(0, actionLabel, action(ctx, actionName, 20 + actionName.length))
        post(ctx, if (actionName != null) ID_SUGGEST else ID_ARRIVAL, b.build())
    }

    fun showSystem(ctx: Context, title: String, text: String) {
        ensureChannels(ctx)
        val n = NotificationCompat.Builder(ctx, CH_SYSTEM)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(AMBER)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx, null, 3))
            .build()
        post(ctx, ID_SYSTEM, n)
    }

    fun showRestartNeeded(ctx: Context) {
        ensureChannels(ctx)
        val n = NotificationCompat.Builder(ctx, CH_ALERT)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(AMBER)
            .setContentTitle("Sefer kaydı durdu")
            .setContentText("Takibe devam etmek için dokunun.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx, OPEN_ACTIVE, 4))
            .build()
        post(ctx, ID_RESTART, n)
    }

    fun showUpdate(ctx: Context, versionName: String) {
        ensureChannels(ctx)
        val n = NotificationCompat.Builder(ctx, CH_UPDATE)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(AMBER)
            .setContentTitle("Yeni sürüm var ($versionName)")
            .setContentText("Güncellemek için dokunun. Verileriniz korunur.")
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx, OPEN_UPDATE, 5))
            .build()
        post(ctx, ID_UPDATE, n)
    }
}
