package app.shengxin.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PricePairingTest {
    private fun price(vararg rows: String) = requireNotNull(parseScreenshot(rows.mapIndexed { i, text ->
        OcrLine(text, 0, i * 32, 260, i * 32 + 24)
    }).price)

    @Test fun amountBeforeAndAfterLabel() {
        assertEquals(1680L, price("16.80到手价", "原价¥39").value)
        assertEquals(1680L, price("到手价16.80", "划线价¥39").value)
        assertEquals(1680L, price("¥16.80券后价 划线价¥39").value)
    }

    @Test fun labelBetweenPricesNeedsConfirmation() {
        val result = price("¥16.80 到手价 ¥39.90")
        assertEquals(1680L, result.value)
        assertTrue(result.suspicious)
        assertTrue(price("¥16.80", "券后价", "¥39.90").suspicious)
        assertEquals(1680L, price("8 到手价¥16.80").value)
        assertTrue(price("实付¥20", "实付¥22").suspicious)
    }

    @Test fun adjacentLabelsAndUnrelatedBalance() {
        assertEquals(1280L, price("秒杀价", "12.80", "原价¥32", "账户余额155.60元").value)
        assertEquals(1280L, price("¥12.80", "秒杀价", "可用余额155.60元").value)
        assertEquals(1280L, price("划线价¥32", "实付", "12.80").value)
        assertEquals(1280L, price("12.80", "券后", "原价¥32").value)
    }

    @Test fun totalOnEitherSideIsRisky() {
        assertTrue(price("36.00合计").suspicious)
        assertTrue(price("合计", "36.00").suspicious)
        assertTrue(price("36.00", "共计").suspicious)
    }
}
