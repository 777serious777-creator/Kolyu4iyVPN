package com.kolyu4iy.vpn.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kolyu4iy.vpn.MainActivity
import com.kolyu4iy.vpn.R
import com.kolyu4iy.vpn.receiver.VpnActionReceiver
import android.Manifest

/** Ongoing VPN notification shown by the foreground VpnService. */
object NotificationHelper {
    const val CHANNEL_ID = "kolyu4iy_vpn_status"
    const val NOTIFICATION_ID = 4101

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Состояние VPN",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Постоянное уведомление Kolyu4iyVPN во время работы туннеля"
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun buildOngoing(context: Context, text: String, showDisconnectAction: Boolean = true): Notification {
        ensureChannel(context)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val contentIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            flags,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("Kolyu4iyVPN")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(context.getColor(R.color.accent_lime))
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (showDisconnectAction) {
            val disconnectIntent = PendingIntent.getBroadcast(
                context, 1,
                Intent(context, VpnActionReceiver::class.java).apply {
                    action = VpnActionReceiver.ACTION_DISCONNECT
                    setPackage(context.packageName)
                },
                flags,
            )
            builder.addAction(R.drawable.ic_stat_power, "Отключить", disconnectIntent)
        }
        return builder.build()
    }

    fun update(context: Context, text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        }
        runCatching {
            ensureChannel(context)
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, buildOngoing(context, text))
        }
    }

    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }
}
