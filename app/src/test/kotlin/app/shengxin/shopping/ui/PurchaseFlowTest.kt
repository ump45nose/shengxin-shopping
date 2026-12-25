package app.shengxin.shopping.ui

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Spec
import app.shengxin.shopping.data.LOCAL_FAMILY_ID
import app.shengxin.shopping.data.ShengxinDatabase
import app.shengxin.shopping.data.ShengxinRepository
import app.shengxin.shopping.reminder.AlarmPlatform
import app.shengxin.shopping.reminder.ReminderNavigation
import app.shengxin.shopping.reminder.ReminderScheduler
import app.shengxin.shopping.share.SharePayload
import app.shengxin.shopping.sync.SyncTables
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PurchaseFlowTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: ShengxinDatabase
    private lateinit var repository: ShengxinRepository
    private lateinit var scheduler: ReminderScheduler
    private lateinit var viewModel: MainViewModel
    private val scheduledAlarms = linkedMapOf<String, Long>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, ShengxinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        scheduledAlarms.clear()
        val platform = object : AlarmPlatform {
            override fun canScheduleExactAlarms(): Boolean = true
            override fun scheduleExact(itemId: String, triggerAtMs: Long): Boolean {
                scheduledAlarms[itemId] = triggerAtMs
                return true
            }
            override fun cancel(itemId: String) { scheduledAlarms.remove(itemId) }
            override fun showNotification(itemId: String, title: String, body: String): Boolean = true
            override fun cancelNotification(itemId: String) {}
        }
        scheduler = ReminderScheduler(
            db = db,
            platform = platform,
            activeFamilyIdProvider = { LOCAL_FAMILY_ID },
        )
        repository = ShengxinRepository(
            db = db,
            onReminderDataChanged = { scheduler.rescheduleAll() },
            todayProvider = { LocalDate.of(2026, 12, 24) },
        )
        viewModel = MainViewModel(
            application = app,
            repository = repository,
            ocrEngine = null,
            syncManager = null,
            reminderScheduler = scheduler,
            isXiaomiDevice = false,
        )
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun loggingTwoPurchasesEnqueuesSyncUpdatesPriceLinesAndComputesRestock() = runTest(testDispatcher) {
        val item = repository.createItem(
            name = "维达超韧抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = null,
            manualUsual = null,
        )

        // 第 1 笔买入（10/25，1 提 ¥45.90，3层 130抽 24包）
        viewModel.savePurchase(
            itemId = item.id,
            useAlternate = false,
            priceFen = 4590L,
            quantity = 1,
            date = LocalDate.of(2026, 10, 25),
            store = "山姆",
            spec = Spec(layers = 3, pulls = 130, packs = 24),
        )
        advanceUntilIdle()

        val outboxAfter1 = repository.getAllOutbox().filter { it.tableName == SyncTables.PURCHASES }
        assertEquals(1, outboxAfter1.size)
        val summaryAfter1 = repository.observeItemSummaries().first().single()
        assertNull(summaryAfter1.restockEstimate)
        assertNull(summaryAfter1.priceLines.goodLine)

        // 第 2 笔买入（12/02，囤 2 提 ¥87.80 -> 单价仍为 ¥1.41/百抽，补货日应顺延 38*2 = 76 天 -> 2027-02-16）
        viewModel.savePurchase(
            itemId = item.id,
            useAlternate = false,
            priceFen = 8780L,
            quantity = 2,
            date = LocalDate.of(2026, 12, 2),
            store = "京东自营",
            spec = Spec(layers = 3, pulls = 130, packs = 24),
        )
        advanceUntilIdle()

        val outboxAfter2 = repository.getAllOutbox().filter { it.tableName == SyncTables.PURCHASES }
        assertEquals(2, outboxAfter2.size)

        val summaryAfter2 = repository.observeItemSummaries().first().single()
        assertNotNull(summaryAfter2.restockEstimate)
        assertEquals(LocalDate.of(2027, 2, 16), summaryAfter2.restockEstimate!!.restockDate)
        assertEquals(38, summaryAfter2.restockEstimate!!.averageIntervalDays)
        assertNotNull(summaryAfter2.priceLines.goodLine)
        assertNotNull(summaryAfter2.priceLines.usual)

        val detailAfter2 = repository.observeItemDetail(item.id).first()!!
        assertEquals(2, detailAfter2.purchases.size)
        assertEquals("1.41", formatUnitPrice(detailAfter2.purchases.first().unitPrice))
        assertEquals(LocalDate.of(2027, 2, 16), detailAfter2.restockEstimate?.restockDate)
        assertTrue(item.id in scheduledAlarms)

        // 软删除其中一笔后，同步队列带 deleted=true 且补货日回到空
        val targetId = detailAfter2.purchases.first().id
        viewModel.deletePurchase(targetId)
        advanceUntilIdle()

        val deletedOutbox = repository.getAllOutbox().first { it.tableName == SyncTables.PURCHASES && it.recordId == targetId }
        assertTrue(deletedOutbox.deleted)
        assertNull(repository.observeItemSummaries().first().single().restockEstimate)
        assertFalse(item.id in scheduledAlarms)
    }

    @Test
    fun orderSharePurchaseModeDoesNotOverwriteExistingQuoteOrDraftAndQuotePathUnchanged() = runTest(testDispatcher) {
        val item = repository.createItem(
            name = "维达超韧抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.55"),
            manualUsual = BigDecimal("1.79"),
        )
        repository.saveQuote(
            itemId = item.id,
            productId = item.preferredProductId!!,
            priceFen = 4590L,
            spec = Spec(layers = 3, pulls = 130, packs = 24),
            store = "京东自营",
            link = "https://item.jd.com/1000123456.html",
            screenshotPath = null,
            croppedProductImagePath = null,
        )

        // 分享订单截图文本，切到「这是买入（记一笔）」模式
        viewModel.handleShare(
            SharePayload.Text(
                rawText = "维达抽纸 3层 130抽 24包\n优惠 ¥8.00 实付 ¥43.90",
                link = null,
                storeHint = "京东自营",
            )
        )
        assertIs<AppScreen.SharePick>(viewModel.uiState.value.screen)
        viewModel.setSharePurchaseMode(true)
        viewModel.selectShareTargetItem(item.id)
        advanceUntilIdle()

        val logScreen = assertIs<AppScreen.PurchaseLog>(viewModel.uiState.value.screen)
        assertEquals(item.id, logScreen.itemId)
        assertEquals(4390L, logScreen.prefill?.priceFen)
        assertTrue(logScreen.prefill?.priceSuspicious == true)

        // 原正式报价与草稿完全不受影响
        val detailDuringOrder = repository.observeItemDetail(item.id).first()!!
        assertEquals(4590L, detailDuringOrder.latestQuote?.priceFen)
        assertNull(detailDuringOrder.pendingDraft)

        // 保存记一笔只写 Purchase，不覆盖 Quote
        viewModel.savePurchase(
            itemId = item.id,
            useAlternate = false,
            priceFen = 4390L,
            quantity = 1,
            date = LocalDate.of(2026, 12, 23),
            store = "京东自营",
            spec = Spec(layers = 3, pulls = 130, packs = 24),
        )
        advanceUntilIdle()
        val detailAfterOrder = repository.observeItemDetail(item.id).first()!!
        assertEquals(1, detailAfterOrder.purchases.size)
        assertEquals(4590L, detailAfterOrder.latestQuote?.priceFen)

        // 回归验证：再次分享普通报价截图（默认报价模式），仍走阶段 1 路径直接更新报价
        viewModel.handleShare(
            SharePayload.Text(
                rawText = "维达抽纸 3层 130抽 24包\n券后价 ¥39.90",
                link = null,
                storeHint = "京东自营",
            )
        )
        viewModel.selectShareTargetItem(item.id)
        advanceUntilIdle()
        val detailScreen = assertIs<AppScreen.ItemDetail>(viewModel.uiState.value.screen)
        assertEquals(item.id, detailScreen.itemId)
        assertEquals(3990L, repository.observeItemDetail(item.id).first()!!.latestQuote?.priceFen)
    }

    @Test
    fun notificationNavigationOpensDetailOrPurchaseLog() = runTest(testDispatcher) {
        val item = repository.createItem(
            name = "蓝月亮洗衣液",
            category = Category.LAUNDRY,
            purchaseUnit = "瓶",
            basis = CompareBasis.PER_ML,
            manualGood = null,
            manualUsual = null,
        )

        viewModel.handleReminderNavigation(ReminderNavigation.OpenItem(item.id))
        val detailScreen = assertIs<AppScreen.ItemDetail>(viewModel.uiState.value.screen)
        assertEquals(item.id, detailScreen.itemId)

        viewModel.handleReminderNavigation(ReminderNavigation.OpenPurchaseLog(item.id))
        val logScreen = assertIs<AppScreen.PurchaseLog>(viewModel.uiState.value.screen)
        assertEquals(item.id, logScreen.itemId)
    }
}
