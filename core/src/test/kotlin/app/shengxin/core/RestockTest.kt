package app.shengxin.core

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RestockTest {
    private fun purchase(
        date: LocalDate,
        quantity: Int = 1,
        priceFen: Long = 4590L,
        deleted: Boolean = false,
    ) = Purchase(
        updatedBy = "我",
        deleted = deleted,
        itemId = "item-1",
        productId = "prod-1",
        spec = Spec(layers = 3, pulls = 130, packs = 24),
        priceFen = priceFen,
        quantity = quantity,
        unitPrice = BigDecimal("1.47"),
        date = date,
    )

    @Test
    fun returnsNullWhenFewerThanTwoValidPurchasesOrSameDate() {
        val today = LocalDate.of(2026, 12, 24)
        assertNull(restockDate(emptyList(), null, today))
        assertNull(restockDate(listOf(purchase(LocalDate.of(2026, 12, 1))), null, today))
        // 两笔都在同一天，跨度为 0，无法推算消耗间隔
        assertNull(
            restockDate(
                listOf(
                    purchase(LocalDate.of(2026, 12, 1), quantity = 1),
                    purchase(LocalDate.of(2026, 12, 1), quantity = 1),
                ),
                null,
                today,
            )
        )
    }

    @Test
    fun manualRestockTakesPriorityOverEmptyOrAutoComputed() {
        val today = LocalDate.of(2026, 12, 24)
        val manual = LocalDate.of(2027, 2, 1)

        val emptyManual = restockEstimate(emptyList(), manualRestock = manual, today = today)!!
        assertEquals(manual, emptyManual.restockDate)
        assertEquals(39L, emptyManual.daysUntil)
        assertNull(emptyManual.averageIntervalDays)
        assertTrue(emptyManual.isManual)

        val withHistory = listOf(
            purchase(LocalDate.of(2026, 9, 17)),
            purchase(LocalDate.of(2026, 10, 25)),
            purchase(LocalDate.of(2026, 12, 2)),
        )
        assertEquals(manual, restockDate(withHistory, manualRestock = manual, today = today))
        val estWithHistory = restockEstimate(withHistory, manualRestock = manual, today = today)!!
        assertEquals(manual, estWithHistory.restockDate)
        assertEquals(38, estWithHistory.averageIntervalDays)
        assertTrue(estWithHistory.isManual)
    }

    @Test
    fun computesAverageIntervalAndExtendsByLatestQuantityForStockUp() {
        val today = LocalDate.of(2026, 12, 24)

        // 09/17 -> 10/25 (38天) -> 12/02 (38天)，最近买 1 提 -> 2027-01-09
        val regular = listOf(
            purchase(LocalDate.of(2026, 12, 2), quantity = 1),
            purchase(LocalDate.of(2026, 9, 17), quantity = 1),
            purchase(LocalDate.of(2026, 10, 25), quantity = 1),
        )
        val estRegular = restockEstimate(regular, null, today)!!
        assertEquals(LocalDate.of(2027, 1, 9), estRegular.restockDate)
        assertEquals(16L, estRegular.daysUntil)
        assertEquals(38, estRegular.averageIntervalDays)
        assertFalse(estRegular.isManual)

        // 囤货按数量顺延：12/02 一次买 3 提 -> 12/02 + 38 * 3 = 114 天 -> 2027-03-26
        val stockedUp = listOf(
            purchase(LocalDate.of(2026, 9, 17), quantity = 1),
            purchase(LocalDate.of(2026, 10, 25), quantity = 1),
            purchase(LocalDate.of(2026, 12, 2), quantity = 3),
        )
        assertEquals(LocalDate.of(2027, 3, 26), restockDate(stockedUp, null, today))

        // 之前囤过 2 提撑了 60 天（每提 30 天），本次买 1 提 -> 下次 +30 天
        val priorStockUp = listOf(
            purchase(LocalDate.of(2026, 1, 1), quantity = 2),
            purchase(LocalDate.of(2026, 3, 2), quantity = 1),
        )
        val estPrior = restockEstimate(priorStockUp, null, today)!!
        assertEquals(30, estPrior.averageIntervalDays)
        assertEquals(LocalDate.of(2026, 4, 1), estPrior.restockDate)

        // 最近同一天分两笔各买 1 提，合计按 2 提顺延
        val splitLatestDay = listOf(
            purchase(LocalDate.of(2026, 1, 1), quantity = 1),
            purchase(LocalDate.of(2026, 1, 31), quantity = 1),
            purchase(LocalDate.of(2026, 1, 31), quantity = 1),
        )
        assertEquals(LocalDate.of(2026, 4, 1), restockDate(splitLatestDay, null, today))
    }

    @Test
    fun excludesDeletedAndNonPositiveQuantityPurchases() {
        val today = LocalDate.of(2026, 12, 24)
        val withDeleted = listOf(
            purchase(LocalDate.of(2026, 11, 1), quantity = 1),
            purchase(LocalDate.of(2026, 12, 1), quantity = 1, deleted = true),
        )
        assertNull(restockDate(withDeleted, null, today))

        val withZeroQty = listOf(
            purchase(LocalDate.of(2026, 11, 1), quantity = 1),
            purchase(LocalDate.of(2026, 12, 1), quantity = 0),
        )
        assertNull(restockDate(withZeroQty, null, today))

        // 三笔里删掉中间一笔后仍按剩余两笔计算
        val threeWithOneDeleted = listOf(
            purchase(LocalDate.of(2026, 10, 1), quantity = 1),
            purchase(LocalDate.of(2026, 11, 1), quantity = 5, deleted = true),
            purchase(LocalDate.of(2026, 11, 30), quantity = 1),
        )
        // 10/01 到 11/30 共 60 天，前序有效数量为 1 -> 下次 11/30 + 60 = 2027-01-29
        assertEquals(LocalDate.of(2027, 1, 29), restockDate(threeWithOneDeleted, null, today))
    }

    @Test
    fun computesRemindAtAndSnoozeInTargetZone() {
        val zone = ZoneId.of("Asia/Shanghai")
        val restock = LocalDate.of(2026, 1, 9)

        val defaultRemind = remindAt(restock, zone = zone)
        val expectedDefault = ZonedDateTime.of(LocalDate.of(2026, 1, 6), LocalTime.of(9, 0), zone).toInstant()
        assertEquals(expectedDefault, defaultRemind)

        val customRemind = remindAt(restock, leadDays = 5, hour = 20, zone = zone)
        val expectedCustom = ZonedDateTime.of(LocalDate.of(2026, 1, 4), LocalTime.of(20, 0), zone).toInstant()
        assertEquals(expectedCustom, customRemind)

        val snoozed = snoozeRemindAt(Instant.parse("2026-01-06T01:05:00Z"), days = 3, hour = 9, zone = zone)
        val expectedSnoozed = ZonedDateTime.of(LocalDate.of(2026, 1, 9), LocalTime.of(9, 0), zone).toInstant()
        assertEquals(expectedSnoozed, snoozed)

        assertFailsWith<IllegalArgumentException> { remindAt(restock, leadDays = -1, zone = zone) }
        assertFailsWith<IllegalArgumentException> { remindAt(restock, hour = 24, zone = zone) }
        assertFailsWith<IllegalArgumentException> { snoozeRemindAt(defaultRemind, days = 0, zone = zone) }
    }
}
