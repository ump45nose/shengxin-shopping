package app.shengxin.shopping.sync

import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.INCOMPLETE_EVIDENCE_NOTE
import app.shengxin.core.isValidVerifiedEvidence
import app.shengxin.shopping.data.EvidenceEntity
import app.shengxin.shopping.data.ItemEntity
import app.shengxin.shopping.data.ProductEntity
import app.shengxin.shopping.data.PurchaseEntity
import app.shengxin.shopping.data.QuoteEntity
import app.shengxin.shopping.data.SpecEmbedded
import app.shengxin.shopping.data.isProductMediaRef
import app.shengxin.shopping.data.productMediaRef
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Instant
import java.time.LocalDate

object SyncTables {
    const val ITEMS = "items"
    const val PRODUCTS = "products"
    const val QUOTES = "quotes"
    const val EVIDENCE = "evidence"
    const val PURCHASES = "purchases"
}

data class SyncChangeDto(
    val table: String,
    val id: String,
    val clientModifiedAt: Long,
    val deleted: Boolean,
    val data: JsonObject,
    val serverSeq: Long? = null,
    val updatedBy: String? = null,
)

data class PushResultDto(
    val table: String,
    val id: String,
    val applied: Boolean,
    val serverSeq: Long,
    val error: String? = null,
)

data class PullResponseDto(
    val changes: List<SyncChangeDto>,
    val nextSince: Long,
    val hasMore: Boolean,
)

object SyncCodec {
    private val gson = Gson()

    fun parseJsonObject(raw: String): JsonObject =
        runCatching { JsonParser.parseString(raw).asJsonObject }.getOrElse { JsonObject() }

    fun encodeSpec(spec: SpecEmbedded): JsonObject = JsonObject().apply {
        spec.layers?.let { addProperty("layers", it) }
        spec.pulls?.let { addProperty("pulls", it) }
        spec.packs?.let { addProperty("packs", it) }
        spec.packsPerUnit?.let { addProperty("packsPerUnit", it) }
        spec.quantity?.let { addProperty("quantity", it) }
        spec.lengthMm?.let { addProperty("lengthMm", it) }
        spec.widthMm?.let { addProperty("widthMm", it) }
        spec.grams?.let { addProperty("grams", it) }
        spec.milliliters?.let { addProperty("milliliters", it) }
        spec.pieces?.let { addProperty("pieces", it) }
    }

    fun decodeSpec(obj: JsonObject?): SpecEmbedded {
        if (obj == null) return SpecEmbedded()
        return SpecEmbedded(
            layers = obj.optInt("layers"),
            pulls = obj.optInt("pulls"),
            packs = obj.optInt("packs"),
            packsPerUnit = obj.optInt("packsPerUnit"),
            quantity = obj.optInt("quantity"),
            lengthMm = obj.optInt("lengthMm"),
            widthMm = obj.optInt("widthMm"),
            grams = obj.optInt("grams"),
            milliliters = obj.optInt("milliliters"),
            pieces = obj.optInt("pieces"),
        )
    }

    fun encodeItemData(entity: ItemEntity): String = JsonObject().apply {
        addProperty("name", entity.name)
        addProperty("category", entity.category)
        addProperty("purchaseUnit", entity.purchaseUnit)
        addProperty("basis", entity.basis)
        entity.preferredProductId?.let { addProperty("preferredProductId", it) }
        entity.alternateProductId?.let { addProperty("alternateProductId", it) }
        entity.manualGood?.let { addProperty("manualGood", it) }
        entity.manualUsual?.let { addProperty("manualUsual", it) }
        entity.manualRestock?.let { addProperty("manualRestock", it) }
    }.let(gson::toJson)

    fun encodeProductData(entity: ProductEntity): String = JsonObject().apply {
        addProperty("brand", entity.brand)
        addProperty("name", entity.name)
        add("spec", encodeSpec(entity.spec))
        entity.barcode?.let { addProperty("barcode", it) }
        // 绝不同步本机绝对路径，统一写成逻辑媒体引用 media:<productId>
        entity.image?.takeIf { it.isNotBlank() }?.let {
            addProperty("image", productMediaRef(entity.id))
        }
        entity.evidenceCardId?.let { addProperty("evidenceCardId", it) }
        entity.brandIcon?.let { addProperty("brandIcon", it) }
    }.let(gson::toJson)

    fun encodeQuoteData(entity: QuoteEntity): String = JsonObject().apply {
        addProperty("itemId", entity.itemId)
        addProperty("productId", entity.productId)
        addProperty("priceFen", entity.priceFen)
        add("spec", encodeSpec(entity.spec))
        entity.store?.let { addProperty("store", it) }
        entity.link?.let { addProperty("link", it) }
        addProperty("quotedAt", entity.quotedAt)
        addProperty("recordedBy", entity.recordedBy)
    }.let(gson::toJson)

    fun encodeEvidenceData(entity: EvidenceEntity): String = JsonObject().apply {
        addProperty("productId", entity.productId)
        addProperty("type", entity.type)
        addProperty("status", entity.status)
        addProperty("source", entity.source)
        entity.number?.let { addProperty("number", it) }
        entity.excerpt?.let { addProperty("excerpt", it) }
        entity.sourceLink?.let { addProperty("sourceLink", it) }
        entity.officialOpenedAt?.let { addProperty("officialOpenedAt", it) }
        entity.checkedBy?.let { addProperty("checkedBy", it) }
        entity.checkedOn?.let { addProperty("checkedOn", it) }
        entity.notes?.let { addProperty("notes", it) }
    }.let(gson::toJson)

    fun encodePurchaseData(entity: PurchaseEntity): String = JsonObject().apply {
        addProperty("itemId", entity.itemId)
        addProperty("productId", entity.productId)
        add("spec", encodeSpec(entity.spec))
        addProperty("priceFen", entity.priceFen)
        addProperty("quantity", entity.quantity)
        addProperty("unitPrice", entity.unitPrice)
        addProperty("date", entity.date)
        entity.store?.let { addProperty("store", it) }
        addProperty("recordedBy", entity.recordedBy)
    }.let(gson::toJson)

    fun decodeItem(change: SyncChangeDto, familyId: String, existing: ItemEntity? = null): ItemEntity {
        val d = change.data
        val categoryName = d.optString("category")
            ?.takeIf { name -> Category.entries.any { it.name == name } }
            ?: existing?.category
            ?: Category.OTHER.name
        val basisName = d.optString("basis")
            ?.takeIf { name -> CompareBasis.entries.any { it.name == name } }
            ?: existing?.basis
            ?: CompareBasis.PER_GRAM.name
        return ItemEntity(
            id = change.id,
            familyId = familyId,
            clientModifiedAt = change.clientModifiedAt,
            serverSeq = change.serverSeq,
            updatedBy = change.updatedBy?.takeIf { it.isNotBlank() } ?: existing?.updatedBy ?: "",
            deleted = change.deleted,
            name = d.optString("name") ?: existing?.name ?: "",
            category = categoryName,
            purchaseUnit = d.optString("purchaseUnit") ?: existing?.purchaseUnit ?: "件",
            basis = basisName,
            preferredProductId = if (d.has("preferredProductId")) d.optString("preferredProductId") else existing?.preferredProductId,
            alternateProductId = if (d.has("alternateProductId")) d.optString("alternateProductId") else existing?.alternateProductId,
            manualGood = d.optDecimalString("manualGood"),
            manualUsual = d.optDecimalString("manualUsual"),
            manualRestock = d.optString("manualRestock"),
        )
    }

    fun decodeProduct(change: SyncChangeDto, familyId: String, existing: ProductEntity? = null): ProductEntity {
        val d = change.data
        val specObj = d.optObject("spec")
        val rawImage = d.optString("image")?.takeIf { it.isNotBlank() }
        val normalizedImage = when {
            rawImage == null -> existing?.image
            isProductMediaRef(rawImage) -> rawImage
            rawImage.startsWith("/") -> existing?.image?.takeIf { isProductMediaRef(it) }
            else -> rawImage
        }
        return ProductEntity(
            id = change.id,
            familyId = familyId,
            clientModifiedAt = change.clientModifiedAt,
            serverSeq = change.serverSeq,
            updatedBy = change.updatedBy?.takeIf { it.isNotBlank() } ?: existing?.updatedBy ?: "",
            deleted = change.deleted,
            brand = d.optString("brand") ?: existing?.brand ?: "",
            name = d.optString("name") ?: existing?.name ?: "",
            spec = if (specObj != null) decodeSpec(specObj) else (existing?.spec ?: SpecEmbedded()),
            barcode = d.optString("barcode"),
            image = normalizedImage,
            evidenceCardId = d.optString("evidenceCardId"),
            brandIcon = d.optString("brandIcon"),
        )
    }

    fun decodeQuote(change: SyncChangeDto, familyId: String, existing: QuoteEntity? = null): QuoteEntity {
        val d = change.data
        val specObj = d.optObject("spec")
        val updatedBy = change.updatedBy?.takeIf { it.isNotBlank() } ?: existing?.updatedBy ?: ""
        return QuoteEntity(
            id = change.id,
            familyId = familyId,
            clientModifiedAt = change.clientModifiedAt,
            serverSeq = change.serverSeq,
            updatedBy = updatedBy,
            deleted = change.deleted,
            itemId = d.optString("itemId") ?: existing?.itemId ?: "",
            productId = d.optString("productId") ?: existing?.productId ?: "",
            priceFen = d.optLong("priceFen") ?: existing?.priceFen ?: 0L,
            spec = if (specObj != null) decodeSpec(specObj) else (existing?.spec ?: SpecEmbedded()),
            store = d.optString("store"),
            link = d.optString("link"),
            quotedAt = d.optEpochMillis("quotedAt") ?: existing?.quotedAt ?: change.clientModifiedAt,
            recordedBy = d.optString("recordedBy") ?: updatedBy,
        )
    }

    fun decodeEvidence(change: SyncChangeDto, familyId: String, existing: EvidenceEntity? = null): EvidenceEntity {
        val d = change.data
        val rawStatus = d.optString("status")
            ?.let { name -> EvidenceStatus.entries.firstOrNull { it.name == name } }
            ?: existing?.status?.let { name -> EvidenceStatus.entries.firstOrNull { it.name == name } }
            ?: EvidenceStatus.UNKNOWN
        val sourceName = d.optString("source")
            ?.takeIf { name -> EvidenceSource.entries.any { it.name == name } }
            ?: existing?.source
            ?: EvidenceSource.PACKAGING.name
        val number = d.optString("number")
        val excerpt = d.optString("excerpt")
        val sourceLink = d.optString("sourceLink")
        val officialOpenedAtMs = d.optEpochMillis("officialOpenedAt")
        val checkedBy = d.optString("checkedBy")
        val checkedOnDate = d.optString("checkedOn")?.trim()?.let { raw ->
            runCatching { LocalDate.parse(raw) }.getOrNull()
        }
        val rawNotes = d.optString("notes")

        val incompleteVerified = !change.deleted &&
            rawStatus == EvidenceStatus.VERIFIED &&
            !isValidVerifiedEvidence(
                number = number,
                excerpt = excerpt,
                sourceLink = sourceLink,
                officialOpenedAt = officialOpenedAtMs?.let(Instant::ofEpochMilli),
                checkedBy = checkedBy,
                checkedOn = checkedOnDate,
            )

        val finalStatus = if (incompleteVerified) EvidenceStatus.PENDING else rawStatus
        val finalNotes = if (incompleteVerified) INCOMPLETE_EVIDENCE_NOTE else rawNotes

        return EvidenceEntity(
            id = change.id,
            familyId = familyId,
            clientModifiedAt = change.clientModifiedAt,
            serverSeq = change.serverSeq,
            updatedBy = change.updatedBy?.takeIf { it.isNotBlank() } ?: existing?.updatedBy ?: "",
            deleted = change.deleted,
            productId = d.optString("productId") ?: existing?.productId ?: "",
            type = d.optString("type") ?: existing?.type ?: "",
            status = finalStatus.name,
            source = sourceName,
            number = number,
            excerpt = excerpt,
            sourceLink = sourceLink,
            officialOpenedAt = officialOpenedAtMs,
            checkedBy = checkedBy,
            checkedOn = checkedOnDate?.toString(),
            notes = finalNotes,
        )
    }

    fun decodePurchase(change: SyncChangeDto, familyId: String, existing: PurchaseEntity? = null): PurchaseEntity {
        val d = change.data
        val specObj = d.optObject("spec")
        val updatedBy = change.updatedBy?.takeIf { it.isNotBlank() } ?: existing?.updatedBy ?: ""
        return PurchaseEntity(
            id = change.id,
            familyId = familyId,
            clientModifiedAt = change.clientModifiedAt,
            serverSeq = change.serverSeq,
            updatedBy = updatedBy,
            deleted = change.deleted,
            itemId = d.optString("itemId") ?: existing?.itemId ?: "",
            productId = d.optString("productId") ?: existing?.productId ?: "",
            spec = if (specObj != null) decodeSpec(specObj) else (existing?.spec ?: SpecEmbedded()),
            priceFen = d.optLong("priceFen") ?: existing?.priceFen ?: 0L,
            quantity = d.optInt("quantity") ?: existing?.quantity ?: 1,
            unitPrice = d.optDecimalString("unitPrice") ?: existing?.unitPrice ?: "0",
            date = d.optString("date") ?: existing?.date ?: LocalDate.now().toString(),
            store = d.optString("store"),
            recordedBy = d.optString("recordedBy") ?: updatedBy,
        )
    }

    fun parseEpochMillis(element: JsonElement?): Long? {
        if (element == null || element.isJsonNull || !element.isJsonPrimitive) return null
        val prim = element.asJsonPrimitive
        if (prim.isNumber) return runCatching { prim.asLong }.getOrNull()
        if (prim.isString) {
            val s = prim.asString.trim()
            s.toLongOrNull()?.let { return it }
            return runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()
        }
        return null
    }
}

private fun JsonObject.optString(key: String): String? {
    val el = get(key) ?: return null
    if (el.isJsonNull || !el.isJsonPrimitive) return null
    return runCatching { el.asString }.getOrNull()
}

private fun JsonObject.optInt(key: String): Int? {
    val el = get(key) ?: return null
    if (el.isJsonNull || !el.isJsonPrimitive) return null
    return runCatching { el.asInt }.getOrNull()
}

private fun JsonObject.optLong(key: String): Long? {
    val el = get(key) ?: return null
    if (el.isJsonNull || !el.isJsonPrimitive) return null
    return runCatching { el.asLong }.getOrNull()
}

private fun JsonObject.optDecimalString(key: String): String? {
    val el = get(key) ?: return null
    if (el.isJsonNull || !el.isJsonPrimitive) return null
    val prim = el.asJsonPrimitive
    return when {
        prim.isString -> prim.asString.takeIf { it.isNotBlank() }
        prim.isNumber -> runCatching { prim.asBigDecimal.toPlainString() }.getOrNull()
        else -> null
    }
}

private fun JsonObject.optEpochMillis(key: String): Long? = SyncCodec.parseEpochMillis(get(key))

private fun JsonObject.optObject(key: String): JsonObject? {
    val el = get(key) ?: return null
    return if (el.isJsonObject) el.asJsonObject else null
}
