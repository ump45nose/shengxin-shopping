import app.shengxin.core.*
import com.google.gson.JsonParser
import java.io.File
import java.math.BigDecimal

fun main(args: Array<String>) {
    fun read(path: String) = File(args.single(), path).reader().use { JsonParser.parseReader(it) }
    val results = read("scripts/paddle-results.json").asJsonObject["results"].asJsonArray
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
    fun score(expected: BigDecimal?, actual: BigDecimal?) = when {
        expected == null -> "—"
        actual == null -> "缺"
        (expected - actual).abs() < "0.000001".toBigDecimal() -> "对"
        else -> "错"
    }
    println("样本 | 提取元 | 页面价 | 实付 | 规格 | 每百抽 | 价格可疑 | 规格可疑 | 不符字段")
    val silentErrors = mutableListOf<String>()
    for (entry in read("labels.json").asJsonArray) {
        val label = entry.asJsonObject
        val id = label["id"].asString
        val result = results.getValue(id)
        val spec = Spec.from(result.spec)
        val price = result.price
        val actual = price?.value?.let { BigDecimal.valueOf(it, 2) }
        val expected = label["paid_yuan"].takeUnless { it.isJsonNull }?.asBigDecimal
        val displayed = label["displayed_price_yuan"].takeUnless { it.isJsonNull }?.asBigDecimal
        if (price?.suspicious == false && score(expected ?: displayed, actual) == "错") silentErrors += id
        val unit = label["unit_price"].takeUnless { it.isJsonNull }?.asJsonObject
            ?.get("yuan_per_pull")?.asBigDecimal?.movePointRight(2)
        val calculated = price?.let {
            (unitPrice(it.value, spec, CompareBasis.PER_100_PULLS) as? UnitPriceResult.Ok)?.value
        }
        val fields = label["spec"].asJsonObject.entrySet().filterNot { it.value.isJsonNull }
        val mismatches = fields.filter { (key, value) ->
            val observed = when (key) {
                "packs", "rolls", "bags" -> spec.packs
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
    check(silentErrors.isEmpty()) { "错价未标可疑：$silentErrors" }
}
