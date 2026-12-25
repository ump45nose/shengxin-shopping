package app.shengxin.shopping.reminder

import app.shengxin.core.priceLines
import app.shengxin.core.remindAt
import app.shengxin.core.restockEstimate
import app.shengxin.core.snoozeRemindAt
import app.shengxin.shopping.data.LocalReminderEntity
import app.shengxin.shopping.data.ShengxinDatabase
import app.shengxin.shopping.data.toCore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ReminderScheduler(
    private val db: ShengxinDatabase,
    private val platform: AlarmPlatform,
    private val activeFamilyIdProvider: () -> String?,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val mutex = Mutex()

    /**
     * 按当前家庭的清单项与买入记录重算全部补货日，并重排本机精确闹钟。
     * @param fromBoot 为 true 时（开机恢复），若未触发的闹钟在关机期间已过点且尚未超出补货日，立即补发通知。
     * @return 成功排入 AlarmManager 的闹钟条数。
     */
    suspend fun rescheduleAll(fromBoot: Boolean = false): Int = mutex.withLock {
        val familyId = activeFamilyIdProvider()?.takeIf { it.isNotBlank() }
        if (familyId == null) {
            cancelAllLocked()
            return@withLock 0
        }

        val nowMs = clock()
        val zone = zoneProvider()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()

        val existingMap = db.localReminderDao().getAll().associateBy { it.itemId }
        val activeItems = db.itemDao().getActiveByFamily(familyId).map { it.toCore() }
        val purchasesByItem = db.purchaseDao().getActiveByFamily(familyId)
            .map { it.toCore() }
            .groupBy { it.itemId }

        val activeItemIds = activeItems.map { it.id }.toSet()
        for ((itemId, existing) in existingMap) {
            if (itemId !in activeItemIds || existing.familyId != familyId) {
                platform.cancel(itemId)
                platform.cancelNotification(itemId)
                db.localReminderDao().deleteByItemId(itemId)
            }
        }

        var scheduledCount = 0
        for (item in activeItems) {
            val itemPurchases = purchasesByItem[item.id].orEmpty()
            val estimate = restockEstimate(itemPurchases, item.manualRestock, today)
            val existing = existingMap[item.id]?.takeIf { it.familyId == familyId }

            if (estimate == null) {
                val activeDebug = existing?.debugOverrideAtMs
                if (activeDebug != null && (existing.firedAtMs == null || existing.firedAtMs < activeDebug)) {
                    val updated = existing.copy(
                        itemName = item.name,
                        triggerAtMs = activeDebug,
                        updatedAtMs = nowMs,
                    )
                    db.localReminderDao().upsert(updated)
                    if (activeDebug > nowMs) {
                        if (platform.scheduleExact(item.id, activeDebug)) scheduledCount++
                    } else if (fromBoot) {
                        deliverReminderLocked(item.id, familyId, nowMs, zone)
                    }
                } else {
                    if (existing != null) {
                        platform.cancel(item.id)
                        platform.cancelNotification(item.id)
                        db.localReminderDao().deleteByItemId(item.id)
                    }
                }
                continue
            }

            val restockDateStr = estimate.restockDate.toString()
            val defaultTriggerMs = remindAt(
                restockDate = estimate.restockDate,
                leadDays = DEFAULT_LEAD_DAYS,
                hour = DEFAULT_REMIND_HOUR,
                zone = zone,
            ).toEpochMilli()

            val sameRestockDate = existing?.restockDate == restockDateStr
            val activeSnoozeMs = if (existing != null && existing.snoozedForRestockDate == restockDateStr) {
                existing.snoozedUntilMs
            } else {
                null
            }
            val activeDebugMs = if (sameRestockDate) existing?.debugOverrideAtMs else null
            val effectiveTriggerMs = activeDebugMs ?: activeSnoozeMs ?: defaultTriggerMs
            val preservedFiredAtMs = if (sameRestockDate) existing?.firedAtMs else null
            val alreadyFired = preservedFiredAtMs != null && preservedFiredAtMs >= effectiveTriggerMs

            val entity = LocalReminderEntity(
                itemId = item.id,
                familyId = familyId,
                itemName = item.name,
                restockDate = restockDateStr,
                triggerAtMs = effectiveTriggerMs,
                snoozedUntilMs = activeSnoozeMs,
                snoozedForRestockDate = if (activeSnoozeMs != null) restockDateStr else null,
                debugOverrideAtMs = activeDebugMs,
                firedAtMs = preservedFiredAtMs,
                updatedAtMs = nowMs,
            )
            db.localReminderDao().upsert(entity)

            if (alreadyFired) {
                platform.cancel(item.id)
                continue
            }

            if (effectiveTriggerMs > nowMs) {
                if (platform.scheduleExact(item.id, effectiveTriggerMs)) {
                    scheduledCount++
                }
            } else if (fromBoot && (!estimate.restockDate.isBefore(today) || activeDebugMs != null)) {
                deliverReminderLocked(item.id, familyId, nowMs, zone)
            } else {
                platform.cancel(item.id)
            }
        }
        scheduledCount
    }

    suspend fun onAlarmFired(itemId: String): Boolean = mutex.withLock {
        val familyId = activeFamilyIdProvider()?.takeIf { it.isNotBlank() } ?: return@withLock false
        deliverReminderLocked(itemId, familyId, clock(), zoneProvider())
    }

    suspend fun snoozeItem(itemId: String, days: Int = DEFAULT_SNOOZE_DAYS): Long? = mutex.withLock {
        platform.cancelNotification(itemId)
        val familyId = activeFamilyIdProvider()?.takeIf { it.isNotBlank() } ?: return@withLock null
        val item = db.itemDao().getByIdAndFamily(itemId, familyId)
            ?.takeIf { !it.deleted }
            ?.toCore()
            ?: return@withLock null

        val nowMs = clock()
        val zone = zoneProvider()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val existing = db.localReminderDao().getByItemId(itemId)?.takeIf { it.familyId == familyId }
        val purchases = db.purchaseDao().getActiveByItemAndFamily(itemId, familyId).map { it.toCore() }
        val restockDateStr = restockEstimate(purchases, item.manualRestock, today)?.restockDate?.toString()
            ?: existing?.restockDate
            ?: today.plusDays(days.toLong()).toString()

        val snoozedMs = snoozeRemindAt(
            baseTime = Instant.ofEpochMilli(nowMs),
            days = days,
            hour = DEFAULT_REMIND_HOUR,
            zone = zone,
        ).toEpochMilli()

        val updated = LocalReminderEntity(
            itemId = item.id,
            familyId = familyId,
            itemName = item.name,
            restockDate = restockDateStr,
            triggerAtMs = snoozedMs,
            snoozedUntilMs = snoozedMs,
            snoozedForRestockDate = restockDateStr,
            debugOverrideAtMs = null,
            firedAtMs = null,
            updatedAtMs = nowMs,
        )
        db.localReminderDao().upsert(updated)
        platform.scheduleExact(item.id, snoozedMs)
        snoozedMs
    }

    /**
     * 仅限 debug 构建使用：把指定清单项的提醒临时改到 delayMs 后触发，方便真机/模拟器端到端验收。
     */
    suspend fun scheduleDebugReminder(itemId: String, delayMs: Long): Long? = mutex.withLock {
        val familyId = activeFamilyIdProvider()?.takeIf { it.isNotBlank() } ?: return@withLock null
        val item = db.itemDao().getByIdAndFamily(itemId, familyId)
            ?.takeIf { !it.deleted }
            ?.toCore()
            ?: return@withLock null

        val nowMs = clock()
        val zone = zoneProvider()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val purchases = db.purchaseDao().getActiveByItemAndFamily(itemId, familyId).map { it.toCore() }
        val restockDate = restockEstimate(purchases, item.manualRestock, today)?.restockDate
            ?: today.plusDays(DEFAULT_LEAD_DAYS.toLong())

        val triggerAtMs = nowMs + delayMs.coerceAtLeast(1_000L)
        val entity = LocalReminderEntity(
            itemId = item.id,
            familyId = familyId,
            itemName = item.name,
            restockDate = restockDate.toString(),
            triggerAtMs = triggerAtMs,
            snoozedUntilMs = null,
            snoozedForRestockDate = null,
            debugOverrideAtMs = triggerAtMs,
            firedAtMs = null,
            updatedAtMs = nowMs,
        )
        db.localReminderDao().upsert(entity)
        platform.scheduleExact(item.id, triggerAtMs)
        triggerAtMs
    }

    suspend fun cancelAll() = mutex.withLock {
        cancelAllLocked()
    }

    private suspend fun cancelAllLocked() {
        val rows = db.localReminderDao().getAll()
        for (row in rows) {
            platform.cancel(row.itemId)
            platform.cancelNotification(row.itemId)
        }
        db.localReminderDao().deleteAll()
    }

    private suspend fun deliverReminderLocked(
        itemId: String,
        familyId: String,
        nowMs: Long,
        zone: ZoneId,
    ): Boolean {
        val item = db.itemDao().getByIdAndFamily(itemId, familyId)
            ?.takeIf { !it.deleted }
            ?.toCore()
        if (item == null) {
            platform.cancel(itemId)
            platform.cancelNotification(itemId)
            db.localReminderDao().deleteByItemId(itemId)
            return false
        }

        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val purchases = db.purchaseDao().getActiveByItemAndFamily(itemId, familyId).map { it.toCore() }
        val existing = db.localReminderDao().getByItemId(itemId)?.takeIf { it.familyId == familyId }
        val restockDate = restockEstimate(purchases, item.manualRestock, today)?.restockDate
            ?: existing?.restockDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: today.plusDays(DEFAULT_LEAD_DAYS.toLong())

        val lines = priceLines(item.manualGood, item.manualUsual, purchases)
        val latestPurchase = purchases.firstOrNull()
        val (title, body) = ReminderContract.formatNotificationContent(
            itemName = item.name,
            restockDate = restockDate,
            goodLine = lines.goodLine,
            latestPurchase = latestPurchase,
            today = today,
        )

        val shown = platform.showNotification(item.id, title, body)
        val updated = LocalReminderEntity(
            itemId = item.id,
            familyId = familyId,
            itemName = item.name,
            restockDate = restockDate.toString(),
            triggerAtMs = existing?.triggerAtMs ?: nowMs,
            snoozedUntilMs = existing?.snoozedUntilMs,
            snoozedForRestockDate = existing?.snoozedForRestockDate,
            debugOverrideAtMs = null,
            firedAtMs = nowMs,
            updatedAtMs = nowMs,
        )
        db.localReminderDao().upsert(updated)
        return shown
    }

    companion object {
        const val DEFAULT_LEAD_DAYS = 3
        const val DEFAULT_REMIND_HOUR = 9
        const val DEFAULT_SNOOZE_DAYS = 3
    }
}
