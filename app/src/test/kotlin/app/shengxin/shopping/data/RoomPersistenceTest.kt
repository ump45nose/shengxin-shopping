package app.shengxin.shopping.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Evidence
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.Purchase
import app.shengxin.core.Spec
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
}
