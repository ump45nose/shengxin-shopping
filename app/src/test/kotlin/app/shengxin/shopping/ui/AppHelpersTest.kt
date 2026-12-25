package app.shengxin.shopping.ui

import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.Item
import app.shengxin.core.PriceLines
import app.shengxin.core.SpecField
import app.shengxin.core.Verdict
import app.shengxin.shopping.data.ItemSummary
import app.shengxin.shopping.data.LOCAL_NICKNAME
import app.shengxin.shopping.data.computeTopCenterSquareCrop
import app.shengxin.shopping.data.decodeSuspiciousSpecs
import app.shengxin.shopping.data.encodeSuspiciousSpecs
import app.shengxin.shopping.ui.screens.buildDetailAlertMessage
import app.shengxin.shopping.ui.screens.formatPreviousQuoteLine
import app.shengxin.shopping.ui.screens.resolveHeroDisplay
import app.shengxin.shopping.ui.screens.resolveSummaryRowDisplay
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

        // 草稿所有字段已齐全、无可疑项（含改已确认报价后等待点击确认）
        val readyToConfirm = buildDetailAlertMessage(
            hasDraft = true,
            showPriceMissing = false,
            priceSuspicious = false,
            priceSuspiciousReason = null,
            missingFields = emptySet(),
            suspiciousSpecs = emptyMap(),
        )
        assertEquals("报价待确认", readyToConfirm)
    }

    @Test
    fun resolvesHeroDisplayToQuestionMarkAndPreviousHintWhileDraftPending() {
        val good = BigDecimal("1.00")
        val usual = BigDecimal("2.00")

        // R1：已有正式报价「等」，存在未确认草稿时大字和单位价置空，下方给出「上次」灰字
        val pendingWithWait = resolveHeroDisplay(
            hasPendingDraft = true,
            formalUnitPrice = BigDecimal("2.50"),
            goodLine = good,
            usual = usual,
            basis = CompareBasis.PER_100_PULLS,
        )
        assertNull(pendingWithWait.unitPrice)
        assertNull(pendingWithWait.verdict)
        assertEquals("上次 ¥2.50/百抽 · 等", pendingWithWait.previousQuoteLine)

        // 已有正式报价但未设好价线时，只展示「上次」单价不带结论字
        val pendingNoGoodLine = resolveHeroDisplay(
            hasPendingDraft = true,
            formalUnitPrice = BigDecimal("0.79"),
            goodLine = null,
            usual = null,
            basis = CompareBasis.PER_100_PULLS,
        )
        assertNull(pendingNoGoodLine.unitPrice)
        assertNull(pendingNoGoodLine.verdict)
        assertEquals("上次 ¥0.79/百抽", pendingNoGoodLine.previousQuoteLine)

        // 新项尚无正式报价时，待确认期间不显示「上次」行
        val pendingNoHistory = resolveHeroDisplay(
            hasPendingDraft = true,
            formalUnitPrice = null,
            goodLine = good,
            usual = usual,
            basis = CompareBasis.PER_100_PULLS,
        )
        assertNull(pendingNoHistory.unitPrice)
        assertNull(pendingNoHistory.verdict)
        assertNull(pendingNoHistory.previousQuoteLine)

        // 确认后或无草稿时直接显示正式结论，不显示「上次」行
        val confirmed = resolveHeroDisplay(
            hasPendingDraft = false,
            formalUnitPrice = BigDecimal("0.79"),
            goodLine = good,
            usual = usual,
            basis = CompareBasis.PER_100_PULLS,
        )
        assertEquals(BigDecimal("0.79"), confirmed.unitPrice)
        assertEquals(Verdict.STOCK_UP, confirmed.verdict)
        assertNull(confirmed.previousQuoteLine)

        assertEquals(
            "上次 ¥1.67/百抽 · 买",
            formatPreviousQuoteLine(BigDecimal("1.67"), Verdict.BUY, CompareBasis.PER_100_PULLS),
        )
        assertNull(formatPreviousQuoteLine(null, null, CompareBasis.PER_100_PULLS))
    }

    @Test
    fun resolvesSummaryRowDisplayForPendingDraftAndNormalStates() {
        val item = Item(
            updatedBy = LOCAL_NICKNAME,
            name = "UXcheck",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.00"),
            manualUsual = BigDecimal("2.00"),
        )
        val baseSummary = ItemSummary(
            item = item,
            preferredProduct = null,
            latestQuote = null,
            priceLines = PriceLines(BigDecimal("1.00"), BigDecimal("2.00")),
            unitPrice = BigDecimal("2.50"),
            verdict = Verdict.WAIT,
            evidenceSummary = EvidenceSummary.UNKNOWN,
            hasPendingDraft = true,
        )

        // R5：有草稿且有旧正式报价时，标记待确认并给出小号灰字「上次 …」
        val pendingWithHistory = resolveSummaryRowDisplay(baseSummary)
        assertTrue(pendingWithHistory.isPendingDraft)
        assertEquals("上次 ¥2.50/百抽 · 等", pendingWithHistory.previousQuoteLine)

        // 有草稿且有旧正式报价但未设好价线时，不带囤/买/等字样
        val pendingNoGoodLine = resolveSummaryRowDisplay(
            baseSummary.copy(
                priceLines = PriceLines(null, null),
                verdict = null,
            )
        )
        assertTrue(pendingNoGoodLine.isPendingDraft)
        assertEquals("上次 ¥2.50/百抽", pendingNoGoodLine.previousQuoteLine)

        // 有草稿但尚无正式报价时，不显示「上次」行
        val pendingNoHistory = resolveSummaryRowDisplay(
            baseSummary.copy(
                unitPrice = null,
                verdict = null,
            )
        )
        assertTrue(pendingNoHistory.isPendingDraft)
        assertNull(pendingNoHistory.previousQuoteLine)

        // 确认或放弃草稿后恢复正常显示，不显示「上次」行
        val normal = resolveSummaryRowDisplay(baseSummary.copy(hasPendingDraft = false))
        assertFalse(normal.isPendingDraft)
        assertNull(normal.previousQuoteLine)
    }

    @Test
    fun formatsVerifiedEvidenceBadgeAndApplianceCategoryDefaults() {
        val date = LocalDate.of(2026, 12, 25)
        assertEquals("AI · 已核 小林 · 12/25", formatVerifiedEvidenceBadge(EvidenceSource.AI, "小林", date))
        assertEquals("包装 · 已核 小林 · 12/25", formatVerifiedEvidenceBadge(EvidenceSource.PACKAGING, "小林", date))
        assertEquals("预置 · 已核 省心购物整理 · 12/25", formatVerifiedEvidenceBadge(EvidenceSource.PRESET, "省心购物整理", date))

        assertEquals("电器", Category.APPLIANCE.label())
        assertEquals("件", Category.APPLIANCE.defaultPurchaseUnit())
        assertEquals(CompareBasis.PER_PIECE, Category.APPLIANCE.defaultBasis())
        assertEquals("每件", CompareBasis.PER_PIECE.label(Category.APPLIANCE))
        assertEquals("/件", CompareBasis.PER_PIECE.unitSuffix(Category.APPLIANCE))
        assertEquals("每片", CompareBasis.PER_PIECE.label(Category.WIPES))
        assertEquals("/片", CompareBasis.PER_PIECE.unitSuffix(Category.WIPES))
    }

    @Test
    fun formatsPresetUnknownEvidenceStatusAndDeduplicatesPackagingHintNotes() {
        assertTrue(isPresetUnknownEvidence(EvidenceSource.PRESET, EvidenceStatus.UNKNOWN))
        assertFalse(isPresetUnknownEvidence(EvidenceSource.PACKAGING, EvidenceStatus.UNKNOWN))
        assertFalse(isPresetUnknownEvidence(EvidenceSource.AI, EvidenceStatus.UNKNOWN))
        assertFalse(isPresetUnknownEvidence(EvidenceSource.PRESET, EvidenceStatus.VERIFIED))

        assertEquals(
            "未知 · 买到后拍包装核",
            formatEvidenceStatusLabel(EvidenceSource.PRESET, EvidenceStatus.UNKNOWN),
        )
        assertEquals(
            "未知",
            formatEvidenceStatusLabel(EvidenceSource.PACKAGING, EvidenceStatus.UNKNOWN),
        )
        assertEquals(
            "待核",
            formatEvidenceStatusLabel(EvidenceSource.AI, EvidenceStatus.PENDING),
        )
        assertEquals(
            "已核",
            formatEvidenceStatusLabel(EvidenceSource.PRESET, EvidenceStatus.VERIFIED),
        )

        // 预置 UNKNOWN 的备注若只是「买到后拍包装核」不重复展示；若有抽检补充说明则保留后半段
        assertNull(formatEvidenceAdditionalNotes(EvidenceSource.PRESET, EvidenceStatus.UNKNOWN, null))
        assertNull(formatEvidenceAdditionalNotes(EvidenceSource.PRESET, EvidenceStatus.UNKNOWN, "买到后拍包装核"))
        assertEquals(
            "上海市市场监管局抽检合格",
            formatEvidenceAdditionalNotes(
                EvidenceSource.PRESET,
                EvidenceStatus.UNKNOWN,
                "买到后拍包装核；上海市市场监管局抽检合格",
            ),
        )
        assertEquals(
            "与官方不符",
            formatEvidenceAdditionalNotes(EvidenceSource.PACKAGING, EvidenceStatus.UNKNOWN, "与官方不符"),
        )
    }
}
