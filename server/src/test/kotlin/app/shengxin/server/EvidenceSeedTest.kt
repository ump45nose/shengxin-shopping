package app.shengxin.server

import app.shengxin.core.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import java.io.File
import kotlin.test.*

class EvidenceSeedTest {
    @Serializable private data class Seed(val version: Int, val checkedBy: String, val cards: List<Card>)
    @Serializable private data class Card(
        val id: String, val category: Category, val brand: String, val name: String, val spec: Map<String, Int?>,
        val stores: List<String>, val brandIcon: String? = null, val evidence: List<Entry>,
    )
    @Serializable private data class Entry(
        val type: String, val status: EvidenceStatus, val number: String? = null, val excerpt: String? = null,
        val sourceLink: String? = null, val checkedOn: String? = null, val notes: String? = null,
    )

    private fun validate(json: String) {
        val seed = Json.decodeFromString<Seed>(json)
        require(seed.version == 1 && seed.checkedBy == "省心购物整理")
        require(seed.cards.isNotEmpty() && seed.cards.distinctBy { it.id }.size == seed.cards.size)
        val fields = Spec::class.java.declaredFields.filter { it.type == Int::class.javaObjectType }.map { it.name }
        for (card in seed.cards) {
            require(card.id.matches(Regex("[a-z0-9]+(-[a-z0-9]+)*")) && card.brand.isNotBlank() && card.name.isNotBlank())
            require(card.spec.all { (key, value) -> key in fields && (value == null || value > 0) })
            require(card.stores.all { it in setOf("京东", "山姆", "盒马", "快乐猴") })
            require(card.brandIcon == null || iconName.matches(card.brandIcon))
            require(card.evidence.map { it.type }.sorted() == evidenceTypesFor(card.category).sorted()) { card.id }
            for (entry in card.evidence) {
                require(entry.status != EvidenceStatus.PENDING)
                if (entry.status == EvidenceStatus.VERIFIED) {
                    validateVerifiedSeed(entry.number, entry.excerpt, entry.sourceLink, entry.checkedOn)
                }
            }
        }
    }

    private val example = """{"version":1,"checkedBy":"省心购物整理","cards":[
        {"id":"sample-a","category":"OTHER","brand":"甲","name":"样品","spec":{},"stores":["京东"],
        "evidence":[{"type":"抽检·召回","status":"UNKNOWN"}]},
        {"id":"sample-b","category":"LAUNDRY","brand":"乙","name":"洗衣液","spec":{"grams":500},
        "stores":["山姆"],"brandIcon":"b.png","evidence":[{"type":"执行标准","status":"VERIFIED",
        "number":"QB/T 1224-2012","excerpt":"执行标准原文","sourceLink":"https://example.org/std","checkedOn":"2026-12-25"},
        {"type":"生产许可证","status":"UNKNOWN"},{"type":"抽检·召回","status":"UNKNOWN"}]},
        {"id":"sample-c","category":"APPLIANCE","brand":"丙","name":"电水壶","spec":{"pieces":1},
        "stores":["京东"],"evidence":[{"type":"3C证书号","status":"VERIFIED",
        "number":"2023010707123456","excerpt":"CCC 证书有效","sourceLink":"https://cx.cnca.cn/","checkedOn":"2026-12-25"},
        {"type":"抽检·召回","status":"UNKNOWN"}]}]}"""

    @Test fun format() {
        validate(example)
        validate(example.replace("[\"京东\"]", "[]"))
        assertFailsWith<IllegalArgumentException> { validate(example.replace("京东", "待查")) }
        for (value in listOf("QB/T 1224-2012", "执行标准原文", "https://example.org/std", "2026-12-25")) {
            assertFailsWith<IllegalArgumentException> { validate(example.replace("\"$value\"", "null")) }
        }
        assertFailsWith<IllegalArgumentException> { validate(example.replace("VERIFIED", "PENDING")) }
    }

    @Test fun packagedCards() {
        val file = File("../seed/evidence-cards.json")
        if (file.exists()) validate(file.readText())
    }
}
