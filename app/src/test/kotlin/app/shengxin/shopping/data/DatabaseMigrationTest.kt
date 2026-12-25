package app.shengxin.shopping.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.shengxin.core.Spec
import app.shengxin.core.SpecField
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseMigrationTest {

    @Test
    fun migratesV3ToV4PreservingFormalQuotesAndDraftSlotOwnership() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "shengxin_migration_v3_v4_${UUID.randomUUID()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val nowMs = 1766640000000L
        val draftTsA = 1766640100000L
        val draftTsB = 1766640200000L

        // 1. 构造真实的 v3 数据库（local_quote_drafts 主键仅 itemId）并写入正式报价和首选/备用草稿
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            createV3Schema(rawDb)

            // 清单项 A：有首选和备用正式报价，且首选有一条带图可疑草稿
            rawDb.execSQL(
                """
                INSERT INTO `products` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `brand`, `name`, `barcode`, `image`, `evidenceCardId`, `brandIcon`,
                    `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                    `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`
                ) VALUES
                    ('prod-a-pref', 'local', $nowMs, NULL, '我', 0, '', '维达抽纸', NULL, '/tmp/a-pref.jpg', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    ('prod-a-alt',  'local', $nowMs, NULL, '我', 0, '', '维达抽纸（备用）', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    ('prod-b-pref', 'local', $nowMs, NULL, '我', 0, '', '清风抽纸', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    ('prod-b-alt',  'local', $nowMs, NULL, '我', 0, '', '清风抽纸（备用）', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    ('prod-c-pref', 'local', $nowMs, NULL, '我', 0, '', '得宝湿巾', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `items` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `name`, `category`, `purchaseUnit`, `basis`,
                    `preferredProductId`, `alternateProductId`, `manualGood`, `manualUsual`, `manualRestock`
                ) VALUES
                    ('item-a', 'local', $nowMs, NULL, '我', 0, '维达抽纸', 'TISSUE', '提', 'PER_100_PULLS', 'prod-a-pref', 'prod-a-alt', '1.00', '2.00', NULL),
                    ('item-b', 'local', $nowMs, NULL, '我', 0, '清风抽纸', 'TISSUE', '提', 'PER_100_PULLS', 'prod-b-pref', 'prod-b-alt', '1.00', '2.00', NULL),
                    ('item-c', 'local', $nowMs, NULL, '我', 0, '得宝湿巾', 'WIPES', '包', 'PER_PIECE', 'prod-c-pref', NULL, '0.04', '0.05', NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `quotes` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `itemId`, `productId`, `priceFen`, `store`, `link`, `quotedAt`, `recordedBy`,
                    `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                    `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`
                ) VALUES
                    ('quote-a-pref', 'local', $nowMs, NULL, '我', 0, 'item-a', 'prod-a-pref', 6000, '拼多多', 'https://example.com/a-pref', $nowMs, '我', 3, 100, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    ('quote-a-alt',  'local', $nowMs, NULL, '我', 0, 'item-a', 'prod-a-alt',  3600, '京东',   'https://example.com/a-alt',  $nowMs, '我', 4, 100, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    ('quote-b-pref', 'local', $nowMs, NULL, '我', 0, 'item-b', 'prod-b-pref', 2400, '京东',   NULL, $nowMs, '我', 3, 100, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    ('quote-c-pref', 'local', $nowMs, NULL, '我', 0, 'item-c', 'prod-c-pref', 1500, '京东',   NULL, $nowMs, '我', NULL, NULL, 5, NULL, NULL, NULL, NULL, NULL, NULL, 80)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `local_quote_media` (`quoteId`, `screenshotPath`)
                VALUES ('quote-a-pref', '/tmp/shot-a-pref.jpg')
                """.trimIndent()
            )
            // 清单项 A 的 v3 草稿归首选 prod-a-pref；清单项 B 的 v3 草稿归备用 prod-b-alt
            rawDb.execSQL(
                """
                INSERT INTO `local_quote_drafts` (
                    `itemId`, `productId`, `priceFen`, `priceSuspicious`, `priceSuspiciousReason`,
                    `specSuspicious`, `store`, `link`, `screenshotPath`, `thumbnailPath`, `createdAt`,
                    `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                    `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`
                ) VALUES
                    ('item-a', 'prod-a-pref', 1900, 1, '有多个金额，请确认单品实付', 'PACKS' || char(9) || '请确认包数', '拼多多', 'https://example.com/draft-a', '/tmp/draft-a.jpg', '/tmp/thumb-a.jpg', $draftTsA, 3, 100, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    ('item-b', 'prod-b-alt',  500,  0, NULL, '', '淘宝', NULL, NULL, NULL, $draftTsB, 4, 120, 12, NULL, NULL, NULL, NULL, NULL, NULL, NULL)
                """.trimIndent()
            )
            rawDb.version = 3
        } finally {
            rawDb.close()
        }

        // 2. 用 Room v5 打开并依次执行 MIGRATION_3_4、MIGRATION_4_5
        val migratedDb = Room.databaseBuilder(context, ShengxinDatabase::class.java, dbName)
            .addMigrations(
                ShengxinDatabase.MIGRATION_1_2,
                ShengxinDatabase.MIGRATION_2_3,
                ShengxinDatabase.MIGRATION_3_4,
                ShengxinDatabase.MIGRATION_4_5,
                ShengxinDatabase.MIGRATION_5_6,
                ShengxinDatabase.MIGRATION_6_7,
                ShengxinDatabase.MIGRATION_7_8,
            )
            .allowMainThreadQueries()
            .build()

        try {
            val repo = ShengxinRepository(migratedDb)

            // 验证清单项 A：首选与备用正式报价、截图、首选草稿完整保留，草稿归属首选
            val detailAPref = repo.observeItemDetail("item-a", useAlternate = false).first()
            val detailAAlt = repo.observeItemDetail("item-a", useAlternate = true).first()
            assertNotNull(detailAPref)
            assertNotNull(detailAAlt)
            assertEquals(6000L, detailAPref.latestQuote?.priceFen)
            assertEquals("/tmp/shot-a-pref.jpg", detailAPref.screenshotPath)
            assertEquals(3600L, detailAAlt.latestQuote?.priceFen)

            val draftA = detailAPref.pendingDraft
            assertNotNull(draftA)
            assertEquals("prod-a-pref", draftA.productId)
            assertEquals(1900L, draftA.priceFen)
            assertTrue(draftA.priceSuspicious)
            assertEquals("有多个金额，请确认单品实付", draftA.priceSuspiciousReason)
            assertEquals(Spec(layers = 3, pulls = 100, packs = 24), draftA.spec)
            assertEquals(mapOf(SpecField.PACKS to "请确认包数"), draftA.suspiciousSpecFields)
            assertEquals("拼多多", draftA.store)
            assertEquals("https://example.com/draft-a", draftA.link)
            assertEquals("/tmp/draft-a.jpg", draftA.screenshotPath)
            assertEquals("/tmp/thumb-a.jpg", draftA.thumbnailPath)
            assertEquals(Instant.ofEpochMilli(draftTsA), draftA.createdAt)
            assertNull(detailAAlt.pendingDraft)

            // 验证清单项 B：正式报价完整保留，原有备用草稿仍归属备用而非首选
            val detailBPref = repo.observeItemDetail("item-b", useAlternate = false).first()
            val detailBAlt = repo.observeItemDetail("item-b", useAlternate = true).first()
            assertNotNull(detailBPref)
            assertNotNull(detailBAlt)
            assertEquals(2400L, detailBPref.latestQuote?.priceFen)
            assertNull(detailBPref.pendingDraft)
            assertNotNull(detailBAlt.pendingDraft)
            assertEquals("prod-b-alt", detailBAlt.pendingDraft!!.productId)
            assertEquals(500L, detailBAlt.pendingDraft!!.priceFen)
            assertEquals(Spec(layers = 4, pulls = 120, packs = 12), detailBAlt.pendingDraft!!.spec)

            // 验证清单项 C：正式报价不丢、无草稿
            val detailC = repo.observeItemDetail("item-c", useAlternate = false).first()
            assertNotNull(detailC)
            assertEquals(1500L, detailC.latestQuote?.priceFen)
            assertNull(detailC.pendingDraft)

            // 3. 升级后可同时为清单项 A 的备用写入草稿，与迁移过来的首选草稿共存
            repo.upsertDraftForEdit(
                itemId = "item-a",
                productId = "prod-a-alt",
                priceFen = 990L,
                priceSuspicious = false,
                spec = Spec(layers = 4, pulls = 100, packs = 12),
                suspiciousSpecFields = emptyMap(),
                store = "京东",
                link = null,
                screenshotPath = null,
            )

            val detailAPrefAfter = repo.observeItemDetail("item-a", useAlternate = false).first()!!
            val detailAAltAfter = repo.observeItemDetail("item-a", useAlternate = true).first()!!
            assertEquals(1900L, detailAPrefAfter.pendingDraft?.priceFen)
            assertEquals("/tmp/draft-a.jpg", detailAPrefAfter.pendingDraft?.screenshotPath)
            assertEquals(990L, detailAAltAfter.pendingDraft?.priceFen)

            // 确认清单汇总状态正确
            val summaries = repo.observeItemSummaries().first().associateBy { it.item.id }
            assertTrue(summaries["item-a"]!!.hasPendingDraft)
            assertTrue(summaries["item-b"]!!.hasPendingDraft)
            assertFalse(summaries["item-c"]!!.hasPendingDraft)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migratesFromV1ThroughV4Cleanly() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "shengxin_migration_v1_v4_${UUID.randomUUID()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val nowMs = 1766640000000L
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            createV1Tables(rawDb)
            rawDb.execSQL(
                """
                INSERT INTO `products` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `brand`, `name`, `barcode`, `image`, `evidenceCardId`, `brandIcon`,
                    `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                    `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`
                ) VALUES ('prod-1', 'local', $nowMs, NULL, '我', 0, '', '抽纸', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `items` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `name`, `category`, `purchaseUnit`, `basis`,
                    `preferredProductId`, `alternateProductId`, `manualGood`, `manualUsual`, `manualRestock`
                ) VALUES ('item-1', 'local', $nowMs, NULL, '我', 0, '抽纸', 'TISSUE', '提', 'PER_100_PULLS', 'prod-1', NULL, '1.00', NULL, NULL)
                """.trimIndent()
            )
            rawDb.version = 1
        } finally {
            rawDb.close()
        }

        val migratedDb = Room.databaseBuilder(context, ShengxinDatabase::class.java, dbName)
            .addMigrations(
                ShengxinDatabase.MIGRATION_1_2,
                ShengxinDatabase.MIGRATION_2_3,
                ShengxinDatabase.MIGRATION_3_4,
                ShengxinDatabase.MIGRATION_4_5,
                ShengxinDatabase.MIGRATION_5_6,
                ShengxinDatabase.MIGRATION_6_7,
                ShengxinDatabase.MIGRATION_7_8,
            )
            .allowMainThreadQueries()
            .build()

        try {
            val repo = ShengxinRepository(migratedDb)
            val detail = repo.observeItemDetail("item-1", useAlternate = false).first()
            assertNotNull(detail)
            assertEquals("抽纸", detail.item.name)
            assertNull(detail.pendingDraft)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migratesV4ToV5WithoutDataLossAndSupportsSyncOutboxAndAdoption() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "shengxin_migration_v4_v5_${UUID.randomUUID()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val nowMs = 1766640000000L
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            createV4Schema(rawDb)
            rawDb.execSQL(
                """
                INSERT INTO `products` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `brand`, `name`, `barcode`, `image`, `evidenceCardId`, `brandIcon`,
                    `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                    `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`
                ) VALUES
                    ('prod-pref', 'local', $nowMs, NULL, '我', 0, '维达', '维达超韧抽纸', NULL, '/tmp/thumb.jpg', NULL, NULL, 3, 130, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    ('prod-alt',  'local', $nowMs, NULL, '我', 0, '清风', '清风备用抽纸', NULL, NULL, NULL, NULL, 4, 100, 20, NULL, NULL, NULL, NULL, NULL, NULL, NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `items` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `name`, `category`, `purchaseUnit`, `basis`,
                    `preferredProductId`, `alternateProductId`, `manualGood`, `manualUsual`, `manualRestock`
                ) VALUES
                    ('item-v4', 'local', $nowMs, NULL, '我', 0, '维达超韧抽纸', 'TISSUE', '提', 'PER_100_PULLS', 'prod-pref', 'prod-alt', '1.55', '1.79', NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `quotes` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `itemId`, `productId`, `priceFen`, `store`, `link`, `quotedAt`, `recordedBy`,
                    `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                    `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`
                ) VALUES
                    ('quote-v4', 'local', $nowMs, NULL, '我', 0, 'item-v4', 'prod-pref', 4590, '京东自营', 'https://item.jd.com/1.html', $nowMs, '我', 3, 130, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `evidence` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `productId`, `type`, `status`, `source`, `number`, `excerpt`, `sourceLink`,
                    `officialOpenedAt`, `checkedBy`, `checkedOn`, `notes`
                ) VALUES
                    ('ev-v4', 'local', $nowMs, NULL, '我', 0, 'prod-pref', '执行标准', 'VERIFIED', 'PACKAGING', 'GB/T 20808', '合格', 'https://std.samr.gov.cn', $nowMs, '我', '2026-12-24', NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `purchases` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `itemId`, `productId`, `priceFen`, `quantity`, `unitPrice`, `date`, `store`, `recordedBy`,
                    `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                    `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`
                ) VALUES
                    ('pur-v4', 'local', $nowMs, NULL, '我', 0, 'item-v4', 'prod-pref', 4590, 1, '1.47', '2026-12-24', '京东自营', '我', 3, 130, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `local_quote_media` (`quoteId`, `screenshotPath`)
                VALUES ('quote-v4', '/tmp/v4-shot.jpg')
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `local_quote_drafts` (
                    `itemId`, `productId`, `priceFen`, `priceSuspicious`, `priceSuspiciousReason`,
                    `specSuspicious`, `store`, `link`, `screenshotPath`, `thumbnailPath`, `createdAt`,
                    `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                    `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`
                ) VALUES
                    ('item-v4', 'prod-pref', 1800, 1, '待确认', '', '拼多多', NULL, '/tmp/d1.jpg', NULL, $nowMs, 3, 130, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    ('item-v4', 'prod-alt',  2200, 0, NULL,     '', '淘宝',   NULL, NULL,         NULL, $nowMs, 4, 100, 20, NULL, NULL, NULL, NULL, NULL, NULL, NULL)
                """.trimIndent()
            )
            rawDb.version = 4
        } finally {
            rawDb.close()
        }

        val migratedDb = Room.databaseBuilder(context, ShengxinDatabase::class.java, dbName)
            .addMigrations(
                ShengxinDatabase.MIGRATION_1_2,
                ShengxinDatabase.MIGRATION_2_3,
                ShengxinDatabase.MIGRATION_3_4,
                ShengxinDatabase.MIGRATION_4_5,
                ShengxinDatabase.MIGRATION_5_6,
                ShengxinDatabase.MIGRATION_6_7,
                ShengxinDatabase.MIGRATION_7_8,
            )
            .allowMainThreadQueries()
            .build()

        try {
            var currentFamily = LOCAL_FAMILY_ID
            val repo = ShengxinRepository(migratedDb) { currentFamily to "小林" }
            val prefDetail = repo.observeItemDetail("item-v4", useAlternate = false).first()
            val altDetail = repo.observeItemDetail("item-v4", useAlternate = true).first()
            assertNotNull(prefDetail)
            assertNotNull(altDetail)
            assertEquals("维达超韧抽纸", prefDetail.item.name)
            assertEquals(4590L, prefDetail.latestQuote?.priceFen)
            assertEquals("/tmp/v4-shot.jpg", prefDetail.screenshotPath)
            assertEquals(1800L, prefDetail.pendingDraft?.priceFen)
            assertEquals(2200L, altDetail.pendingDraft?.priceFen)
            assertEquals(1, prefDetail.evidence.size)
            assertEquals(1, prefDetail.purchases.size)
            assertTrue(repo.getAllOutbox().isEmpty())
            assertEquals(0L, repo.getLastServerSeq())

            // 升级后将原有 local 数据归入家庭并全部入待推送队列，本机草稿与截图不受影响
            val adoptedCount = repo.adoptLocalDataIntoFamily("fam-99", "小林")
            assertEquals(6, adoptedCount) // 2 products + 1 item + 1 quote + 1 evidence + 1 purchase
            val outbox = repo.getAllOutbox()
            assertEquals(6, outbox.size)
            assertEquals("fam-99", migratedDb.itemDao().getById("item-v4")?.familyId)
            assertEquals("小林", migratedDb.itemDao().getById("item-v4")?.updatedBy)
            // 归入 fam-99 后，local 视角不再看到该家庭的数据（R2 家庭隔离）
            assertNull(repo.observeItemDetail("item-v4", useAlternate = false).first())
            currentFamily = "fam-99"
            assertEquals(1800L, repo.observeItemDetail("item-v4", useAlternate = false).first()?.pendingDraft?.priceFen)
            assertEquals(2200L, repo.observeItemDetail("item-v4", useAlternate = true).first()?.pendingDraft?.priceFen)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migratesV5ToV6PreservingAllTablesAndSupportingLocalReminders() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "shengxin_migration_v5_v6_${UUID.randomUUID()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val nowMs = 1766640000000L
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            createV5Schema(rawDb)
            rawDb.execSQL(
                """
                INSERT INTO `products` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `brand`, `name`, `barcode`, `image`, `evidenceCardId`, `brandIcon`,
                    `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                    `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`
                ) VALUES
                    ('prod-v5', 'fam-5', $nowMs, 1, '妈妈', 0, '维达', '维达超韧抽纸', NULL, NULL, NULL, NULL, 3, 130, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `items` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `name`, `category`, `purchaseUnit`, `basis`,
                    `preferredProductId`, `alternateProductId`, `manualGood`, `manualUsual`, `manualRestock`
                ) VALUES
                    ('item-v5', 'fam-5', $nowMs, 2, '妈妈', 0, '维达超韧抽纸', 'TISSUE', '提', 'PER_100_PULLS', 'prod-v5', NULL, '1.55', '1.79', NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `purchases` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `itemId`, `productId`, `priceFen`, `quantity`, `unitPrice`, `date`, `store`, `recordedBy`,
                    `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                    `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`
                ) VALUES
                    ('pur-1', 'fam-5', $nowMs, 3, '妈妈', 0, 'item-v5', 'prod-v5', 4590, 1, '1.47', '2026-10-25', '山姆', '妈妈', 3, 130, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    ('pur-2', 'fam-5', ${nowMs + 10}, 4, '我', 0, 'item-v5', 'prod-v5', 4390, 1, '1.41', '2026-12-02', '京东自营', '我', 3, 130, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `sync_outbox` (`tableName`, `recordId`, `clientModifiedAt`, `deleted`, `payloadJson`, `queuedAt`)
                VALUES ('items', 'item-v5', $nowMs, 0, '{}', $nowMs)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `sync_metadata` (`key`, `value`)
                VALUES ('last_server_seq', '4')
                """.trimIndent()
            )
            rawDb.version = 5
        } finally {
            rawDb.close()
        }

        val migratedDb = Room.databaseBuilder(context, ShengxinDatabase::class.java, dbName)
            .addMigrations(
                ShengxinDatabase.MIGRATION_1_2,
                ShengxinDatabase.MIGRATION_2_3,
                ShengxinDatabase.MIGRATION_3_4,
                ShengxinDatabase.MIGRATION_4_5,
                ShengxinDatabase.MIGRATION_5_6,
                ShengxinDatabase.MIGRATION_6_7,
                ShengxinDatabase.MIGRATION_7_8,
            )
            .allowMainThreadQueries()
            .build()

        try {
            val repo = ShengxinRepository(migratedDb) { "fam-5" to "我" }
            val detail = repo.observeItemDetail("item-v5").first()
            assertNotNull(detail)
            assertEquals("维达超韧抽纸", detail.item.name)
            assertEquals(2, detail.purchases.size)
            assertEquals(4L, repo.getLastServerSeq())
            assertEquals(1, repo.getAllOutbox().size)
            assertTrue(migratedDb.localReminderDao().getAll().isEmpty())

            // 升级后可读写本机闹钟表，退出清理时一并清空
            val reminder = LocalReminderEntity(
                itemId = "item-v5",
                familyId = "fam-5",
                itemName = "维达超韧抽纸",
                restockDate = "2027-01-09",
                triggerAtMs = nowMs + 86_400_000L,
                snoozedUntilMs = null,
                snoozedForRestockDate = null,
                debugOverrideAtMs = null,
                firedAtMs = null,
                updatedAtMs = nowMs,
            )
            migratedDb.localReminderDao().upsert(reminder)
            assertEquals(reminder, migratedDb.localReminderDao().getByItemId("item-v5"))
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migratesV6ToV7PreservingRemindersAndMovingLegacyProductImageToLocalMediaTable() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "shengxin_migration_v6_v7_${UUID.randomUUID()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val nowMs = 1766640000000L
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            createV6Schema(rawDb)
            rawDb.execSQL(
                """
                INSERT INTO `products` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `brand`, `name`, `barcode`, `image`, `evidenceCardId`, `brandIcon`,
                    `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                    `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`
                ) VALUES
                    ('prod-legacy-img', 'fam-6', $nowMs, 1, '我', 0, '维达', '维达抽纸', NULL, '/data/user/0/app/files/thumbs/old.jpg', NULL, NULL, 3, 130, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    ('prod-no-img',     'fam-6', $nowMs, 2, '我', 0, '得宝', '得宝抽纸', NULL, NULL, 'tempo-soft', 'tempo.png', 4, 100, 18, NULL, NULL, NULL, NULL, NULL, NULL, NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `items` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `name`, `category`, `purchaseUnit`, `basis`,
                    `preferredProductId`, `alternateProductId`, `manualGood`, `manualUsual`, `manualRestock`
                ) VALUES
                    ('item-v6', 'fam-6', $nowMs, 3, '我', 0, '维达抽纸', 'TISSUE', '提', 'PER_100_PULLS', 'prod-legacy-img', NULL, '1.50', NULL, NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `local_reminders` (
                    `itemId`, `familyId`, `itemName`, `restockDate`, `triggerAtMs`,
                    `snoozedUntilMs`, `snoozedForRestockDate`, `debugOverrideAtMs`, `firedAtMs`, `updatedAtMs`
                ) VALUES
                    ('item-v6', 'fam-6', '维达抽纸', '2027-01-10', ${nowMs + 86_400_000L}, NULL, NULL, NULL, NULL, $nowMs)
                """.trimIndent()
            )
            rawDb.version = 6
        } finally {
            rawDb.close()
        }

        val migratedDb = Room.databaseBuilder(context, ShengxinDatabase::class.java, dbName)
            .addMigrations(
                ShengxinDatabase.MIGRATION_1_2,
                ShengxinDatabase.MIGRATION_2_3,
                ShengxinDatabase.MIGRATION_3_4,
                ShengxinDatabase.MIGRATION_4_5,
                ShengxinDatabase.MIGRATION_5_6,
                ShengxinDatabase.MIGRATION_6_7,
                ShengxinDatabase.MIGRATION_7_8,
            )
            .allowMainThreadQueries()
            .build()

        try {
            val repo = ShengxinRepository(migratedDb) { "fam-6" to "我" }
            // 旧版 products.image 的本机绝对路径已迁入 local_product_media 并标记 pendingUpload=true；
            // 同步表 products.image 暂保持原值，待上传成功后由 R6 改为 media:<id> 并入队同步
            assertEquals("/data/user/0/app/files/thumbs/old.jpg", migratedDb.productDao().getById("prod-legacy-img")?.image)
            val migratedMedia = migratedDb.localProductMediaDao().getByProductId("prod-legacy-img")
            assertNotNull(migratedMedia)
            assertEquals("/data/user/0/app/files/thumbs/old.jpg", migratedMedia.photoPath)
            assertTrue(migratedMedia.pendingUpload)
            assertNull(migratedDb.localProductMediaDao().getByProductId("prod-no-img"))

            // Repository 对外展示仍返回可读的本机图片路径，提醒表数据无损保留
            val summary = repo.observeItemSummaries().first().single()
            assertEquals("/data/user/0/app/files/thumbs/old.jpg", summary.preferredProduct?.image)
            assertEquals("2027-01-10", migratedDb.localReminderDao().getByItemId("item-v6")?.restockDate)

            // R6：旧图上传成功后，将 Product.image 改为 media:<id> 并作为一次 Product 修改进同步队列
            val enqueued = repo.markProductMediaUploaded("prod-legacy-img", "/data/user/0/app/files/thumbs/old.jpg")
            assertTrue(enqueued)
            assertEquals("media:prod-legacy-img", migratedDb.productDao().getById("prod-legacy-img")?.image)
            assertFalse(migratedDb.localProductMediaDao().getByProductId("prod-legacy-img")!!.pendingUpload)
            val productOutbox = repo.getAllOutbox().single { it.tableName == "products" && it.recordId == "prod-legacy-img" }
            assertTrue(productOutbox.payloadJson.contains("media:prod-legacy-img"))
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migratesV7ToV8PreservingDataAndAddingLocalEvidenceOpensTable() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "shengxin_migration_v7_v8_${UUID.randomUUID()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val nowMs = 1766640000000L
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            createV7Schema(rawDb)
            rawDb.execSQL(
                """
                INSERT INTO `products` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `brand`, `name`, `barcode`, `image`, `evidenceCardId`, `brandIcon`,
                    `spec_layers`, `spec_pulls`, `spec_packs`, `spec_packsPerUnit`, `spec_quantity`,
                    `spec_lengthMm`, `spec_widthMm`, `spec_grams`, `spec_milliliters`, `spec_pieces`
                ) VALUES
                    ('prod-v7', 'fam-7', $nowMs, 1, '我', 0, '维达', '维达抽纸', NULL, 'media:prod-v7', NULL, NULL, 3, 130, 24, NULL, NULL, NULL, NULL, NULL, NULL, NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `items` (
                    `id`, `familyId`, `clientModifiedAt`, `serverSeq`, `updatedBy`, `deleted`,
                    `name`, `category`, `purchaseUnit`, `basis`,
                    `preferredProductId`, `alternateProductId`, `manualGood`, `manualUsual`, `manualRestock`
                ) VALUES
                    ('item-v7', 'fam-7', $nowMs, 2, '我', 0, '维达抽纸', 'TISSUE', '提', 'PER_100_PULLS', 'prod-v7', NULL, '1.50', NULL, NULL)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `local_product_media` (`productId`, `photoPath`, `pendingUpload`, `remoteVersion`, `packagingPaths`)
                VALUES ('prod-v7', '/tmp/v7.jpg', 0, $nowMs, '')
                """.trimIndent()
            )
            rawDb.version = 7
        } finally {
            rawDb.close()
        }

        val migratedDb = Room.databaseBuilder(context, ShengxinDatabase::class.java, dbName)
            .addMigrations(
                ShengxinDatabase.MIGRATION_1_2,
                ShengxinDatabase.MIGRATION_2_3,
                ShengxinDatabase.MIGRATION_3_4,
                ShengxinDatabase.MIGRATION_4_5,
                ShengxinDatabase.MIGRATION_5_6,
                ShengxinDatabase.MIGRATION_6_7,
                ShengxinDatabase.MIGRATION_7_8,
            )
            .allowMainThreadQueries()
            .build()

        try {
            val repo = ShengxinRepository(migratedDb, userIdProvider = { "user-a" }) { "fam-7" to "我" }
            assertEquals("维达抽纸", repo.observeItemSummaries().first().single().item.name)
            assertEquals("/tmp/v7.jpg", migratedDb.localProductMediaDao().getByProductId("prod-v7")?.photoPath)
            assertTrue(migratedDb.localEvidenceOpenDao().getAll().isEmpty())

            val open = LocalEvidenceOpenEntity(
                productId = "prod-v7",
                evidenceType = "执行标准",
                openerUserId = "user-a",
                evidenceId = "ev-1",
                openedAt = nowMs,
                openedUrl = "https://openstd.samr.gov.cn/bzgk/gb/",
                openedNumber = "GB/T 20808-2022",
            )
            migratedDb.localEvidenceOpenDao().upsert(open)
            assertEquals(open, migratedDb.localEvidenceOpenDao().get("prod-v7", "执行标准", "user-a"))
            assertNull(migratedDb.localEvidenceOpenDao().get("prod-v7", "执行标准", "user-b"))

            repo.clearAllDataForLogout()
            assertTrue(migratedDb.localEvidenceOpenDao().getAll().isEmpty())
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun createV7Schema(db: SQLiteDatabase) {
        createV6Schema(db)
        db.execSQL("CREATE TABLE IF NOT EXISTS `local_product_media` (`productId` TEXT NOT NULL, `photoPath` TEXT, `pendingUpload` INTEGER NOT NULL, `remoteVersion` INTEGER, `packagingPaths` TEXT NOT NULL, PRIMARY KEY(`productId`))")
    }

    private fun createV6Schema(db: SQLiteDatabase) {
        createV5Schema(db)
        db.execSQL("CREATE TABLE IF NOT EXISTS `local_reminders` (`itemId` TEXT NOT NULL, `familyId` TEXT NOT NULL, `itemName` TEXT NOT NULL, `restockDate` TEXT NOT NULL, `triggerAtMs` INTEGER NOT NULL, `snoozedUntilMs` INTEGER, `snoozedForRestockDate` TEXT, `debugOverrideAtMs` INTEGER, `firedAtMs` INTEGER, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`itemId`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_reminders_familyId` ON `local_reminders` (`familyId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_reminders_triggerAtMs` ON `local_reminders` (`triggerAtMs`)")
    }

    private fun createV5Schema(db: SQLiteDatabase) {
        createV4Schema(db)
        db.execSQL("CREATE TABLE IF NOT EXISTS `sync_outbox` (`tableName` TEXT NOT NULL, `recordId` TEXT NOT NULL, `clientModifiedAt` INTEGER NOT NULL, `deleted` INTEGER NOT NULL, `payloadJson` TEXT NOT NULL, `queuedAt` INTEGER NOT NULL, PRIMARY KEY(`tableName`, `recordId`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_outbox_queuedAt` ON `sync_outbox` (`queuedAt`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `sync_metadata` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
    }

    private fun createV1Tables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `items` (`id` TEXT NOT NULL, `familyId` TEXT NOT NULL, `clientModifiedAt` INTEGER NOT NULL, `serverSeq` INTEGER, `updatedBy` TEXT NOT NULL, `deleted` INTEGER NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `purchaseUnit` TEXT NOT NULL, `basis` TEXT NOT NULL, `preferredProductId` TEXT, `alternateProductId` TEXT, `manualGood` TEXT, `manualUsual` TEXT, `manualRestock` TEXT, PRIMARY KEY(`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_items_familyId` ON `items` (`familyId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_items_deleted` ON `items` (`deleted`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `products` (`id` TEXT NOT NULL, `familyId` TEXT NOT NULL, `clientModifiedAt` INTEGER NOT NULL, `serverSeq` INTEGER, `updatedBy` TEXT NOT NULL, `deleted` INTEGER NOT NULL, `brand` TEXT NOT NULL, `name` TEXT NOT NULL, `barcode` TEXT, `image` TEXT, `evidenceCardId` TEXT, `brandIcon` TEXT, `spec_layers` INTEGER, `spec_pulls` INTEGER, `spec_packs` INTEGER, `spec_packsPerUnit` INTEGER, `spec_quantity` INTEGER, `spec_lengthMm` INTEGER, `spec_widthMm` INTEGER, `spec_grams` INTEGER, `spec_milliliters` INTEGER, `spec_pieces` INTEGER, PRIMARY KEY(`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_products_familyId` ON `products` (`familyId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_products_deleted` ON `products` (`deleted`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `quotes` (`id` TEXT NOT NULL, `familyId` TEXT NOT NULL, `clientModifiedAt` INTEGER NOT NULL, `serverSeq` INTEGER, `updatedBy` TEXT NOT NULL, `deleted` INTEGER NOT NULL, `itemId` TEXT NOT NULL, `productId` TEXT NOT NULL, `priceFen` INTEGER NOT NULL, `store` TEXT, `link` TEXT, `quotedAt` INTEGER NOT NULL, `recordedBy` TEXT NOT NULL, `spec_layers` INTEGER, `spec_pulls` INTEGER, `spec_packs` INTEGER, `spec_packsPerUnit` INTEGER, `spec_quantity` INTEGER, `spec_lengthMm` INTEGER, `spec_widthMm` INTEGER, `spec_grams` INTEGER, `spec_milliliters` INTEGER, `spec_pieces` INTEGER, PRIMARY KEY(`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_quotes_itemId` ON `quotes` (`itemId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_quotes_productId` ON `quotes` (`productId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_quotes_quotedAt` ON `quotes` (`quotedAt`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `evidence` (`id` TEXT NOT NULL, `familyId` TEXT NOT NULL, `clientModifiedAt` INTEGER NOT NULL, `serverSeq` INTEGER, `updatedBy` TEXT NOT NULL, `deleted` INTEGER NOT NULL, `productId` TEXT NOT NULL, `type` TEXT NOT NULL, `status` TEXT NOT NULL, `source` TEXT NOT NULL, `number` TEXT, `excerpt` TEXT, `sourceLink` TEXT, `officialOpenedAt` INTEGER, `checkedBy` TEXT, `checkedOn` TEXT, `notes` TEXT, PRIMARY KEY(`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_evidence_productId` ON `evidence` (`productId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `purchases` (`id` TEXT NOT NULL, `familyId` TEXT NOT NULL, `clientModifiedAt` INTEGER NOT NULL, `serverSeq` INTEGER, `updatedBy` TEXT NOT NULL, `deleted` INTEGER NOT NULL, `itemId` TEXT NOT NULL, `productId` TEXT NOT NULL, `priceFen` INTEGER NOT NULL, `quantity` INTEGER NOT NULL, `unitPrice` TEXT NOT NULL, `date` TEXT NOT NULL, `store` TEXT, `recordedBy` TEXT NOT NULL, `spec_layers` INTEGER, `spec_pulls` INTEGER, `spec_packs` INTEGER, `spec_packsPerUnit` INTEGER, `spec_quantity` INTEGER, `spec_lengthMm` INTEGER, `spec_widthMm` INTEGER, `spec_grams` INTEGER, `spec_milliliters` INTEGER, `spec_pieces` INTEGER, PRIMARY KEY(`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_purchases_itemId` ON `purchases` (`itemId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_purchases_productId` ON `purchases` (`productId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `local_quote_media` (`quoteId` TEXT NOT NULL, `screenshotPath` TEXT, PRIMARY KEY(`quoteId`))")
    }

    private fun createV3Schema(db: SQLiteDatabase) {
        createV1Tables(db)
        db.execSQL("CREATE TABLE IF NOT EXISTS `local_quote_drafts` (`itemId` TEXT NOT NULL, `productId` TEXT NOT NULL, `priceFen` INTEGER, `priceSuspicious` INTEGER NOT NULL, `priceSuspiciousReason` TEXT, `specSuspicious` TEXT NOT NULL, `store` TEXT, `link` TEXT, `screenshotPath` TEXT, `thumbnailPath` TEXT, `createdAt` INTEGER NOT NULL, `spec_layers` INTEGER, `spec_pulls` INTEGER, `spec_packs` INTEGER, `spec_packsPerUnit` INTEGER, `spec_quantity` INTEGER, `spec_lengthMm` INTEGER, `spec_widthMm` INTEGER, `spec_grams` INTEGER, `spec_milliliters` INTEGER, `spec_pieces` INTEGER, PRIMARY KEY(`itemId`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
        db.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, 'ac87c92207f5eba259b894c2120983c9')")
    }

    private fun createV4Schema(db: SQLiteDatabase) {
        createV1Tables(db)
        db.execSQL("CREATE TABLE IF NOT EXISTS `local_quote_drafts` (`itemId` TEXT NOT NULL, `productId` TEXT NOT NULL, `priceFen` INTEGER, `priceSuspicious` INTEGER NOT NULL, `priceSuspiciousReason` TEXT, `specSuspicious` TEXT NOT NULL, `store` TEXT, `link` TEXT, `screenshotPath` TEXT, `thumbnailPath` TEXT, `createdAt` INTEGER NOT NULL, `spec_layers` INTEGER, `spec_pulls` INTEGER, `spec_packs` INTEGER, `spec_packsPerUnit` INTEGER, `spec_quantity` INTEGER, `spec_lengthMm` INTEGER, `spec_widthMm` INTEGER, `spec_grams` INTEGER, `spec_milliliters` INTEGER, `spec_pieces` INTEGER, PRIMARY KEY(`itemId`, `productId`))")
    }
}
