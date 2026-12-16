package com.jplee.bizcard.caller

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.jplee.bizcard.R
import com.jplee.bizcard.domain.CallerLabel

internal data class CallerAccess(
    val available: Boolean,
    val roleHeld: Boolean = false,
    val permissionNeeded: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val channelBlocked: Boolean = false,
) {
    val canNotify get() = !permissionNeeded && notificationsEnabled && !channelBlocked
    val ready get() = available && roleHeld && canNotify

    companion object {
        fun read(context: Context): CallerAccess {
            if (Build.VERSION.SDK_INT < 29) return CallerAccess(false)
            val roles = context.getSystemService(RoleManager::class.java) ?: return CallerAccess(false)
            val manager = context.getSystemService(NotificationManager::class.java) ?: return CallerAccess(false)
            return try {
                val available = roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)
                CallerAccess(
                    available = available,
                    roleHeld = available && roles.isRoleHeld(RoleManager.ROLE_CALL_SCREENING),
                    permissionNeeded = Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED,
                    notificationsEnabled = manager.areNotificationsEnabled(),
                    channelBlocked = manager.getNotificationChannel(CallerNotifications.CHANNEL)?.importance ==
                        NotificationManager.IMPORTANCE_NONE,
                )
            } catch (_: RuntimeException) {
                CallerAccess(false)
            }
        }
    }
}

internal object CallerNotifications {
    const val CHANNEL = "incoming_card"
    private const val ID = 1701
    private const val LIFETIME_MS = 20_000L

    fun settings(context: Context, channel: Boolean): Intent =
        Intent(if (channel) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS else Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .apply { if (channel) putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL) }

    fun cancel(context: Context) {
        try {
            context.getSystemService(NotificationManager::class.java)?.cancel(ID)
        } catch (_: SecurityException) {
            // 알림 권한을 이미 해제한 기기
        }
    }

    fun show(context: Context, label: CallerLabel) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val channel = NotificationChannel(CHANNEL, "수신 명함", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "전화가 올 때 일치하는 명함 한 장을 잠시 표시해요."
            lockscreenVisibility = Notification.VISIBILITY_SECRET
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
        val open = Intent().setClassName(context, context.packageName + ".CallerCard")
            .putExtra("caller_card_id", label.id)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(
            context, ID, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_caller_card)
            .setSubText("전화 수신")
            .setContentTitle(label.title)
            .setContentText(label.subtitle.ifEmpty { "눌러서 명함 보기" })
            .setContentIntent(tap)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setTimeoutAfter(LIFETIME_MS)
            .setAutoCancel(true)
            .setLocalOnly(true)
            .build()
        manager.notify(ID, notification)
    }
}
