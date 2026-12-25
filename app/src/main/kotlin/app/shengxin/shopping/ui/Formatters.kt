package app.shengxin.shopping.ui

import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.Spec
import app.shengxin.core.SpecField
import app.shengxin.core.Verdict
import app.shengxin.shopping.sync.ApiException
import app.shengxin.shopping.sync.NetworkException
import app.shengxin.shopping.ui.theme.PcIconName
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.text.DecimalFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val quoteTimeFormat = DateTimeFormatter.ofPattern("MM/dd HH:mm")
private val hmTimeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val hmsTimeFormat = DateTimeFormatter.ofPattern("HH:mm:ss")
private val monthDayFormat = DateTimeFormatter.ofPattern("MM/dd")
private val wholeNumberFormat = DecimalFormat("#,##0")
private val decimalNumberFormat = DecimalFormat("#,##0.##")

fun parseYuanToFen(raw: String): Long? {
    val cleaned = raw.trim()
        .removePrefix("¥")
        .removePrefix("￥")
        .replace(",", "")
        .trim()
    if (cleaned.isEmpty()) return null
    val decimal = cleaned.toBigDecimalOrNull() ?: return null
    if (decimal.signum() < 0) return null
    if (decimal.stripTrailingZeros().scale() > 2) return null
    return runCatching { decimal.movePointRight(2).longValueExact() }.getOrNull()
}

fun parsePositiveDecimal(raw: String): BigDecimal? {
    val cleaned = raw.trim().removePrefix("¥").removePrefix("￥").replace(",", "").trim()
    if (cleaned.isEmpty()) return null
    val decimal = cleaned.toBigDecimalOrNull() ?: return null
    return decimal.takeIf { it.signum() > 0 }
}

fun formatFenToYuan(fen: Long): String =
    BigDecimal.valueOf(fen, 2).setScale(2, RoundingMode.HALF_UP).toPlainString()

fun formatUnitPrice(value: BigDecimal): String =
    value.setScale(2, RoundingMode.HALF_UP).toPlainString()

fun formatDeltaVsGood(unitPrice: BigDecimal, goodLine: BigDecimal): Pair<String, Boolean>? {
    if (goodLine.signum() <= 0) return null
    val diff = unitPrice.subtract(goodLine)
    val pct = diff.abs().multiply(BigDecimal(100)).divide(goodLine, 1, RoundingMode.HALF_UP)
    val text = if (diff.signum() <= 0) "↓ ${pct.toPlainString()}%" else "↑ ${pct.toPlainString()}%"
    return text to (diff.signum() <= 0)
}

fun formatQuoteTime(instant: Instant): String =
    instant.atZone(ZoneId.systemDefault()).format(quoteTimeFormat)

fun formatTimeHm(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(hmTimeFormat)

fun formatTimeHms(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(hmsTimeFormat)

fun formatMonthDay(date: LocalDate): String = date.format(monthDayFormat)

fun formatDaysUntilLabel(daysUntil: Long): String = when {
    daysUntil > 0L -> "$daysUntil 天后"
    daysUntil == 0L -> "今天"
    else -> "已过 ${-daysUntil} 天"
}

fun formatDaysUntilShort(daysUntil: Long): String = when {
    daysUntil > 0L -> "$daysUntil 天"
    daysUntil == 0L -> "今天"
    else -> "过 ${-daysUntil} 天"
}

fun formatIntervalDays(days: Int): String = "每 $days 天"

fun formatSpecSummary(spec: Spec, basis: CompareBasis, category: Category? = null): String {
    val parts = buildList {
        when (basis) {
            CompareBasis.PER_100_PULLS -> {
                spec.layers?.let { add("${it}层") }
                spec.pulls?.let { add("${it}抽") }
                (spec.packsPerUnit ?: spec.packs)?.let { add("${it}包") }
            }
            CompareBasis.PER_SQUARE_METER_SINGLE_LAYER -> {
                spec.layers?.let { add("${it}层") }
                spec.pulls?.let { add("${it}抽") }
                (spec.packsPerUnit ?: spec.packs)?.let { add("${it}包") }
                if (spec.lengthMm != null && spec.widthMm != null) {
                    add("${spec.lengthMm}×${spec.widthMm}mm")
                }
            }
            CompareBasis.PER_GRAM -> {
                spec.grams?.let { add("${it}克") }
                (spec.packsPerUnit ?: spec.packs)?.takeIf { it > 1 }?.let { add("${it}包") }
            }
            CompareBasis.PER_ML -> {
                spec.milliliters?.let { add("${it}毫升") }
                (spec.packsPerUnit ?: spec.packs)?.takeIf { it > 1 }?.let { add("${it}瓶") }
            }
            CompareBasis.PER_PIECE -> {
                val pieceUnit = if (category == Category.APPLIANCE) "件" else "片"
                spec.pieces?.let { add("${it}$pieceUnit") }
                (spec.packsPerUnit ?: spec.packs)?.takeIf { it > 1 }?.let { add("${it}包") }
            }
        }
    }
    return parts.joinToString(" · ")
}

fun formatItemModifiedLine(updatedBy: String, clientModifiedAt: Instant): String {
    val actor = updatedBy.trim().ifEmpty { "我" }
    return "$actor · ${formatQuoteTime(clientModifiedAt)} 修改"
}

fun formatTotalAmount(totalAmount: BigDecimal, basis: CompareBasis, category: Category? = null): String {
    val formatted = if (basis == CompareBasis.PER_SQUARE_METER_SINGLE_LAYER) {
        decimalNumberFormat.format(totalAmount.setScale(1, RoundingMode.HALF_UP))
    } else {
        wholeNumberFormat.format(totalAmount.setScale(0, RoundingMode.HALF_UP))
    }
    val unit = when (basis) {
        CompareBasis.PER_100_PULLS -> "抽"
        CompareBasis.PER_SQUARE_METER_SINGLE_LAYER -> "㎡"
        CompareBasis.PER_GRAM -> "克"
        CompareBasis.PER_ML -> "毫升"
        CompareBasis.PER_PIECE -> if (category == Category.APPLIANCE) "件" else "片"
    }
    return "共 $formatted $unit"
}

/**
 * 价尺上当前单位价点的归一化位置 [0.04f, 0.96f]。
 * 三段比例与设计稿 U3-detail 一致：囤 [0, 0.4375] · 买 [0.4375, 0.7375] · 等 [0.7375, 1.0]。
 * 无常价时为两段：囤 [0, 0.50] · 买 [0.50, 1.0]。
 */
fun computeRulerPosition(unitPrice: BigDecimal, goodLine: BigDecimal, usual: BigDecimal?): Float {
    val v = unitPrice.toDouble()
    val g = goodLine.toDouble()
    if (usual != null && usual > goodLine) {
        val u = usual.toDouble()
        val span = (u - g).coerceAtLeast(0.01)
        val minV = (g - span * (0.4375 / 0.30)).coerceAtLeast(0.0)
        val maxV = u + span * (0.2625 / 0.30)
        return when {
            v <= g -> {
                if (g <= minV) 0.4375f
                else (((v - minV) / (g - minV)) * 0.4375).toFloat().coerceIn(0.04f, 0.4375f)
            }
            v <= u -> {
                (0.4375 + ((v - g) / (u - g)) * 0.30).toFloat().coerceIn(0.4375f, 0.7375f)
            }
            else -> {
                (0.7375 + ((v - u) / (maxV - u)) * 0.2625).toFloat().coerceIn(0.7375f, 0.96f)
            }
        }
    } else {
        val safeG = g.coerceAtLeast(0.01)
        val minV = (safeG * 0.6).coerceAtLeast(0.0)
        val maxV = safeG * 1.4
        return if (v <= safeG) {
            if (safeG <= minV) 0.50f
            else (((v - minV) / (safeG - minV)) * 0.50).toFloat().coerceIn(0.04f, 0.50f)
        } else {
            (0.50 + ((v - safeG) / (maxV - safeG)) * 0.50).toFloat().coerceIn(0.50f, 0.96f)
        }
    }
}

fun Category.label(): String = when (this) {
    Category.TISSUE -> "抽纸"
    Category.TOILET_PAPER -> "卷纸"
    Category.KITCHEN_PAPER -> "厨房纸"
    Category.WIPES -> "湿巾"
    Category.MOIST_TOILET_PAPER -> "湿厕纸"
    Category.TOOTHPASTE -> "牙膏"
    Category.LAUNDRY -> "洗衣液"
    Category.DISH_SOAP -> "洗洁精"
    Category.APPLIANCE -> "电器"
    Category.OTHER -> "其他"
}

fun Category.defaultPurchaseUnit(): String = when (this) {
    Category.TISSUE, Category.TOILET_PAPER, Category.KITCHEN_PAPER -> "提"
    Category.WIPES, Category.MOIST_TOILET_PAPER -> "包"
    Category.TOOTHPASTE -> "支"
    Category.LAUNDRY, Category.DISH_SOAP -> "瓶"
    Category.APPLIANCE, Category.OTHER -> "件"
}

fun Category.defaultBasis(): CompareBasis = when (this) {
    Category.TISSUE, Category.KITCHEN_PAPER -> CompareBasis.PER_100_PULLS
    Category.TOILET_PAPER -> CompareBasis.PER_SQUARE_METER_SINGLE_LAYER
    Category.WIPES, Category.MOIST_TOILET_PAPER -> CompareBasis.PER_PIECE
    Category.TOOTHPASTE -> CompareBasis.PER_GRAM
    Category.LAUNDRY, Category.DISH_SOAP -> CompareBasis.PER_ML
    Category.APPLIANCE -> CompareBasis.PER_PIECE
    Category.OTHER -> CompareBasis.PER_GRAM
}

fun Category.placeholderIcon(): PcIconName = when (this) {
    Category.TISSUE, Category.TOILET_PAPER, Category.KITCHEN_PAPER,
    Category.WIPES, Category.MOIST_TOILET_PAPER -> PcIconName.STACK
    Category.TOOTHPASTE -> PcIconName.SPARK
    Category.LAUNDRY, Category.DISH_SOAP -> PcIconName.WAVE
    Category.APPLIANCE, Category.OTHER -> PcIconName.TAG
}

fun CompareBasis.label(category: Category? = null): String = when (this) {
    CompareBasis.PER_100_PULLS -> "每百抽"
    CompareBasis.PER_SQUARE_METER_SINGLE_LAYER -> "每㎡单层"
    CompareBasis.PER_GRAM -> "每克"
    CompareBasis.PER_ML -> "每毫升"
    CompareBasis.PER_PIECE -> if (category == Category.APPLIANCE) "每件" else "每片"
}

fun CompareBasis.unitSuffix(category: Category? = null): String = when (this) {
    CompareBasis.PER_100_PULLS -> "/百抽"
    CompareBasis.PER_SQUARE_METER_SINGLE_LAYER -> "/㎡单层"
    CompareBasis.PER_GRAM -> "/克"
    CompareBasis.PER_ML -> "/毫升"
    CompareBasis.PER_PIECE -> if (category == Category.APPLIANCE) "/件" else "/片"
}

fun Verdict.label(): String = when (this) {
    Verdict.STOCK_UP -> "囤"
    Verdict.BUY -> "买"
    Verdict.WAIT -> "等"
}

fun EvidenceSummary.label(): String = when (this) {
    EvidenceSummary.VERIFIED -> "已核"
    EvidenceSummary.PARTIAL -> "部分已核"
    EvidenceSummary.UNKNOWN -> "未知"
}

fun SpecField.label(): String = when (this) {
    SpecField.LAYERS -> "层数"
    SpecField.PULLS -> "抽数"
    SpecField.PACKS -> "包数"
    SpecField.PACKS_PER_UNIT -> "每提包数"
    SpecField.QUANTITY -> "数量"
    SpecField.LENGTH_MM -> "单张长"
    SpecField.WIDTH_MM -> "单张宽"
    SpecField.GRAMS -> "克数"
    SpecField.MILLILITERS -> "毫升"
    SpecField.PIECES -> "片数"
}

fun EvidenceSource.label(): String = when (this) {
    EvidenceSource.PACKAGING -> "包装"
    EvidenceSource.AI -> "AI"
    EvidenceSource.PRESET -> "预置"
}

const val PRESET_UNKNOWN_EVIDENCE_LABEL = "未知 · 买到后拍包装核"

fun isPresetUnknownEvidence(source: EvidenceSource, status: EvidenceStatus): Boolean =
    source == EvidenceSource.PRESET && status == EvidenceStatus.UNKNOWN

fun formatEvidenceStatusLabel(source: EvidenceSource, status: EvidenceStatus): String = when (status) {
    EvidenceStatus.VERIFIED -> "已核"
    EvidenceStatus.PENDING -> "待核"
    EvidenceStatus.UNKNOWN -> if (source == EvidenceSource.PRESET) PRESET_UNKNOWN_EVIDENCE_LABEL else "未知"
}

fun formatEvidenceAdditionalNotes(source: EvidenceSource, status: EvidenceStatus, notes: String?): String? {
    val raw = notes?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (!isPresetUnknownEvidence(source, status)) return raw
    val stripped = raw
        .removePrefix("买到后拍包装核")
        .trimStart('；', ';', '·', '，', ',', ' ')
        .trim()
    return stripped.takeIf { it.isNotEmpty() }
}

fun formatVerifiedEvidenceBadge(
    source: EvidenceSource,
    checkedBy: String?,
    checkedOn: LocalDate?,
): String {
    val reviewer = listOfNotNull(
        checkedBy?.trim()?.takeIf { it.isNotEmpty() },
        checkedOn?.let(::formatMonthDay),
    ).joinToString(" · ")
    return if (reviewer.isNotEmpty()) {
        "${source.label()} · 已核 $reviewer"
    } else {
        "${source.label()} · 已核"
    }
}

fun formatCardSpecSummary(spec: Spec, category: Category): String {
    val packCount = spec.packsPerUnit ?: spec.packs
    val packUnit = when (category) {
        Category.TOILET_PAPER -> "卷"
        Category.LAUNDRY, Category.DISH_SOAP -> "瓶"
        Category.TOOTHPASTE -> "支"
        Category.APPLIANCE -> "件"
        else -> "包"
    }
    val contentPart = when {
        spec.pulls != null -> "${spec.pulls} 抽"
        spec.pieces != null -> "${spec.pieces} ${if (category == Category.APPLIANCE) "件" else "片"}"
        spec.grams != null -> "${spec.grams} 克"
        spec.milliliters != null -> "${spec.milliliters} 毫升"
        else -> null
    }
    val packExpr = when {
        contentPart != null && packCount != null -> "$contentPart × $packCount $packUnit"
        contentPart != null -> contentPart
        packCount != null -> "$packCount $packUnit"
        else -> null
    }
    val parts = buildList {
        spec.layers?.let { add("$it 层") }
        packExpr?.let(::add)
    }
    return parts.joinToString(" · ").ifEmpty { category.label() }
}

fun extractUrlHost(url: String?): String? {
    if (url.isNullOrBlank()) return null
    val host = runCatching { URI.create(url.trim()).host }.getOrNull()?.lowercase()?.trimEnd('.')
        ?.takeIf { it.isNotBlank() } ?: return null
    return host.removePrefix("www.")
}

fun formatEvidenceLookupError(error: Throwable): String = when (error) {
    is ApiException -> when (error.errorCode) {
        "ai_not_configured" -> "AI 补查暂未配置"
        "ai_quota" -> "今日 AI 补查额度已用完（剩余 0 次）"
        "ai_timeout" -> "AI 补查超时，请重试"
        "ai_failed" -> "AI 补查失败，请稍后重试"
        "not_in_family" -> "请先创建或加入家庭后再使用 AI 补查"
        "unauthorized" -> "登录已失效，请重新登录"
        else -> error.message.ifBlank { "AI 补查失败" }
    }
    is NetworkException -> "AI 补查失败 · ${error.message}"
    else -> error.message?.takeIf { it.isNotBlank() } ?: "AI 补查失败，请重试"
}
