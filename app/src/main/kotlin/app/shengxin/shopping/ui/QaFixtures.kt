package app.shengxin.shopping.ui

import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.Item
import app.shengxin.core.PriceLines
import app.shengxin.core.Product
import app.shengxin.core.Quote
import app.shengxin.core.Spec
import app.shengxin.core.UnitPriceResult
import app.shengxin.core.unitPrice
import app.shengxin.core.verdict
import app.shengxin.shopping.data.ItemDetailData
import app.shengxin.shopping.data.ItemSummary
import app.shengxin.shopping.data.LOCAL_NICKNAME
import app.shengxin.shopping.data.QuoteDraft
import java.math.BigDecimal
import java.time.Instant

/**
 * 供 ui-capture（shengxin://qa/...）直达三屏截图验收的内存样例，不写入 Room，不含第三方商品图。
 * 单位价和结论全部经 core 现算。
 */
object QaFixtures {
    private val sampleTime: Instant = Instant.parse("2026-12-23T13:40:00Z")

    fun listSummaries(): List<ItemSummary> {
        fun build(
            id: String,
            name: String,
            category: Category,
            unit: String,
            basis: CompareBasis,
            good: String?,
            usual: String?,
            priceFen: Long?,
            spec: Spec?,
        ): ItemSummary {
            val prod = Product(id = "qa-prod-$id", updatedBy = LOCAL_NICKNAME, brand = "", name = name, spec = spec ?: Spec())
            val item = Item(
                id = "qa-item-$id",
                updatedBy = LOCAL_NICKNAME,
                name = name,
                category = category,
                purchaseUnit = unit,
                basis = basis,
                preferredProductId = prod.id,
                manualGood = good?.let(::BigDecimal),
                manualUsual = usual?.let(::BigDecimal),
            )
            val quote = if (priceFen != null && spec != null) {
                Quote(
                    id = "qa-quote-$id",
                    updatedBy = LOCAL_NICKNAME,
                    itemId = item.id,
                    productId = prod.id,
                    priceFen = priceFen,
                    spec = spec,
                    store = "京东自营",
                    link = "https://item.jd.com/1000123456.html",
                    quotedAt = sampleTime,
                )
            } else null
            val lines = PriceLines(item.manualGood, item.manualUsual)
            val ok = quote?.let { unitPrice(it.priceFen, it.spec, item.basis) as? UnitPriceResult.Ok }?.value
            val v = ok?.let { verdict(it, lines.goodLine, lines.usual) }
            return ItemSummary(
                item = item,
                preferredProduct = prod,
                latestQuote = quote,
                priceLines = lines,
                unitPrice = ok,
                verdict = v,
                evidenceSummary = EvidenceSummary.UNKNOWN,
            )
        }

        return listOf(
            build(
                id = "1",
                name = "维达超韧抽纸",
                category = Category.TISSUE,
                unit = "提",
                basis = CompareBasis.PER_100_PULLS,
                good = "1.55",
                usual = "1.79",
                priceFen = 4590L,
                spec = Spec(layers = 3, pulls = 130, packs = 24),
            ),
            build(
                id = "2",
                name = "舒洁 湿厕纸",
                category = Category.MOIST_TOILET_PAPER,
                unit = "包",
                basis = CompareBasis.PER_PIECE,
                good = "0.32",
                usual = "0.40",
                priceFen = 2400L,
                spec = Spec(pieces = 80, packs = 1),
            ),
            build(
                id = "3",
                name = "清风 厨房纸",
                category = Category.KITCHEN_PAPER,
                unit = "提",
                basis = CompareBasis.PER_100_PULLS,
                good = "3.80",
                usual = "4.20",
                priceFen = 3990L,
                spec = Spec(layers = 2, pulls = 100, packs = 10),
            ),
            build(
                id = "4",
                name = "云南白药牙膏",
                category = Category.TOOTHPASTE,
                unit = "支",
                basis = CompareBasis.PER_GRAM,
                good = "0.13",
                usual = "0.15",
                priceFen = 3320L,
                spec = Spec(grams = 210),
            ),
            build(
                id = "5",
                name = "心相印 茶语丝享抽纸",
                category = Category.TISSUE,
                unit = "提",
                basis = CompareBasis.PER_100_PULLS,
                good = null,
                usual = null,
                priceFen = null,
                spec = null,
            ),
        )
    }

    fun detailOk(): ItemDetailData {
        val prod = Product(
            id = "qa-prod-detail",
            updatedBy = LOCAL_NICKNAME,
            brand = "维达",
            name = "维达超韧抽纸",
            spec = Spec(layers = 3, pulls = 130, packs = 24),
        )
        val item = Item(
            id = "qa-item-detail",
            updatedBy = LOCAL_NICKNAME,
            name = "维达超韧抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            preferredProductId = prod.id,
            manualGood = BigDecimal("1.55"),
            manualUsual = BigDecimal("1.79"),
        )
        val quote = Quote(
            id = "qa-quote-detail",
            updatedBy = LOCAL_NICKNAME,
            itemId = item.id,
            productId = prod.id,
            priceFen = 4590L,
            spec = Spec(layers = 3, pulls = 130, packs = 24),
            store = "京东自营",
            link = "https://item.jd.com/1000123456.html",
            quotedAt = sampleTime,
        )
        return ItemDetailData(
            item = item,
            useAlternate = false,
            preferredProduct = prod,
            alternateProduct = null,
            activeProduct = prod,
            latestQuote = quote,
            screenshotPath = null,
            pendingDraft = null,
            evidence = emptyList(),
            evidenceSummary = EvidenceSummary.UNKNOWN,
            purchases = emptyList(),
            priceLines = PriceLines(item.manualGood, item.manualUsual),
        )
    }

    fun detailManual(): ItemDetailData {
        val base = detailOk()
        val draft = QuoteDraft(
            itemId = base.item.id,
            productId = base.preferredProduct!!.id,
            priceFen = null,
            priceSuspicious = false,
            priceSuspiciousReason = null,
            spec = Spec(layers = 3, pulls = 130, packs = null),
            suspiciousSpecFields = emptyMap(),
            store = "京东自营",
            link = base.latestQuote?.link,
            screenshotPath = null,
            thumbnailPath = null,
            createdAt = sampleTime,
        )
        return base.copy(latestQuote = null, pendingDraft = draft)
    }
}
