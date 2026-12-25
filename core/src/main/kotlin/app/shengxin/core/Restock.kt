package app.shengxin.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class RestockEstimate(
    val restockDate: LocalDate,
    val daysUntil: Long,
    val averageIntervalDays: Int?,
    val isManual: Boolean,
)

/**
 * 推算补货日与平均消耗间隔。
 * 调用方传入同一家庭、同一清单项的买入记录：
 * - 手动补货日优先；
 * - 有效买入（未删除、数量 > 0、实付 >= 0）满 2 个不同日期后：
 *   平均每单位消耗天数 = (最近一次买入日 - 最早一次买入日) / 最近一次之前累计买入数量，
 *   补货日 = 最近一次买入日 + round(平均每单位消耗天数 × 最近一次买入数量)（囤货按数量顺延）；
 * - 不足 2 次有效买入或日期跨度为 0 时返回 null。
 */
fun restockEstimate(
    purchases: List<Purchase>,
    manualRestock: LocalDate? = null,
    today: LocalDate = LocalDate.now(),
): RestockEstimate? {
    val valid = purchases.filter { !it.deleted && it.quantity > 0 && it.priceFen >= 0L }
    val byDate = valid.groupBy { it.date }.entries.sortedBy { it.key }

    var averageIntervalDays: Int? = null
    var autoDate: LocalDate? = null
    if (byDate.size >= 2) {
        val firstDate = byDate.first().key
        val lastDate = byDate.last().key
        val totalDays = ChronoUnit.DAYS.between(firstDate, lastDate)
        val priorQuantity = byDate.dropLast(1).sumOf { entry -> entry.value.sumOf { it.quantity.toLong() } }
        val lastQuantity = byDate.last().value.sumOf { it.quantity.toLong() }
        if (totalDays > 0L && priorQuantity > 0L && lastQuantity > 0L) {
            val avgDaysPerUnit = totalDays.toDouble() / priorQuantity.toDouble()
            averageIntervalDays = max(1, avgDaysPerUnit.roundToInt())
            val offsetDays = max(1L, (avgDaysPerUnit * lastQuantity).roundToLong())
            autoDate = lastDate.plusDays(offsetDays)
        }
    }

    if (manualRestock != null) {
        return RestockEstimate(
            restockDate = manualRestock,
            daysUntil = ChronoUnit.DAYS.between(today, manualRestock),
            averageIntervalDays = averageIntervalDays,
            isManual = true,
        )
    }

    val computed = autoDate ?: return null
    return RestockEstimate(
        restockDate = computed,
        daysUntil = ChronoUnit.DAYS.between(today, computed),
        averageIntervalDays = averageIntervalDays,
        isManual = false,
    )
}

fun restockDate(
    purchases: List<Purchase>,
    manualRestock: LocalDate? = null,
    today: LocalDate = LocalDate.now(),
): LocalDate? = restockEstimate(purchases, manualRestock, today)?.restockDate

fun remindAt(
    restockDate: LocalDate,
    leadDays: Int = 3,
    hour: Int = 9,
    zone: ZoneId = ZoneId.systemDefault(),
): Instant {
    require(leadDays >= 0) { "leadDays must be >= 0" }
    require(hour in 0..23) { "hour must be in 0..23" }
    val remindDate = restockDate.minusDays(leadDays.toLong())
    return ZonedDateTime.of(remindDate, LocalTime.of(hour, 0), zone).toInstant()
}

fun snoozeRemindAt(
    baseTime: Instant,
    days: Int = 3,
    hour: Int = 9,
    zone: ZoneId = ZoneId.systemDefault(),
): Instant {
    require(days > 0) { "days must be > 0" }
    require(hour in 0..23) { "hour must be in 0..23" }
    val targetDate = baseTime.atZone(zone).toLocalDate().plusDays(days.toLong())
    return ZonedDateTime.of(targetDate, LocalTime.of(hour, 0), zone).toInstant()
}
