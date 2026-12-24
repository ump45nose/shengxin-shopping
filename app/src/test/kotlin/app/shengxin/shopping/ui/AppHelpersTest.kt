package app.shengxin.shopping.ui

import app.shengxin.shopping.data.computeTopCenterSquareCrop
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppHelpersTest {

    @Test
    fun cropsTopCenterSquareInsideBounds() {
        val portrait = computeTopCenterSquareCrop(1080, 2400)
        assertEquals(portrait.width, portrait.height)
        assertEquals(1080, portrait.width)
        assertEquals(0, portrait.left)
        assertTrue(portrait.top in 100..400)
        assertTrue(portrait.top + portrait.height <= 2400)

        val landscape = computeTopCenterSquareCrop(1600, 900)
        assertEquals(900, landscape.width)
        assertEquals(900, landscape.height)
        assertEquals(350, landscape.left)
        assertEquals(0, landscape.top)

        val tiny = computeTopCenterSquareCrop(50, 50)
        assertEquals(50, tiny.width)
        assertEquals(50, tiny.height)
        assertEquals(0, tiny.left)
        assertEquals(0, tiny.top)
    }

    @Test
    fun parsesYuanInputToFenAccurately() {
        assertEquals(4590L, parseYuanToFen("45.90"))
        assertEquals(4590L, parseYuanToFen("¥45.9"))
        assertEquals(1000L, parseYuanToFen("10"))
        assertEquals(0L, parseYuanToFen("0"))
        assertNull(parseYuanToFen(""))
        assertNull(parseYuanToFen("-5"))
        assertNull(parseYuanToFen("abc"))
        assertNull(parseYuanToFen("1.234"))
    }

    @Test
    fun computesRulerPositionAcrossThreeSegments() {
        val good = BigDecimal("1.55")
        val usual = BigDecimal("1.79")

        val stockUp = computeRulerPosition(BigDecimal("1.47"), good, usual)
        assertTrue(stockUp in 0.30f..0.38f, "Expected ~0.34, got $stockUp")

        val atGood = computeRulerPosition(good, good, usual)
        assertEquals(0.4375f, atGood, 0.001f)

        val midBuy = computeRulerPosition(BigDecimal("1.67"), good, usual)
        assertEquals(0.5875f, midBuy, 0.001f)

        val atUsual = computeRulerPosition(usual, good, usual)
        assertEquals(0.7375f, atUsual, 0.001f)

        val wait = computeRulerPosition(BigDecimal("1.95"), good, usual)
        assertTrue(wait > 0.75f && wait <= 0.96f, "Expected wait segment, got $wait")
    }
}
