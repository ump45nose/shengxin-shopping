package app.shengxin.core

import app.shengxin.core.SpecField.*
import java.math.BigDecimal

data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)
data class Field<T>(val value: T, val suspicious: Boolean = false, val reason: String? = null)
data class ParsedQuote(val price: Field<Long>?, val spec: Map<SpecField, Field<Int>>, val link: String?)

private val url = Regex("""https?://[^\s，。；】]+""", RegexOption.IGNORE_CASE)

fun parseScreenshot(lines: List<OcrLine>): ParsedQuote {
    val ordered = lines.sortedWith(compareBy<OcrLine> { it.top }.thenBy { it.left })
    val link = ordered.firstNotNullOfOrNull { url.find(it.text)?.value }
    // 合并同一视觉行内分开的价格标签、货币符号和数字。
    val rows = mutableListOf<MutableList<OcrLine>>()
    for (line in ordered) {
        val anchor = rows.lastOrNull()?.first()
        if (anchor == null || line.top >= (anchor.top + anchor.bottom) / 2) rows.add(mutableListOf())
        rows.last().add(line)
    }
    val text = rows.map { row ->
        row.sortedBy { it.left }.joinToString("|") { url.replace(it.text, "") }
            .replace(Regex("""(?<=[¥￥:：])\||\|(?=[¥￥元])"""), "")
            .replace('￥', '¥').replace('：', ':').replace(Regex("""\s+"""), "")
    }.filter { it.isNotEmpty() }
    return ParsedQuote(findPrice(text), findSpec(text), link)
}

private const val paid = """实付|实际支付|到手价?|券后价?|补贴后价?"""
private const val promotion = """团价|补贴价|限时价|拼单价"""
private const val normal = """$promotion|单品价|商品价|大促价|秒杀价|价格|售价|原价|划线价"""
private const val warning = """优惠前|优惠|立减|红包|合计|共计|总计|省"""
private const val nonPrice = """余额|[补朴補][贴貼](?!后|价)|超市卡|红包[已己]抵"""
private val cardSuffix = Regex("""^.{0,4}超市卡""")
private val money = Regex("""(¥-?|-¥)?(\d+(?:\.\d{1,2})?)(?![\d.])(元)?""")
private val promoLabel = Regex(promotion)
private val damagedPrice = Regex("""((?:$promotion)[:|]*¥)(\d[Oo]\d{2})(?![\d.])""")
private val orderButton = Regex("""发起拼|立即拼|参与拼""")
private val misreadYen = Regex("""^[yY](?=\d+\.\d{1,2}$)""")
private val paidLabel = Regex(paid)
private val before = Regex("""($paid|$normal|$warning|$nonPrice)[:|]*$""")
private val after = Regex("""^[:|]*($paid|$normal|$warning|$nonPrice)""")
private val excludedLabel = Regex(nonPrice)
private val risk = Regex(warning)
private val product = Regex("""\d+(?:抽|包|片|提|卷|层|克|毫升|kg|ml)""", RegexOption.IGNORE_CASE)
private data class Candidate(
    val fen: Long,
    val rank: Int,
    val explicitCurrency: Boolean,
    val distance: Int,
    val nearbyRisk: Boolean,
    val inferred: Boolean,
)

// 同行标签优先。跨行只连接行尾和行首，避免把已有金额的标签借给旁边的价格。
private fun priceLabel(rows: List<String>, index: Int, left: String, right: String): String? {
    fun preceding(text: String?) = text?.let { before.find(it)?.groupValues?.get(1) }
    fun following(text: String?) = text?.let { after.find(it)?.groupValues?.get(1) }
    val sameRow = preceding(left) ?: following(right)
    if (sameRow != null) return sameRow
    val previous = rows.getOrNull(index - 1)?.takeUnless(money::containsMatchIn)
    val next = rows.getOrNull(index + 1)?.takeUnless(money::containsMatchIn)
    return (if (left.isEmpty()) preceding(previous) else null)
        ?: (if (right.isEmpty()) following(next) else null)
}

private fun findPrice(rows: List<String>): Field<Long>? {
    val candidates = mutableListOf<Candidate>()
    val products = rows.indices.filter { product.containsMatchIn(rows[it]) }
    for ((index, raw) in rows.withIndex()) {
        // 拼单按钮常重复展示完整小数。只在按钮上方允许孤立的 y 代替货币符号。
        val button = rows.getOrNull(index + 1)?.contains(orderButton) == true
        val normalized = if (button) raw.replace(misreadYen, "¥") else raw
        // 团购横幅中间的 O 可能是零，且小数点丢失。仅给出待确认的猜测。
        val row = damagedPrice.replace(normalized) {
            it.groupValues[1] + it.groupValues[2].first() + "0." + it.groupValues[2].takeLast(2)
        }
        val adjacent = rows.subList(maxOf(0, index - 1), minOf(rows.size, index + 2))
        for (match in money.findAll(row)) {
            val (symbol, number, yuan) = match.destructured
            val left = row.substring(0, match.range.first)
            val right = row.substring(match.range.last + 1)
            val label = priceLabel(rows, index, left, right)
            if (symbol.isEmpty() && yuan.isEmpty() && (label == null || product.matchesAt(number + right, 0))) continue
            if (excludedLabel.matches(label.orEmpty()) || cardSuffix.containsMatchIn(right)) continue
            if (label == "优惠前") continue
            if (number == "0" && right.startsWith("下单")) continue
            val fen = runCatching { BigDecimal(number).movePointRight(2).longValueExact() }.getOrNull() ?: continue
            val promo = promoLabel.matches(label.orEmpty())
            val buttonPrice = button && symbol.isNotEmpty() && '.' in number
            val rank = when {
                '-' in symbol || left.endsWith("-") || risk.matches(label.orEmpty()) -> 0
                label == "原价" || label == "划线价" -> 0
                paidLabel.matches(label.orEmpty()) -> 4
                buttonPrice || (promo && '.' in number) -> 3
                label == "单品价" || label == "商品价" || label == "秒杀价" -> 3
                label != null -> 2
                symbol.isNotEmpty() -> 1
                else -> 0
            }
            val distance = products.minOfOrNull { kotlin.math.abs(it - index) } ?: 0
            candidates += Candidate(fen, rank, symbol.isNotEmpty() || yuan.isNotEmpty(), distance,
                adjacent.any(risk::containsMatchIn), row != raw || buttonPrice || (promo && '.' !in number))
        }
    }
    // 同一标签两侧都有数字时优先带货币单位的候选，仍需复核。
    val best = candidates.minWithOrNull(compareByDescending<Candidate> { it.rank }
        .thenByDescending { it.explicitCurrency }.thenBy { it.distance })
        ?: return null
    val ambiguous = candidates.filter { best.rank != 4 || it.rank == 4 }.any { it.fen != best.fen }
    val reason = when {
        best.inferred -> "促销价格或小数点需确认"
        best.nearbyRisk || best.rank == 0 -> "附近有优惠、原价或整单金额"
        ambiguous -> "有多个金额，请确认单品实付"
        else -> null
    }
    return Field(best.fen, reason != null, reason)
}

private fun findSpec(rows: List<String>): Map<SpecField, Field<Int>> {
    val fields = mutableMapOf<SpecField, Field<Int>>()
    fun put(key: SpecField, value: Int?, reason: String? = null) {
        if (value == null || value <= 0) return
        val previous = fields[key]
        if (previous == null) fields[key] = Field(value, reason != null, reason)
        else if (previous.value != value) fields[key] = Field(previous.value, true, "有多种规格")
    }
    val text = rows.joinToString("\n").lowercase()
    fun first(pattern: String) = Regex(pattern).find(text)?.groupValues?.get(1)?.toIntOrNull()
    val bundle = first("""(\d+)(?:提|箱)""")
    val perUnit = first("""每(?:提|箱)(?:含|有)?(\d+)包""") ?: first("""(\d+)包/(?:提|箱)""")
    val packPattern = Regex("""(\d+)(?:包(?!邮|赔)|卷|袋)""")
    val counts = packPattern.findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.distinct().toList()
    // 标题中同时写明层数、抽数的包数优先于旁边推荐的其他规格。
    val detailed = rows.firstOrNull { "层" in it && "抽" in it && packPattern.containsMatchIn(it) }
    val packs = detailed?.let { packPattern.find(it)?.groupValues?.get(1)?.toIntOrNull() }
        ?: counts.firstOrNull() ?: if ("单包" in text) 1 else null
    val uncertainPacks = counts.size > 1 || Regex("""\d+[-~至到～]\d+包|建议购买""").containsMatchIn(text)
    val quantity = first("""(?m)(?:^|\||包|袋|瓶)[x×*](\d+)(?:$|\|)""")
    if (bundle != null) {
        put(QUANTITY, bundle, if (perUnit == null) "缺每提或每箱包数" else null)
        put(PACKS_PER_UNIT, perUnit)
    } else {
        put(PACKS, packs ?: perUnit, if (uncertainPacks) "请确认所选规格的包数" else null)
        put(QUANTITY, quantity)
    }
    for (match in Regex("""(\d+)层""").findAll(text)) put(LAYERS, match.groupValues[1].toIntOrNull())
    val pulls = Regex("""(\d+)抽(?!纸)""").findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
    // “12包960抽” 是总抽数，先转回每包抽数，避免重复乘包数。
    val total = first("""(?:\d+包(?:整箱)?|共|总计?)(\d+)抽(?!纸)""")
    val each = if (total != null && packs != null && packs > 0 && total % packs == 0) total / packs else null
    put(PULLS, each)
    for (count in pulls) if (each == null || count != total) put(PULLS, count)
    put(PIECES, first("""(\d+)片"""))
    val size = Regex("""(\d+)(?:mm|毫米)?[x×*](\d+)(?:mm?|毫米)""").find(text)
    if (size != null) {
        put(WIDTH_MM, size.groupValues[1].toIntOrNull())
        put(LENGTH_MM, size.groupValues[2].toIntOrNull())
    }
    for (match in Regex("""(\d+(?:\.\d+)?)(kg|千克|公斤|克|g|ml|毫升|升|l)(?![a-z])""").findAll(text)) {
        val (number, unit) = match.destructured
        val factor = if (unit in setOf("kg", "千克", "公斤", "升", "l")) 3 else 0
        val key = if (unit in setOf("ml", "毫升", "升", "l")) MILLILITERS else GRAMS
        val value = runCatching { BigDecimal(number).movePointRight(factor).intValueExact() }.getOrNull()
        if (key == GRAMS && packs != null && fields[key]?.value?.toLong()?.times(packs) == value?.toLong()) continue
        put(key, value)
    }
    return fields
}
