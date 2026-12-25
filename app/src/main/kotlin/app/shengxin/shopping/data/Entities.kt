package app.shengxin.shopping.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Evidence
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.Item
import app.shengxin.core.Product
import app.shengxin.core.Purchase
import app.shengxin.core.Quote
import app.shengxin.core.Spec
import app.shengxin.core.SpecField
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

data class SpecEmbedded(
    val layers: Int? = null,
    val pulls: Int? = null,
    val packs: Int? = null,
    val packsPerUnit: Int? = null,
    val quantity: Int? = null,
    val lengthMm: Int? = null,
    val widthMm: Int? = null,
    val grams: Int? = null,
    val milliliters: Int? = null,
    val pieces: Int? = null,
) {
    fun toCore(): Spec = Spec(
        layers = layers,
        pulls = pulls,
        packs = packs,
        packsPerUnit = packsPerUnit,
        quantity = quantity,
        lengthMm = lengthMm,
        widthMm = widthMm,
        grams = grams,
        milliliters = milliliters,
        pieces = pieces,
    )

    companion object {
        fun from(spec: Spec): SpecEmbedded = SpecEmbedded(
            layers = spec.layers,
            pulls = spec.pulls,
            packs = spec.packs,
            packsPerUnit = spec.packsPerUnit,
            quantity = spec.quantity,
            lengthMm = spec.lengthMm,
            widthMm = spec.widthMm,
            grams = spec.grams,
            milliliters = spec.milliliters,
            pieces = spec.pieces,
        )
    }
}

@Entity(
    tableName = "items",
    indices = [Index("familyId"), Index("deleted")],
)
data class ItemEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val clientModifiedAt: Long,
    val serverSeq: Long?,
    val updatedBy: String,
    val deleted: Boolean,
    val name: String,
    val category: String,
    val purchaseUnit: String,
    val basis: String,
    val preferredProductId: String?,
    val alternateProductId: String?,
    val manualGood: String?,
    val manualUsual: String?,
    val manualRestock: String?,
)

@Entity(
    tableName = "products",
    indices = [Index("familyId"), Index("deleted")],
)
data class ProductEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val clientModifiedAt: Long,
    val serverSeq: Long?,
    val updatedBy: String,
    val deleted: Boolean,
    val brand: String,
    val name: String,
    @Embedded(prefix = "spec_") val spec: SpecEmbedded,
    val barcode: String?,
    val image: String?,
    val evidenceCardId: String?,
    val brandIcon: String?,
)

@Entity(
    tableName = "quotes",
    indices = [Index("itemId"), Index("productId"), Index("quotedAt")],
)
data class QuoteEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val clientModifiedAt: Long,
    val serverSeq: Long?,
    val updatedBy: String,
    val deleted: Boolean,
    val itemId: String,
    val productId: String,
    val priceFen: Long,
    @Embedded(prefix = "spec_") val spec: SpecEmbedded,
    val store: String?,
    val link: String?,
    val quotedAt: Long,
    val recordedBy: String,
)

@Entity(
    tableName = "evidence",
    indices = [Index("productId")],
)
data class EvidenceEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val clientModifiedAt: Long,
    val serverSeq: Long?,
    val updatedBy: String,
    val deleted: Boolean,
    val productId: String,
    val type: String,
    val status: String,
    val source: String,
    val number: String?,
    val excerpt: String?,
    val sourceLink: String?,
    val officialOpenedAt: Long?,
    val checkedBy: String?,
    val checkedOn: String?,
    val notes: String?,
)

@Entity(
    tableName = "purchases",
    indices = [Index("itemId"), Index("productId")],
)
data class PurchaseEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val clientModifiedAt: Long,
    val serverSeq: Long?,
    val updatedBy: String,
    val deleted: Boolean,
    val itemId: String,
    val productId: String,
    @Embedded(prefix = "spec_") val spec: SpecEmbedded,
    val priceFen: Long,
    val quantity: Int,
    val unitPrice: String,
    val date: String,
    val store: String?,
    val recordedBy: String,
)

// 本机私有表（不同步）：保存报价对应的本机截图原图路径
@Entity(tableName = "local_quote_media")
data class LocalQuoteMediaEntity(
    @PrimaryKey val quoteId: String,
    val screenshotPath: String?,
)

// 本机私有表（不同步）：保存分享进来或编辑中尚未确认的报价草稿，按清单项与商品（首选/备用）各存一份
@Entity(
    tableName = "local_quote_drafts",
    primaryKeys = ["itemId", "productId"],
)
data class LocalQuoteDraftEntity(
    val itemId: String,
    val productId: String,
    val priceFen: Long?,
    val priceSuspicious: Boolean,
    val priceSuspiciousReason: String?,
    @Embedded(prefix = "spec_") val spec: SpecEmbedded,
    val specSuspicious: String,
    val store: String?,
    val link: String?,
    val screenshotPath: String?,
    val thumbnailPath: String?,
    val createdAt: Long,
)

// 本机私有表（不同步）：待推送同步队列，按 (tableName, recordId) 去重，与业务表同事务写入
@Entity(
    tableName = "sync_outbox",
    primaryKeys = ["tableName", "recordId"],
    indices = [Index("queuedAt")],
)
data class SyncOutboxEntity(
    val tableName: String,
    val recordId: String,
    val clientModifiedAt: Long,
    val deleted: Boolean,
    val payloadJson: String,
    val queuedAt: Long,
)

// 本机私有表（不同步）：保存拉取游标等同步元数据，与拉取写入同事务更新
@Entity(tableName = "sync_metadata")
data class SyncMetadataEntity(
    @PrimaryKey val key: String,
    val value: String,
)

// 本机私有表（不同步）：保存各清单项的补货精确闹钟与推后状态，退出登录时清空，开机/升级后据此恢复
@Entity(
    tableName = "local_reminders",
    indices = [Index("familyId"), Index("triggerAtMs")],
)
data class LocalReminderEntity(
    @PrimaryKey val itemId: String,
    val familyId: String,
    val itemName: String,
    val restockDate: String,
    val triggerAtMs: Long,
    val snoozedUntilMs: Long? = null,
    val snoozedForRestockDate: String? = null,
    val debugOverrideAtMs: Long? = null,
    val firedAtMs: Long? = null,
    val updatedAtMs: Long,
)

// 本机私有表（不同步）：保存商品主图本机缓存路径、待上传状态和本机包装照片路径，避免同步本机绝对路径
@Entity(tableName = "local_product_media")
data class LocalProductMediaEntity(
    @PrimaryKey val productId: String,
    val photoPath: String?,
    val pendingUpload: Boolean = false,
    val remoteVersion: Long? = null,
    val packagingPaths: String = "",
)

// 本机私有表（不同步）：记录本机当前登录账号打开过哪些证据条目的官方查询页，不跨人解锁确认按钮
@Entity(
    tableName = "local_evidence_opens",
    primaryKeys = ["productId", "evidenceType", "openerUserId"],
    indices = [Index("productId")],
)
data class LocalEvidenceOpenEntity(
    val productId: String,
    val evidenceType: String,
    val openerUserId: String,
    val evidenceId: String,
    val openedAt: Long,
    val openedUrl: String,
    val openedNumber: String?,
)

data class LocalEvidenceOpen(
    val evidenceType: String,
    val openedAt: Instant,
    val openedUrl: String,
    val openedNumber: String?,
)

fun LocalEvidenceOpenEntity.toDomain(): LocalEvidenceOpen = LocalEvidenceOpen(
    evidenceType = evidenceType,
    openedAt = Instant.ofEpochMilli(openedAt),
    openedUrl = openedUrl,
    openedNumber = openedNumber,
)

const val PRODUCT_MEDIA_PREFIX = "media:"

fun productMediaRef(productId: String): String = "$PRODUCT_MEDIA_PREFIX$productId"

fun isProductMediaRef(image: String?): Boolean =
    !image.isNullOrBlank() && image.startsWith(PRODUCT_MEDIA_PREFIX)

fun encodeLocalPaths(paths: List<String>): String =
    paths.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")

fun decodeLocalPaths(raw: String?): List<String> =
    raw?.lineSequence()?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()?.toList().orEmpty()

data class QuoteDraft(
    val itemId: String,
    val productId: String,
    val priceFen: Long?,
    val priceSuspicious: Boolean,
    val priceSuspiciousReason: String?,
    val spec: Spec,
    val suspiciousSpecFields: Map<SpecField, String> = emptyMap(),
    val store: String?,
    val link: String?,
    val screenshotPath: String?,
    val thumbnailPath: String?,
    val createdAt: Instant,
) {
    val hasSuspiciousFields: Boolean
        get() = priceSuspicious || suspiciousSpecFields.isNotEmpty()
}

fun encodeSuspiciousSpecs(fields: Map<SpecField, String>): String =
    fields.entries
        .sortedBy { it.key.ordinal }
        .joinToString("\n") { (field, reason) ->
            val safeReason = reason.replace("\\", "\\\\").replace("\t", " ").replace("\n", " ").trim()
            "${field.name}\t$safeReason"
        }

fun decodeSuspiciousSpecs(raw: String?): Map<SpecField, String> {
    if (raw.isNullOrBlank()) return emptyMap()
    val result = linkedMapOf<SpecField, String>()
    for (line in raw.lineSequence()) {
        if (line.isBlank()) continue
        val sep = line.indexOf('\t')
        val keyName = if (sep >= 0) line.substring(0, sep) else line
        val reason = if (sep >= 0) line.substring(sep + 1).replace("\\\\", "\\") else ""
        val field = runCatching { SpecField.valueOf(keyName.trim()) }.getOrNull() ?: continue
        result[field] = reason.trim()
    }
    return result
}

fun LocalQuoteDraftEntity.toDomain(): QuoteDraft = QuoteDraft(
    itemId = itemId,
    productId = productId,
    priceFen = priceFen,
    priceSuspicious = priceSuspicious,
    priceSuspiciousReason = priceSuspiciousReason,
    spec = spec.toCore(),
    suspiciousSpecFields = decodeSuspiciousSpecs(specSuspicious),
    store = store,
    link = link,
    screenshotPath = screenshotPath,
    thumbnailPath = thumbnailPath,
    createdAt = Instant.ofEpochMilli(createdAt),
)

fun QuoteDraft.toEntity(): LocalQuoteDraftEntity = LocalQuoteDraftEntity(
    itemId = itemId,
    productId = productId,
    priceFen = priceFen,
    priceSuspicious = priceSuspicious,
    priceSuspiciousReason = priceSuspiciousReason,
    spec = SpecEmbedded.from(spec),
    specSuspicious = encodeSuspiciousSpecs(suspiciousSpecFields),
    store = store,
    link = link,
    screenshotPath = screenshotPath,
    thumbnailPath = thumbnailPath,
    createdAt = createdAt.toEpochMilli(),
)

fun Item.toEntity(): ItemEntity = ItemEntity(
    id = id,
    familyId = familyId,
    clientModifiedAt = clientModifiedAt.toEpochMilli(),
    serverSeq = serverSeq,
    updatedBy = updatedBy,
    deleted = deleted,
    name = name,
    category = category.name,
    purchaseUnit = purchaseUnit,
    basis = basis.name,
    preferredProductId = preferredProductId,
    alternateProductId = alternateProductId,
    manualGood = manualGood?.toPlainString(),
    manualUsual = manualUsual?.toPlainString(),
    manualRestock = manualRestock?.toString(),
)

fun ItemEntity.toCore(): Item = Item(
    id = id,
    familyId = familyId,
    clientModifiedAt = Instant.ofEpochMilli(clientModifiedAt),
    serverSeq = serverSeq,
    updatedBy = updatedBy,
    deleted = deleted,
    name = name,
    category = Category.valueOf(category),
    purchaseUnit = purchaseUnit,
    basis = CompareBasis.valueOf(basis),
    preferredProductId = preferredProductId,
    alternateProductId = alternateProductId,
    manualGood = manualGood?.let(::BigDecimal),
    manualUsual = manualUsual?.let(::BigDecimal),
    manualRestock = manualRestock?.let(LocalDate::parse),
)

fun Product.toEntity(): ProductEntity = ProductEntity(
    id = id,
    familyId = familyId,
    clientModifiedAt = clientModifiedAt.toEpochMilli(),
    serverSeq = serverSeq,
    updatedBy = updatedBy,
    deleted = deleted,
    brand = brand,
    name = name,
    spec = SpecEmbedded.from(spec),
    barcode = barcode,
    image = image,
    evidenceCardId = evidenceCardId,
    brandIcon = brandIcon,
)

fun ProductEntity.toCore(): Product = Product(
    id = id,
    familyId = familyId,
    clientModifiedAt = Instant.ofEpochMilli(clientModifiedAt),
    serverSeq = serverSeq,
    updatedBy = updatedBy,
    deleted = deleted,
    brand = brand,
    name = name,
    spec = spec.toCore(),
    barcode = barcode,
    image = image,
    evidenceCardId = evidenceCardId,
    brandIcon = brandIcon,
)

fun Quote.toEntity(): QuoteEntity = QuoteEntity(
    id = id,
    familyId = familyId,
    clientModifiedAt = clientModifiedAt.toEpochMilli(),
    serverSeq = serverSeq,
    updatedBy = updatedBy,
    deleted = deleted,
    itemId = itemId,
    productId = productId,
    priceFen = priceFen,
    spec = SpecEmbedded.from(spec),
    store = store,
    link = link,
    quotedAt = quotedAt.toEpochMilli(),
    recordedBy = recordedBy,
)

fun QuoteEntity.toCore(): Quote = Quote(
    id = id,
    familyId = familyId,
    clientModifiedAt = Instant.ofEpochMilli(clientModifiedAt),
    serverSeq = serverSeq,
    updatedBy = updatedBy,
    deleted = deleted,
    itemId = itemId,
    productId = productId,
    priceFen = priceFen,
    spec = spec.toCore(),
    store = store,
    link = link,
    quotedAt = Instant.ofEpochMilli(quotedAt),
    recordedBy = recordedBy,
)

fun Evidence.toEntity(): EvidenceEntity = EvidenceEntity(
    id = id,
    familyId = familyId,
    clientModifiedAt = clientModifiedAt.toEpochMilli(),
    serverSeq = serverSeq,
    updatedBy = updatedBy,
    deleted = deleted,
    productId = productId,
    type = type,
    status = status.name,
    source = source.name,
    number = number,
    excerpt = excerpt,
    sourceLink = sourceLink,
    officialOpenedAt = officialOpenedAt?.toEpochMilli(),
    checkedBy = checkedBy,
    checkedOn = checkedOn?.toString(),
    notes = notes,
)

fun EvidenceEntity.toCore(): Evidence = Evidence(
    id = id,
    familyId = familyId,
    clientModifiedAt = Instant.ofEpochMilli(clientModifiedAt),
    serverSeq = serverSeq,
    updatedBy = updatedBy,
    deleted = deleted,
    productId = productId,
    type = type,
    status = EvidenceStatus.valueOf(status),
    source = EvidenceSource.valueOf(source),
    number = number,
    excerpt = excerpt,
    sourceLink = sourceLink,
    officialOpenedAt = officialOpenedAt?.let(Instant::ofEpochMilli),
    checkedBy = checkedBy,
    checkedOn = checkedOn?.let(LocalDate::parse),
    notes = notes,
)

fun Purchase.toEntity(): PurchaseEntity = PurchaseEntity(
    id = id,
    familyId = familyId,
    clientModifiedAt = clientModifiedAt.toEpochMilli(),
    serverSeq = serverSeq,
    updatedBy = updatedBy,
    deleted = deleted,
    itemId = itemId,
    productId = productId,
    spec = SpecEmbedded.from(spec),
    priceFen = priceFen,
    quantity = quantity,
    unitPrice = unitPrice.toPlainString(),
    date = date.toString(),
    store = store,
    recordedBy = recordedBy,
)

fun PurchaseEntity.toCore(): Purchase = Purchase(
    id = id,
    familyId = familyId,
    clientModifiedAt = Instant.ofEpochMilli(clientModifiedAt),
    serverSeq = serverSeq,
    updatedBy = updatedBy,
    deleted = deleted,
    itemId = itemId,
    productId = productId,
    spec = spec.toCore(),
    priceFen = priceFen,
    quantity = quantity,
    unitPrice = BigDecimal(unitPrice),
    date = LocalDate.parse(date),
    store = store,
    recordedBy = recordedBy,
)
