package app.shengxin.shopping.reminder

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.shengxin.shopping.MainActivity
import app.shengxin.shopping.R

interface AlarmPlatform {
    fun canScheduleExactAlarms(): Boolean
    fun scheduleExact(itemId: String, triggerAtMs: Long): Boolean
    fun cancel(itemId: String)
    fun showNotification(itemId: String, title: String, body: String): Boolean
    fun cancelNotification(itemId: String)
}

class AndroidAlarmPlatform(context: Context) : AlarmPlatform {
    private val appContext = context.applicationContext

    private val alarmManager: AlarmManager?
        get() = appContext.getSystemService(AlarmManager::class.java)

    fun ensureNotificationChannel() {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(ReminderContract.CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                ReminderContract.CHANNEL_ID,
                ReminderContract.CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = ReminderContract.CHANNEL_DESC
            }
            manager.createNotificationChannel(channel)
        }
    }

    override fun canScheduleExactAlarms(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return alarmManager?.canScheduleExactAlarms() == true
    }

    override fun scheduleExact(itemId: String, triggerAtMs: Long): Boolean {
        val manager = alarmManager ?: return false
        if (!canScheduleExactAlarms()) return false
        val pi = alarmPendingIntent(itemId, create = true) ?: return false
        return try {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    override fun cancel(itemId: String) {
        val pi = alarmPendingIntent(itemId, create = false) ?: return
        alarmManager?.cancel(pi)
        pi.cancel()
    }

    @SuppressLint("MissingPermission")
    override fun showNotification(itemId: String, title: String, body: String): Boolean {
        val perms = ReminderPermissionHelper.checkPermissions(appContext)
        if (!perms.hasNotificationPermission) return false
        ensureNotificationChannel()

        val notifId = ReminderContract.notificationIdFor(itemId)

        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            action = ReminderContract.ACTION_OPEN_ITEM
            data = Uri.parse("shengxin://reminder/open/$itemId")
            putExtra(ReminderContract.EXTRA_ITEM_ID, itemId)
            putExtra(ReminderContract.EXTRA_NOTIFICATION_ID, notifId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openPi = PendingIntent.getActivity(
            appContext,
            ReminderContract.openItemRequestCodeFor(itemId),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val boughtIntent = Intent(appContext, MainActivity::class.java).apply {
            action = ReminderContract.ACTION_OPEN_PURCHASE_LOG
            data = Uri.parse("shengxin://reminder/bought/$itemId")
            putExtra(ReminderContract.EXTRA_ITEM_ID, itemId)
            putExtra(ReminderContract.EXTRA_NOTIFICATION_ID, notifId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val boughtPi = PendingIntent.getActivity(
            appContext,
            ReminderContract.boughtRequestCodeFor(itemId),
            boughtIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snoozeIntent = Intent(appContext, ReminderActionReceiver::class.java).apply {
            action = ReminderContract.ACTION_SNOOZE_3_DAYS
            data = Uri.parse("shengxin://reminder/snooze/$itemId")
            putExtra(ReminderContract.EXTRA_ITEM_ID, itemId)
            putExtra(ReminderContract.EXTRA_NOTIFICATION_ID, notifId)
        }
        val snoozePi = PendingIntent.getBroadcast(
            appContext,
            ReminderContract.snoozeRequestCodeFor(itemId),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(appContext, ReminderContract.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_reminder)
            .setColor(0xFFB5532F.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .addAction(0, "已买", boughtPi)
            .addAction(0, "推后 3 天", snoozePi)
            .build()

        return runCatching {
            NotificationManagerCompat.from(appContext).notify(notifId, notification)
            true
        }.getOrDefault(false)
    }

    override fun cancelNotification(itemId: String) {
        NotificationManagerCompat.from(appContext).cancel(ReminderContract.notificationIdFor(itemId))
    }

    private fun alarmPendingIntent(itemId: String, create: Boolean): PendingIntent? {
        val intent = Intent(appContext, ReminderAlarmReceiver::class.java).apply {
            action = ReminderContract.ACTION_ALARM_TRIGGER
            data = Uri.parse("shengxin://reminder/alarm/$itemId")
            putExtra(ReminderContract.EXTRA_ITEM_ID, itemId)
        }
        val flags = if (create) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(
            appContext,
            ReminderContract.alarmRequestCodeFor(itemId),
            intent,
            flags,
        )
    }
}
