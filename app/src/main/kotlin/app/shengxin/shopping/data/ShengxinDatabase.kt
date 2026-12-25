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
        SyncOutboxEntity::class,
        SyncMetadataEntity::class,
        LocalReminderEntity::class,
        LocalProductMediaEntity::class,
        LocalEvidenceOpenEntity::class,
    ],
    version = 8,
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
    abstract fun syncOutboxDao(): SyncOutboxDao
    abstract fun syncMetadataDao(): SyncMetadataDao
    abstract fun localReminderDao(): LocalReminderDao
    abstract fun localProductMediaDao(): LocalProductMediaDao
    abstract fun localEvidenceOpenDao(): LocalEvidenceOpenDao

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

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_quote_drafts_new` (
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
                        `specSuspicious` TEXT NOT NULL,
                        `store` TEXT,
                        `link` TEXT,
                        `screenshotPath` TEXT,
                        `thumbnailPath` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`itemId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `local_quote_drafts_new` (
                        `itemId`, `productId`, `priceFen`, `priceSuspicious`, `priceSuspiciousReason`,
                        `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                        `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`,
                        `specSuspicious`, `store`, `link`, `screenshotPath`, `thumbnailPath`, `createdAt`
                    )
                    SELECT
                        `itemId`, `productId`, `priceFen`, `priceSuspicious`, `priceSuspiciousReason`,
                        `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                        `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`,
                        CASE WHEN `bundleSuspicious` != 0 THEN 'QUANTITY' || char(9) || '缺每提或每箱包数' ELSE '' END,
                        `store`, `link`, `screenshotPath`, `thumbnailPath`, `createdAt`
                    FROM `local_quote_drafts`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `local_quote_drafts`")
                db.execSQL("ALTER TABLE `local_quote_drafts_new` RENAME TO `local_quote_drafts`")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_quote_drafts_new` (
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
                        `specSuspicious` TEXT NOT NULL,
                        `store` TEXT,
                        `link` TEXT,
                        `screenshotPath` TEXT,
                        `thumbnailPath` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`itemId`, `productId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `local_quote_drafts_new` (
                        `itemId`, `productId`, `priceFen`, `priceSuspicious`, `priceSuspiciousReason`,
                        `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                        `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`,
                        `specSuspicious`, `store`, `link`, `screenshotPath`, `thumbnailPath`, `createdAt`
                    )
                    SELECT
                        `itemId`, `productId`, `priceFen`, `priceSuspicious`, `priceSuspiciousReason`,
                        `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                        `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`,
                        `specSuspicious`, `store`, `link`, `screenshotPath`, `thumbnailPath`, `createdAt`
                    FROM `local_quote_drafts`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `local_quote_drafts`")
                db.execSQL("ALTER TABLE `local_quote_drafts_new` RENAME TO `local_quote_drafts`")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_outbox` (
                        `tableName` TEXT NOT NULL,
                        `recordId` TEXT NOT NULL,
                        `clientModifiedAt` INTEGER NOT NULL,
                        `deleted` INTEGER NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `queuedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`tableName`, `recordId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_outbox_queuedAt` ON `sync_outbox` (`queuedAt`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_metadata` (
                        `key` TEXT NOT NULL,
                        `value` TEXT NOT NULL,
                        PRIMARY KEY(`key`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_reminders` (
                        `itemId` TEXT NOT NULL,
                        `familyId` TEXT NOT NULL,
                        `itemName` TEXT NOT NULL,
                        `restockDate` TEXT NOT NULL,
                        `triggerAtMs` INTEGER NOT NULL,
                        `snoozedUntilMs` INTEGER,
                        `snoozedForRestockDate` TEXT,
                        `debugOverrideAtMs` INTEGER,
                        `firedAtMs` INTEGER,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`itemId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_reminders_familyId` ON `local_reminders` (`familyId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_reminders_triggerAtMs` ON `local_reminders` (`triggerAtMs`)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_product_media` (
                        `productId` TEXT NOT NULL,
                        `photoPath` TEXT,
                        `pendingUpload` INTEGER NOT NULL,
                        `remoteVersion` INTEGER,
                        `packagingPaths` TEXT NOT NULL,
                        PRIMARY KEY(`productId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `local_product_media` (`productId`, `photoPath`, `pendingUpload`, `remoteVersion`, `packagingPaths`)
                    SELECT `id`, `image`, 1, `clientModifiedAt`, ''
                    FROM `products`
                    WHERE `image` IS NOT NULL AND `image` != '' AND `image` NOT LIKE 'media:%'
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_evidence_opens` (
                        `productId` TEXT NOT NULL,
                        `evidenceType` TEXT NOT NULL,
                        `openerUserId` TEXT NOT NULL,
                        `evidenceId` TEXT NOT NULL,
                        `openedAt` INTEGER NOT NULL,
                        `openedUrl` TEXT NOT NULL,
                        `openedNumber` TEXT,
                        PRIMARY KEY(`productId`, `evidenceType`, `openerUserId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_evidence_opens_productId` ON `local_evidence_opens` (`productId`)")
            }
        }

        fun open(context: Context): ShengxinDatabase = Room.databaseBuilder(
            context.applicationContext,
            ShengxinDatabase::class.java,
            "shengxin_local.db",
        ).addMigrations(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
        ).build()
    }
}
