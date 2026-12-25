package app.shengxin.shopping.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ItemDao {
    @Query("SELECT * FROM items WHERE deleted = 0 ORDER BY clientModifiedAt DESC")
    fun observeActive(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE familyId = :familyId AND deleted = 0 ORDER BY clientModifiedAt DESC")
    fun observeActiveByFamily(familyId: String): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE id = :id AND deleted = 0 LIMIT 1")
    fun observeById(id: String): Flow<ItemEntity?>

    @Query("SELECT * FROM items WHERE id = :id AND familyId = :familyId AND deleted = 0 LIMIT 1")
    fun observeByIdAndFamily(id: String, familyId: String): Flow<ItemEntity?>

    @Query("SELECT * FROM items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ItemEntity?

    @Query("SELECT * FROM items WHERE id = :id AND familyId = :familyId LIMIT 1")
    suspend fun getByIdAndFamily(id: String, familyId: String): ItemEntity?

    @Query("SELECT * FROM items WHERE familyId = :familyId")
    suspend fun getAllByFamilyId(familyId: String): List<ItemEntity>

    @Query("SELECT * FROM items WHERE familyId = :familyId AND deleted = 0 ORDER BY clientModifiedAt DESC")
    suspend fun getActiveByFamily(familyId: String): List<ItemEntity>

    @Query("UPDATE items SET serverSeq = :serverSeq WHERE id = :id AND clientModifiedAt = :clientModifiedAt")
    suspend fun updateServerSeqIfUnchanged(id: String, clientModifiedAt: Long, serverSeq: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ItemEntity)

    @Query("DELETE FROM items")
    suspend fun deleteAll()
}

@Dao
interface ProductDao {
    @Query("SELECT * FROM products WHERE deleted = 0")
    fun observeActive(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE familyId = :familyId AND deleted = 0")
    fun observeActiveByFamily(familyId: String): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProductEntity?

    @Query("SELECT * FROM products WHERE id = :id AND familyId = :familyId LIMIT 1")
    suspend fun getByIdAndFamily(id: String, familyId: String): ProductEntity?

    @Query("SELECT * FROM products WHERE familyId = :familyId")
    suspend fun getAllByFamilyId(familyId: String): List<ProductEntity>

    @Query("SELECT * FROM products WHERE familyId = :familyId AND deleted = 0")
    suspend fun getActiveByFamily(familyId: String): List<ProductEntity>

    @Query("SELECT image FROM products WHERE image IS NOT NULL")
    suspend fun getAllImagePaths(): List<String>

    @Query("UPDATE products SET serverSeq = :serverSeq WHERE id = :id AND clientModifiedAt = :clientModifiedAt")
    suspend fun updateServerSeqIfUnchanged(id: String, clientModifiedAt: Long, serverSeq: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ProductEntity)

    @Query("DELETE FROM products")
    suspend fun deleteAll()
}

@Dao
interface QuoteDao {
    @Query("SELECT * FROM quotes WHERE deleted = 0 ORDER BY quotedAt DESC, clientModifiedAt DESC")
    fun observeActive(): Flow<List<QuoteEntity>>

    @Query("SELECT * FROM quotes WHERE familyId = :familyId AND deleted = 0 ORDER BY quotedAt DESC, clientModifiedAt DESC")
    fun observeActiveByFamily(familyId: String): Flow<List<QuoteEntity>>

    @Query("SELECT * FROM quotes WHERE itemId = :itemId AND deleted = 0 ORDER BY quotedAt DESC, clientModifiedAt DESC")
    fun observeByItem(itemId: String): Flow<List<QuoteEntity>>

    @Query("SELECT * FROM quotes WHERE itemId = :itemId AND familyId = :familyId AND deleted = 0 ORDER BY quotedAt DESC, clientModifiedAt DESC")
    fun observeByItemAndFamily(itemId: String, familyId: String): Flow<List<QuoteEntity>>

    @Query("SELECT * FROM quotes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): QuoteEntity?

    @Query("SELECT * FROM quotes WHERE itemId = :itemId AND productId = :productId AND deleted = 0 ORDER BY quotedAt DESC, clientModifiedAt DESC LIMIT 1")
    suspend fun getLatestByItemAndProduct(itemId: String, productId: String): QuoteEntity?

    @Query("SELECT * FROM quotes WHERE itemId = :itemId AND productId = :productId AND familyId = :familyId AND deleted = 0 ORDER BY quotedAt DESC, clientModifiedAt DESC LIMIT 1")
    suspend fun getLatestByItemAndProductAndFamily(itemId: String, productId: String, familyId: String): QuoteEntity?

    @Query("SELECT * FROM quotes WHERE familyId = :familyId")
    suspend fun getAllByFamilyId(familyId: String): List<QuoteEntity>

    @Query("UPDATE quotes SET serverSeq = :serverSeq WHERE id = :id AND clientModifiedAt = :clientModifiedAt")
    suspend fun updateServerSeqIfUnchanged(id: String, clientModifiedAt: Long, serverSeq: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: QuoteEntity)

    @Query("DELETE FROM quotes")
    suspend fun deleteAll()
}

@Dao
interface EvidenceDao {
    @Query("SELECT * FROM evidence WHERE deleted = 0")
    fun observeActive(): Flow<List<EvidenceEntity>>

    @Query("SELECT * FROM evidence WHERE familyId = :familyId AND deleted = 0")
    fun observeActiveByFamily(familyId: String): Flow<List<EvidenceEntity>>

    @Query("SELECT * FROM evidence WHERE productId = :productId AND deleted = 0")
    fun observeByProduct(productId: String): Flow<List<EvidenceEntity>>

    @Query("SELECT * FROM evidence WHERE productId = :productId AND familyId = :familyId AND deleted = 0")
    fun observeByProductAndFamily(productId: String, familyId: String): Flow<List<EvidenceEntity>>

    @Query("SELECT * FROM evidence WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): EvidenceEntity?

    @Query("SELECT * FROM evidence WHERE familyId = :familyId")
    suspend fun getAllByFamilyId(familyId: String): List<EvidenceEntity>

    @Query("SELECT * FROM evidence WHERE productId = :productId AND familyId = :familyId AND deleted = 0")
    suspend fun getActiveByProductAndFamily(productId: String, familyId: String): List<EvidenceEntity>

    @Query("UPDATE evidence SET serverSeq = :serverSeq WHERE id = :id AND clientModifiedAt = :clientModifiedAt")
    suspend fun updateServerSeqIfUnchanged(id: String, clientModifiedAt: Long, serverSeq: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: EvidenceEntity)

    @Query("DELETE FROM evidence")
    suspend fun deleteAll()
}

@Dao
interface PurchaseDao {
    @Query("SELECT * FROM purchases WHERE deleted = 0 ORDER BY date DESC, clientModifiedAt DESC")
    fun observeActive(): Flow<List<PurchaseEntity>>

    @Query("SELECT * FROM purchases WHERE familyId = :familyId AND deleted = 0 ORDER BY date DESC, clientModifiedAt DESC")
    fun observeActiveByFamily(familyId: String): Flow<List<PurchaseEntity>>

    @Query("SELECT * FROM purchases WHERE itemId = :itemId AND deleted = 0 ORDER BY date DESC, clientModifiedAt DESC")
    fun observeByItem(itemId: String): Flow<List<PurchaseEntity>>

    @Query("SELECT * FROM purchases WHERE itemId = :itemId AND familyId = :familyId AND deleted = 0 ORDER BY date DESC, clientModifiedAt DESC")
    fun observeByItemAndFamily(itemId: String, familyId: String): Flow<List<PurchaseEntity>>

    @Query("SELECT * FROM purchases WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PurchaseEntity?

    @Query("SELECT * FROM purchases WHERE familyId = :familyId")
    suspend fun getAllByFamilyId(familyId: String): List<PurchaseEntity>

    @Query("SELECT * FROM purchases WHERE familyId = :familyId AND deleted = 0 ORDER BY date DESC, clientModifiedAt DESC")
    suspend fun getActiveByFamily(familyId: String): List<PurchaseEntity>

    @Query("SELECT * FROM purchases WHERE itemId = :itemId AND familyId = :familyId AND deleted = 0 ORDER BY date DESC, clientModifiedAt DESC")
    suspend fun getActiveByItemAndFamily(itemId: String, familyId: String): List<PurchaseEntity>

    @Query("UPDATE purchases SET serverSeq = :serverSeq WHERE id = :id AND clientModifiedAt = :clientModifiedAt")
    suspend fun updateServerSeqIfUnchanged(id: String, clientModifiedAt: Long, serverSeq: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PurchaseEntity)

    @Query("DELETE FROM purchases")
    suspend fun deleteAll()
}

@Dao
interface LocalQuoteMediaDao {
    @Query("SELECT * FROM local_quote_media")
    fun observeAll(): Flow<List<LocalQuoteMediaEntity>>

    @Query("SELECT screenshotPath FROM local_quote_media WHERE screenshotPath IS NOT NULL")
    suspend fun getAllScreenshotPaths(): List<String>

    @Query("SELECT * FROM local_quote_media WHERE quoteId = :quoteId LIMIT 1")
    suspend fun getByQuoteId(quoteId: String): LocalQuoteMediaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalQuoteMediaEntity)

    @Query("DELETE FROM local_quote_media")
    suspend fun deleteAll()
}

@Dao
interface LocalQuoteDraftDao {
    @Query("SELECT * FROM local_quote_drafts")
    fun observeAll(): Flow<List<LocalQuoteDraftEntity>>

    @Query("SELECT * FROM local_quote_drafts")
    suspend fun getAll(): List<LocalQuoteDraftEntity>

    @Query("SELECT * FROM local_quote_drafts WHERE itemId = :itemId")
    fun observeByItem(itemId: String): Flow<List<LocalQuoteDraftEntity>>

    @Query("SELECT * FROM local_quote_drafts WHERE itemId = :itemId AND productId = :productId LIMIT 1")
    suspend fun getByItemAndProduct(itemId: String, productId: String): LocalQuoteDraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalQuoteDraftEntity)

    @Query("DELETE FROM local_quote_drafts WHERE itemId = :itemId AND productId = :productId")
    suspend fun deleteByItemAndProduct(itemId: String, productId: String)

    @Query("DELETE FROM local_quote_drafts WHERE itemId = :itemId")
    suspend fun deleteByItem(itemId: String)

    @Query("DELETE FROM local_quote_drafts")
    suspend fun deleteAll()
}

@Dao
interface SyncOutboxDao {
    @Query("SELECT * FROM sync_outbox ORDER BY queuedAt ASC, clientModifiedAt ASC")
    fun observeAll(): Flow<List<SyncOutboxEntity>>

    @Query("SELECT * FROM sync_outbox ORDER BY queuedAt ASC, clientModifiedAt ASC")
    suspend fun getAll(): List<SyncOutboxEntity>

    @Query("SELECT * FROM sync_outbox ORDER BY queuedAt ASC, clientModifiedAt ASC LIMIT :limit")
    suspend fun getBatch(limit: Int): List<SyncOutboxEntity>

    @Query("SELECT * FROM sync_outbox WHERE tableName = :tableName AND recordId = :recordId LIMIT 1")
    suspend fun get(tableName: String, recordId: String): SyncOutboxEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SyncOutboxEntity)

    @Query("DELETE FROM sync_outbox WHERE tableName = :tableName AND recordId = :recordId AND clientModifiedAt = :clientModifiedAt")
    suspend fun deleteIfVersionMatches(tableName: String, recordId: String, clientModifiedAt: Long): Int

    @Query("DELETE FROM sync_outbox")
    suspend fun deleteAll()
}

@Dao
interface SyncMetadataDao {
    @Query("SELECT value FROM sync_metadata WHERE `key` = :key LIMIT 1")
    suspend fun get(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: SyncMetadataEntity)

    @Query("DELETE FROM sync_metadata WHERE `key` = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM sync_metadata")
    suspend fun deleteAll()
}

@Dao
interface LocalReminderDao {
    @Query("SELECT * FROM local_reminders")
    fun observeAll(): Flow<List<LocalReminderEntity>>

    @Query("SELECT * FROM local_reminders")
    suspend fun getAll(): List<LocalReminderEntity>

    @Query("SELECT * FROM local_reminders WHERE familyId = :familyId")
    suspend fun getAllByFamily(familyId: String): List<LocalReminderEntity>

    @Query("SELECT * FROM local_reminders WHERE itemId = :itemId LIMIT 1")
    suspend fun getByItemId(itemId: String): LocalReminderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalReminderEntity)

    @Query("DELETE FROM local_reminders WHERE itemId = :itemId")
    suspend fun deleteByItemId(itemId: String)

    @Query("DELETE FROM local_reminders")
    suspend fun deleteAll()
}

@Dao
interface LocalProductMediaDao {
    @Query("SELECT * FROM local_product_media")
    fun observeAll(): Flow<List<LocalProductMediaEntity>>

    @Query("SELECT * FROM local_product_media WHERE productId = :productId LIMIT 1")
    suspend fun getByProductId(productId: String): LocalProductMediaEntity?

    @Query("SELECT * FROM local_product_media")
    suspend fun getAll(): List<LocalProductMediaEntity>

    @Query("SELECT * FROM local_product_media WHERE pendingUpload = 1 AND photoPath IS NOT NULL")
    suspend fun getPendingUploads(): List<LocalProductMediaEntity>

    @Query("UPDATE local_product_media SET pendingUpload = 0, remoteVersion = COALESCE(:remoteVersion, remoteVersion) WHERE productId = :productId AND photoPath = :photoPath")
    suspend fun markUploaded(productId: String, photoPath: String, remoteVersion: Long? = null)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalProductMediaEntity)

    @Query("DELETE FROM local_product_media")
    suspend fun deleteAll()
}

@Dao
interface LocalEvidenceOpenDao {
    @Query("SELECT * FROM local_evidence_opens")
    fun observeAll(): Flow<List<LocalEvidenceOpenEntity>>

    @Query("SELECT * FROM local_evidence_opens WHERE productId = :productId AND evidenceType = :evidenceType AND openerUserId = :openerUserId LIMIT 1")
    suspend fun get(productId: String, evidenceType: String, openerUserId: String): LocalEvidenceOpenEntity?

    @Query("SELECT * FROM local_evidence_opens")
    suspend fun getAll(): List<LocalEvidenceOpenEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalEvidenceOpenEntity)

    @Query("DELETE FROM local_evidence_opens WHERE productId = :productId AND evidenceType = :evidenceType")
    suspend fun deleteByProductAndType(productId: String, evidenceType: String)

    @Query("DELETE FROM local_evidence_opens WHERE productId = :productId AND evidenceType = :evidenceType AND openerUserId = :openerUserId")
    suspend fun deleteForOpener(productId: String, evidenceType: String, openerUserId: String)

    @Query("DELETE FROM local_evidence_opens")
    suspend fun deleteAll()
}
