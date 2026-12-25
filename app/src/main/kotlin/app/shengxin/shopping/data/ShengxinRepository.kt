package app.shengxin.shopping.data

import androidx.room.withTransaction
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Evidence
import app.shengxin.core.EvidenceNumber
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.INCOMPLETE_EVIDENCE_NOTE
import app.shengxin.core.Item
import app.shengxin.core.ParsedQuote
import app.shengxin.core.PriceLines
import app.shengxin.core.Product
import app.shengxin.core.Purchase
import app.shengxin.core.Quote
import app.shengxin.core.RestockEstimate
import app.shengxin.core.Spec
import app.shengxin.core.SpecField
import app.shengxin.core.UnitPriceResult
import app.shengxin.core.Verdict
import app.shengxin.core.aggregate
import app.shengxin.core.applyAiClue
import app.shengxin.core.changeNumber
import app.shengxin.core.evidenceTypesFor
import app.shengxin.core.isVerifiedValid
import app.shengxin.core.markMismatch
import app.shengxin.core.markVerified
import app.shengxin.core.priceLines
import app.shengxin.core.restockEstimate
import app.shengxin.core.unitPrice
import app.shengxin.core.validateVerified
import app.shengxin.core.validateVerifiedSeed
import app.shengxin.core.verdict
import app.shengxin.shopping.sync.EvidenceLookupItemDto
import app.shengxin.shopping.sync.PullResponseDto
import app.shengxin.shopping.sync.PushResultDto
import app.shengxin.shopping.sync.SyncCodec
import app.shengxin.shopping.sync.SyncTables
import app.shengxin.shopping.ui.defaultBasis
import app.shengxin.shopping.ui.defaultPurchaseUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

const val LOCAL_FAMILY_ID = "local"
const val LOCAL_NICKNAME = "我"
const val LOCAL_USER_ID = "local"
private const val META_LAST_SERVER_SEQ = "last_server_seq"
private const val META_SESSION_EPOCH = "session_epoch"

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

fun computeEvidenceSummary(category: Category, evidence: List<Evidence>): EvidenceSummary {
    val active = evidence.filterNot { it.deleted }
    val requiredTypes = evidenceTypesFor(category)
    val presentTypes = active.map { it.type }.toSet()
    if (requiredTypes.any { it !in presentTypes }) {
        return EvidenceSummary.UNKNOWN
    }
    return aggregate(active)
}

fun resolveProductDisplayImage(product: Product, localMedia: LocalProductMediaEntity?): Product {
    val localPath = localMedia?.photoPath?.takeIf { it.isNotBlank() }
        ?: product.image?.takeIf { it.isNotBlank() && !isProductMediaRef(it) }
    return if (localPath == product.image) product else product.copy(image = localPath)
}

data class PackagingScanResult(
    val matchedTypes: List<String>,
    val totalRecognized: Int,
)

data class EvidenceLookupContext(
    val category: Category,
    val brand: String,
    val productName: String,
    val spec: Spec,
    val evidence: List<Evidence>,
)

data class ItemSummary(
    val item: Item,
    val preferredProduct: Product?,
    val latestQuote: Quote?,
    val priceLines: PriceLines,
    val unitPrice: BigDecimal?,
    val verdict: Verdict?,
    val evidenceSummary: EvidenceSummary,
    val restockEstimate: RestockEstimate? = null,
    val hasPendingDraft: Boolean = false,
    val hasPendingSync: Boolean = false,
)

data class PendingSyncInfo(
    val pendingItemCount: Int = 0,
    val pendingOutboxCount: Int = 0,
    val oldestQueuedAtMs: Long? = null,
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
    val restockEstimate: RestockEstimate? = null,
    val preferredLatestQuote: Quote? = null,
    val alternateLatestQuote: Quote? = null,
    val packagingPaths: List<String> = emptyList(),
    val localEvidenceOpens: Map<String, LocalEvidenceOpen> = emptyMap(),
)

data class PushMarkResult(
    val applied: Boolean,
    val hadConflict: Boolean,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ShengxinRepository(
    private val db: ShengxinDatabase,
    familyIdFlow: Flow<String>? = null,
    userIdFlow: Flow<String>? = null,
    private val onClearLocalMedia: (() -> Unit)? = null,
    private val onReminderDataChanged: (suspend () -> Unit)? = null,
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
    private val userIdProvider: (() -> String)? = null,
    private val identityProvider: () -> Pair<String, String> = { LOCAL_FAMILY_ID to LOCAL_NICKNAME },
) {
    private val boundFamilyIdFlow = MutableStateFlow<Flow<String>?>(familyIdFlow)
    private val boundUserIdFlow = MutableStateFlow<Flow<String>?>(userIdFlow)

    internal fun bindFamilyIdFlow(flow: Flow<String>) {
        if (boundFamilyIdFlow.value == null) {
            boundFamilyIdFlow.value = flow
        }
    }

    internal fun bindUserIdFlow(flow: Flow<String>) {
        if (boundUserIdFlow.value == null) {
            boundUserIdFlow.value = flow
        }
    }

    private fun currentFamilyId(): String = identityProvider().first.ifBlank { LOCAL_FAMILY_ID }
    private fun currentUserId(): String {
        userIdProvider?.invoke()?.takeIf { it.isNotBlank() }?.let { return it }
        val (fam, nick) = identityProvider()
        return if (fam == LOCAL_FAMILY_ID && nick == LOCAL_NICKNAME) LOCAL_USER_ID else "$fam:$nick"
    }
    private fun resolveUpdatedBy(override: String?): String =
        override?.takeIf { it.isNotBlank() } ?: identityProvider().second.ifBlank { LOCAL_NICKNAME }

    private fun activeFamilyIdFlow(): Flow<String> = boundFamilyIdFlow.flatMapLatest { bound ->
        (bound ?: flow { emit(currentFamilyId()) })
            .map { it.ifBlank { LOCAL_FAMILY_ID } }
            .distinctUntilChanged()
    }

    private fun activeUserIdFlow(): Flow<String> = boundUserIdFlow.flatMapLatest { bound ->
        (bound ?: flow { emit(currentUserId()) })
            .map { it.ifBlank { LOCAL_USER_ID } }
            .distinctUntilChanged()
    }

    fun observeOutbox(): Flow<List<SyncOutboxEntity>> = db.syncOutboxDao().observeAll()

    fun observePendingSyncInfo(): Flow<PendingSyncInfo> = activeFamilyIdFlow().flatMapLatest { familyId ->
        combine(
            db.itemDao().observeActiveByFamily(familyId),
            db.quoteDao().observeActiveByFamily(familyId),
            db.evidenceDao().observeActiveByFamily(familyId),
            db.purchaseDao().observeActiveByFamily(familyId),
            db.syncOutboxDao().observeAll(),
        ) { items, quotes, evidence, purchases, outbox ->
            if (outbox.isEmpty()) {
                PendingSyncInfo()
            } else {
                val productToItem = buildMap {
                    for (item in items) {
                        item.preferredProductId?.let { put(it, item.id) }
                        item.alternateProductId?.let { put(it, item.id) }
                    }
                }
                val quoteToItem = quotes.associate { it.id to it.itemId }
                val purchaseToItem = purchases.associate { it.id to it.itemId }
                val evidenceToItem = evidence.mapNotNull { ev ->
                    productToItem[ev.productId]?.let { ev.id to it }
                }.toMap()

                val affectedKeys = mutableSetOf<String>()
                for (row in outbox) {
                    val mappedItemId = when (row.tableName) {
                        SyncTables.ITEMS -> row.recordId
                        SyncTables.PRODUCTS -> productToItem[row.recordId]
                        SyncTables.QUOTES -> quoteToItem[row.recordId]
                        SyncTables.PURCHASES -> purchaseToItem[row.recordId]
                        SyncTables.EVIDENCE -> evidenceToItem[row.recordId]
                        else -> null
                    }
                    affectedKeys.add(mappedItemId ?: "${row.tableName}:${row.recordId}")
                }
                PendingSyncInfo(
                    pendingItemCount = affectedKeys.size,
                    pendingOutboxCount = outbox.size,
                    oldestQueuedAtMs = outbox.minOfOrNull { it.queuedAt },
                )
            }
        }
    }

    fun observeItemSummaries(): Flow<List<ItemSummary>> = activeFamilyIdFlow().flatMapLatest { familyId ->
        val coreFlow = combine(
            db.itemDao().observeActiveByFamily(familyId),
            db.productDao().observeActiveByFamily(familyId),
            db.quoteDao().observeActiveByFamily(familyId),
            db.evidenceDao().observeActiveByFamily(familyId),
            db.purchaseDao().observeActiveByFamily(familyId),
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
                val itemPurchases = purchasesByItem[item.id].orEmpty()
                val lines = priceLines(item.manualGood, item.manualUsual, itemPurchases)
                val okPrice = latestQuote
                    ?.takeIf { it.priceFen > 0 }
                    ?.let { unitPrice(it.priceFen, it.spec, item.basis) as? UnitPriceResult.Ok }
                    ?.value
                    ?: itemPurchases.firstOrNull()?.unitPrice
                val itemVerdict = okPrice?.let { verdict(it, lines.goodLine, lines.usual) }
                val summary = computeEvidenceSummary(
                    item.category,
                    product?.id?.let(evidenceByProduct::get).orEmpty(),
                )
                val restock = restockEstimate(itemPurchases, item.manualRestock, todayProvider())
                val quoteIds = itemQuotes.map { it.id }.toSet()
                val purchaseIds = itemPurchases.map { it.id }.toSet()
                val evidenceIds = buildSet {
                    item.preferredProductId?.let { evidenceByProduct[it].orEmpty().forEach { e -> add(e.id) } }
                    item.alternateProductId?.let { evidenceByProduct[it].orEmpty().forEach { e -> add(e.id) } }
                }
                SummaryWithIds(
                    summary = ItemSummary(
                        item = item,
                        preferredProduct = product,
                        latestQuote = latestQuote,
                        priceLines = lines,
                        unitPrice = okPrice,
                        verdict = itemVerdict,
                        evidenceSummary = summary,
                        restockEstimate = restock,
                    ),
                    quoteIds = quoteIds,
                    purchaseIds = purchaseIds,
                    evidenceIds = evidenceIds,
                )
            }
        }
        combine(
            coreFlow,
            db.localQuoteDraftDao().observeAll(),
            db.syncOutboxDao().observeAll(),
            db.localProductMediaDao().observeAll(),
        ) { rows, drafts, outbox, productMediaList ->
            val draftItems = drafts.map { it.itemId }.toSet()
            val outboxByTable = outbox.groupBy({ it.tableName }, { it.recordId }).mapValues { it.value.toSet() }
            val pendingItems = outboxByTable[SyncTables.ITEMS].orEmpty()
            val pendingProducts = outboxByTable[SyncTables.PRODUCTS].orEmpty()
            val pendingQuotes = outboxByTable[SyncTables.QUOTES].orEmpty()
            val pendingPurchases = outboxByTable[SyncTables.PURCHASES].orEmpty()
            val pendingEvidence = outboxByTable[SyncTables.EVIDENCE].orEmpty()
            val mediaByProduct = productMediaList.associateBy { it.productId }

            rows.map { row ->
                val item = row.summary.item
                val resolvedProduct = row.summary.preferredProduct?.let { prod ->
                    resolveProductDisplayImage(prod, mediaByProduct[prod.id])
                }
                val hasSync = item.id in pendingItems ||
                    (item.preferredProductId != null && item.preferredProductId in pendingProducts) ||
                    (item.alternateProductId != null && item.alternateProductId in pendingProducts) ||
                    row.quoteIds.any { it in pendingQuotes } ||
                    row.purchaseIds.any { it in pendingPurchases } ||
                    row.evidenceIds.any { it in pendingEvidence }
                row.summary.copy(
                    preferredProduct = resolvedProduct,
                    hasPendingDraft = item.id in draftItems,
                    hasPendingSync = hasSync,
                )
            }
        }
    }

    private data class SummaryWithIds(
        val summary: ItemSummary,
        val quoteIds: Set<String>,
        val purchaseIds: Set<String>,
        val evidenceIds: Set<String>,
    )

    fun observeItemDetail(itemId: String, useAlternate: Boolean = false): Flow<ItemDetailData?> =
        activeFamilyIdFlow().flatMapLatest { familyId ->
            val coreFlow = combine(
                db.itemDao().observeByIdAndFamily(itemId, familyId),
                db.productDao().observeActiveByFamily(familyId),
                db.quoteDao().observeByItemAndFamily(itemId, familyId),
                db.evidenceDao().observeActiveByFamily(familyId),
                db.purchaseDao().observeByItemAndFamily(itemId, familyId),
            ) { itemEntity, productEntities, quoteEntities, evidenceEntities, purchaseEntities ->
                val item = itemEntity?.toCore() ?: return@combine null
                val products = productEntities.associate { it.id to it.toCore() }
                val preferred = item.preferredProductId?.let(products::get)
                val alternate = item.alternateProductId?.let(products::get)
                val activeProduct = if (useAlternate) alternate else preferred
                val quotes = quoteEntities.map { it.toCore() }
                val preferredLatestQuote = preferred?.let { prod -> quotes.firstOrNull { it.productId == prod.id } }
                    ?: quotes.firstOrNull()
                val alternateLatestQuote = alternate?.let { prod -> quotes.firstOrNull { it.productId == prod.id } }
                val latestQuote = if (useAlternate) alternateLatestQuote else preferredLatestQuote
                val evidence = activeProduct?.id?.let { prodId ->
                    evidenceEntities.filter { it.productId == prodId }.map { it.toCore() }
                }.orEmpty()
                val purchases = purchaseEntities.map { it.toCore() }
                val lines = priceLines(item.manualGood, item.manualUsual, purchases)
                val restock = restockEstimate(purchases, item.manualRestock, todayProvider())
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
                    evidenceSummary = computeEvidenceSummary(item.category, evidence),
                    purchases = purchases,
                    priceLines = lines,
                    restockEstimate = restock,
                    preferredLatestQuote = preferredLatestQuote,
                    alternateLatestQuote = alternateLatestQuote,
                )
            }

            combine(
                coreFlow,
                db.localQuoteMediaDao().observeAll(),
                db.localQuoteDraftDao().observeByItem(itemId),
                db.localProductMediaDao().observeAll(),
                combine(db.localEvidenceOpenDao().observeAll(), activeUserIdFlow()) { opens, uid -> opens to uid },
            ) { detail, mediaList, draftEntities, productMediaList, (evidenceOpens, activeUid) ->
                if (detail == null) return@combine null
                val mediaMap = mediaList.associate { it.quoteId to it.screenshotPath }
                val productMediaMap = productMediaList.associateBy { it.productId }
                val resolvedPreferred = detail.preferredProduct?.let { resolveProductDisplayImage(it, productMediaMap[it.id]) }
                val resolvedAlternate = detail.alternateProduct?.let { resolveProductDisplayImage(it, productMediaMap[it.id]) }
                val resolvedActive = if (detail.useAlternate) resolvedAlternate else resolvedPreferred
                val draft = draftEntities.firstOrNull { entity ->
                    when {
                        detail.activeProduct != null -> entity.productId == detail.activeProduct.id
                        !detail.useAlternate -> entity.productId != detail.alternateProduct?.id
                        else -> false
                    }
                }?.toDomain()
                val activePackaging = resolvedActive?.id?.let { productMediaMap[it]?.packagingPaths }
                val localOpensMap = resolvedActive?.id?.let { prodId ->
                    evidenceOpens
                        .filter { it.productId == prodId && it.openerUserId == activeUid }
                        .associate { it.evidenceType to it.toDomain() }
                }.orEmpty()
                detail.copy(
                    preferredProduct = resolvedPreferred,
                    alternateProduct = resolvedAlternate,
                    activeProduct = resolvedActive,
                    screenshotPath = detail.latestQuote?.id?.let(mediaMap::get),
                    pendingDraft = draft,
                    packagingPaths = decodeLocalPaths(activePackaging),
                    localEvidenceOpens = localOpensMap,
                )
            }
        }

    fun observeAddedEvidenceCardIds(): Flow<Set<String>> = activeFamilyIdFlow().flatMapLatest { familyId ->
        combine(
            db.itemDao().observeActiveByFamily(familyId),
            db.productDao().observeActiveByFamily(familyId),
        ) { items, products ->
            val referencedProductIds = buildSet {
                for (item in items) {
                    item.preferredProductId?.let(::add)
                    item.alternateProductId?.let(::add)
                }
            }
            products.mapNotNull { prod ->
                if (prod.id in referencedProductIds) prod.evidenceCardId?.takeIf { it.isNotBlank() } else null
            }.toSet()
        }
    }

    suspend fun hasActiveItems(): Boolean =
        db.itemDao().getActiveByFamily(currentFamilyId()).isNotEmpty()

    suspend fun getEvidenceLookupContext(
        itemId: String,
        useAlternate: Boolean = false,
    ): EvidenceLookupContext? {
        val familyId = currentFamilyId()
        val item = db.itemDao().getByIdAndFamily(itemId, familyId)
            ?.takeIf { !it.deleted }
            ?.toCore()
            ?: return null
        val preferred = item.preferredProductId?.let {
            db.productDao().getByIdAndFamily(it, familyId)?.takeIf { p -> !p.deleted }?.toCore()
        }
        val alternate = item.alternateProductId?.let {
            db.productDao().getByIdAndFamily(it, familyId)?.takeIf { p -> !p.deleted }?.toCore()
        }
        val active = (if (useAlternate) alternate else preferred) ?: preferred
        val latestQuote = active?.let { prod ->
            db.quoteDao().getLatestByItemAndProductAndFamily(item.id, prod.id, familyId)?.toCore()
        }
        val evidence = active?.let { prod ->
            db.evidenceDao().getActiveByProductAndFamily(prod.id, familyId).map { it.toCore() }
        }.orEmpty()
        return EvidenceLookupContext(
            category = item.category,
            brand = active?.brand.orEmpty(),
            productName = active?.name?.takeIf { it.isNotBlank() } ?: item.name,
            spec = active?.spec ?: latestQuote?.spec ?: Spec(),
            evidence = evidence,
        )
    }

    suspend fun addEvidenceCards(
        cards: List<EvidenceCardSeed>,
        checkedBy: String = EvidenceCardSeedPack.DEFAULT_CHECKED_BY,
        updatedBy: String? = null,
    ): List<Item> {
        if (cards.isEmpty()) return emptyList()
        val familyId = currentFamilyId()
        val actor = resolveUpdatedBy(updatedBy)
        val createdItems = mutableListOf<Item>()

        db.withTransaction {
            val activeItems = db.itemDao().getActiveByFamily(familyId)
            val referencedProductIds = buildSet {
                for (item in activeItems) {
                    item.preferredProductId?.let(::add)
                    item.alternateProductId?.let(::add)
                }
            }
            val existingCardIds = db.productDao().getActiveByFamily(familyId)
                .mapNotNull { prod ->
                    if (prod.id in referencedProductIds) prod.evidenceCardId?.takeIf { it.isNotBlank() } else null
                }
                .toMutableSet()

            val baseNow = Instant.now()
            cards.forEachIndexed { idx, card ->
                if (!existingCardIds.add(card.id)) return@forEachIndexed
                val item = insertEvidenceCardLocked(
                    card = card,
                    familyId = familyId,
                    actor = actor,
                    checkedBy = checkedBy,
                    now = baseNow.plusMillis(idx.toLong()),
                )
                createdItems.add(item)
            }
        }
        if (createdItems.isNotEmpty()) {
            notifyReminderDataChanged()
        }
        return createdItems
    }

    suspend fun ensureEvidenceCardItem(
        card: EvidenceCardSeed,
        checkedBy: String = EvidenceCardSeedPack.DEFAULT_CHECKED_BY,
        updatedBy: String? = null,
    ): Pair<Item, Boolean> {
        val familyId = currentFamilyId()
        val actor = resolveUpdatedBy(updatedBy)
        var createdNew = false
        val resolved = db.withTransaction {
            val activeItems = db.itemDao().getActiveByFamily(familyId)
            val productsById = db.productDao().getActiveByFamily(familyId).associateBy { it.id }
            for (entity in activeItems) {
                val prefCardId = entity.preferredProductId?.let { productsById[it]?.evidenceCardId }
                if (prefCardId == card.id) {
                    return@withTransaction entity.toCore() to false
                }
                val altCardId = entity.alternateProductId?.let { productsById[it]?.evidenceCardId }
                if (altCardId == card.id) {
                    return@withTransaction entity.toCore() to true
                }
            }
            createdNew = true
            insertEvidenceCardLocked(
                card = card,
                familyId = familyId,
                actor = actor,
                checkedBy = checkedBy,
                now = Instant.now(),
            ) to false
        }
        if (createdNew) {
            notifyReminderDataChanged()
        }
        return resolved
    }

    private suspend fun insertEvidenceCardLocked(
        card: EvidenceCardSeed,
        familyId: String,
        actor: String,
        checkedBy: String,
        now: Instant,
    ): Item {
        val product = Product(
            familyId = familyId,
            clientModifiedAt = now,
            serverSeq = null,
            updatedBy = actor,
            brand = card.brand,
            name = card.name,
            spec = card.spec,
            evidenceCardId = card.id,
            brandIcon = card.brandIcon,
        )
        val item = Item(
            familyId = familyId,
            clientModifiedAt = now,
            serverSeq = null,
            updatedBy = actor,
            name = card.displayName,
            category = card.category,
            purchaseUnit = card.category.defaultPurchaseUnit(),
            basis = card.category.defaultBasis(),
            preferredProductId = product.id,
        )
        val productEntity = product.toEntity()
        val itemEntity = item.toEntity()
        db.productDao().upsert(productEntity)
        enqueueProductLocked(productEntity)
        db.itemDao().upsert(itemEntity)
        enqueueItemLocked(itemEntity)

        val entryByType = card.evidence.associateBy { it.type }
        for (type in evidenceTypesFor(card.category)) {
            val entry = entryByType[type]
            val isVerified = entry != null &&
                entry.status == EvidenceStatus.VERIFIED &&
                runCatching {
                    validateVerifiedSeed(entry.number, entry.excerpt, entry.sourceLink, entry.checkedOn)
                }.isSuccess
            val checkedOnDate = if (isVerified) {
                entry?.checkedOn?.let { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }
            } else null
            val ev = Evidence(
                familyId = familyId,
                clientModifiedAt = now,
                serverSeq = null,
                updatedBy = actor,
                productId = product.id,
                type = type,
                status = if (isVerified) EvidenceStatus.VERIFIED else EvidenceStatus.UNKNOWN,
                source = EvidenceSource.PRESET,
                number = entry?.number,
                excerpt = if (isVerified) entry?.excerpt else null,
                sourceLink = if (isVerified) entry?.sourceLink else null,
                officialOpenedAt = if (isVerified) checkedOnDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant() else null,
                checkedBy = if (isVerified) checkedBy else null,
                checkedOn = checkedOnDate,
                notes = entry?.notes,
            )
            val evEntity = ev.toEntity()
            db.evidenceDao().upsert(evEntity)
            enqueueEvidenceLocked(evEntity)
        }
        return item
    }

    suspend fun getItem(itemId: String): Item? =
        db.itemDao().getByIdAndFamily(itemId, currentFamilyId())?.takeIf { !it.deleted }?.toCore()

    suspend fun createItem(
        name: String,
        category: Category,
        purchaseUnit: String,
        basis: CompareBasis,
        manualGood: BigDecimal?,
        manualUsual: BigDecimal?,
        updatedBy: String? = null,
    ): Item {
        val now = Instant.now()
        val familyId = currentFamilyId()
        val actor = resolveUpdatedBy(updatedBy)
        val product = Product(
            familyId = familyId,
            clientModifiedAt = now,
            serverSeq = null,
            updatedBy = actor,
            brand = "",
            name = name.trim(),
            spec = Spec(),
        )
        val item = Item(
            familyId = familyId,
            clientModifiedAt = now,
            serverSeq = null,
            updatedBy = actor,
            name = name.trim(),
            category = category,
            purchaseUnit = purchaseUnit.trim(),
            basis = basis,
            preferredProductId = product.id,
            manualGood = manualGood,
            manualUsual = manualUsual,
        )
        val productEntity = product.toEntity()
        val itemEntity = item.toEntity()
        db.withTransaction {
            db.productDao().upsert(productEntity)
            enqueueProductLocked(productEntity)
            db.itemDao().upsert(itemEntity)
            enqueueItemLocked(itemEntity)
        }
        notifyReminderDataChanged()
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
        updatedBy: String? = null,
    ): Item? {
        val familyId = currentFamilyId()
        val existing = db.itemDao().getByIdAndFamily(itemId, familyId)?.toCore() ?: return null
        val actor = resolveUpdatedBy(updatedBy)
        val now = nextModifiedInstant(existing.clientModifiedAt)
        val updated = existing.copy(
            familyId = familyId,
            clientModifiedAt = now,
            updatedBy = actor,
            name = name.trim(),
            category = category,
            purchaseUnit = purchaseUnit.trim(),
            basis = basis,
            manualGood = manualGood,
            manualUsual = manualUsual,
        )
        val updatedEntity = updated.toEntity()
        db.withTransaction {
            db.itemDao().upsert(updatedEntity)
            enqueueItemLocked(updatedEntity)
            val preferredId = updated.preferredProductId
            if (preferredId != null) {
                val product = db.productDao().getByIdAndFamily(preferredId, familyId)?.toCore()
                if (product != null && product.name == existing.name) {
                    val updatedProductEntity = product.copy(
                        familyId = familyId,
                        name = updated.name,
                        clientModifiedAt = nextModifiedInstant(product.clientModifiedAt),
                        updatedBy = actor,
                    ).toEntity()
                    db.productDao().upsert(updatedProductEntity)
                    enqueueProductLocked(updatedProductEntity)
                }
            }
        }
        notifyReminderDataChanged()
        return updated
    }

    suspend fun updateManualRestock(
        itemId: String,
        manualRestock: LocalDate?,
        updatedBy: String? = null,
    ): Item? {
        val familyId = currentFamilyId()
        val existing = db.itemDao().getByIdAndFamily(itemId, familyId)?.takeIf { !it.deleted }?.toCore()
            ?: return null
        val actor = resolveUpdatedBy(updatedBy)
        val updated = existing.copy(
            familyId = familyId,
            clientModifiedAt = nextModifiedInstant(existing.clientModifiedAt),
            updatedBy = actor,
            manualRestock = manualRestock,
        )
        val entity = updated.toEntity()
        db.withTransaction {
            db.itemDao().upsert(entity)
            enqueueItemLocked(entity)
        }
        notifyReminderDataChanged()
        return updated
    }

    /**
     * 将备用商品设为首选：互换 Item 的 preferredProductId 与 alternateProductId，
     * 仅作为一次 Item 修改进入同步队列；草稿按 (itemId, productId) 绑定，跟着原商品走。
     */
    suspend fun swapPreferredAndAlternate(itemId: String, updatedBy: String? = null): Item? {
        val familyId = currentFamilyId()
        val existing = db.itemDao().getByIdAndFamily(itemId, familyId)?.takeIf { !it.deleted }?.toCore()
            ?: return null
        val alternateId = existing.alternateProductId ?: return null
        val actor = resolveUpdatedBy(updatedBy)
        val now = nextModifiedInstant(existing.clientModifiedAt)
        val updated = existing.copy(
            familyId = familyId,
            clientModifiedAt = now,
            updatedBy = actor,
            preferredProductId = alternateId,
            alternateProductId = existing.preferredProductId,
        )
        val entity = updated.toEntity()
        db.withTransaction {
            db.itemDao().upsert(entity)
            enqueueItemLocked(entity)
        }
        return updated
    }

    suspend fun deleteItem(itemId: String, updatedBy: String? = null) {
        val familyId = currentFamilyId()
        val existing = db.itemDao().getByIdAndFamily(itemId, familyId)?.toCore() ?: return
        val actor = resolveUpdatedBy(updatedBy)
        val deletedEntity = existing.copy(
            familyId = familyId,
            deleted = true,
            clientModifiedAt = nextModifiedInstant(existing.clientModifiedAt),
            updatedBy = actor,
        ).toEntity()
        db.withTransaction {
            db.localQuoteDraftDao().deleteByItem(itemId)
            db.itemDao().upsert(deletedEntity)
            enqueueItemLocked(deletedEntity)
        }
        notifyReminderDataChanged()
    }

    suspend fun ensureProductForSlot(itemId: String, useAlternate: Boolean): Product? {
        val familyId = currentFamilyId()
        val item = db.itemDao().getByIdAndFamily(itemId, familyId)?.toCore() ?: return null
        val existingId = if (useAlternate) item.alternateProductId else item.preferredProductId
        if (existingId != null) {
            db.productDao().getByIdAndFamily(existingId, familyId)?.toCore()?.let { return it }
        }
        val now = nextModifiedInstant(item.clientModifiedAt)
        val actor = resolveUpdatedBy(null)
        val product = Product(
            familyId = familyId,
            clientModifiedAt = now,
            serverSeq = null,
            updatedBy = actor,
            brand = "",
            name = if (useAlternate) "${item.name}（备用）" else item.name,
            spec = Spec(),
        )
        val updatedItem = if (useAlternate) {
            item.copy(familyId = familyId, alternateProductId = product.id, clientModifiedAt = now, updatedBy = actor)
        } else {
            item.copy(familyId = familyId, preferredProductId = product.id, clientModifiedAt = now, updatedBy = actor)
        }
        val productEntity = product.toEntity()
        val itemEntity = updatedItem.toEntity()
        db.withTransaction {
            db.productDao().upsert(productEntity)
            enqueueProductLocked(productEntity)
            db.itemDao().upsert(itemEntity)
            enqueueItemLocked(itemEntity)
        }
        return product
    }

    suspend fun getLatestQuote(itemId: String, productId: String): Quote? =
        db.quoteDao().getLatestByItemAndProductAndFamily(itemId, productId, currentFamilyId())?.toCore()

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
        updatedBy: String? = null,
    ): Quote {
        val familyId = currentFamilyId()
        val actor = resolveUpdatedBy(updatedBy)
        val existing = existingQuoteId?.let { db.quoteDao().getById(it)?.takeIf { q -> q.familyId == familyId }?.toCore() }
        val now = if (existing != null) nextModifiedInstant(existing.clientModifiedAt) else Instant.now()
        val quote = if (existing != null) {
            existing.copy(
                familyId = familyId,
                clientModifiedAt = now,
                updatedBy = actor,
                priceFen = priceFen.coerceAtLeast(0L),
                spec = spec,
                store = store?.takeIf { it.isNotBlank() } ?: existing.store,
                link = link?.takeIf { it.isNotBlank() } ?: existing.link,
            )
        } else {
            Quote(
                familyId = familyId,
                clientModifiedAt = now,
                serverSeq = null,
                updatedBy = actor,
                itemId = itemId,
                productId = productId,
                priceFen = priceFen.coerceAtLeast(0L),
                spec = spec,
                store = store?.takeIf { it.isNotBlank() },
                link = link?.takeIf { it.isNotBlank() },
                quotedAt = now,
                recordedBy = actor,
            )
        }
        val quoteEntity = quote.toEntity()

        db.withTransaction {
            db.quoteDao().upsert(quoteEntity)
            enqueueQuoteLocked(quoteEntity)
            if (screenshotPath != null) {
                db.localQuoteMediaDao().upsert(LocalQuoteMediaEntity(quote.id, screenshotPath))
            }
            if (croppedProductImagePath != null) {
                attachProductPhotoIfAbsentLocked(
                    productId = productId,
                    familyId = familyId,
                    photoPath = croppedProductImagePath,
                    actor = actor,
                )
            }
        }
        return quote
    }

    suspend fun saveEvidence(evidence: Evidence): Evidence {
        enforceEvidenceInvariants(evidence)
        val familyId = currentFamilyId()
        val actor = resolveUpdatedBy(evidence.updatedBy.takeIf { it.isNotBlank() })
        val existing = db.evidenceDao().getById(evidence.id)?.toCore()
        val now = if (existing != null) {
            maxOf(evidence.clientModifiedAt, existing.clientModifiedAt.plusMillis(1))
        } else {
            evidence.clientModifiedAt
        }
        val finalEvidence = evidence.copy(
            familyId = familyId,
            clientModifiedAt = now,
            updatedBy = actor,
        )
        val entity = finalEvidence.toEntity()
        db.withTransaction {
            db.evidenceDao().upsert(entity)
            enqueueEvidenceLocked(entity)
        }
        return finalEvidence
    }

    suspend fun recordPackagingScan(
        itemId: String,
        useAlternate: Boolean,
        packagingPath: String,
        thumbnailPath: String?,
        recognized: List<EvidenceNumber>,
        updatedBy: String? = null,
    ): PackagingScanResult {
        val familyId = currentFamilyId()
        val actor = resolveUpdatedBy(updatedBy)
        val item = db.itemDao().getByIdAndFamily(itemId, familyId)?.takeIf { !it.deleted }?.toCore()
            ?: return PackagingScanResult(emptyList(), recognized.size)
        val product = ensureProductForSlot(itemId, useAlternate)
            ?: return PackagingScanResult(emptyList(), recognized.size)
        val requiredTypes = evidenceTypesFor(item.category)
        val firstMatchByType = linkedMapOf<String, EvidenceNumber>()
        for (hit in recognized) {
            if (hit.type in requiredTypes && hit.type !in firstMatchByType) {
                firstMatchByType[hit.type] = hit
            }
        }
        val matchedTypes = mutableListOf<String>()

        db.withTransaction {
            val existingMedia = db.localProductMediaDao().getByProductId(product.id)
            val updatedPackagingPaths = encodeLocalPaths(
                decodeLocalPaths(existingMedia?.packagingPaths) + packagingPath
            )
            val prodEntity = db.productDao().getByIdAndFamily(product.id, familyId)
            val hasMainVisual = !existingMedia?.photoPath.isNullOrBlank() ||
                !prodEntity?.image.isNullOrBlank() ||
                !prodEntity?.brandIcon.isNullOrBlank()
            if (!hasMainVisual && !thumbnailPath.isNullOrBlank() && prodEntity != null) {
                val nextTs = nextModifiedInstant(Instant.ofEpochMilli(prodEntity.clientModifiedAt))
                val updatedProd = prodEntity.copy(
                    image = productMediaRef(product.id),
                    clientModifiedAt = nextTs.toEpochMilli(),
                    updatedBy = actor,
                )
                db.productDao().upsert(updatedProd)
                enqueueProductLocked(updatedProd)
                db.localProductMediaDao().upsert(
                    LocalProductMediaEntity(
                        productId = product.id,
                        photoPath = thumbnailPath,
                        pendingUpload = true,
                        remoteVersion = updatedProd.clientModifiedAt,
                        packagingPaths = updatedPackagingPaths,
                    )
                )
            } else {
                db.localProductMediaDao().upsert(
                    LocalProductMediaEntity(
                        productId = product.id,
                        photoPath = existingMedia?.photoPath,
                        pendingUpload = existingMedia?.pendingUpload == true,
                        remoteVersion = existingMedia?.remoteVersion,
                        packagingPaths = updatedPackagingPaths,
                    )
                )
            }

            val checklist = ensureEvidenceChecklistLocked(product.id, item.category, familyId, actor)
                .associateBy { it.type }
            for ((type, hit) in firstMatchByType) {
                val existing = checklist[type] ?: continue
                matchedTypes.add(type)
                if (existing.status == EvidenceStatus.VERIFIED && existing.number == hit.number) {
                    continue
                }
                val updated = existing.copy(
                    familyId = familyId,
                    clientModifiedAt = nextModifiedInstant(existing.clientModifiedAt),
                    updatedBy = actor,
                    source = EvidenceSource.PACKAGING,
                    status = EvidenceStatus.PENDING,
                    number = hit.number,
                    excerpt = null,
                    sourceLink = null,
                    officialOpenedAt = null,
                    checkedBy = null,
                    checkedOn = null,
                    notes = null,
                )
                val entity = updated.toEntity()
                db.evidenceDao().upsert(entity)
                enqueueEvidenceLocked(entity)
                db.localEvidenceOpenDao().deleteByProductAndType(product.id, type)
            }
        }
        return PackagingScanResult(matchedTypes = matchedTypes, totalRecognized = recognized.size)
    }

    suspend fun recordOfficialPageOpened(
        itemId: String,
        useAlternate: Boolean,
        type: String,
        openedUrl: String,
        openedAt: Instant = Instant.now(),
        updatedBy: String? = null,
    ): Evidence? {
        val familyId = currentFamilyId()
        val openerUserId = currentUserId()
        val actor = resolveUpdatedBy(updatedBy)
        val item = db.itemDao().getByIdAndFamily(itemId, familyId)?.takeIf { !it.deleted }?.toCore()
            ?: return null
        val product = ensureProductForSlot(itemId, useAlternate) ?: return null
        val cleanUrl = openedUrl.trim()

        return db.withTransaction {
            val checklist = ensureEvidenceChecklistLocked(product.id, item.category, familyId, actor)
            val existing = checklist.firstOrNull { it.type == type } ?: return@withTransaction null
            val resolvedUrl = cleanUrl.takeIf { it.isNotEmpty() } ?: existing.sourceLink.orEmpty()
            val updated = existing.copy(
                familyId = familyId,
                clientModifiedAt = nextModifiedInstant(existing.clientModifiedAt),
                updatedBy = actor,
                officialOpenedAt = openedAt,
                sourceLink = resolvedUrl.takeIf { it.isNotEmpty() } ?: existing.sourceLink,
            )
            val entity = updated.toEntity()
            db.evidenceDao().upsert(entity)
            enqueueEvidenceLocked(entity)
            db.localEvidenceOpenDao().upsert(
                LocalEvidenceOpenEntity(
                    productId = product.id,
                    evidenceType = type,
                    openerUserId = openerUserId,
                    evidenceId = existing.id,
                    openedAt = openedAt.toEpochMilli(),
                    openedUrl = resolvedUrl,
                    openedNumber = existing.number?.trim()?.takeIf { it.isNotEmpty() },
                )
            )
            updated
        }
    }

    suspend fun markEvidenceVerified(
        itemId: String,
        useAlternate: Boolean,
        type: String,
        excerpt: String,
        checkedBy: String? = null,
        checkedOn: LocalDate = todayProvider(),
    ): Evidence {
        val familyId = currentFamilyId()
        val openerUserId = currentUserId()
        val actor = resolveUpdatedBy(checkedBy)
        val item = db.itemDao().getByIdAndFamily(itemId, familyId)?.takeIf { !it.deleted }?.toCore()
            ?: throw IllegalArgumentException("清单项不存在")
        val product = ensureProductForSlot(itemId, useAlternate)
            ?: throw IllegalArgumentException("商品不存在")

        return db.withTransaction {
            val checklist = ensureEvidenceChecklistLocked(product.id, item.category, familyId, actor)
            val existing = checklist.firstOrNull { it.type == type }
                ?: throw IllegalArgumentException("证据项不存在")
            val currentNumber = existing.number?.trim()?.takeIf { it.isNotEmpty() }
            val localOpen = db.localEvidenceOpenDao().get(product.id, type, openerUserId)
                ?.takeIf { it.openedNumber == currentNumber }
                ?: throw IllegalArgumentException("请先打开官方查询页")
            val verified = existing.copy(
                officialOpenedAt = Instant.ofEpochMilli(localOpen.openedAt),
            ).markVerified(
                checkedBy = actor,
                excerpt = excerpt,
                sourceLink = localOpen.openedUrl,
                checkedOn = checkedOn,
            ).copy(
                familyId = familyId,
                clientModifiedAt = nextModifiedInstant(existing.clientModifiedAt),
                updatedBy = actor,
            )
            val entity = verified.toEntity()
            db.evidenceDao().upsert(entity)
            enqueueEvidenceLocked(entity)
            db.localEvidenceOpenDao().deleteForOpener(product.id, type, openerUserId)
            verified
        }
    }

    suspend fun markEvidenceMismatch(
        itemId: String,
        useAlternate: Boolean,
        type: String,
        updatedBy: String? = null,
    ): Evidence {
        val familyId = currentFamilyId()
        val openerUserId = currentUserId()
        val actor = resolveUpdatedBy(updatedBy)
        val item = db.itemDao().getByIdAndFamily(itemId, familyId)?.takeIf { !it.deleted }?.toCore()
            ?: throw IllegalArgumentException("清单项不存在")
        val product = ensureProductForSlot(itemId, useAlternate)
            ?: throw IllegalArgumentException("商品不存在")

        return db.withTransaction {
            val checklist = ensureEvidenceChecklistLocked(product.id, item.category, familyId, actor)
            val existing = checklist.firstOrNull { it.type == type }
                ?: throw IllegalArgumentException("证据项不存在")
            val currentNumber = existing.number?.trim()?.takeIf { it.isNotEmpty() }
            val localOpen = db.localEvidenceOpenDao().get(product.id, type, openerUserId)
                ?.takeIf { it.openedNumber == currentNumber }
                ?: throw IllegalArgumentException("请先打开官方查询页")
            val mismatched = existing.copy(
                officialOpenedAt = Instant.ofEpochMilli(localOpen.openedAt),
            ).markMismatch().copy(
                familyId = familyId,
                clientModifiedAt = nextModifiedInstant(existing.clientModifiedAt),
                updatedBy = actor,
            )
            val entity = mismatched.toEntity()
            db.evidenceDao().upsert(entity)
            enqueueEvidenceLocked(entity)
            db.localEvidenceOpenDao().deleteForOpener(product.id, type, openerUserId)
            mismatched
        }
    }

    suspend fun updateEvidenceNumber(
        itemId: String,
        useAlternate: Boolean,
        type: String,
        newNumber: String?,
        updatedBy: String? = null,
    ): Evidence {
        val familyId = currentFamilyId()
        val actor = resolveUpdatedBy(updatedBy)
        val item = db.itemDao().getByIdAndFamily(itemId, familyId)?.takeIf { !it.deleted }?.toCore()
            ?: throw IllegalArgumentException("清单项不存在")
        val product = ensureProductForSlot(itemId, useAlternate)
            ?: throw IllegalArgumentException("商品不存在")
        val cleaned = newNumber?.trim()?.takeIf { it.isNotEmpty() }

        return db.withTransaction {
            val checklist = ensureEvidenceChecklistLocked(product.id, item.category, familyId, actor)
            val existing = checklist.firstOrNull { it.type == type }
                ?: throw IllegalArgumentException("证据项不存在")
            if (existing.number?.trim()?.takeIf { it.isNotEmpty() } == cleaned) {
                return@withTransaction existing
            }
            val nextSource = if (existing.number.isNullOrBlank() && cleaned != null) {
                EvidenceSource.PACKAGING
            } else {
                existing.source
            }
            val updated = existing.changeNumber(cleaned).copy(
                familyId = familyId,
                clientModifiedAt = nextModifiedInstant(existing.clientModifiedAt),
                updatedBy = actor,
                source = nextSource,
            )
            val entity = updated.toEntity()
            db.evidenceDao().upsert(entity)
            enqueueEvidenceLocked(entity)
            db.localEvidenceOpenDao().deleteByProductAndType(product.id, type)
            updated
        }
    }

    suspend fun applyAiLookupResults(
        itemId: String,
        useAlternate: Boolean,
        items: List<EvidenceLookupItemDto>,
        updatedBy: String? = null,
    ): Int {
        val familyId = currentFamilyId()
        val actor = resolveUpdatedBy(updatedBy)
        val item = db.itemDao().getByIdAndFamily(itemId, familyId)?.takeIf { !it.deleted }?.toCore()
            ?: return 0
        val product = ensureProductForSlot(itemId, useAlternate) ?: return 0
        val incomingByType = items.associateBy { it.type }
        var updatedCount = 0

        db.withTransaction {
            val checklist = ensureEvidenceChecklistLocked(product.id, item.category, familyId, actor)
            for (existing in checklist) {
                // AI 补查绝不覆盖已有待核或已核条目（包装/人工结果不受影响）
                if (existing.status != EvidenceStatus.UNKNOWN) continue
                val clue = incomingByType[existing.type] ?: continue
                val updated = runCatching {
                    existing.applyAiClue(
                        number = clue.number,
                        excerpt = clue.excerpt,
                        sourceLink = clue.sourceLink,
                    )
                }.getOrNull() ?: continue

                val entity = updated.copy(
                    familyId = familyId,
                    clientModifiedAt = nextModifiedInstant(existing.clientModifiedAt),
                    updatedBy = actor,
                ).toEntity()
                db.evidenceDao().upsert(entity)
                enqueueEvidenceLocked(entity)
                db.localEvidenceOpenDao().deleteByProductAndType(product.id, existing.type)
                updatedCount++
            }
        }
        return updatedCount
    }

    suspend fun createItemFromVerification(
        name: String,
        brand: String,
        category: Category,
        spec: Spec,
        evidenceDrafts: List<Evidence>,
        packagingPaths: List<String>,
        thumbnailPath: String?,
        localOpens: Map<String, LocalEvidenceOpen> = emptyMap(),
        updatedBy: String? = null,
    ): Item {
        val familyId = currentFamilyId()
        val openerUserId = currentUserId()
        val actor = resolveUpdatedBy(updatedBy)
        val now = Instant.now()
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "请填写商品名" }

        val product = Product(
            familyId = familyId,
            clientModifiedAt = now,
            serverSeq = null,
            updatedBy = actor,
            brand = brand.trim(),
            name = cleanName,
            spec = spec,
            image = null,
        )
        val finalProduct = if (!thumbnailPath.isNullOrBlank()) {
            product.copy(image = productMediaRef(product.id))
        } else {
            product
        }
        val item = Item(
            familyId = familyId,
            clientModifiedAt = now,
            serverSeq = null,
            updatedBy = actor,
            name = cleanName,
            category = category,
            purchaseUnit = category.defaultPurchaseUnit(),
            basis = category.defaultBasis(),
            preferredProductId = finalProduct.id,
        )
        val byType = evidenceDrafts.associateBy { it.type }
        val normalizedEvidence = evidenceTypesFor(category).map { type ->
            val draft = byType[type]
            val candidate = if (draft != null) {
                draft.copy(
                    familyId = familyId,
                    clientModifiedAt = now,
                    serverSeq = null,
                    updatedBy = actor,
                    productId = finalProduct.id,
                )
            } else {
                Evidence(
                    familyId = familyId,
                    clientModifiedAt = now,
                    serverSeq = null,
                    updatedBy = actor,
                    productId = finalProduct.id,
                    type = type,
                    status = EvidenceStatus.UNKNOWN,
                    source = EvidenceSource.PACKAGING,
                )
            }
            enforceEvidenceInvariants(candidate)
            candidate
        }

        val productEntity = finalProduct.toEntity()
        val itemEntity = item.toEntity()
        db.withTransaction {
            db.productDao().upsert(productEntity)
            enqueueProductLocked(productEntity)
            db.itemDao().upsert(itemEntity)
            enqueueItemLocked(itemEntity)
            for (ev in normalizedEvidence) {
                val evEntity = ev.toEntity()
                db.evidenceDao().upsert(evEntity)
                enqueueEvidenceLocked(evEntity)
                if (ev.status != EvidenceStatus.VERIFIED) {
                    val localOpen = localOpens[ev.type]
                    if (localOpen != null && localOpen.openedNumber == ev.number?.trim()?.takeIf { it.isNotEmpty() }) {
                        db.localEvidenceOpenDao().upsert(
                            LocalEvidenceOpenEntity(
                                productId = finalProduct.id,
                                evidenceType = ev.type,
                                openerUserId = openerUserId,
                                evidenceId = ev.id,
                                openedAt = localOpen.openedAt.toEpochMilli(),
                                openedUrl = localOpen.openedUrl,
                                openedNumber = localOpen.openedNumber,
                            )
                        )
                    }
                }
            }
            if (!thumbnailPath.isNullOrBlank() || packagingPaths.isNotEmpty()) {
                db.localProductMediaDao().upsert(
                    LocalProductMediaEntity(
                        productId = finalProduct.id,
                        photoPath = thumbnailPath,
                        pendingUpload = !thumbnailPath.isNullOrBlank(),
                        remoteVersion = productEntity.clientModifiedAt,
                        packagingPaths = encodeLocalPaths(packagingPaths),
                    )
                )
            }
        }
        notifyReminderDataChanged()
        return item
    }

    private fun enforceEvidenceInvariants(evidence: Evidence) {
        evidence.validateVerified()
    }

    private suspend fun ensureEvidenceChecklistLocked(
        productId: String,
        category: Category,
        familyId: String,
        actor: String,
    ): List<Evidence> {
        val existing = db.evidenceDao().getActiveByProductAndFamily(productId, familyId).map { it.toCore() }
        val byType = existing.associateBy { it.type }.toMutableMap()
        val now = Instant.now()
        val ordered = mutableListOf<Evidence>()
        for (type in evidenceTypesFor(category)) {
            val found = byType.remove(type)
            if (found != null) {
                ordered.add(found)
            } else {
                val created = Evidence(
                    familyId = familyId,
                    clientModifiedAt = now,
                    serverSeq = null,
                    updatedBy = actor,
                    productId = productId,
                    type = type,
                    status = EvidenceStatus.UNKNOWN,
                    source = EvidenceSource.PACKAGING,
                )
                val entity = created.toEntity()
                db.evidenceDao().upsert(entity)
                enqueueEvidenceLocked(entity)
                ordered.add(created)
            }
        }
        ordered.addAll(byType.values)
        return ordered
    }

    private suspend fun attachProductPhotoIfAbsentLocked(
        productId: String,
        familyId: String,
        photoPath: String,
        actor: String,
    ) {
        val product = db.productDao().getByIdAndFamily(productId, familyId)?.toCore() ?: return
        val existingMedia = db.localProductMediaDao().getByProductId(productId)
        val alreadyHasPhoto = !existingMedia?.photoPath.isNullOrBlank() || !product.image.isNullOrBlank()
        if (alreadyHasPhoto) return

        val updatedProductEntity = product.copy(
            familyId = familyId,
            image = productMediaRef(productId),
            clientModifiedAt = nextModifiedInstant(product.clientModifiedAt),
            updatedBy = actor,
        ).toEntity()
        db.productDao().upsert(updatedProductEntity)
        enqueueProductLocked(updatedProductEntity)
        db.localProductMediaDao().upsert(
            LocalProductMediaEntity(
                productId = productId,
                photoPath = photoPath,
                pendingUpload = true,
                remoteVersion = updatedProductEntity.clientModifiedAt,
                packagingPaths = existingMedia?.packagingPaths.orEmpty(),
            )
        )
    }

    suspend fun savePurchase(purchase: Purchase): Purchase {
        val familyId = currentFamilyId()
        val actor = resolveUpdatedBy(purchase.updatedBy.takeIf { it.isNotBlank() })
        val existing = db.purchaseDao().getById(purchase.id)?.toCore()
        val now = if (existing != null) {
            maxOf(purchase.clientModifiedAt, existing.clientModifiedAt.plusMillis(1))
        } else {
            purchase.clientModifiedAt
        }
        val finalPurchase = purchase.copy(
            familyId = familyId,
            clientModifiedAt = now,
            updatedBy = actor,
            recordedBy = purchase.recordedBy.ifBlank { actor },
        )
        val entity = finalPurchase.toEntity()
        db.withTransaction {
            db.purchaseDao().upsert(entity)
            enqueuePurchaseLocked(entity)
        }
        notifyReminderDataChanged()
        return finalPurchase
    }

    suspend fun softDeletePurchase(purchaseId: String, updatedBy: String? = null): Purchase? {
        val familyId = currentFamilyId()
        val existing = db.purchaseDao().getById(purchaseId)
            ?.takeIf { it.familyId == familyId && !it.deleted }
            ?.toCore()
            ?: return null
        val actor = resolveUpdatedBy(updatedBy)
        val deleted = existing.copy(
            familyId = familyId,
            deleted = true,
            clientModifiedAt = nextModifiedInstant(existing.clientModifiedAt),
            updatedBy = actor,
        )
        val entity = deleted.toEntity()
        db.withTransaction {
            db.purchaseDao().upsert(entity)
            enqueuePurchaseLocked(entity)
        }
        notifyReminderDataChanged()
        return deleted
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
        val item = db.itemDao().getByIdAndFamily(itemId, currentFamilyId())?.toCore() ?: return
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
        updatedBy: String? = null,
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
            updatedBy = resolveUpdatedBy(updatedBy),
        )
    }

    suspend fun promoteDraft(
        itemId: String,
        productId: String,
        priceFen: Long,
        spec: Spec,
        store: String?,
        link: String?,
        updatedBy: String? = null,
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
            updatedBy = resolveUpdatedBy(updatedBy),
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
        val familyId = currentFamilyId()
        val existingQuote = db.quoteDao().getLatestByItemAndProductAndFamily(itemId, productId, familyId)?.toCore()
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
            familyId = familyId,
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
        val quoteEntity = quote.toEntity()
        db.withTransaction {
            db.quoteDao().upsert(quoteEntity)
            enqueueQuoteLocked(quoteEntity)
            if (screenshotPath != null) {
                db.localQuoteMediaDao().upsert(LocalQuoteMediaEntity(quote.id, screenshotPath))
            }
            if (thumbnailPath != null) {
                attachProductPhotoIfAbsentLocked(
                    productId = productId,
                    familyId = familyId,
                    photoPath = thumbnailPath,
                    actor = updatedBy,
                )
            }
            db.localQuoteDraftDao().deleteByItemAndProduct(itemId, productId)
        }
        return quote
    }

    // ---- 商品图同步辅助 ----

    suspend fun getPendingProductMediaUploads(): List<LocalProductMediaEntity> =
        db.localProductMediaDao().getPendingUploads()

    suspend fun markProductMediaUploaded(productId: String, photoPath: String): Boolean {
        val actor = resolveUpdatedBy(null)
        return db.withTransaction {
            val product = db.productDao().getById(productId)
            val expectedRef = productMediaRef(productId)
            if (product != null && !product.deleted && product.image != expectedRef) {
                val nextTs = nextModifiedInstant(Instant.ofEpochMilli(product.clientModifiedAt)).toEpochMilli()
                val updatedProduct = product.copy(
                    image = expectedRef,
                    clientModifiedAt = nextTs,
                    updatedBy = actor,
                )
                db.productDao().upsert(updatedProduct)
                enqueueProductLocked(updatedProduct)
                db.localProductMediaDao().markUploaded(productId, photoPath, remoteVersion = nextTs)
                true
            } else {
                db.localProductMediaDao().markUploaded(productId, photoPath, remoteVersion = null)
                false
            }
        }
    }

    suspend fun clearProductMediaPendingUpload(productId: String, photoPath: String) {
        db.localProductMediaDao().markUploaded(productId, photoPath, remoteVersion = null)
    }

    suspend fun getProductsNeedingMediaDownload(fileExists: (String?) -> Boolean): List<ProductEntity> {
        val familyId = currentFamilyId()
        val products = db.productDao().getActiveByFamily(familyId)
        val mediaByProduct = db.localProductMediaDao().getAll().associateBy { it.productId }
        return products.filter { prod ->
            if (!isProductMediaRef(prod.image)) return@filter false
            val local = mediaByProduct[prod.id]
            when {
                local == null -> true
                local.pendingUpload -> false
                !fileExists(local.photoPath) -> true
                local.remoteVersion != null && local.remoteVersion < prod.clientModifiedAt -> true
                else -> false
            }
        }
    }

    suspend fun saveDownloadedProductMedia(
        productId: String,
        photoPath: String,
        remoteVersion: Long,
    ) {
        db.withTransaction {
            val existing = db.localProductMediaDao().getByProductId(productId)
            if (existing != null && existing.pendingUpload) return@withTransaction
            db.localProductMediaDao().upsert(
                LocalProductMediaEntity(
                    productId = productId,
                    photoPath = photoPath,
                    pendingUpload = false,
                    remoteVersion = remoteVersion,
                    packagingPaths = existing?.packagingPaths.orEmpty(),
                )
            )
        }
    }

    // ---- 同步层专用事务操作 ----

    suspend fun getOutboxBatch(limit: Int): List<SyncOutboxEntity> =
        db.syncOutboxDao().getBatch(limit)

    suspend fun getAllOutbox(): List<SyncOutboxEntity> =
        db.syncOutboxDao().getAll()

    suspend fun getLastServerSeq(): Long =
        db.syncMetadataDao().get(META_LAST_SERVER_SEQ)?.toLongOrNull() ?: 0L

    suspend fun getSessionEpoch(): String? =
        db.syncMetadataDao().get(META_SESSION_EPOCH)

    suspend fun setSessionEpoch(epoch: String) {
        db.withTransaction {
            db.syncMetadataDao().put(SyncMetadataEntity(META_SESSION_EPOCH, epoch))
        }
    }

    suspend fun clearSessionEpoch() {
        db.withTransaction {
            db.syncMetadataDao().delete(META_SESSION_EPOCH)
        }
    }

    /**
     * 首次创建或加入家庭：把 familyId = local 的全部五张同步表数据归入该家庭并全部放进待推送队列。
     */
    suspend fun adoptLocalDataIntoFamily(familyId: String, nickname: String): Int {
        if (familyId.isBlank() || familyId == LOCAL_FAMILY_ID) return 0
        var count = 0
        db.withTransaction {
            val localProducts = db.productDao().getAllByFamilyId(LOCAL_FAMILY_ID)
            for (row in localProducts) {
                val adopted = row.copy(
                    familyId = familyId,
                    updatedBy = if (row.updatedBy.isBlank() || row.updatedBy == LOCAL_NICKNAME) nickname else row.updatedBy,
                )
                db.productDao().upsert(adopted)
                enqueueProductLocked(adopted)
                count++
            }

            val localItems = db.itemDao().getAllByFamilyId(LOCAL_FAMILY_ID)
            for (row in localItems) {
                val adopted = row.copy(
                    familyId = familyId,
                    updatedBy = if (row.updatedBy.isBlank() || row.updatedBy == LOCAL_NICKNAME) nickname else row.updatedBy,
                )
                db.itemDao().upsert(adopted)
                enqueueItemLocked(adopted)
                count++
            }

            val localQuotes = db.quoteDao().getAllByFamilyId(LOCAL_FAMILY_ID)
            for (row in localQuotes) {
                val adopted = row.copy(
                    familyId = familyId,
                    updatedBy = if (row.updatedBy.isBlank() || row.updatedBy == LOCAL_NICKNAME) nickname else row.updatedBy,
                    recordedBy = if (row.recordedBy.isBlank() || row.recordedBy == LOCAL_NICKNAME) nickname else row.recordedBy,
                )
                db.quoteDao().upsert(adopted)
                enqueueQuoteLocked(adopted)
                count++
            }

            val localEvidence = db.evidenceDao().getAllByFamilyId(LOCAL_FAMILY_ID)
            for (row in localEvidence) {
                val adopted = row.copy(
                    familyId = familyId,
                    updatedBy = if (row.updatedBy.isBlank() || row.updatedBy == LOCAL_NICKNAME) nickname else row.updatedBy,
                )
                db.evidenceDao().upsert(adopted)
                enqueueEvidenceLocked(adopted)
                count++
            }

            val localPurchases = db.purchaseDao().getAllByFamilyId(LOCAL_FAMILY_ID)
            for (row in localPurchases) {
                val adopted = row.copy(
                    familyId = familyId,
                    updatedBy = if (row.updatedBy.isBlank() || row.updatedBy == LOCAL_NICKNAME) nickname else row.updatedBy,
                    recordedBy = if (row.recordedBy.isBlank() || row.recordedBy == LOCAL_NICKNAME) nickname else row.recordedBy,
                )
                db.purchaseDao().upsert(adopted)
                enqueuePurchaseLocked(adopted)
                count++
            }
        }
        if (count > 0) {
            notifyReminderDataChanged()
        }
        return count
    }

    /**
     * 推送返回后，仅在会话代号一致时删除 clientModifiedAt 未在飞行途中被新编辑覆盖的待推送项；
     * 若有 applied=false（服务器已有更新版本），标记 hadConflict=true 触发立即拉取。
     */
    suspend fun markPushedBatch(
        batch: List<SyncOutboxEntity>,
        results: List<PushResultDto>,
        expectedSessionEpoch: String? = null,
    ): PushMarkResult {
        val resultMap = results.associateBy { it.table to it.id }
        return db.withTransaction {
            if (expectedSessionEpoch != null) {
                val currentEpoch = db.syncMetadataDao().get(META_SESSION_EPOCH)
                if (currentEpoch != expectedSessionEpoch) {
                    return@withTransaction PushMarkResult(applied = false, hadConflict = false)
                }
            }
            var hadConflict = false
            for (row in batch) {
                val result = resultMap[row.tableName to row.recordId] ?: continue
                db.syncOutboxDao().deleteIfVersionMatches(
                    tableName = row.tableName,
                    recordId = row.recordId,
                    clientModifiedAt = row.clientModifiedAt,
                )
                if (result.applied) {
                    when (row.tableName) {
                        SyncTables.ITEMS -> db.itemDao().updateServerSeqIfUnchanged(row.recordId, row.clientModifiedAt, result.serverSeq)
                        SyncTables.PRODUCTS -> db.productDao().updateServerSeqIfUnchanged(row.recordId, row.clientModifiedAt, result.serverSeq)
                        SyncTables.QUOTES -> db.quoteDao().updateServerSeqIfUnchanged(row.recordId, row.clientModifiedAt, result.serverSeq)
                        SyncTables.EVIDENCE -> db.evidenceDao().updateServerSeqIfUnchanged(row.recordId, row.clientModifiedAt, result.serverSeq)
                        SyncTables.PURCHASES -> db.purchaseDao().updateServerSeqIfUnchanged(row.recordId, row.clientModifiedAt, result.serverSeq)
                    }
                } else {
                    if (result.error == "invalid_evidence" && row.tableName == SyncTables.EVIDENCE) {
                        val localEv = db.evidenceDao().getById(row.recordId)
                        if (localEv != null && !localEv.deleted && !localEv.toCore().isVerifiedValid()) {
                            db.evidenceDao().upsert(
                                localEv.copy(
                                    status = EvidenceStatus.PENDING.name,
                                    notes = INCOMPLETE_EVIDENCE_NOTE,
                                )
                            )
                        }
                    }
                    hadConflict = true
                }
            }
            PushMarkResult(applied = true, hadConflict = hadConflict)
        }
    }

    /**
     * 同事务核对会话代号并合并一整页拉取数据、推进游标：
     * 会话代号不一致直接丢弃；本机待推送或本地已存在的较新 clientModifiedAt 不被旧数据覆盖。
     */
    suspend fun applyPulledPage(
        familyId: String,
        page: PullResponseDto,
        expectedSessionEpoch: String? = null,
    ): Boolean {
        var reminderTouched = false
        val applied = db.withTransaction {
            if (expectedSessionEpoch != null) {
                val currentEpoch = db.syncMetadataDao().get(META_SESSION_EPOCH)
                if (currentEpoch != expectedSessionEpoch) {
                    return@withTransaction false
                }
            }
            for (change in page.changes) {
                val pending = db.syncOutboxDao().get(change.table, change.id)
                if (pending != null && pending.clientModifiedAt > change.clientModifiedAt) {
                    continue
                }
                when (change.table) {
                    SyncTables.ITEMS -> {
                        val existing = db.itemDao().getById(change.id)
                        if (existing != null && existing.familyId == familyId && existing.clientModifiedAt > change.clientModifiedAt) {
                            continue
                        }
                        val decoded = SyncCodec.decodeItem(change, familyId, existing?.takeIf { it.familyId == familyId })
                        db.itemDao().upsert(decoded)
                        if (decoded.deleted) {
                            db.localQuoteDraftDao().deleteByItem(decoded.id)
                        }
                        reminderTouched = true
                    }
                    SyncTables.PRODUCTS -> {
                        val existing = db.productDao().getById(change.id)
                        if (existing != null && existing.familyId == familyId && existing.clientModifiedAt > change.clientModifiedAt) {
                            continue
                        }
                        db.productDao().upsert(SyncCodec.decodeProduct(change, familyId, existing?.takeIf { it.familyId == familyId }))
                    }
                    SyncTables.QUOTES -> {
                        val existing = db.quoteDao().getById(change.id)
                        if (existing != null && existing.familyId == familyId && existing.clientModifiedAt > change.clientModifiedAt) {
                            continue
                        }
                        db.quoteDao().upsert(SyncCodec.decodeQuote(change, familyId, existing?.takeIf { it.familyId == familyId }))
                    }
                    SyncTables.EVIDENCE -> {
                        val existing = db.evidenceDao().getById(change.id)
                        if (existing != null && existing.familyId == familyId && existing.clientModifiedAt > change.clientModifiedAt) {
                            continue
                        }
                        db.evidenceDao().upsert(SyncCodec.decodeEvidence(change, familyId, existing?.takeIf { it.familyId == familyId }))
                    }
                    SyncTables.PURCHASES -> {
                        val existing = db.purchaseDao().getById(change.id)
                        if (existing != null && existing.familyId == familyId && existing.clientModifiedAt > change.clientModifiedAt) {
                            continue
                        }
                        db.purchaseDao().upsert(SyncCodec.decodePurchase(change, familyId, existing?.takeIf { it.familyId == familyId }))
                        reminderTouched = true
                    }
                }
                if (pending != null) {
                    db.syncOutboxDao().deleteIfVersionMatches(
                        tableName = change.table,
                        recordId = change.id,
                        clientModifiedAt = pending.clientModifiedAt,
                    )
                }
            }
            val currentSeq = db.syncMetadataDao().get(META_LAST_SERVER_SEQ)?.toLongOrNull() ?: 0L
            val nextSeq = maxOf(currentSeq, page.nextSince)
            db.syncMetadataDao().put(SyncMetadataEntity(META_LAST_SERVER_SEQ, nextSeq.toString()))
            true
        }
        if (applied && reminderTouched) {
            notifyReminderDataChanged()
        }
        return applied
    }

    suspend fun clearAllDataForLogout() {
        val mediaPaths = mutableSetOf<String>()
        db.withTransaction {
            mediaPaths.addAll(db.localQuoteMediaDao().getAllScreenshotPaths())
            db.localQuoteDraftDao().getAll().forEach { draft ->
                draft.screenshotPath?.let(mediaPaths::add)
                draft.thumbnailPath?.let(mediaPaths::add)
            }
            mediaPaths.addAll(db.productDao().getAllImagePaths().filterNot(::isProductMediaRef))
            db.localProductMediaDao().getAll().forEach { media ->
                media.photoPath?.let(mediaPaths::add)
                mediaPaths.addAll(decodeLocalPaths(media.packagingPaths))
            }

            db.localEvidenceOpenDao().deleteAll()
            db.localProductMediaDao().deleteAll()
            db.localReminderDao().deleteAll()
            db.localQuoteDraftDao().deleteAll()
            db.localQuoteMediaDao().deleteAll()
            db.syncOutboxDao().deleteAll()
            db.syncMetadataDao().deleteAll()
            db.purchaseDao().deleteAll()
            db.evidenceDao().deleteAll()
            db.quoteDao().deleteAll()
            db.itemDao().deleteAll()
            db.productDao().deleteAll()
        }
        withContext(Dispatchers.IO) {
            runCatching { onClearLocalMedia?.invoke() }
            ImageStorage.clearMediaPaths(mediaPaths)
        }
    }

    private suspend fun enqueueItemLocked(entity: ItemEntity) {
        enqueueLocked(
            tableName = SyncTables.ITEMS,
            recordId = entity.id,
            clientModifiedAt = entity.clientModifiedAt,
            deleted = entity.deleted,
            payloadJson = SyncCodec.encodeItemData(entity),
        )
    }

    private suspend fun enqueueProductLocked(entity: ProductEntity) {
        enqueueLocked(
            tableName = SyncTables.PRODUCTS,
            recordId = entity.id,
            clientModifiedAt = entity.clientModifiedAt,
            deleted = entity.deleted,
            payloadJson = SyncCodec.encodeProductData(entity),
        )
    }

    private suspend fun enqueueQuoteLocked(entity: QuoteEntity) {
        enqueueLocked(
            tableName = SyncTables.QUOTES,
            recordId = entity.id,
            clientModifiedAt = entity.clientModifiedAt,
            deleted = entity.deleted,
            payloadJson = SyncCodec.encodeQuoteData(entity),
        )
    }

    private suspend fun enqueueEvidenceLocked(entity: EvidenceEntity) {
        enqueueLocked(
            tableName = SyncTables.EVIDENCE,
            recordId = entity.id,
            clientModifiedAt = entity.clientModifiedAt,
            deleted = entity.deleted,
            payloadJson = SyncCodec.encodeEvidenceData(entity),
        )
    }

    private suspend fun enqueuePurchaseLocked(entity: PurchaseEntity) {
        enqueueLocked(
            tableName = SyncTables.PURCHASES,
            recordId = entity.id,
            clientModifiedAt = entity.clientModifiedAt,
            deleted = entity.deleted,
            payloadJson = SyncCodec.encodePurchaseData(entity),
        )
    }

    private suspend fun enqueueLocked(
        tableName: String,
        recordId: String,
        clientModifiedAt: Long,
        deleted: Boolean,
        payloadJson: String,
    ) {
        val existingQueuedAt = db.syncOutboxDao().get(tableName, recordId)?.queuedAt
        db.syncOutboxDao().upsert(
            SyncOutboxEntity(
                tableName = tableName,
                recordId = recordId,
                clientModifiedAt = clientModifiedAt,
                deleted = deleted,
                payloadJson = payloadJson,
                queuedAt = existingQueuedAt ?: clientModifiedAt,
            )
        )
    }

    private suspend fun notifyReminderDataChanged() {
        runCatching { onReminderDataChanged?.invoke() }
    }

    private fun nextModifiedInstant(previous: Instant): Instant {
        val now = Instant.now()
        return if (!now.isAfter(previous)) previous.plusMillis(1) else now
    }
}
