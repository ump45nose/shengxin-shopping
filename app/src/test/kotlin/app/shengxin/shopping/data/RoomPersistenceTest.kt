package app.shengxin.shopping.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Evidence
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.Field
import app.shengxin.core.ParsedQuote
import app.shengxin.core.Purchase
import app.shengxin.core.Spec
import app.shengxin.core.SpecField
import app.shengxin.core.Verdict
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomPersistenceTest {
    private lateinit var db: ShengxinDatabase
    private lateinit var repository: ShengxinRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            ShengxinDatabase::class.java,
        ).allowMainThreadQueries().build()
        repository = ShengxinRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun roundTripsItemProductQuoteAndLocalMediaWithSyncFields() = runTest {
        val created = repository.createItem(
            name = "维达超韧抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.55"),
            manualUsual = BigDecimal("1.79"),
        )

        assertEquals("local", created.familyId)
        assertNull(created.serverSeq)
        assertNotNull(created.preferredProductId)

        val spec = Spec(
            layers = 3,
            pulls = 130,
            packs = 24,
            lengthMm = 195,
            widthMm = 133,
        )
        val quote = repository.saveQuote(
            itemId = created.id,
            productId = created.preferredProductId!!,
            priceFen = 4590L,
            spec = spec,
            store = "京东自营",
            link = "https://item.jd.com/1000123456.html",
            screenshotPath = "/tmp/fake-shot.jpg",
            croppedProductImagePath = "/tmp/fake-thumb.jpg",
        )

        val rows = repository.observeItemSummaries().first()
        assertEquals(1, rows.size)
        val summary = rows.first()
        assertEquals("维达超韧抽纸", summary.item.name)
        assertEquals(Verdict.STOCK_UP, summary.verdict)
        assertEquals(EvidenceSummary.UNKNOWN, summary.evidenceSummary)
        assertEquals("/tmp/fake-thumb.jpg", summary.preferredProduct?.image)

        val detail = repository.observeItemDetail(created.id).first()
        assertNotNull(detail)
        assertEquals(quote.id, detail.latestQuote?.id)
        assertEquals(4590L, detail.latestQuote?.priceFen)
        assertEquals(spec, detail.latestQuote?.spec)
        assertEquals("https://item.jd.com/1000123456.html", detail.latestQuote?.link)
        assertEquals("/tmp/fake-shot.jpg", detail.screenshotPath)
    }

    @Test
    fun omitsVerdictWhenNoGoodLineIsConfigured() = runTest {
        val created = repository.createItem(
            name = "清风抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = null,
            manualUsual = null,
        )
        repository.saveQuote(
            itemId = created.id,
            productId = created.preferredProductId!!,
            priceFen = 3120L,
            spec = Spec(layers = 3, pulls = 130, packs = 24),
            store = null,
            link = null,
            screenshotPath = null,
            croppedProductImagePath = null,
        )

        val summary = repository.observeItemSummaries().first().single()
        assertNotNull(summary.unitPrice)
        assertNull(summary.verdict)
    }

    @Test
    fun persistsEvidenceAndPurchaseSyncTablesCompletely() = runTest {
        val item = repository.createItem(
            name = "云南白药牙膏",
            category = Category.TOOTHPASTE,
            purchaseUnit = "支",
            basis = CompareBasis.PER_GRAM,
            manualGood = null,
            manualUsual = null,
        )
        val productId = item.preferredProductId!!
        val now = Instant.ofEpochMilli(1766500000000L)
        val evidence = Evidence(
            updatedBy = "我",
            clientModifiedAt = now,
            productId = productId,
            type = "执行标准",
            status = EvidenceStatus.VERIFIED,
            source = EvidenceSource.PACKAGING,
            number = "GB/T 8372",
            excerpt = "执行标准 GB/T 8372",
            sourceLink = "https://openstd.samr.gov.cn",
            officialOpenedAt = now,
            checkedBy = "我",
            checkedOn = LocalDate.of(2026, 12, 24),
            notes = "核对一致",
        )
        db.evidenceDao().upsert(evidence.toEntity())

        val purchase = Purchase(
            updatedBy = "我",
            clientModifiedAt = now,
            itemId = item.id,
            productId = productId,
            spec = Spec(grams = 210),
            priceFen = 2100L,
            quantity = 1,
            unitPrice = BigDecimal("0.10"),
            date = LocalDate.of(2026, 12, 20),
            store = "京东",
        )
        db.purchaseDao().upsert(purchase.toEntity())

        val storedEvidence = db.evidenceDao().observeByProduct(productId).first().single().toCore()
        val storedPurchase = db.purchaseDao().observeByItem(item.id).first().single().toCore()
        assertEquals(evidence, storedEvidence)
        assertEquals(purchase, storedPurchase)

        repository.deleteItem(item.id)
        assertTrue(repository.observeItemSummaries().first().isEmpty())
    }

    @Test
    fun preservesQuoteWhenUpdatingLinkOnExistingQuote() = runTest {
        val item = repository.createItem(
            name = "维达抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.00"),
            manualUsual = BigDecimal("1.30"),
        )
        val productId = item.preferredProductId!!
        val original = repository.saveQuote(
            itemId = item.id,
            productId = productId,
            priceFen = 1750L,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            store = "拼多多",
            link = null,
            screenshotPath = "/tmp/s1.jpg",
            croppedProductImagePath = null,
        )

        val latest = repository.getLatestQuote(item.id, productId)
        assertEquals(original.id, latest?.id)

        repository.saveQuote(
            itemId = item.id,
            productId = productId,
            priceFen = latest!!.priceFen,
            spec = latest.spec,
            store = latest.store,
            link = "https://example.com/",
            screenshotPath = null,
            croppedProductImagePath = null,
            existingQuoteId = latest.id,
        )

        val detail = repository.observeItemDetail(item.id).first()
        assertEquals(1750L, detail?.latestQuote?.priceFen)
        assertEquals("https://example.com/", detail?.latestQuote?.link)
        assertEquals("/tmp/s1.jpg", detail?.screenshotPath)
    }

    @Test
    fun suspiciousDraftDoesNotAffectFormalQuoteOrVerdictUntilConfirmed() = runTest {
        val item = repository.createItem(
            name = "清风抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("0.73"),
            manualUsual = BigDecimal("0.90"),
        )
        val productId = item.preferredProductId!!
        val original = repository.saveQuote(
            itemId = item.id,
            productId = productId,
            priceFen = 2159L,
            spec = Spec(layers = 4, pulls = 100, packs = 24),
            store = "京东",
            link = "https://item.jd.com/1.html",
            screenshotPath = "/tmp/jd29.jpg",
            croppedProductImagePath = "/tmp/thumb1.jpg",
        )

        repository.saveDraft(
            itemId = item.id,
            productId = productId,
            priceFen = 858L,
            priceSuspicious = true,
            priceSuspiciousReason = "附近有优惠、原价或整单金额",
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            suspiciousSpecFields = emptyMap(),
            store = "拼多多",
            link = null,
            screenshotPath = "/tmp/c26.jpg",
            thumbnailPath = "/tmp/thumb26.jpg",
        )

        // 同步表 quotes 仍只有原正式报价，未写入未确认的可疑草稿
        val quotesBeforeConfirm = db.quoteDao().observeByItem(item.id).first()
        assertEquals(1, quotesBeforeConfirm.size)
        assertEquals(original.id, quotesBeforeConfirm.single().id)
        assertEquals(2159L, quotesBeforeConfirm.single().priceFen)

        // 清单和详情继续按上一条正式报价显示，并带有待确认草稿标记
        val summary = repository.observeItemSummaries().first().single()
        assertEquals(Verdict.BUY, summary.verdict)
        assertEquals(2159L, summary.latestQuote?.priceFen)
        assertTrue(summary.hasPendingDraft)

        val detail = repository.observeItemDetail(item.id).first()
        assertNotNull(detail)
        assertEquals(2159L, detail.latestQuote?.priceFen)
        assertEquals(858L, detail.pendingDraft?.priceFen)
        assertTrue(detail.pendingDraft?.priceSuspicious == true)

        // 用户确认草稿后，才正式写入 quotes 并清掉草稿
        val promoted = repository.promoteDraft(
            itemId = item.id,
            productId = productId,
            priceFen = 858L,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            store = "拼多多",
            link = null,
        )
        assertNotNull(promoted)
        assertEquals("https://item.jd.com/1.html", promoted.link)

        val summaryAfter = repository.observeItemSummaries().first().single()
        assertEquals(Verdict.STOCK_UP, summaryAfter.verdict)
        assertEquals(858L, summaryAfter.latestQuote?.priceFen)
        assertFalse(summaryAfter.hasPendingDraft)

        val detailAfter = repository.observeItemDetail(item.id).first()
        assertNull(detailAfter?.pendingDraft)
        assertEquals("/tmp/c26.jpg", detailAfter?.screenshotPath)
    }

    @Test
    fun discardingIncompleteDraftWritesNoQuoteAndKeepsPreviousLatest() = runTest {
        val item = repository.createItem(
            name = "抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("0.73"),
            manualUsual = BigDecimal("0.90"),
        )
        val productId = item.preferredProductId!!
        repository.saveQuote(
            itemId = item.id,
            productId = productId,
            priceFen = 2159L,
            spec = Spec(layers = 4, pulls = 100, packs = 24),
            store = "京东",
            link = null,
            screenshotPath = "/tmp/jd.jpg",
            croppedProductImagePath = "/tmp/thumb-jd.jpg",
        )

        val draft = repository.saveDraft(
            itemId = item.id,
            productId = productId,
            priceFen = null,
            priceSuspicious = false,
            priceSuspiciousReason = null,
            spec = Spec(),
            suspiciousSpecFields = emptyMap(),
            store = null,
            link = null,
            screenshotPath = "/tmp/unreadable.jpg",
            thumbnailPath = "/tmp/thumb-unreadable.jpg",
        )

        // 未完成时仅改草稿，不写 0 元报价
        repository.updateDraft(
            itemId = item.id,
            productId = productId,
            priceFen = 1990L,
            priceSuspicious = false,
            spec = Spec(layers = 3),
            suspiciousSpecFields = emptyMap(),
        )
        val quotesDuringDraft = db.quoteDao().observeByItem(item.id).first()
        assertEquals(1, quotesDuringDraft.size)
        assertEquals(2159L, quotesDuringDraft.single().priceFen)
        val updatedDraft = repository.observeItemDetail(item.id).first()?.pendingDraft
        assertEquals(draft.createdAt, updatedDraft?.createdAt)
        assertEquals(1990L, updatedDraft?.priceFen)

        // 放弃草稿：删除草稿，不写任何 Quote，旧报价仍是最新且主图未被覆盖
        repository.discardDraft(item.id, productId)

        val quotesAfterDiscard = db.quoteDao().observeByItem(item.id).first()
        assertEquals(1, quotesAfterDiscard.size)
        assertEquals(2159L, quotesAfterDiscard.single().priceFen)

        val summary = repository.observeItemSummaries().first().single()
        assertFalse(summary.hasPendingDraft)
        assertEquals(2159L, summary.latestQuote?.priceFen)
        assertEquals("/tmp/thumb-jd.jpg", summary.preferredProduct?.image)

        val detail = repository.observeItemDetail(item.id).first()
        assertNull(detail?.pendingDraft)
        assertEquals(2159L, detail?.latestQuote?.priceFen)
        assertEquals("/tmp/jd.jpg", detail?.screenshotPath)
    }

    @Test
    fun checksAutoConfirmabilityStrictly() {
        val clean = ParsedQuote(
            price = Field(1750L, suspicious = false),
            spec = mapOf(
                SpecField.LAYERS to Field(3),
                SpecField.PULLS to Field(100),
                SpecField.PACKS to Field(24),
            ),
            link = null,
        )
        assertTrue(isAutoConfirmable(clean, CompareBasis.PER_100_PULLS))

        val suspiciousPrice = clean.copy(price = Field(858L, suspicious = true, reason = "优惠同屏"))
        assertFalse(isAutoConfirmable(suspiciousPrice, CompareBasis.PER_100_PULLS))

        val missingPrice = clean.copy(price = null)
        assertFalse(isAutoConfirmable(missingPrice, CompareBasis.PER_100_PULLS))

        val missingSpec = clean.copy(spec = mapOf(SpecField.LAYERS to Field(3), SpecField.PULLS to Field(100)))
        assertFalse(isAutoConfirmable(missingSpec, CompareBasis.PER_100_PULLS))

        val suspiciousBundle = ParsedQuote(
            price = Field(1149L, suspicious = false),
            spec = mapOf(
                SpecField.QUANTITY to Field(6, suspicious = true, reason = "缺每提或每箱包数"),
                SpecField.PULLS to Field(210),
            ),
            link = null,
        )
        assertFalse(isAutoConfirmable(suspiciousBundle, CompareBasis.PER_100_PULLS))

        val suspiciousPacksOnWipes = ParsedQuote(
            price = Field(1511L, suspicious = false),
            spec = mapOf(
                SpecField.PIECES to Field(80),
                SpecField.PACKS to Field(5, suspicious = true, reason = "请确认所选规格的包数"),
            ),
            link = null,
        )
        assertFalse(isAutoConfirmable(suspiciousPacksOnWipes, CompareBasis.PER_PIECE))
        assertEquals(
            mapOf(SpecField.PACKS to "请确认所选规格的包数"),
            extractSuspiciousSpecFields(suspiciousPacksOnWipes, CompareBasis.PER_PIECE),
        )

        val suspiciousLayersOnTissue = clean.copy(
            spec = clean.spec + (SpecField.LAYERS to Field(3, suspicious = true, reason = "有多种规格")),
        )
        assertFalse(isAutoConfirmable(suspiciousLayersOnTissue, CompareBasis.PER_100_PULLS))

        val irrelevantSpecSuspicious = ParsedQuote(
            price = Field(1511L, suspicious = false),
            spec = mapOf(
                SpecField.PIECES to Field(80),
                SpecField.PACKS to Field(1),
                SpecField.PULLS to Field(80, suspicious = true, reason = "有多种规格"),
            ),
            link = null,
        )
        assertTrue(isAutoConfirmable(irrelevantSpecSuspicious, CompareBasis.PER_PIECE))
        assertTrue(extractSuspiciousSpecFields(irrelevantSpecSuspicious, CompareBasis.PER_PIECE).isEmpty())
    }

    @Test
    fun suspiciousSpecFieldDoesNotAutoConfirmAndPersistsUntilConfirmed() = runTest {
        val item = repository.createItem(
            name = "得宝纯水湿巾",
            category = Category.WIPES,
            purchaseUnit = "包",
            basis = CompareBasis.PER_PIECE,
            manualGood = BigDecimal("0.04"),
            manualUsual = BigDecimal("0.05"),
        )
        val productId = item.preferredProductId!!

        // 模拟样本 05：价格与包数均可疑（1至5包），且包含与湿巾无关的抽数字段
        val parsed = ParsedQuote(
            price = Field(1511L, suspicious = true, reason = "促销价格或小数点需确认"),
            spec = mapOf(
                SpecField.PIECES to Field(80, suspicious = false),
                SpecField.PACKS to Field(5, suspicious = true, reason = "请确认所选规格的包数"),
                SpecField.PULLS to Field(80, suspicious = true, reason = "有多种规格"),
            ),
            link = null,
        )
        assertFalse(isAutoConfirmable(parsed, item.basis))
        val suspiciousSpecs = extractSuspiciousSpecFields(parsed, item.basis)
        assertEquals(mapOf(SpecField.PACKS to "请确认所选规格的包数"), suspiciousSpecs)

        // 只存草稿，不写正式 Quote
        repository.saveDraft(
            itemId = item.id,
            productId = productId,
            priceFen = parsed.price?.value,
            priceSuspicious = parsed.price?.suspicious == true,
            priceSuspiciousReason = parsed.price?.reason,
            spec = Spec.from(parsed.spec),
            suspiciousSpecFields = suspiciousSpecs,
            store = "拼多多",
            link = null,
            screenshotPath = "/tmp/pdd-05.png",
            thumbnailPath = "/tmp/thumb-05.png",
        )

        assertTrue(db.quoteDao().observeByItem(item.id).first().isEmpty())
        val summaryBefore = repository.observeItemSummaries().first().single()
        assertTrue(summaryBefore.hasPendingDraft)
        assertNull(summaryBefore.latestQuote)
        assertNull(summaryBefore.verdict)

        val detailBefore = repository.observeItemDetail(item.id).first()
        assertNotNull(detailBefore?.pendingDraft)
        assertTrue(detailBefore!!.pendingDraft!!.priceSuspicious)
        assertEquals(
            mapOf(SpecField.PACKS to "请确认所选规格的包数"),
            detailBefore.pendingDraft!!.suspiciousSpecFields,
        )

        // 仅改过价格时，包数依然可疑，仍保留为草稿不生成正式报价
        repository.updateDraft(
            itemId = item.id,
            productId = productId,
            priceFen = 1511L,
            priceSuspicious = false,
            spec = Spec(pieces = 80, packs = 5),
            suspiciousSpecFields = suspiciousSpecs,
        )
        assertTrue(db.quoteDao().observeByItem(item.id).first().isEmpty())
        val detailAfterPriceOnly = repository.observeItemDetail(item.id).first()
        assertFalse(detailAfterPriceOnly!!.pendingDraft!!.priceSuspicious)
        assertEquals(
            mapOf(SpecField.PACKS to "请确认所选规格的包数"),
            detailAfterPriceOnly.pendingDraft!!.suspiciousSpecFields,
        )

        // 用户确认全部可疑字段后，才写入正式 Quote 并清掉草稿
        val promoted = repository.promoteDraft(
            itemId = item.id,
            productId = productId,
            priceFen = 1511L,
            spec = Spec(pieces = 80, packs = 5),
            store = "拼多多",
            link = null,
        )
        assertNotNull(promoted)
        assertEquals(1, db.quoteDao().observeByItem(item.id).first().size)
        val summaryAfter = repository.observeItemSummaries().first().single()
        assertFalse(summaryAfter.hasPendingDraft)
        assertEquals(1511L, summaryAfter.latestQuote?.priceFen)
        assertEquals(5, summaryAfter.latestQuote?.spec?.packs)
        assertEquals(Verdict.STOCK_UP, summaryAfter.verdict)
    }

    @Test
    fun isolatesPreferredAndAlternateSlotsAndFlagsUseAlternate() = runTest {
        val item = repository.createItem(
            name = "面巾纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_SQUARE_METER_SINGLE_LAYER,
            manualGood = null,
            manualUsual = null,
        )
        val preferred = repository.ensureProductForSlot(item.id, useAlternate = false)!!
        val alternate = repository.ensureProductForSlot(item.id, useAlternate = true)!!

        repository.saveQuote(
            itemId = item.id,
            productId = preferred.id,
            priceFen = 5837L,
            spec = Spec(layers = 3, pulls = 100, packs = 60, lengthMm = 195, widthMm = 133),
            store = null,
            link = null,
            screenshotPath = null,
            croppedProductImagePath = null,
        )
        repository.saveDraft(
            itemId = item.id,
            productId = preferred.id,
            priceFen = 858L,
            priceSuspicious = true,
            priceSuspiciousReason = "可疑",
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            suspiciousSpecFields = emptyMap(),
            store = null,
            link = null,
            screenshotPath = null,
            thumbnailPath = null,
        )
        repository.saveQuote(
            itemId = item.id,
            productId = alternate.id,
            priceFen = 1149L,
            spec = Spec(layers = 4, pulls = 210, packs = 12, lengthMm = 170, widthMm = 154),
            store = null,
            link = null,
            screenshotPath = null,
            croppedProductImagePath = null,
        )

        val prefDetail = repository.observeItemDetail(item.id, useAlternate = false).first()
        val altDetail = repository.observeItemDetail(item.id, useAlternate = true).first()

        assertNotNull(prefDetail)
        assertNotNull(altDetail)
        assertFalse(prefDetail.useAlternate)
        assertEquals(5837L, prefDetail.latestQuote?.priceFen)
        assertEquals(858L, prefDetail.pendingDraft?.priceFen)

        assertTrue(altDetail.useAlternate)
        assertEquals(1149L, altDetail.latestQuote?.priceFen)
        assertNull(altDetail.pendingDraft)
    }

    @Test
    fun editingConfirmedQuoteCreatesDraftWithoutMutatingFormalQuoteUntilConfirmed() = runTest {
        val item = repository.createItem(
            name = "清风抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.00"),
            manualUsual = BigDecimal("2.00"),
        )
        val productId = item.preferredProductId!!
        val formal = repository.saveQuote(
            itemId = item.id,
            productId = productId,
            priceFen = 760L,
            spec = Spec(layers = 4, pulls = 100, packs = 24),
            store = "拼多多",
            link = "https://mobile.yangkeduo.com/goods.html?goods_id=1",
            screenshotPath = "/tmp/qf.png",
            croppedProductImagePath = "/tmp/qf-thumb.png",
        )

        // R2：改动已确认报价的包数（24 -> 2）进入草稿态，不改动正式 Quote
        val firstEdit = repository.upsertDraftForEdit(
            itemId = item.id,
            productId = productId,
            priceFen = 760L,
            priceSuspicious = false,
            spec = Spec(layers = 4, pulls = 100, packs = 2),
            suspiciousSpecFields = emptyMap(),
            store = formal.store,
            link = formal.link,
            screenshotPath = "/tmp/qf.png",
        )

        val quotesDuringEdit = db.quoteDao().observeByItem(item.id).first()
        assertEquals(1, quotesDuringEdit.size)
        assertEquals(24, quotesDuringEdit.single().spec.packs)

        val summaryDuringEdit = repository.observeItemSummaries().first().single()
        assertTrue(summaryDuringEdit.hasPendingDraft)
        assertEquals(24, summaryDuringEdit.latestQuote?.spec?.packs)
        assertEquals(Verdict.STOCK_UP, summaryDuringEdit.verdict)

        // 续改草稿（2 -> 12）保持同一草稿时间与元数据，仍不写入 quotes
        val secondEdit = repository.upsertDraftForEdit(
            itemId = item.id,
            productId = productId,
            priceFen = 760L,
            priceSuspicious = false,
            spec = Spec(layers = 4, pulls = 100, packs = 12),
            suspiciousSpecFields = emptyMap(),
            store = null,
            link = null,
            screenshotPath = null,
        )
        assertEquals(firstEdit.createdAt, secondEdit.createdAt)
        assertEquals("拼多多", secondEdit.store)
        assertEquals("/tmp/qf.png", secondEdit.screenshotPath)
        assertEquals(1, db.quoteDao().observeByItem(item.id).first().size)

        // 点「确认」后正式生效，保留商店/链接/截图并清除草稿
        val confirmed = repository.confirmEditDraft(
            itemId = item.id,
            productId = productId,
            priceFen = 760L,
            spec = Spec(layers = 4, pulls = 100, packs = 12),
            store = "拼多多",
            link = formal.link,
            screenshotPath = "/tmp/qf.png",
        )
        assertNotNull(confirmed)
        assertEquals(12, confirmed.spec.packs)

        val detailAfter = repository.observeItemDetail(item.id).first()
        assertNotNull(detailAfter)
        assertNull(detailAfter.pendingDraft)
        assertEquals(12, detailAfter.latestQuote?.spec?.packs)
        assertEquals("拼多多", detailAfter.latestQuote?.store)
        assertEquals(formal.link, detailAfter.latestQuote?.link)
        assertEquals("/tmp/qf.png", detailAfter.screenshotPath)

        // 再次编辑并放弃：正式报价保持 12 包不变
        repository.upsertDraftForEdit(
            itemId = item.id,
            productId = productId,
            priceFen = null,
            priceSuspicious = false,
            spec = Spec(layers = 4, pulls = 100, packs = null),
            suspiciousSpecFields = emptyMap(),
            store = confirmed.store,
            link = confirmed.link,
            screenshotPath = "/tmp/qf.png",
        )
        repository.discardDraft(item.id, productId)
        val detailAfterDiscard = repository.observeItemDetail(item.id).first()
        assertNull(detailAfterDiscard?.pendingDraft)
        assertEquals(12, detailAfterDiscard?.latestQuote?.spec?.packs)
        assertEquals(760L, detailAfterDiscard?.latestQuote?.priceFen)
    }

    @Test
    fun alternateSlotEditDraftStaysIsolatedFromPreferredSlot() = runTest {
        val item = repository.createItem(
            name = "维达抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.00"),
            manualUsual = BigDecimal("2.00"),
        )
        val alt = repository.ensureProductForSlot(item.id, useAlternate = true)!!
        repository.saveQuote(
            itemId = item.id,
            productId = alt.id,
            priceFen = 2400L,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            store = null,
            link = null,
            screenshotPath = null,
            croppedProductImagePath = null,
        )
        repository.upsertDraftForEdit(
            itemId = item.id,
            productId = alt.id,
            priceFen = 2400L,
            priceSuspicious = false,
            spec = Spec(layers = 3, pulls = 100, packs = 12),
            suspiciousSpecFields = emptyMap(),
            store = null,
            link = null,
            screenshotPath = null,
        )

        val prefDetail = repository.observeItemDetail(item.id, useAlternate = false).first()
        val altDetail = repository.observeItemDetail(item.id, useAlternate = true).first()
        assertNull(prefDetail?.pendingDraft)
        assertEquals(12, altDetail?.pendingDraft?.spec?.packs)
        assertEquals(24, altDetail?.latestQuote?.spec?.packs)
    }

    @Test
    fun preferredAndAlternateDraftsCoexistAndConfirmOrDiscardIndependently() = runTest {
        val item = repository.createItem(
            name = "888",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.00"),
            manualUsual = BigDecimal("2.00"),
        )
        val pref = repository.ensureProductForSlot(item.id, useAlternate = false)!!
        val alt = repository.ensureProductForSlot(item.id, useAlternate = true)!!

        // 首选先存带截图的待确认草稿
        repository.saveDraft(
            itemId = item.id,
            productId = pref.id,
            priceFen = 1900L,
            priceSuspicious = true,
            priceSuspiciousReason = "有多个金额，请确认单品实付",
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            suspiciousSpecFields = emptyMap(),
            store = "拼多多",
            link = "https://example.com/pref",
            screenshotPath = "/tmp/pref-shot.jpg",
            thumbnailPath = "/tmp/pref-thumb.jpg",
        )

        // 切到备用输入价格 5 元
        repository.upsertDraftForEdit(
            itemId = item.id,
            productId = alt.id,
            priceFen = 500L,
            priceSuspicious = false,
            spec = Spec(),
            suspiciousSpecFields = emptyMap(),
            store = null,
            link = null,
            screenshotPath = null,
        )

        // 两边草稿同时存在且互不覆盖
        val prefDetail1 = repository.observeItemDetail(item.id, useAlternate = false).first()!!
        val altDetail1 = repository.observeItemDetail(item.id, useAlternate = true).first()!!
        assertEquals(1900L, prefDetail1.pendingDraft?.priceFen)
        assertEquals(Spec(layers = 3, pulls = 100, packs = 24), prefDetail1.pendingDraft?.spec)
        assertEquals("/tmp/pref-shot.jpg", prefDetail1.pendingDraft?.screenshotPath)
        assertEquals(500L, altDetail1.pendingDraft?.priceFen)
        assertEquals(Spec(), altDetail1.pendingDraft?.spec)

        // 放弃备用草稿：首选草稿完整还在
        repository.discardDraftForSlot(item.id, useAlternate = true)
        val prefAfterAltDiscard = repository.observeItemDetail(item.id, useAlternate = false).first()!!
        val altAfterAltDiscard = repository.observeItemDetail(item.id, useAlternate = true).first()!!
        assertEquals(1900L, prefAfterAltDiscard.pendingDraft?.priceFen)
        assertEquals("/tmp/pref-shot.jpg", prefAfterAltDiscard.pendingDraft?.screenshotPath)
        assertNull(altAfterAltDiscard.pendingDraft)

        // 再在备用填完整草稿，然后先确认首选：备用的草稿仍保留
        repository.upsertDraftForEdit(
            itemId = item.id,
            productId = alt.id,
            priceFen = 2400L,
            priceSuspicious = false,
            spec = Spec(layers = 4, pulls = 100, packs = 24),
            suspiciousSpecFields = emptyMap(),
            store = "京东",
            link = null,
            screenshotPath = null,
        )
        val confirmedPref = repository.confirmEditDraft(
            itemId = item.id,
            productId = pref.id,
            priceFen = 1900L,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            store = "拼多多",
            link = "https://example.com/pref",
            screenshotPath = "/tmp/pref-shot.jpg",
        )
        assertNotNull(confirmedPref)

        val prefAfterConfirm = repository.observeItemDetail(item.id, useAlternate = false).first()!!
        val altAfterPrefConfirm = repository.observeItemDetail(item.id, useAlternate = true).first()!!
        assertNull(prefAfterConfirm.pendingDraft)
        assertEquals(1900L, prefAfterConfirm.latestQuote?.priceFen)
        assertEquals(2400L, altAfterPrefConfirm.pendingDraft?.priceFen)
        assertTrue(repository.observeItemSummaries().first().single().hasPendingDraft)

        // 再确认备用：两边草稿清空，各自正式报价独立保留
        val confirmedAlt = repository.confirmEditDraft(
            itemId = item.id,
            productId = alt.id,
            priceFen = 2400L,
            spec = Spec(layers = 4, pulls = 100, packs = 24),
            store = "京东",
            link = null,
            screenshotPath = null,
        )
        assertNotNull(confirmedAlt)

        val prefFinal = repository.observeItemDetail(item.id, useAlternate = false).first()!!
        val altFinal = repository.observeItemDetail(item.id, useAlternate = true).first()!!
        assertNull(prefFinal.pendingDraft)
        assertNull(altFinal.pendingDraft)
        assertEquals(1900L, prefFinal.latestQuote?.priceFen)
        assertEquals(2400L, altFinal.latestQuote?.priceFen)
        assertFalse(repository.observeItemSummaries().first().single().hasPendingDraft)
    }
}
