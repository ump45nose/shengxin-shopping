package app.shengxin.shopping.ui

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Spec
import app.shengxin.core.UnitPriceResult
import app.shengxin.core.Verdict
import app.shengxin.core.unitPrice
import app.shengxin.shopping.data.ShengxinDatabase
import app.shengxin.shopping.data.ShengxinRepository
import app.shengxin.shopping.share.SharePayload
import app.shengxin.shopping.ui.screens.resolveHeroDisplay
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: ShengxinDatabase
    private lateinit var repository: ShengxinRepository
    private lateinit var viewModel: MainViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, ShengxinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        repository = ShengxinRepository(db)
        viewModel = MainViewModel(app, repository, ocrEngine = null)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun suspiciousShareOverExistingWaitQuoteHidesOldVerdictUntilConfirmed() = runTest(testDispatcher) {
        // C5.1 / R1：已有正式报价「等 ¥2.50/百抽」（60元 3层 100抽 24包）
        val item = repository.createItem(
            name = "Vinda",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.00"),
            manualUsual = BigDecimal("2.00"),
        )
        repository.saveQuote(
            itemId = item.id,
            productId = item.preferredProductId!!,
            priceFen = 6000L,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            store = "拼多多",
            link = null,
            screenshotPath = null,
            croppedProductImagePath = null,
        )

        // 分享多金额可疑文本（19.00 与 32.00 同屏，无明确实付关键词）
        viewModel.handleShare(
            SharePayload.Text(
                rawText = "维达抽纸 3层 100抽 24包\n¥19.00\n¥32.00",
                link = null,
                storeHint = "拼多多",
            )
        )
        viewModel.selectShareTargetItem(item.id)
        advanceUntilIdle()

        val detailBefore = repository.observeItemDetail(item.id).first()!!
        assertNotNull(detailBefore.pendingDraft)
        assertTrue(detailBefore.pendingDraft!!.priceSuspicious)
        assertEquals(6000L, detailBefore.latestQuote?.priceFen)

        val formalPrice = (unitPrice(
            detailBefore.latestQuote!!.priceFen,
            detailBefore.latestQuote!!.spec,
            item.basis,
        ) as UnitPriceResult.Ok).value
        val heroBefore = resolveHeroDisplay(
            hasPendingDraft = true,
            formalUnitPrice = formalPrice,
            goodLine = detailBefore.priceLines.goodLine,
            usual = detailBefore.priceLines.usual,
            basis = item.basis,
        )
        assertNull(heroBefore.unitPrice)
        assertNull(heroBefore.verdict)
        assertEquals("上次 ¥2.50/百抽 · 等", heroBefore.previousQuoteLine)

        // 只点确认后立即变为本次结论「囤 ¥0.79/百抽」
        viewModel.confirmDraft(
            itemId = item.id,
            useAlternate = false,
            priceFen = 1900L,
            spec = detailBefore.pendingDraft!!.spec,
            store = detailBefore.pendingDraft!!.store,
            link = detailBefore.pendingDraft!!.link,
            screenshotPath = detailBefore.pendingDraft!!.screenshotPath,
        )
        advanceUntilIdle()

        val detailAfter = repository.observeItemDetail(item.id).first()!!
        assertNull(detailAfter.pendingDraft)
        assertEquals(1900L, detailAfter.latestQuote?.priceFen)
        val confirmedPrice = (unitPrice(
            detailAfter.latestQuote!!.priceFen,
            detailAfter.latestQuote!!.spec,
            item.basis,
        ) as UnitPriceResult.Ok).value
        val heroAfter = resolveHeroDisplay(
            hasPendingDraft = false,
            formalUnitPrice = confirmedPrice,
            goodLine = detailAfter.priceLines.goodLine,
            usual = detailAfter.priceLines.usual,
            basis = item.basis,
        )
        assertEquals(Verdict.STOCK_UP, heroAfter.verdict)
        assertEquals("0.79", formatUnitPrice(heroAfter.unitPrice!!))
        assertNull(heroAfter.previousQuoteLine)
    }

    @Test
    fun missingPriceShareDoesNotAutoConfirmOnEditUntilExplicitConfirm() = runTest(testDispatcher) {
        // C5.2 / R1 + R2：已有正式报价「等」，分享缺价文本 -> 填价不自动生效 -> 点确认才生效
        val item = repository.createItem(
            name = "清风",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.00"),
            manualUsual = BigDecimal("2.00"),
        )
        repository.saveQuote(
            itemId = item.id,
            productId = item.preferredProductId!!,
            priceFen = 6000L,
            spec = Spec(layers = 4, pulls = 100, packs = 24),
            store = "拼多多",
            link = null,
            screenshotPath = null,
            croppedProductImagePath = null,
        )

        viewModel.handleShare(
            SharePayload.Text(
                rawText = "清风抽纸 4层 100抽 24包",
                link = null,
                storeHint = "拼多多",
            )
        )
        viewModel.selectShareTargetItem(item.id)
        advanceUntilIdle()

        val afterShare = repository.observeItemDetail(item.id).first()!!
        assertNotNull(afterShare.pendingDraft)
        assertNull(afterShare.pendingDraft!!.priceFen)
        assertEquals(6000L, afterShare.latestQuote?.priceFen)

        // 手填价格 7.60 元仅更新草稿，不自动写入正式报价
        viewModel.saveQuoteDraft(
            itemId = item.id,
            useAlternate = false,
            priceFen = 760L,
            priceSuspicious = false,
            spec = Spec(layers = 4, pulls = 100, packs = 24),
            suspiciousSpecFields = emptyMap(),
            store = "拼多多",
            link = null,
            screenshotPath = null,
        )
        advanceUntilIdle()

        val afterTyping = repository.observeItemDetail(item.id).first()!!
        assertEquals(760L, afterTyping.pendingDraft?.priceFen)
        assertEquals(6000L, afterTyping.latestQuote?.priceFen)

        // 点确认后才变为正式报价「囤 ¥0.32/百抽」
        viewModel.confirmDraft(
            itemId = item.id,
            useAlternate = false,
            priceFen = 760L,
            spec = Spec(layers = 4, pulls = 100, packs = 24),
            store = "拼多多",
            link = null,
            screenshotPath = null,
        )
        advanceUntilIdle()

        val afterConfirm = repository.observeItemDetail(item.id).first()!!
        assertNull(afterConfirm.pendingDraft)
        assertEquals(760L, afterConfirm.latestQuote?.priceFen)
        val summary = repository.observeItemSummaries().first().single()
        assertEquals(Verdict.STOCK_UP, summary.verdict)
    }

    @Test
    fun editingConfirmedQuoteAndLeavingOrRelaunchingKeepsFormalQuoteUnchanged() = runTest(testDispatcher) {
        // C5.3 & C5.4 / R2：改已确认报价包数后直接返回或重建 ViewModel（模拟杀进程），正式报价未变且草稿保留，可续改、可放弃
        val item = repository.createItem(
            name = "清风抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.00"),
            manualUsual = BigDecimal("2.00"),
        )
        repository.saveQuote(
            itemId = item.id,
            productId = item.preferredProductId!!,
            priceFen = 760L,
            spec = Spec(layers = 4, pulls = 100, packs = 24),
            store = "拼多多",
            link = "https://example.com/item",
            screenshotPath = "/tmp/qf.png",
            croppedProductImagePath = null,
        )

        viewModel.openItemDetail(item.id)
        // 把 24 包改到一半成 2 包后直接返回
        viewModel.saveQuoteDraft(
            itemId = item.id,
            useAlternate = false,
            priceFen = 760L,
            priceSuspicious = false,
            spec = Spec(layers = 4, pulls = 100, packs = 2),
            suspiciousSpecFields = emptyMap(),
            store = "拼多多",
            link = "https://example.com/item",
            screenshotPath = "/tmp/qf.png",
        )
        viewModel.handleBack()
        advanceUntilIdle()

        // 模拟杀掉 App 后重新拉起 ViewModel（复用同一个数据库）
        val relaunchedVm = MainViewModel(app, repository, ocrEngine = null)
        val summaryAfterRestart = repository.observeItemSummaries().first().single()
        assertTrue(summaryAfterRestart.hasPendingDraft)
        assertEquals(24, summaryAfterRestart.latestQuote?.spec?.packs)
        assertEquals(Verdict.STOCK_UP, summaryAfterRestart.verdict)

        val detailAfterRestart = repository.observeItemDetail(item.id).first()!!
        assertEquals(24, detailAfterRestart.latestQuote?.spec?.packs)
        assertEquals(2, detailAfterRestart.pendingDraft?.spec?.packs)

        // 续改草稿到 20 包，正式报价仍未变
        relaunchedVm.saveQuoteDraft(
            itemId = item.id,
            useAlternate = false,
            priceFen = 760L,
            priceSuspicious = false,
            spec = Spec(layers = 4, pulls = 100, packs = 20),
            suspiciousSpecFields = emptyMap(),
            store = "拼多多",
            link = "https://example.com/item",
            screenshotPath = "/tmp/qf.png",
        )
        advanceUntilIdle()
        val detailAfterResume = repository.observeItemDetail(item.id).first()!!
        assertEquals(20, detailAfterResume.pendingDraft?.spec?.packs)
        assertEquals(24, detailAfterResume.latestQuote?.spec?.packs)

        // 放弃草稿后恢复原正式报价 24 包
        relaunchedVm.discardDraft(item.id, useAlternate = false)
        advanceUntilIdle()
        val detailAfterDiscard = repository.observeItemDetail(item.id).first()!!
        assertNull(detailAfterDiscard.pendingDraft)
        assertEquals(24, detailAfterDiscard.latestQuote?.spec?.packs)
        assertEquals(760L, detailAfterDiscard.latestQuote?.priceFen)
    }

    @Test
    fun cleanFirstShareToNewItemStillAutoConfirmsInOneStep() = runTest(testDispatcher) {
        // C5.5：首次给新项分享识别清晰、无可疑的报价仍一步出结论，不落草稿
        val item = repository.createItem(
            name = "维达超韧抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.00"),
            manualUsual = BigDecimal("2.00"),
        )

        viewModel.handleShare(
            SharePayload.Text(
                rawText = "维达超韧抽纸 3层 100抽 24包\n实付 ¥19.00",
                link = "https://item.jd.com/1000123456.html",
                storeHint = "京东自营",
            )
        )
        viewModel.selectShareTargetItem(item.id)
        advanceUntilIdle()

        val detail = repository.observeItemDetail(item.id).first()!!
        assertNull(detail.pendingDraft)
        assertEquals(1900L, detail.latestQuote?.priceFen)
        assertEquals(Spec(layers = 3, pulls = 100, packs = 24), detail.latestQuote?.spec)
        val summary = repository.observeItemSummaries().first().single()
        assertEquals(Verdict.STOCK_UP, summary.verdict)
    }

    @Test
    fun preferredAndAlternateDraftsStayIsolatedAcrossEditsSharesRestartConfirmAndDiscard() = runTest(testDispatcher) {
        // C6.1 & C6.2 / R4：首选有未确认草稿时，切到备用输入价格并重启、各自确认或放弃、以及向一边分享新图均互不影响
        val item = repository.createItem(
            name = "888",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.00"),
            manualUsual = BigDecimal("2.00"),
        )

        // 首选收到可疑多金额分享（19 元 3层 100抽 24包）
        viewModel.handleShare(
            SharePayload.Text(
                rawText = "维达抽纸 3层 100抽 24包\n¥19.00\n¥32.00",
                link = "https://example.com/pref",
                storeHint = "拼多多",
            )
        )
        viewModel.selectShareTargetItem(item.id, useAlternate = false)
        advanceUntilIdle()

        // 切到备用只输入价格 5 元
        viewModel.switchProductSlot(useAlternate = true)
        viewModel.saveQuoteDraft(
            itemId = item.id,
            useAlternate = true,
            priceFen = 500L,
            priceSuspicious = false,
            spec = Spec(),
            suspiciousSpecFields = emptyMap(),
            store = null,
            link = null,
            screenshotPath = null,
        )
        advanceUntilIdle()

        // 切回首选：首选草稿完整还在
        viewModel.switchProductSlot(useAlternate = false)
        val prefBeforeKill = repository.observeItemDetail(item.id, useAlternate = false).first()!!
        val altBeforeKill = repository.observeItemDetail(item.id, useAlternate = true).first()!!
        assertEquals(1900L, prefBeforeKill.pendingDraft?.priceFen)
        assertEquals(Spec(layers = 3, pulls = 100, packs = 24), prefBeforeKill.pendingDraft?.spec)
        assertTrue(prefBeforeKill.pendingDraft?.priceSuspicious == true)
        assertEquals(500L, altBeforeKill.pendingDraft?.priceFen)

        // C6.2：模拟杀掉 App 再打开（重建 ViewModel，复用同一数据库），两份草稿都在
        val relaunchedVm = MainViewModel(app, repository, ocrEngine = null)
        val prefAfterKill = repository.observeItemDetail(item.id, useAlternate = false).first()!!
        val altAfterKill = repository.observeItemDetail(item.id, useAlternate = true).first()!!
        assertEquals(1900L, prefAfterKill.pendingDraft?.priceFen)
        assertEquals(Spec(layers = 3, pulls = 100, packs = 24), prefAfterKill.pendingDraft?.spec)
        assertEquals(500L, altAfterKill.pendingDraft?.priceFen)

        // 分享一张新的可疑截图到首选：只替换首选草稿，备用的 5 元草稿不动
        relaunchedVm.handleShare(
            SharePayload.Text(
                rawText = "维达抽纸 3层 100抽 24包\n¥18.00\n¥29.00",
                link = null,
                storeHint = "拼多多",
            )
        )
        relaunchedVm.selectShareTargetItem(item.id, useAlternate = false)
        advanceUntilIdle()
        assertEquals(1800L, repository.observeItemDetail(item.id, useAlternate = false).first()!!.pendingDraft?.priceFen)
        assertEquals(500L, repository.observeItemDetail(item.id, useAlternate = true).first()!!.pendingDraft?.priceFen)

        // 分享一张干净截图到首选自动确认：只清首选草稿并落首选正式报价，备用草稿仍保留
        relaunchedVm.handleShare(
            SharePayload.Text(
                rawText = "维达抽纸 3层 100抽 24包\n实付 ¥19.00",
                link = null,
                storeHint = "京东",
            )
        )
        relaunchedVm.selectShareTargetItem(item.id, useAlternate = false)
        advanceUntilIdle()
        val prefAfterCleanShare = repository.observeItemDetail(item.id, useAlternate = false).first()!!
        val altAfterCleanShare = repository.observeItemDetail(item.id, useAlternate = true).first()!!
        assertNull(prefAfterCleanShare.pendingDraft)
        assertEquals(1900L, prefAfterCleanShare.latestQuote?.priceFen)
        assertEquals(500L, altAfterCleanShare.pendingDraft?.priceFen)

        // 再次编辑首选进入草稿，然后只放弃首选：备用草稿仍保留
        relaunchedVm.saveQuoteDraft(
            itemId = item.id,
            useAlternate = false,
            priceFen = 1900L,
            priceSuspicious = false,
            spec = Spec(layers = 3, pulls = 100, packs = 12),
            suspiciousSpecFields = emptyMap(),
            store = "京东",
            link = null,
            screenshotPath = null,
        )
        advanceUntilIdle()
        relaunchedVm.discardDraft(item.id, useAlternate = false)
        advanceUntilIdle()
        val prefAfterDiscard = repository.observeItemDetail(item.id, useAlternate = false).first()!!
        val altAfterPrefDiscard = repository.observeItemDetail(item.id, useAlternate = true).first()!!
        assertNull(prefAfterDiscard.pendingDraft)
        assertEquals(24, prefAfterDiscard.latestQuote?.spec?.packs)
        assertEquals(500L, altAfterPrefDiscard.pendingDraft?.priceFen)

        // 补齐备用规格并确认备用：备用生效，首选报价不动
        relaunchedVm.confirmDraft(
            itemId = item.id,
            useAlternate = true,
            priceFen = 2400L,
            spec = Spec(layers = 4, pulls = 100, packs = 24),
            store = "拼多多",
            link = null,
            screenshotPath = null,
        )
        advanceUntilIdle()
        val prefFinal = repository.observeItemDetail(item.id, useAlternate = false).first()!!
        val altFinal = repository.observeItemDetail(item.id, useAlternate = true).first()!!
        assertNull(prefFinal.pendingDraft)
        assertNull(altFinal.pendingDraft)
        assertEquals(1900L, prefFinal.latestQuote?.priceFen)
        assertEquals(2400L, altFinal.latestQuote?.priceFen)
        assertEquals(false, repository.observeItemSummaries().first().single().hasPendingDraft)
    }

    @Test
    fun promoteAlternateToPreferredSwapsSlotsSwitchesTabToPreferredAndKeepsDrafts() = runTest(testDispatcher) {
        val item = repository.createItem(
            name = "维达抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.00"),
            manualUsual = BigDecimal("2.00"),
        )
        val originalPref = repository.ensureProductForSlot(item.id, useAlternate = false)!!
        val originalAlt = repository.ensureProductForSlot(item.id, useAlternate = true)!!

        repository.saveQuote(
            itemId = item.id,
            productId = originalPref.id,
            priceFen = 6000L,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            store = "拼多多",
            link = null,
            screenshotPath = null,
            croppedProductImagePath = null,
        )
        repository.saveQuote(
            itemId = item.id,
            productId = originalAlt.id,
            priceFen = 2100L,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            store = "京东",
            link = null,
            screenshotPath = null,
            croppedProductImagePath = null,
        )
        repository.upsertDraftForEdit(
            itemId = item.id,
            productId = originalPref.id,
            priceFen = 1900L,
            priceSuspicious = false,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            suspiciousSpecFields = emptyMap(),
            store = "拼多多",
            link = null,
            screenshotPath = null,
        )
        repository.upsertDraftForEdit(
            itemId = item.id,
            productId = originalAlt.id,
            priceFen = 500L,
            priceSuspicious = false,
            spec = Spec(),
            suspiciousSpecFields = emptyMap(),
            store = null,
            link = null,
            screenshotPath = null,
        )

        viewModel.openItemDetail(item.id, useAlternate = true)
        viewModel.promoteAlternateToPreferred(item.id)
        advanceUntilIdle()

        val screen = viewModel.uiState.value.screen as AppScreen.ItemDetail
        assertEquals(item.id, screen.itemId)
        assertEquals(false, screen.useAlternate)

        val prefAfter = repository.observeItemDetail(item.id, useAlternate = false).first()!!
        val altAfter = repository.observeItemDetail(item.id, useAlternate = true).first()!!
        assertEquals(originalAlt.id, prefAfter.item.preferredProductId)
        assertEquals(originalPref.id, prefAfter.item.alternateProductId)
        assertEquals(originalAlt.id, prefAfter.activeProduct?.id)
        assertEquals(2100L, prefAfter.latestQuote?.priceFen)
        assertEquals(500L, prefAfter.pendingDraft?.priceFen)

        assertEquals(originalPref.id, altAfter.activeProduct?.id)
        assertEquals(6000L, altAfter.latestQuote?.priceFen)
        assertEquals(1900L, altAfter.pendingDraft?.priceFen)
    }
}
