package app.shengxin.core

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

enum class Category { TISSUE, TOILET_PAPER, KITCHEN_PAPER, WIPES, MOIST_TOILET_PAPER, TOOTHPASTE, LAUNDRY, DISH_SOAP, APPLIANCE, OTHER }
enum class CompareBasis { PER_100_PULLS, PER_SQUARE_METER_SINGLE_LAYER, PER_GRAM, PER_ML, PER_PIECE }
enum class SpecField { LAYERS, PULLS, PACKS, PACKS_PER_UNIT, QUANTITY, LENGTH_MM, WIDTH_MM, GRAMS, MILLILITERS, PIECES }
enum class Verdict { STOCK_UP, BUY, WAIT }
enum class EvidenceStatus { VERIFIED, PENDING, UNKNOWN }
enum class EvidenceSource { PACKAGING, AI, PRESET }
enum class EvidenceSummary { UNKNOWN, PARTIAL, VERIFIED }

// pulls、grams、milliliters、pieces 为每包含量。packs 和 packsPerUnit 是同一包装层级的两种写法。
data class Spec(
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
    companion object {
        fun from(fields: Map<SpecField, Field<Int>>) = Spec(
            layers = fields[SpecField.LAYERS]?.value,
            pulls = fields[SpecField.PULLS]?.value,
            packs = fields[SpecField.PACKS]?.value,
            packsPerUnit = fields[SpecField.PACKS_PER_UNIT]?.value,
            quantity = fields[SpecField.QUANTITY]?.value,
            lengthMm = fields[SpecField.LENGTH_MM]?.value,
            widthMm = fields[SpecField.WIDTH_MM]?.value,
            grams = fields[SpecField.GRAMS]?.value,
            milliliters = fields[SpecField.MILLILITERS]?.value,
            pieces = fields[SpecField.PIECES]?.value,
        )
    }
}

interface SyncRecord {
    val id: String
    val familyId: String
    val clientModifiedAt: Instant
    val serverSeq: Long?
    val updatedBy: String
    val deleted: Boolean
}

data class Item(
    override val id: String = UUID.randomUUID().toString(),
    override val familyId: String = "local",
    override val clientModifiedAt: Instant = Instant.now(),
    override val serverSeq: Long? = null,
    override val updatedBy: String,
    override val deleted: Boolean = false,
    val name: String,
    val category: Category,
    val purchaseUnit: String,
    val basis: CompareBasis,
    val preferredProductId: String? = null,
    val alternateProductId: String? = null,
    val manualGood: BigDecimal? = null,
    val manualUsual: BigDecimal? = null,
    val manualRestock: LocalDate? = null,
) : SyncRecord

data class Product(
    override val id: String = UUID.randomUUID().toString(),
    override val familyId: String = "local",
    override val clientModifiedAt: Instant = Instant.now(),
    override val serverSeq: Long? = null,
    override val updatedBy: String,
    override val deleted: Boolean = false,
    val brand: String,
    val name: String,
    val spec: Spec,
    val barcode: String? = null,
    val image: String? = null,
    val evidenceCardId: String? = null,
    val brandIcon: String? = null,
) : SyncRecord

data class Quote(
    override val id: String = UUID.randomUUID().toString(),
    override val familyId: String = "local",
    override val clientModifiedAt: Instant = Instant.now(),
    override val serverSeq: Long? = null,
    override val updatedBy: String,
    override val deleted: Boolean = false,
    val itemId: String,
    val productId: String,
    val priceFen: Long,
    val spec: Spec,
    val store: String? = null,
    val link: String? = null,
    val quotedAt: Instant = Instant.now(),
    val recordedBy: String = updatedBy,
) : SyncRecord

data class Evidence(
    override val id: String = UUID.randomUUID().toString(),
    override val familyId: String = "local",
    override val clientModifiedAt: Instant = Instant.now(),
    override val serverSeq: Long? = null,
    override val updatedBy: String,
    override val deleted: Boolean = false,
    val productId: String,
    val type: String,
    val status: EvidenceStatus,
    val source: EvidenceSource,
    val number: String? = null,
    val excerpt: String? = null,
    val sourceLink: String? = null,
    val officialOpenedAt: Instant? = null,
    val checkedBy: String? = null,
    val checkedOn: LocalDate? = null,
    val notes: String? = null,
) : SyncRecord

data class Purchase(
    override val id: String = UUID.randomUUID().toString(),
    override val familyId: String = "local",
    override val clientModifiedAt: Instant = Instant.now(),
    override val serverSeq: Long? = null,
    override val updatedBy: String,
    override val deleted: Boolean = false,
    val itemId: String,
    val productId: String,
    val spec: Spec,
    val priceFen: Long,
    val quantity: Int,
    val unitPrice: BigDecimal,
    val date: LocalDate,
    val store: String? = null,
    val recordedBy: String = updatedBy,
) : SyncRecord
