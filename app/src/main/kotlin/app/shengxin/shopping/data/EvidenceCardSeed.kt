package app.shengxin.shopping.data

import android.content.Context
import app.shengxin.core.Category
import app.shengxin.core.Evidence
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.Spec
import app.shengxin.core.aggregate
import app.shengxin.core.evidenceTypesFor
import app.shengxin.core.validateVerifiedSeed
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDate

private val VALID_BRAND_ICON_REGEX = Regex("^[a-z0-9-]+\\.png$")
val EVIDENCE_CARD_STORE_FILTERS = listOf("全部", "京东", "山姆", "盒马", "快乐猴")

data class EvidenceSeedEntry(
    val type: String,
    val status: EvidenceStatus,
    val number: String? = null,
    val excerpt: String? = null,
    val sourceLink: String? = null,
    val checkedOn: String? = null,
    val notes: String? = null,
)

data class EvidenceCardSeed(
    val id: String,
    val category: Category,
    val brand: String,
    val name: String,
    val spec: Spec = Spec(),
    val stores: List<String> = emptyList(),
    val brandIcon: String? = null,
    val evidence: List<EvidenceSeedEntry> = emptyList(),
) {
    val displayName: String
        get() {
            val cleanBrand = brand.trim()
            val cleanName = name.trim()
            return when {
                cleanBrand.isEmpty() -> cleanName
                cleanName.startsWith(cleanBrand, ignoreCase = true) -> cleanName
                else -> "$cleanBrand $cleanName"
            }
        }

    val evidenceSummary: EvidenceSummary
        get() {
            val requiredTypes = evidenceTypesFor(category)
            val byType = evidence.associateBy { it.type }
            val synthetic = requiredTypes.map { type ->
                val entry = byType[type]
                val status = if (entry?.status == EvidenceStatus.VERIFIED) {
                    EvidenceStatus.VERIFIED
                } else {
                    EvidenceStatus.UNKNOWN
                }
                Evidence(
                    updatedBy = "预置",
                    productId = id,
                    type = type,
                    status = status,
                    source = EvidenceSource.PRESET,
                )
            }
            return aggregate(synthetic)
        }
}

data class EvidenceCardSeedPack(
    val version: Int = 1,
    val checkedBy: String = DEFAULT_CHECKED_BY,
    val cards: List<EvidenceCardSeed> = emptyList(),
) {
    val isEmpty: Boolean get() = cards.isEmpty()

    val overallSummary: EvidenceSummary
        get() {
            if (cards.isEmpty()) return EvidenceSummary.UNKNOWN
            val allEvidence = cards.flatMap { card ->
                val byType = card.evidence.associateBy { it.type }
                evidenceTypesFor(card.category).map { type ->
                    val status = if (byType[type]?.status == EvidenceStatus.VERIFIED) {
                        EvidenceStatus.VERIFIED
                    } else {
                        EvidenceStatus.UNKNOWN
                    }
                    Evidence(
                        updatedBy = checkedBy,
                        productId = card.id,
                        type = type,
                        status = status,
                        source = EvidenceSource.PRESET,
                    )
                }
            }
            return aggregate(allEvidence)
        }

    companion object {
        const val DEFAULT_CHECKED_BY = "省心购物整理"
        const val ASSET_FILE_NAME = "evidence-cards.json"
    }
}

object EvidenceSeedLoader {
    fun loadFromAssets(context: Context): EvidenceCardSeedPack =
        runCatching {
            context.assets.open(EvidenceCardSeedPack.ASSET_FILE_NAME).bufferedReader(Charsets.UTF_8).use {
                parse(it.readText())
            }
        }.getOrElse { EvidenceCardSeedPack() }

    fun parse(json: String): EvidenceCardSeedPack {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull()
            ?: return EvidenceCardSeedPack()
        val version = root.optInt("version") ?: 1
        if (version != 1) return EvidenceCardSeedPack()
        val checkedBy = root.optString("checkedBy")?.takeIf { it.isNotBlank() }
            ?: EvidenceCardSeedPack.DEFAULT_CHECKED_BY
        val cardsArray = root.getAsJsonArray("cards") ?: return EvidenceCardSeedPack(version, checkedBy, emptyList())
        val seenIds = mutableSetOf<String>()
        val cards = mutableListOf<EvidenceCardSeed>()

        for (el in cardsArray) {
            if (!el.isJsonObject) continue
            val card = parseCard(el.asJsonObject) ?: continue
            if (seenIds.add(card.id)) {
                cards.add(card)
            }
        }
        return EvidenceCardSeedPack(version = version, checkedBy = checkedBy, cards = cards)
    }

    private fun parseCard(obj: JsonObject): EvidenceCardSeed? {
        val id = obj.optString("id")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val categoryName = obj.optString("category") ?: return null
        val category = runCatching { Category.valueOf(categoryName) }.getOrNull() ?: return null
        val brand = obj.optString("brand")?.trim().orEmpty()
        val name = obj.optString("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val specObj = obj.get("spec")?.takeIf { it.isJsonObject }?.asJsonObject
        val spec = parseSpec(specObj)
        val stores = obj.get("stores")
            ?.takeIf { it.isJsonArray }
            ?.asJsonArray
            ?.mapNotNull { it.optStringValue()?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?.distinct()
            .orEmpty()
        val brandIcon = obj.optString("brandIcon")
            ?.trim()
            ?.takeIf { VALID_BRAND_ICON_REGEX.matches(it) }

        val rawEntries = obj.get("evidence")
            ?.takeIf { it.isJsonArray }
            ?.asJsonArray
            ?.mapNotNull { if (it.isJsonObject) parseEntry(it.asJsonObject) else null }
            .orEmpty()
            .associateBy { it.type }

        val normalizedEvidence = evidenceTypesFor(category).map { type ->
            rawEntries[type] ?: EvidenceSeedEntry(type = type, status = EvidenceStatus.UNKNOWN)
        }

        return EvidenceCardSeed(
            id = id,
            category = category,
            brand = brand,
            name = name,
            spec = spec,
            stores = stores,
            brandIcon = brandIcon,
            evidence = normalizedEvidence,
        )
    }

    private fun parseEntry(obj: JsonObject): EvidenceSeedEntry? {
        val type = obj.optString("type")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val rawStatus = obj.optString("status")
            ?.let { runCatching { EvidenceStatus.valueOf(it) }.getOrNull() }
            ?: EvidenceStatus.UNKNOWN
        val number = obj.optString("number")?.trim()?.takeIf { it.isNotEmpty() }
        val excerpt = obj.optString("excerpt")?.trim()?.takeIf { it.isNotEmpty() }
        val sourceLink = obj.optString("sourceLink")?.trim()?.takeIf { it.isNotEmpty() }
        val checkedOn = obj.optString("checkedOn")?.trim()?.takeIf { it.isNotEmpty() }
        val notes = obj.optString("notes")?.trim()?.takeIf { it.isNotEmpty() }

        // 预置卡不出 PENDING；标 VERIFIED 的条目必须通过 core 官方原文校验（含编号），否则降为 UNKNOWN
        val validatedVerified = rawStatus == EvidenceStatus.VERIFIED &&
            runCatching { validateVerifiedSeed(number, excerpt, sourceLink, checkedOn) }.isSuccess
        val status = if (validatedVerified) EvidenceStatus.VERIFIED else EvidenceStatus.UNKNOWN

        return EvidenceSeedEntry(
            type = type,
            status = status,
            number = number,
            excerpt = if (validatedVerified) excerpt else null,
            sourceLink = if (validatedVerified) sourceLink else null,
            checkedOn = if (validatedVerified) checkedOn?.let { runCatching { LocalDate.parse(it).toString() }.getOrNull() } else null,
            notes = notes,
        )
    }

    private fun parseSpec(obj: JsonObject?): Spec {
        if (obj == null) return Spec()
        return Spec(
            layers = obj.optPositiveInt("layers"),
            pulls = obj.optPositiveInt("pulls"),
            packs = obj.optPositiveInt("packs"),
            packsPerUnit = obj.optPositiveInt("packsPerUnit"),
            quantity = obj.optPositiveInt("quantity"),
            lengthMm = obj.optPositiveInt("lengthMm"),
            widthMm = obj.optPositiveInt("widthMm"),
            grams = obj.optPositiveInt("grams"),
            milliliters = obj.optPositiveInt("milliliters"),
            pieces = obj.optPositiveInt("pieces"),
        )
    }
}

private fun JsonElement.optStringValue(): String? =
    if (isJsonNull || !isJsonPrimitive) null else runCatching { asString }.getOrNull()

private fun JsonObject.optString(key: String): String? = get(key)?.optStringValue()

private fun JsonObject.optInt(key: String): Int? {
    val el = get(key) ?: return null
    if (el.isJsonNull || !el.isJsonPrimitive) return null
    return runCatching { el.asInt }.getOrNull()
}

private fun JsonObject.optPositiveInt(key: String): Int? = optInt(key)?.takeIf { it > 0 }
