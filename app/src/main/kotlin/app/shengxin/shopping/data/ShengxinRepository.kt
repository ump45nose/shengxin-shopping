package app.shengxin.shopping.data

import androidx.room.withTransaction
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Evidence
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.Item
import app.shengxin.core.ParsedQuote
import app.shengxin.core.PriceLines
import app.shengxin.core.Product
import app.shengxin.core.Purchase
import app.shengxin.core.Quote
import app.shengxin.core.Spec
import app.shengxin.core.SpecField
import app.shengxin.core.UnitPriceResult
import app.shengxin.core.Verdict
import app.shengxin.core.aggregate
import app.shengxin.core.priceLines
import app.shengxin.core.unitPrice
import app.shengxin.core.verdict
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit

const val LOCAL_FAMILY_ID = "local"
const val LOCAL_NICKNAME = "我"

fun CompareBasis.relevantSpecFields(): Set<SpecField> = when (this) {
    CompareBasis.PER_100_PULLS -> setOf(
        SpecField.LAYERS,
        SpecField.PULLS,
        SpecField.PACKS,
        SpecField.PACKS_PER_UNIT,
        SpecField.QUANTITY,
    )
    CompareBasis.PER_SQUARE_METER_SINGLE_LAYER -> setOf(
        SpecField.LAYERS,
        SpecField.PULLS,
        SpecField.PACKS,
        SpecField.PACKS_PER_UNIT,
        SpecField.QUANTITY,
        SpecField.LENGTH_MM,
        SpecField.WIDTH_MM,
    )
    CompareBasis.PER_GRAM -> setOf(
        SpecField.GRAMS,
        SpecField.PACKS,
        SpecField.PACKS_PER_UNIT,
        SpecField.QUANTITY,
    )
    CompareBasis.PER_ML -> setOf(
        SpecField.MILLILITERS,
        SpecField.PACKS,
        SpecField.PACKS_PER_UNIT,
        SpecField.QUANTITY,
    )
    CompareBasis.PER_PIECE -> setOf(
        SpecField.PIECES,
        SpecField.PACKS,
        SpecField.PACKS_PER_UNIT,
        SpecField.QUANTITY,
    )
}

fun extractSuspiciousSpecFields(parsed: ParsedQuote, basis: CompareBasis): Map<SpecField, String> {
    val relevant = basis.relevantSpecFields()
    return parsed.spec.entries
        .filter { (field, value) -> field in relevant && value.suspicious }
        .sortedBy { it.key.ordinal }
        .associate { (field, value) -> field to value.reason?.trim().orEmpty() }
}

fun isAutoConfirmable(parsed: ParsedQuote, basis: CompareBasis): Boolean {
    val price = parsed.price ?: return false
    if (price.value <= 0L || price.suspicious) return false
    if (extractSuspiciousSpecFields(parsed, basis).isNotEmpty()) return false
    return unitPrice(price.value, Spec.from(parsed.spec), basis) is UnitPriceResult.Ok
}

data class ItemSummary(
    val item: Item,
    val preferredProduct: Product?,
    val latestQuote: Quote?,
    val priceLines: PriceLines,
    val unitPrice: BigDecimal?,
    val verdict: Verdict?,
    val evidenceSummary: EvidenceSummary,
    val hasPendingDraft: Boolean = false,
)

data class ItemDetailData(
    val item: Item,
    val useAlternate: Boolean = false,
    val preferredProduct: Product?,
    val alternateProduct: Product?,
    val activeProduct: Product?,
    val latestQuote: Quote?,
    val screenshotPath: String?,
    val pendingDraft: QuoteDraft? = null,
    val evidence: List<Evidence>,
    val evidenceSummary: EvidenceSummary,
    val purchases: List<Purchase>,
    val priceLines: PriceLines,
)

class ShengxinRepository(private val db: ShengxinDatabase) {

    fun observeItemSummaries(): Flow<List<ItemSummary>> {
        val coreFlow = combine(
            db.itemDao().observeActive(),
            db.productDao().observeActive(),
            db.quoteDao().observeActive(),
            db.evidenceDao().observeActive(),
            db.purchaseDao().observeActive(),
        ) { itemEntities, productEntities, quoteEntities, evidenceEntities, purchaseEntities ->
            val products = productEntities.associate { it.id to it.toCore() }
            val quotesByItem = quoteEntities.map { it.toCore() }.groupBy { it.itemId }
            val evidenceByProduct = evidenceEntities.map { it.toCore() }.groupBy { it.productId }
            val purchasesByItem = purchaseEntities.map { it.toCore() }.groupBy { it.itemId }

            itemEntities.map { entity ->
                val item = entity.toCore()
                val product = item.preferredProductId?.let(products::get)
                val itemQuotes = quotesByItem[item.id].orEmpty()
                val latestQuote = itemQuotes.firstOrNull { it.productId == item.preferredProductId }
                    ?: itemQuotes.firstOrNull()
                val lines = priceLines(item.manualGood, item.manualUsual, purchasesByItem[item.id].orEmpty())
                val okPrice = latestQuote
                    ?.takeIf { it.priceFen > 0 }
                    ?.let { unitPrice(it.priceFen, it.spec, item.basis) as? UnitPriceResult.Ok }
                    ?.value
                val itemVerdict = okPrice?.let { verdict(it, lines.goodLine, lines.usual) }
                val summary = aggregate(product?.id?.let(evidenceByProduct::get).orEmpty())
                ItemSummary(
                    item = item,
                    preferredProduct = product,
                    latestQuote = latestQuote,
                    priceLines = lines,
                    unitPrice = okPrice,
                    verdict = itemVerdict,
                    evidenceSummary = summary,
                )
            }
        }
        return combine(coreFlow, db.localQuoteDraftDao().observeAll()) { summaries, drafts ->
            val draftItems = drafts.map { it.itemId }.toSet()
            summaries.map { it.copy(hasPendingDraft = it.item.id in draftItems) }
        }
    }

    fun observeItemDetail(itemId: String, useAlternate: Boolean = false): Flow<ItemDetailData?> {
        val coreFlow = combine(
            db.itemDao().observeById(itemId),
            db.productDao().observeActive(),
            db.quoteDao().observeByItem(itemId),
            db.evidenceDao().observeActive(),
            db.purchaseDao().observeByItem(itemId),
        ) { itemEntity, productEntities, quoteEntities, evidenceEntities, purchaseEntities ->
            val item = itemEntity?.toCore() ?: return@combine null
            val products = productEntities.associate { it.id to it.toCore() }
            val preferred = item.preferredProductId?.let(products::get)
            val alternate = item.alternateProductId?.let(products::get)
            val activeProduct = if (useAlternate) alternate else preferred
            val quotes = quoteEntities.map { it.toCore() }
            val latestQuote = activeProduct?.let { prod ->
                quotes.firstOrNull { it.productId == prod.id }
            } ?: if (!useAlternate) quotes.firstOrNull() else null
            val evidence = activeProduct?.id?.let { prodId ->
                evidenceEntities.filter { it.productId == prodId }.map { it.toCore() }
            }.orEmpty()
            val purchases = purchaseEntities.map { it.toCore() }
            val lines = priceLines(item.manualGood, item.manualUsual, purchases)
            ItemDetailData(
                item = item,
                useAlternate = useAlternate,
                preferredProduct = preferred,
                alternateProduct = alternate,
                activeProduct = activeProduct,
                latestQuote = latestQuote,
                screenshotPath = null,
                pendingDraft = null,
                evidence = evidence,
                evidenceSummary = aggregate(evidence),
                purchases = purchases,
                priceLines = lines,
            )
        }

        return combine(
            coreFlow,
            db.localQuoteMediaDao().observeAll(),
            db.localQuoteDraftDao().observeByItem(itemId),
        ) { detail, mediaList, draftEntities ->
            if (detail == null) return@combine null
            val mediaMap = mediaList.associate { it.quoteId to it.screenshotPath }
            val draft = draftEntities.firstOrNull { entity ->
                when {
                    detail.activeProduct != null -> entity.productId == detail.activeProduct.id
                    !detail.useAlternate -> entity.productId != detail.alternateProduct?.id
                    else -> false
                }
            }?.toDomain()
            detail.copy(
                screenshotPath = detail.latestQuote?.id?.let(mediaMap::get),
                pendingDraft = draft,
            )
        }
    }

    suspend fun getItem(itemId: String): Item? = db.itemDao().getById(itemId)?.takeIf { !it.deleted }?.toCore()

    suspend fun createItem(
        name: String,
        category: Category,
        purchaseUnit: String,
        basis: CompareBasis,
        manualGood: BigDecimal?,
        manualUsual: BigDecimal?,
        updatedBy: String = LOCAL_NICKNAME,
    ): Item {
        val now = Instant.now()
        val product = Product(
            familyId = LOCAL_FAMILY_ID,
            clientModifiedAt = now,
            serverSeq = null,
            updatedBy = updatedBy,
            brand = "",
            name = name.trim(),
            spec = Spec(),
        )
        val item = Item(
            familyId = LOCAL_FAMILY_ID,
            clientModifiedAt = now,
            serverSeq = null,
            updatedBy = updatedBy,
            name = name.trim(),
            category = category,
            purchaseUnit = purchaseUnit.trim(),
            basis = basis,
            preferredProductId = product.id,
            manualGood = manualGood,
            manualUsual = manualUsual,
        )
        db.withTransaction {
            db.productDao().upsert(product.toEntity())
            db.itemDao().upsert(item.toEntity())
        }
        return item
    }

    suspend fun updateItem(
        itemId: String,
        name: String,
        category: Category,
        purchaseUnit: String,
        basis: CompareBasis,
        manualGood: BigDecimal?,
        manualUsual: BigDecimal?,
        updatedBy: String = LOCAL_NICKNAME,
    ): Item? {
        val existing = db.itemDao().getById(itemId)?.toCore() ?: return null
        val now = Instant.now()
        val updated = existing.copy(
            clientModifiedAt = now,
            updatedBy = updatedBy,
            name = name.trim(),
            category = category,
            purchaseUnit = purchaseUnit.trim(),
            basis = basis,
            manualGood = manualGood,
            manualUsual = manualUsual,
        )
        db.withTransaction {
            db.itemDao().upsert(updated.toEntity())
            val preferredId = updated.preferredProductId
            if (preferredId != null) {
                val product = db.productDao().getById(preferredId)?.toCore()
                if (product != null && product.name == existing.name) {
                    db.productDao().upsert(
                        product.copy(
                            name = updated.name,
                            clientModifiedAt = now,
                            updatedBy = updatedBy,
                        ).toEntity()
                    )
                }
            }
        }
        return updated
    }

    suspend fun deleteItem(itemId: String, updatedBy: String = LOCAL_NICKNAME) {
        val existing = db.itemDao().getById(itemId)?.toCore() ?: return
        db.withTransaction {
            db.localQuoteDraftDao().deleteByItem(itemId)
            db.itemDao().upsert(
                existing.copy(
                    deleted = true,
                    clientModifiedAt = Instant.now(),
                    updatedBy = updatedBy,
                ).toEntity()
            )
        }
    }

    suspend fun ensureProductForSlot(itemId: String, useAlternate: Boolean): Product? {
        val item = db.itemDao().getById(itemId)?.toCore() ?: return null
        val existingId = if (useAlternate) item.alternateProductId else item.preferredProductId
        if (existingId != null) {
            db.productDao().getById(existingId)?.toCore()?.let { return it }
        }
        val now = Instant.now()
        val product = Product(
            familyId = LOCAL_FAMILY_ID,
            clientModifiedAt = now,
            serverSeq = null,
            updatedBy = LOCAL_NICKNAME,
            brand = "",
            name = if (useAlternate) "${item.name}（备用）" else item.name,
            spec = Spec(),
        )
        val updatedItem = if (useAlternate) {
            item.copy(alternateProductId = product.id, clientModifiedAt = now, updatedBy = LOCAL_NICKNAME)
        } else {
            item.copy(preferredProductId = product.id, clientModifiedAt = now, updatedBy = LOCAL_NICKNAME)
        }
        db.withTransaction {
            db.productDao().upsert(product.toEntity())
            db.itemDao().upsert(updatedItem.toEntity())
        }
        return product
    }

    suspend fun getLatestQuote(itemId: String, productId: String): Quote? =
        db.quoteDao().getLatestByItemAndProduct(itemId, productId)?.toCore()

    suspend fun saveQuote(
        itemId: String,
        productId: String,
        priceFen: Long,
        spec: Spec,
        store: String?,
        link: String?,
        screenshotPath: String?,
        croppedProductImagePath: String?,
        existingQuoteId: String? = null,
        updatedBy: String = LOCAL_NICKNAME,
    ): Quote {
        val now = Instant.now()
        val existing = existingQuoteId?.let { db.quoteDao().getById(it)?.toCore() }
        val quote = if (existing != null) {
            existing.copy(
                clientModifiedAt = now,
                updatedBy = updatedBy,
                priceFen = priceFen.coerceAtLeast(0L),
                spec = spec,
                store = store?.takeIf { it.isNotBlank() } ?: existing.store,
                link = link?.takeIf { it.isNotBlank() } ?: existing.link,
            )
        } else {
            Quote(
                familyId = LOCAL_FAMILY_ID,
                clientModifiedAt = now,
                serverSeq = null,
                updatedBy = updatedBy,
                itemId = itemId,
                productId = productId,
                priceFen = priceFen.coerceAtLeast(0L),
                spec = spec,
                store = store?.takeIf { it.isNotBlank() },
                link = link?.takeIf { it.isNotBlank() },
                quotedAt = now,
                recordedBy = updatedBy,
            )
        }

        db.withTransaction {
            db.quoteDao().upsert(quote.toEntity())
            if (screenshotPath != null) {
                db.localQuoteMediaDao().upsert(LocalQuoteMediaEntity(quote.id, screenshotPath))
            }
            if (croppedProductImagePath != null) {
                val product = db.productDao().getById(productId)?.toCore()
                if (product != null && product.image == null) {
                    db.productDao().upsert(
                        product.copy(
                            image = croppedProductImagePath,
                            clientModifiedAt = now,
                            updatedBy = updatedBy,
                        ).toEntity()
                    )
                }
            }
        }
        return quote
    }

    suspend fun saveDraft(
        itemId: String,
        productId: String,
        priceFen: Long?,
        priceSuspicious: Boolean,
        priceSuspiciousReason: String?,
        spec: Spec,
        suspiciousSpecFields: Map<SpecField, String>,
        store: String?,
        link: String?,
        screenshotPath: String?,
        thumbnailPath: String?,
    ): QuoteDraft {
        val draft = QuoteDraft(
            itemId = itemId,
            productId = productId,
            priceFen = priceFen?.takeIf { it > 0L },
            priceSuspicious = priceSuspicious,
            priceSuspiciousReason = priceSuspiciousReason,
            spec = spec,
            suspiciousSpecFields = suspiciousSpecFields,
            store = store?.takeIf { it.isNotBlank() },
            link = link?.takeIf { it.isNotBlank() },
            screenshotPath = screenshotPath,
            thumbnailPath = thumbnailPath,
            createdAt = Instant.now().truncatedTo(ChronoUnit.MILLIS),
        )
        db.localQuoteDraftDao().upsert(draft.toEntity())
        return draft
    }

    suspend fun updateDraft(
        itemId: String,
        productId: String,
        priceFen: Long?,
        priceSuspicious: Boolean,
        spec: Spec,
        suspiciousSpecFields: Map<SpecField, String>,
    ): QuoteDraft? {
        val existing = db.localQuoteDraftDao().getByItemAndProduct(itemId, productId)?.toDomain() ?: return null
        val updated = existing.copy(
            priceFen = priceFen?.takeIf { it > 0L },
            priceSuspicious = priceSuspicious,
            priceSuspiciousReason = if (priceSuspicious) existing.priceSuspiciousReason else null,
            spec = spec,
            suspiciousSpecFields = suspiciousSpecFields,
        )
        db.localQuoteDraftDao().upsert(updated.toEntity())
        return updated
    }

    suspend fun upsertDraftForEdit(
        itemId: String,
        productId: String,
        priceFen: Long?,
        priceSuspicious: Boolean,
        spec: Spec,
        suspiciousSpecFields: Map<SpecField, String>,
        store: String?,
        link: String?,
        screenshotPath: String?,
    ): QuoteDraft {
        val existing = db.localQuoteDraftDao().getByItemAndProduct(itemId, productId)?.toDomain()
        val draft = if (existing != null) {
            existing.copy(
                priceFen = priceFen?.takeIf { it > 0L },
                priceSuspicious = priceSuspicious,
                priceSuspiciousReason = if (priceSuspicious) existing.priceSuspiciousReason else null,
                spec = spec,
                suspiciousSpecFields = suspiciousSpecFields,
            )
        } else {
            QuoteDraft(
                itemId = itemId,
                productId = productId,
                priceFen = priceFen?.takeIf { it > 0L },
                priceSuspicious = priceSuspicious,
                priceSuspiciousReason = null,
                spec = spec,
                suspiciousSpecFields = suspiciousSpecFields,
                store = store?.takeIf { it.isNotBlank() },
                link = link?.takeIf { it.isNotBlank() },
                screenshotPath = screenshotPath,
                thumbnailPath = null,
                createdAt = Instant.now().truncatedTo(ChronoUnit.MILLIS),
            )
        }
        db.localQuoteDraftDao().upsert(draft.toEntity())
        return draft
    }

    suspend fun discardDraft(itemId: String, productId: String) {
        db.localQuoteDraftDao().deleteByItemAndProduct(itemId, productId)
    }

    suspend fun discardDraftForSlot(itemId: String, useAlternate: Boolean) {
        val item = db.itemDao().getById(itemId)?.toCore() ?: return
        val productId = if (useAlternate) item.alternateProductId else item.preferredProductId
        if (productId != null) {
            db.localQuoteDraftDao().deleteByItemAndProduct(itemId, productId)
        }
    }

    suspend fun confirmEditDraft(
        itemId: String,
        productId: String,
        priceFen: Long,
        spec: Spec,
        store: String?,
        link: String?,
        screenshotPath: String?,
        updatedBy: String = LOCAL_NICKNAME,
    ): Quote? {
        if (priceFen <= 0L) return null
        val draft = db.localQuoteDraftDao().getByItemAndProduct(itemId, productId)?.toDomain()
        return persistConfirmedQuote(
            itemId = itemId,
            productId = draft?.productId ?: productId,
            priceFen = priceFen,
            spec = spec,
            store = store?.takeIf { it.isNotBlank() } ?: draft?.store,
            link = link?.takeIf { it.isNotBlank() } ?: draft?.link,
            screenshotPath = draft?.screenshotPath ?: screenshotPath,
            thumbnailPath = draft?.thumbnailPath,
            updatedBy = updatedBy,
        )
    }

    suspend fun promoteDraft(
        itemId: String,
        productId: String,
        priceFen: Long,
        spec: Spec,
        store: String?,
        link: String?,
        updatedBy: String = LOCAL_NICKNAME,
    ): Quote? {
        if (priceFen <= 0L) return null
        val draft = db.localQuoteDraftDao().getByItemAndProduct(itemId, productId)?.toDomain() ?: return null
        return persistConfirmedQuote(
            itemId = itemId,
            productId = draft.productId,
            priceFen = priceFen,
            spec = spec,
            store = store?.takeIf { it.isNotBlank() } ?: draft.store,
            link = link?.takeIf { it.isNotBlank() } ?: draft.link,
            screenshotPath = draft.screenshotPath,
            thumbnailPath = draft.thumbnailPath,
            updatedBy = updatedBy,
        )
    }

    private suspend fun persistConfirmedQuote(
        itemId: String,
        productId: String,
        priceFen: Long,
        spec: Spec,
        store: String?,
        link: String?,
        screenshotPath: String?,
        thumbnailPath: String?,
        updatedBy: String,
    ): Quote {
        val existingQuote = db.quoteDao().getLatestByItemAndProduct(itemId, productId)?.toCore()
        val baseNow = Instant.now()
        val now = if (existingQuote != null) {
            maxOf(
                baseNow,
                existingQuote.quotedAt.plusMillis(1),
                existingQuote.clientModifiedAt.plusMillis(1),
            )
        } else {
            baseNow
        }
        val quote = Quote(
            familyId = LOCAL_FAMILY_ID,
            clientModifiedAt = now,
            serverSeq = null,
            updatedBy = updatedBy,
            itemId = itemId,
            productId = productId,
            priceFen = priceFen.coerceAtLeast(0L),
            spec = spec,
            store = store?.takeIf { it.isNotBlank() },
            link = link?.takeIf { it.isNotBlank() } ?: existingQuote?.link,
            quotedAt = now,
            recordedBy = updatedBy,
        )
        db.withTransaction {
            db.quoteDao().upsert(quote.toEntity())
            if (screenshotPath != null) {
                db.localQuoteMediaDao().upsert(LocalQuoteMediaEntity(quote.id, screenshotPath))
            }
            if (thumbnailPath != null) {
                val product = db.productDao().getById(productId)?.toCore()
                if (product != null && product.image == null) {
                    db.productDao().upsert(
                        product.copy(
                            image = thumbnailPath,
                            clientModifiedAt = now,
                            updatedBy = updatedBy,
                        ).toEntity()
                    )
                }
            }
            db.localQuoteDraftDao().deleteByItemAndProduct(itemId, productId)
        }
        return quote
    }
}
