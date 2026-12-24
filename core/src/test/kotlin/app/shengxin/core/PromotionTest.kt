package app.shengxin.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PromotionTest {
    private fun parse(vararg rows: String) = parseScreenshot(rows.mapIndexed { i, text ->
        OcrLine(text, 10, 40 * i, 320, 40 * i + 28)
    })

    @Test fun completeButtonPriceBeatsBannerWithLostDecimal() {
        val price = parse("补贴价￥4295", "补贴价42.95", "发起拼单").price!!
        assertEquals(4295L, price.value)
        assertTrue(price.suspicious)
        assertEquals(1860L, parse("剩余2分钟¥186", "¥18.60", "立即拼团").price?.value)
        assertEquals(1280L, parse("实付¥12.8", "¥18.60", "立即拼团").price?.value)
    }

    @Test fun damagedDigitsAreOnlyGuesses() {
        val price = parse("拼团价￥2O45 ￥315").price!!
        assertEquals(2045L, price.value)
        assertTrue(price.suspicious)
        assertEquals(209900L, parse("商品价￥2099").price?.value)
        assertTrue(parse("补贴价¥2468").price!!.suspicious)
    }

    @Test fun misreadCurrencyRequiresButton() {
        val price = parse("支持0元下单", "y8.5", "立即拼团").price!!
        assertEquals(850L, price.value)
        assertTrue(price.suspicious)
        assertNull(parse("y8.5", "其他文字").price)
    }

    @Test fun ignoreSubsidiesAndStoredBalances() {
        assertNull(parse("团价¥/8", "商家补贴25元", "余额￥78", "您有65元会员超市卡").price)
        assertNull(parse("活动朴貼8元 红包已抵2元", "优惠前29.5元").price)
        assertEquals(2200L, parse("补贴后22元", "补贴8元").price?.value)
    }

    @Test fun uncertainPackCounts() {
        val packs = parse("12包整箱", "面巾纸18包4层80抽").spec.getValue(SpecField.PACKS)
        assertEquals(18, packs.value)
        assertTrue(packs.suspicious)
        assertTrue(parse("湿巾60片2至8包").spec.getValue(SpecField.PACKS).suspicious)
    }
}
