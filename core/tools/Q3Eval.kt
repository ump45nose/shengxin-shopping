import app.shengxin.core.*
import com.google.gson.JsonParser
import java.io.File
import java.math.BigDecimal

fun main(args: Array<String>) {
    val q3 = File(args.first())
    val silentErrors = mutableListOf<String>()
    if (args.size == 3) {
        fun load(id: String): ParsedQuote {
            val lines = read(File(args[1], "$id.json")).asJsonArray.map {
                val line = it.asJsonObject
                OcrLine(line["text"].asString, line["left"].asInt, line["top"].asInt,
                    line["right"].asInt, line["bottom"].asInt)
            }
            require(lines.isNotEmpty()) { "没有识字结果：$id" }
            return parseScreenshot(lines)
        }
        println("新样本")
        silentErrors += evaluate(File(args[2]), ::load)
        println("旧样本")
        silentErrors += evaluate(q3.resolve("labels.json"), ::load)
    } else {
        val results = paddle(q3)
        silentErrors += evaluate(q3.resolve("labels.json"), results::getValue)
    }
    check(silentErrors.isEmpty()) { "错价未标可疑：$silentErrors" }
}

private fun read(file: File) = file.reader().use { JsonParser.parseReader(it) }

private fun paddle(q3: File) =
    read(q3.resolve("scripts/paddle-results.json")).asJsonObject["results"].asJsonArray
        .associate { row ->
            val result = row.asJsonObject
            val lines = result["items"].asJsonArray.map { item ->
                val polygon = item.asJsonObject["poly"].asJsonArray
                val x = polygon.map { it.asJsonArray[0].asInt }
                val y = polygon.map { it.asJsonArray[1].asInt }
                OcrLine(item.asJsonObject["text"].asString, x.min(), y.min(), x.max(), y.max())
            }
            result["file"].asString.substringBeforeLast('.') to parseScreenshot(lines)
        }

private fun evaluate(labels: File, load: (String) -> ParsedQuote): List<String> {
    fun score(expected: BigDecimal?, actual: BigDecimal?) = when {
        expected == null -> "—"
        actual == null -> "缺"
        (expected - actual).abs() < "0.000001".toBigDecimal() -> "对"
        else -> "错"
    }
    println("样本 | 提取元 | 页面价 | 实付 | 规格 | 每百抽 | 价格可疑 | 规格可疑 | 不符字段")
    val silentErrors = mutableListOf<String>()
    val entries = read(labels).asJsonArray
    var correct = 0
    var missing = 0
    for (entry in entries) {
        val label = entry.asJsonObject
        val id = label["id"].asString
        val result = load(id)
        val spec = Spec.from(result.spec)
        val price = result.price
        val actual = price?.value?.let { BigDecimal.valueOf(it, 2) }
        val expected = label["paid_yuan"].takeUnless { it.isJsonNull }?.asBigDecimal
        val displayed = label["displayed_price_yuan"].takeUnless { it.isJsonNull }?.asBigDecimal
        when (score(expected ?: displayed, actual)) {
            "对" -> correct++
            "缺" -> missing++
            "错" -> if (price?.suspicious == false) silentErrors += id
        }
        val unit = label["unit_price"].takeUnless { it.isJsonNull }?.asJsonObject
            ?.get("yuan_per_pull")?.asBigDecimal?.movePointRight(2)
        val calculated = price?.let {
            (unitPrice(it.value, spec, CompareBasis.PER_100_PULLS) as? UnitPriceResult.Ok)?.value
        }
        val fields = label["spec"].asJsonObject.entrySet().filterNot { it.value.isJsonNull }
        val mismatches = fields.filter { (key, value) ->
            val observed = when (key) {
                "packs", "rolls", "bags" -> spec.packs
                "pieces_per_pack" -> spec.pieces
                "layers" -> spec.layers
                "pulls_per_pack" -> spec.pulls
                "total_pulls" -> spec.pulls?.times(spec.packs ?: 1)
                "width_mm" -> spec.widthMm
                "height_mm" -> spec.lengthMm
                "grams_per_roll", "grams" -> spec.grams
                "total_grams" -> spec.grams?.times(spec.packs ?: 1)
                "bundles", "purchase_quantity" -> spec.quantity
                else -> error("未知标注字段 $key")
            }
            observed != value.asInt
        }
        val flags = result.spec.filterValues { it.suspicious }.keys.map { it.name }
        println(listOf(id, actual ?: "缺", score(displayed, actual), score(expected, actual),
            "${fields.size - mismatches.size}/${fields.size}", score(unit, calculated),
            if (price == null || price.suspicious) "是" else "否",
            flags.joinToString(",").ifEmpty { "—" },
            mismatches.joinToString(",") { it.key }.ifEmpty { "—" }).joinToString(" | "))
    }
    println("价格正确 $correct/${entries.size()}，缺失 $missing，错价未标可疑 ${silentErrors.size}")
    return silentErrors
}
