package app.shengxin.core

import app.shengxin.core.CompareBasis.*
import app.shengxin.core.SpecField.*
import app.shengxin.core.Verdict.*
import java.time.LocalDate
import kotlin.test.*

class CoreTest {
    private fun checkPrice(fen: Long, spec: Spec, basis: CompareBasis, amount: String, price: String) {
        val result = assertIs<UnitPriceResult.Ok>(unitPrice(fen, spec, basis))
        assertEquals(0, result.totalAmount.compareTo(amount.toBigDecimal()))
        assertEquals(0, result.value.compareTo(price.toBigDecimal()))
    }

    @Test fun paper() {
        val primary = Spec(layers = 3, pulls = 130, packs = 24, lengthMm = 200, widthMm = 100)
        checkPrice(3120, primary, PER_100_PULLS, "3120", "1")
        checkPrice(1872, primary, PER_SQUARE_METER_SINGLE_LAYER, "187.2", "0.1")
        val backup = primary.copy(layers = 4, lengthMm = 250)
        checkPrice(1560, backup, PER_SQUARE_METER_SINGLE_LAYER, "312", "0.05")
        checkPrice(1200, Spec(pulls = 100, packsPerUnit = 6, quantity = 2), PER_100_PULLS, "1200", "1")
    }

    @Test fun otherUnits() {
        checkPrice(800, Spec(pieces = 40, packs = 2), PER_PIECE, "80", "0.1")
        checkPrice(1500, Spec(grams = 150), PER_GRAM, "150", "0.1")
        checkPrice(2500, Spec(milliliters = 500, quantity = 5), PER_ML, "2500", "0.01")
    }

    @Test fun missing() {
        assertEquals(UnitPriceResult.Missing(setOf(PULLS, PACKS)),
            unitPrice(100, Spec(pulls = 0), PER_100_PULLS))
        assertEquals(UnitPriceResult.Missing(setOf(LAYERS, LENGTH_MM, WIDTH_MM)),
            unitPrice(100, Spec(pulls = 20, packs = 2), PER_SQUARE_METER_SINGLE_LAYER))
    }

    @Test fun decisions() {
        val low = 1.toBigDecimal()
        val high = 2.toBigDecimal()
        assertNull(verdict(low, null, high))
        assertEquals(STOCK_UP, verdict(low, low, high))
        assertEquals(BUY, verdict(high, low, high))
        assertEquals(BUY, verdict(high, low, null))
        assertEquals(WAIT, verdict(high + low, low, high))
    }

    private fun parse(vararg lines: String) = parseScreenshot(lines.mapIndexed { n, text ->
        OcrLine(text, 0, n * 30, 200, n * 30 + 20)
    })

    @Test fun paidAndDiscounts() {
        assertEquals(1410L, parse("商品价￥29.7", "订单实付￥14.1").price?.value)
        val total = parse("单品价￥58.37", "合计￥85.03").price!!
        assertEquals(5837L, total.value)
        assertTrue(total.suspicious)
        val paid = parse("优惠￥8.91 实付￥8.58").price!!
        assertEquals(858L, paid.value)
        assertTrue(paid.suspicious)
        assertEquals(690L, parse("划线价￥9.9", "券后价￥6.9").price?.value)
        assertTrue(parse("￥9", "￥8").price!!.suspicious)
    }

    @Test fun incompleteBundle() {
        val quote = parse("6 提 × 210 抽", "实付 11.49元")
        assertEquals(1149L, quote.price?.value)
        assertTrue(quote.spec.getValue(QUANTITY).suspicious)
        assertNull(quote.spec[PACKS_PER_UNIT])
    }

    @Test fun darkBackgroundAndMissingSpec() {
        val quote = parse("3层 100抽×24包", "券后¥17.5")
        assertEquals(1750L, quote.price?.value)
        assertEquals(24, quote.spec[PACKS]?.value)
        assertEquals(100, quote.spec[PULLS]?.value)
        assertEquals(3, quote.spec[LAYERS]?.value)
        val blank = parse("到手价 19.90")
        assertEquals(1990L, blank.price?.value)
        assertTrue(blank.spec.isEmpty())
        assertNull(parse("100抽24包").price)
    }

    @Test fun separateBoxesAndOrderQuantity() {
        val quote = parseScreenshot(listOf(
            OcrLine("3240", 0, 0, 50, 20),
            OcrLine("抽纸4层90抽×36包", 60, 2, 240, 22),
            OcrLine("×3", 260, 1, 280, 21),
            OcrLine("券后价", 0, 40, 60, 60),
            OcrLine("￥49.02", 80, 40, 160, 60),
        ))
        assertEquals(4902L, quote.price?.value)
        assertEquals(90, quote.spec[PULLS]?.value)
        assertEquals(3, quote.spec[QUANTITY]?.value)
        assertEquals(36, quote.spec[PACKS]?.value)
    }

    @Test fun totalPullsAndBundles() {
        val quote = parse("12包960抽", "实付¥14.10", "共优惠15.60元")
        assertTrue(quote.price!!.suspicious)
        assertEquals(80, quote.spec[PULLS]?.value)
        val bundle = parse("6提 每提4包 210抽")
        assertEquals(4, bundle.spec[PACKS_PER_UNIT]?.value)
        assertFalse(bundle.spec.getValue(QUANTITY).suspicious)
    }

    @Test fun recentPrices() {
        val history = listOf(1, 9, 3, 6, 4, 5, 10).mapIndexed { i, price ->
            Purchase(updatedBy = "A", itemId = "i", productId = "p", spec = Spec(grams = 1),
                priceFen = price * 100L, quantity = 1, unitPrice = price.toBigDecimal(),
                date = LocalDate.of(2026, 1, i + 1))
        }.reversed()
        assertEquals(PriceLines(null, null), priceLines(null, null, history.take(1)))
        assertEquals(PriceLines(7.5.toBigDecimal(), 7.5.toBigDecimal()), priceLines(null, null, history.take(2)))
        assertEquals(PriceLines(3.5.toBigDecimal(), 5.5.toBigDecimal()), priceLines(null, null, history))
        assertEquals(PriceLines(2.toBigDecimal(), 5.5.toBigDecimal()), priceLines(2.toBigDecimal(), null, history))
    }

    @Test fun evidence() {
        fun entry(status: EvidenceStatus) = Evidence(updatedBy = "A", productId = "p", type = "标准",
            status = status, source = EvidenceSource.PACKAGING)
        val verified = entry(EvidenceStatus.VERIFIED)
        assertEquals(EvidenceSummary.UNKNOWN, aggregate(emptyList()))
        assertEquals(EvidenceSummary.VERIFIED, aggregate(listOf(verified)))
        assertEquals(EvidenceSummary.PARTIAL, aggregate(listOf(verified, entry(EvidenceStatus.PENDING))))
        assertEquals(EvidenceSummary.UNKNOWN, aggregate(EvidenceStatus.entries.map(::entry)))
    }
}
