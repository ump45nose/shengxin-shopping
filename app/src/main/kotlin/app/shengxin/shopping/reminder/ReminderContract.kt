package app.shengxin.shopping.reminder

import android.content.Intent
import app.shengxin.core.Purchase
import app.shengxin.shopping.ui.formatUnitPrice
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit

sealed interface ReminderNavigation {
    data class OpenItem(val itemId: String) : ReminderNavigation
    data class OpenPurchaseLog(val itemId: String) : ReminderNavigation
}

data class ParsedReminderIntent(
    val navigation: ReminderNavigation,
    val notificationId: Int?,
)

object ReminderContract {
    const val CHANNEL_ID = "restock_reminders"
    const val CHANNEL_NAME = "补货提醒"
    const val CHANNEL_DESC = "日用品临近用完时按时提醒补货"

    const val ACTION_ALARM_TRIGGER = "app.shengxin.shopping.action.RESTOCK_ALARM"
    const val ACTION_SNOOZE_3_DAYS = "app.shengxin.shopping.action.SNOOZE_3_DAYS"
    const val ACTION_OPEN_ITEM = "app.shengxin.shopping.action.OPEN_ITEM"
    const val ACTION_OPEN_PURCHASE_LOG = "app.shengxin.shopping.action.OPEN_PURCHASE_LOG"

    const val EXTRA_ITEM_ID = "extra_item_id"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    fun notificationIdFor(itemId: String): Int =
        (itemId.hashCode() and 0x0FFFFFFF) + 10_000

    fun alarmRequestCodeFor(itemId: String): Int =
        ("alarm:$itemId".hashCode() and 0x0FFFFFFF) + 20_000

    fun openItemRequestCodeFor(itemId: String): Int =
        ("open:$itemId".hashCode() and 0x0FFFFFFF) + 30_000

    fun boughtRequestCodeFor(itemId: String): Int =
        ("bought:$itemId".hashCode() and 0x0FFFFFFF) + 40_000

    fun snoozeRequestCodeFor(itemId: String): Int =
        ("snooze:$itemId".hashCode() and 0x0FFFFFFF) + 50_000

    fun parseNavigation(intent: Intent?): ParsedReminderIntent? {
        if (intent == null) return null
        val itemId = intent.getStringExtra(EXTRA_ITEM_ID)?.takeIf { it.isNotBlank() } ?: return null
        val notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1).takeIf { it >= 0 }
        val nav = when (intent.action) {
            ACTION_OPEN_ITEM -> ReminderNavigation.OpenItem(itemId)
            ACTION_OPEN_PURCHASE_LOG -> ReminderNavigation.OpenPurchaseLog(itemId)
            else -> return null
        }
        return ParsedReminderIntent(navigation = nav, notificationId = notifId)
    }

    fun formatNotificationContent(
        itemName: String,
        restockDate: LocalDate,
        goodLine: BigDecimal?,
        latestPurchase: Purchase?,
        today: LocalDate,
    ): Pair<String, String> {
        val daysUntil = ChronoUnit.DAYS.between(today, restockDate)
        val title = when {
            daysUntil > 0L -> "$itemName · ${daysUntil} 天后用完"
            daysUntil == 0L -> "$itemName · 今天用完"
            else -> "$itemName · 已过 ${-daysUntil} 天"
        }

        val goodPart = goodLine?.let { "好价线 ¥${formatUnitPrice(it)}" }
        val lastPart = latestPurchase?.let { purchase ->
            val who = purchase.recordedBy.trim()
                .ifEmpty { purchase.updatedBy.trim() }
                .ifEmpty { "我" }
            val store = purchase.store?.trim()?.takeIf { it.isNotEmpty() }
            val price = "¥${formatUnitPrice(purchase.unitPrice)}"
            listOfNotNull(who, store, price).joinToString(" ")
        }

        val body = listOfNotNull(goodPart, lastPart)
            .joinToString(" · ")
            .ifBlank { "记得提前补货" }

        return title to body
    }
}
