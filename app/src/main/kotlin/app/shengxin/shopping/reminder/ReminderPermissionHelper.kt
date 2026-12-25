package app.shengxin.shopping.reminder

import android.Manifest
import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

data class ReminderPermissionState(
    val hasNotificationPermission: Boolean = true,
    val hasExactAlarmPermission: Boolean = true,
) {
    val isAvailable: Boolean
        get() = hasNotificationPermission && hasExactAlarmPermission

    fun unavailableMessage(): String = when {
        !hasNotificationPermission && !hasExactAlarmPermission ->
            "提醒不可用 · 缺少通知和精确闹钟权限"
        !hasNotificationPermission ->
            "提醒不可用 · 通知权限未开启"
        !hasExactAlarmPermission ->
            "提醒不可用 · 精确闹钟权限未开启"
        else -> ""
    }
}

object ReminderPermissionHelper {
    private const val PREFS_NAME = "shengxin_reminder_prefs"
    private const val KEY_XIAOMI_GUIDE_SHOWN = "xiaomi_guide_shown"

    fun checkPermissions(context: Context): ReminderPermissionState {
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val notifEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val hasNotification = notifGranted && notifEnabled

        val hasExactAlarm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = context.getSystemService(AlarmManager::class.java)
            alarmManager?.canScheduleExactAlarms() == true
        } else {
            true
        }

        return ReminderPermissionState(
            hasNotificationPermission = hasNotification,
            hasExactAlarmPermission = hasExactAlarm,
        )
    }

    fun isXiaomiDevice(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty(),
    ): Boolean {
        val combined = "$manufacturer $brand".lowercase()
        return "xiaomi" in combined || "redmi" in combined || "poco" in combined
    }

    fun hasShownXiaomiGuide(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_XIAOMI_GUIDE_SHOWN, false)

    fun markXiaomiGuideShown(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_XIAOMI_GUIDE_SHOWN, true)
            .apply()
    }

    fun buildAppDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildNotificationSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildExactAlarmSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            buildAppDetailsIntent(context)
        }

    fun openRecommendedPermissionSettings(context: Context, state: ReminderPermissionState): Boolean {
        val primary = when {
            !state.hasNotificationPermission -> buildNotificationSettingsIntent(context)
            !state.hasExactAlarmPermission -> buildExactAlarmSettingsIntent(context)
            else -> buildNotificationSettingsIntent(context)
        }
        return startFirstResolvable(context, listOf(primary, buildAppDetailsIntent(context)))
    }

    fun openXiaomiAutoStartSettings(context: Context): Boolean {
        val candidates = listOf(
            Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity",
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            buildAppDetailsIntent(context),
        )
        return startFirstResolvable(context, candidates)
    }

    fun openXiaomiBatterySettings(context: Context): Boolean {
        val candidates = listOf(
            Intent().apply {
                component = ComponentName(
                    "com.miui.powerkeeper",
                    "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
                )
                putExtra("package_name", context.packageName)
                putExtra("package_label", "省心购物")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            buildAppDetailsIntent(context),
        )
        return startFirstResolvable(context, candidates)
    }

    private fun startFirstResolvable(context: Context, intents: List<Intent>): Boolean {
        for (intent in intents) {
            val started = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (started) return true
        }
        return false
    }
}
