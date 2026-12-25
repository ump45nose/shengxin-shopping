package app.shengxin.shopping.reminder

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.shengxin.shopping.ShengxinApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ReminderContract.ACTION_ALARM_TRIGGER) return
        val itemId = intent.getStringExtra(ReminderContract.EXTRA_ITEM_ID)
            ?.takeIf { it.isNotBlank() }
            ?: return
        val app = context.applicationContext as? ShengxinApp ?: return
        val pending = goAsync()
        app.appScope.launch(Dispatchers.IO) {
            try {
                app.reminderScheduler.onAlarmFired(itemId)
            } finally {
                pending.finish()
            }
        }
    }
}

class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ReminderContract.ACTION_SNOOZE_3_DAYS) return
        val itemId = intent.getStringExtra(ReminderContract.EXTRA_ITEM_ID)
            ?.takeIf { it.isNotBlank() }
            ?: return
        val app = context.applicationContext as? ShengxinApp ?: return
        val pending = goAsync()
        app.appScope.launch(Dispatchers.IO) {
            try {
                app.reminderScheduler.snoozeItem(itemId, days = ReminderScheduler.DEFAULT_SNOOZE_DAYS)
            } finally {
                pending.finish()
            }
        }
    }
}

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return
        val app = context.applicationContext as? ShengxinApp ?: return
        val fromBoot = action == Intent.ACTION_BOOT_COMPLETED
        val pending = goAsync()
        app.appScope.launch(Dispatchers.IO) {
            try {
                app.reminderScheduler.rescheduleAll(fromBoot = fromBoot)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}
