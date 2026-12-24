package app.shengxin.shopping.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ItemEntity::class,
        ProductEntity::class,
        QuoteEntity::class,
        EvidenceEntity::class,
        PurchaseEntity::class,
        LocalQuoteMediaEntity::class,
        LocalQuoteDraftEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class ShengxinDatabase : RoomDatabase() {
    abstract fun itemDao(): ItemDao
    abstract fun productDao(): ProductDao
    abstract fun quoteDao(): QuoteDao
    abstract fun evidenceDao(): EvidenceDao
    abstract fun purchaseDao(): PurchaseDao
    abstract fun localQuoteMediaDao(): LocalQuoteMediaDao
    abstract fun localQuoteDraftDao(): LocalQuoteDraftDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_quote_drafts` (
                        `itemId` TEXT NOT NULL,
                        `productId` TEXT NOT NULL,
                        `priceFen` INTEGER,
                        `priceSuspicious` INTEGER NOT NULL,
                        `priceSuspiciousReason` TEXT,
                        `spec_layers` INTEGER,
                        `spec_pulls` INTEGER,
                        `spec_packs` INTEGER,
                        `spec_packsPerUnit` INTEGER,
                        `spec_quantity` INTEGER,
                        `spec_lengthMm` INTEGER,
                        `spec_widthMm` INTEGER,
                        `spec_grams` INTEGER,
                        `spec_milliliters` INTEGER,
                        `spec_pieces` INTEGER,
                        `bundleSuspicious` INTEGER NOT NULL,
                        `store` TEXT,
                        `link` TEXT,
                        `screenshotPath` TEXT,
                        `thumbnailPath` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`itemId`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun open(context: Context): ShengxinDatabase = Room.databaseBuilder(
            context.applicationContext,
            ShengxinDatabase::class.java,
            "shengxin_local.db",
        ).addMigrations(MIGRATION_1_2).build()
    }
}
