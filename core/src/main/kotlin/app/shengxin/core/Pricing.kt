package app.shengxin.core

import app.shengxin.core.CompareBasis.*
import app.shengxin.core.SpecField.*
import java.math.BigDecimal
import java.math.MathContext

sealed interface UnitPriceResult {
    data class Ok(val value: BigDecimal, val totalAmount: BigDecimal) : UnitPriceResult
    data class Missing(val fields: Set<SpecField>) : UnitPriceResult
}

fun unitPrice(priceFen: Long, spec: Spec, basis: CompareBasis): UnitPriceResult {
    require(priceFen >= 0)
    val missing = mutableSetOf<SpecField>()
    fun factor(field: SpecField, value: Int?): BigDecimal {
        if (value == null || value <= 0) {
            missing += field
            return BigDecimal.ZERO
        }
        return value.toBigDecimal()
    }

    val paper = basis == PER_100_PULLS || basis == PER_SQUARE_METER_SINGLE_LAYER
    val packs = when {
        spec.packsPerUnit != null -> factor(PACKS_PER_UNIT, spec.packsPerUnit)
        spec.packs != null || paper -> factor(PACKS, spec.packs)
        else -> BigDecimal.ONE
    }
    val content = when (basis) {
        PER_100_PULLS -> factor(PULLS, spec.pulls)
        PER_SQUARE_METER_SINGLE_LAYER -> (
            factor(LENGTH_MM, spec.lengthMm) * factor(WIDTH_MM, spec.widthMm) *
                factor(LAYERS, spec.layers) * factor(PULLS, spec.pulls)
            ).movePointLeft(6)
        PER_GRAM -> factor(GRAMS, spec.grams)
        PER_ML -> factor(MILLILITERS, spec.milliliters)
        PER_PIECE -> factor(PIECES, spec.pieces)
    }
    val total = content * packs * factor(QUANTITY, spec.quantity ?: 1)
    if (missing.isNotEmpty()) return UnitPriceResult.Missing(missing)
    val numerator = BigDecimal.valueOf(priceFen, if (basis == PER_100_PULLS) 0 else 2)
    return UnitPriceResult.Ok(numerator.divide(total, MathContext.DECIMAL128), total)
}

fun verdict(unitPrice: BigDecimal, goodLine: BigDecimal?, usual: BigDecimal?): Verdict? = when {
    goodLine == null -> null
    unitPrice <= goodLine -> Verdict.STOCK_UP
    usual == null || unitPrice <= usual -> Verdict.BUY
    else -> Verdict.WAIT
}

data class PriceLines(val goodLine: BigDecimal?, val usual: BigDecimal?)

// 调用方传入同一家庭、同一清单项的记录。
fun priceLines(manualGood: BigDecimal?, manualUsual: BigDecimal?, purchases: List<Purchase>): PriceLines {
    val prices = purchases.filter { !it.deleted && it.quantity > 0 && it.priceFen >= 0 && it.unitPrice.signum() >= 0 }
        .sortedWith(compareByDescending<Purchase> { it.date }.thenByDescending { it.clientModifiedAt }.thenBy { it.id })
        .take(6).map { it.unitPrice }.sorted()
    if (prices.size < 2) return PriceLines(manualGood, manualUsual)
    fun average(a: Int, b: Int) = (prices[a] + prices[b]).divide(2.toBigDecimal())
    return PriceLines(manualGood ?: average(0, 1), manualUsual ?: average((prices.size - 1) / 2, prices.size / 2))
}

fun aggregate(evidence: List<Evidence>): EvidenceSummary {
    val statuses = evidence.filterNot { it.deleted }.map { it.status }
    return when {
        statuses.isEmpty() || EvidenceStatus.UNKNOWN in statuses -> EvidenceSummary.UNKNOWN
        EvidenceStatus.PENDING in statuses -> EvidenceSummary.PARTIAL
        else -> EvidenceSummary.VERIFIED
    }
}
