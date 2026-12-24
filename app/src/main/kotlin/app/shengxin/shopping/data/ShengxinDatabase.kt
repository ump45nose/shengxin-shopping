package app.shengxin.shopping.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ItemEntity::class,
        ProductEntity::class,
        QuoteEntity::class,
        EvidenceEntity::class,
        PurchaseEntity::class,
        LocalQuoteMediaEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class ShengxinDatabase : RoomDatabase() {
    abstract fun itemDao(): ItemDao
    abstract fun productDao(): ProductDao
    abstract fun quoteDao(): QuoteDao
    abstract fun evidenceDao(): EvidenceDao
    abstract fun purchaseDao(): PurchaseDao
    abstract fun localQuoteMediaDao(): LocalQuoteMediaDao

    companion object {
        fun open(context: Context): ShengxinDatabase = Room.databaseBuilder(
            context.applicationContext,
            ShengxinDatabase::class.java,
            "shengxin_local.db",
        ).build()
    }
}
