package app.shengxin.shopping.ui

import app.shengxin.core.SpecField
import app.shengxin.shopping.data.computeTopCenterSquareCrop
import app.shengxin.shopping.data.decodeSuspiciousSpecs
import app.shengxin.shopping.data.encodeSuspiciousSpecs
import app.shengxin.shopping.ui.screens.buildDetailAlertMessage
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

    @Test
    fun roundTripsSuspiciousSpecMapEncoding() {
        val original = linkedMapOf(
            SpecField.PACKS to "请确认所选规格的包数",
            SpecField.QUANTITY to "缺每提或每箱包数",
            SpecField.LAYERS to "",
        )
        val encoded = encodeSuspiciousSpecs(original)
        assertEquals(original, decodeSuspiciousSpecs(encoded))
        assertEquals(emptyMap(), decodeSuspiciousSpecs(""))
        assertEquals(emptyMap(), decodeSuspiciousSpecs(null))
    }

    @Test
    fun buildsAlertMessageForAllMissingAndSuspiciousFields() {
        // 样本 05：价格与包数同时可疑，提示条列明两者名称及各自原因
        val bothSuspicious = buildDetailAlertMessage(
            hasDraft = true,
            showPriceMissing = false,
            priceSuspicious = true,
            priceSuspiciousReason = "促销价格或小数点需确认",
            missingFields = emptySet(),
            suspiciousSpecs = mapOf(SpecField.PACKS to "请确认所选规格的包数"),
        )
        assertEquals(
            "价格、包数待确认\n价格：促销价格或小数点需确认\n包数：请确认所选规格的包数",
            bothSuspicious,
        )

        // 仅包数可疑（例如改过价格后，包数仍待确认）
        val packsOnly = buildDetailAlertMessage(
            hasDraft = true,
            showPriceMissing = false,
            priceSuspicious = false,
            priceSuspiciousReason = null,
            missingFields = emptySet(),
            suspiciousSpecs = mapOf(SpecField.PACKS to "请确认所选规格的包数"),
        )
        assertEquals("包数待确认 · 请确认所选规格的包数", packsOnly)

        // 仅价格可疑
        val priceOnly = buildDetailAlertMessage(
            hasDraft = true,
            showPriceMissing = false,
            priceSuspicious = true,
            priceSuspiciousReason = "附近有优惠、原价或整单金额",
            missingFields = emptySet(),
            suspiciousSpecs = emptyMap(),
        )
        assertEquals("价格待确认 · 附近有优惠、原价或整单金额", priceOnly)

        // 价格未识别 + 包数可疑
        val missingAndSuspicious = buildDetailAlertMessage(
            hasDraft = true,
            showPriceMissing = true,
            priceSuspicious = false,
            priceSuspiciousReason = null,
            missingFields = emptySet(),
            suspiciousSpecs = mapOf(SpecField.PACKS to "请确认所选规格的包数"),
        )
        assertEquals(
            "未识别到价格；包数待确认\n包数：请确认所选规格的包数",
            missingAndSuspicious,
        )

        // U3-manual：价格和包数均未识别
        val manualMissing = buildDetailAlertMessage(
            hasDraft = true,
            showPriceMissing = true,
            priceSuspicious = false,
            priceSuspiciousReason = null,
            missingFields = setOf(SpecField.PACKS),
            suspiciousSpecs = emptyMap(),
        )
        assertEquals("未识别到价格、包数", manualMissing)
    }
}
