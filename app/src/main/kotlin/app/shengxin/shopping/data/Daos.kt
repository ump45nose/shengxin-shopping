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

    @Query("SELECT * FROM items WHERE id = :id AND deleted = 0 LIMIT 1")
    fun observeById(id: String): Flow<ItemEntity?>

    @Query("SELECT * FROM items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ItemEntity)
}

@Dao
interface ProductDao {
    @Query("SELECT * FROM products WHERE deleted = 0")
    fun observeActive(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProductEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ProductEntity)
}

@Dao
interface QuoteDao {
    @Query("SELECT * FROM quotes WHERE deleted = 0 ORDER BY quotedAt DESC, clientModifiedAt DESC")
    fun observeActive(): Flow<List<QuoteEntity>>

    @Query("SELECT * FROM quotes WHERE itemId = :itemId AND deleted = 0 ORDER BY quotedAt DESC, clientModifiedAt DESC")
    fun observeByItem(itemId: String): Flow<List<QuoteEntity>>

    @Query("SELECT * FROM quotes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): QuoteEntity?

    @Query("SELECT * FROM quotes WHERE itemId = :itemId AND productId = :productId AND deleted = 0 ORDER BY quotedAt DESC, clientModifiedAt DESC LIMIT 1")
    suspend fun getLatestByItemAndProduct(itemId: String, productId: String): QuoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: QuoteEntity)
}

@Dao
interface EvidenceDao {
    @Query("SELECT * FROM evidence WHERE deleted = 0")
    fun observeActive(): Flow<List<EvidenceEntity>>

    @Query("SELECT * FROM evidence WHERE productId = :productId AND deleted = 0")
    fun observeByProduct(productId: String): Flow<List<EvidenceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: EvidenceEntity)
}

@Dao
interface PurchaseDao {
    @Query("SELECT * FROM purchases WHERE deleted = 0 ORDER BY date DESC, clientModifiedAt DESC")
    fun observeActive(): Flow<List<PurchaseEntity>>

    @Query("SELECT * FROM purchases WHERE itemId = :itemId AND deleted = 0 ORDER BY date DESC, clientModifiedAt DESC")
    fun observeByItem(itemId: String): Flow<List<PurchaseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PurchaseEntity)
}

@Dao
interface LocalQuoteMediaDao {
    @Query("SELECT * FROM local_quote_media")
    fun observeAll(): Flow<List<LocalQuoteMediaEntity>>

    @Query("SELECT * FROM local_quote_media WHERE quoteId = :quoteId LIMIT 1")
    suspend fun getByQuoteId(quoteId: String): LocalQuoteMediaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalQuoteMediaEntity)
}

@Dao
interface LocalQuoteDraftDao {
    @Query("SELECT * FROM local_quote_drafts")
    fun observeAll(): Flow<List<LocalQuoteDraftEntity>>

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
}
