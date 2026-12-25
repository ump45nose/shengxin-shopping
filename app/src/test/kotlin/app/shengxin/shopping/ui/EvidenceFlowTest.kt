package app.shengxin.shopping.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Evidence
import app.shengxin.core.EvidenceNumber
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.INCOMPLETE_EVIDENCE_NOTE
import app.shengxin.core.OcrLine
import app.shengxin.core.Spec
import app.shengxin.core.evidenceTypesFor
import app.shengxin.core.officialQueryUrl
import app.shengxin.shopping.data.EvidenceCardSeed
import app.shengxin.shopping.data.EvidenceCardSeedPack
import app.shengxin.shopping.data.EvidenceSeedEntry
import app.shengxin.shopping.data.EvidenceSeedLoader
import app.shengxin.shopping.data.LOCAL_FAMILY_ID
import app.shengxin.shopping.data.LOCAL_NICKNAME
import app.shengxin.shopping.data.LocalProductMediaEntity
import app.shengxin.shopping.data.ShengxinDatabase
import app.shengxin.shopping.data.ShengxinRepository
import app.shengxin.shopping.data.productMediaRef
import app.shengxin.shopping.sync.AndroidProductMediaIo
import app.shengxin.shopping.sync.BrandIconCache
import app.shengxin.shopping.sync.FakeNetworkMonitor
import app.shengxin.shopping.sync.FakeShengxinServer
import app.shengxin.shopping.sync.InMemorySessionStore
import app.shengxin.shopping.sync.ShengxinApiClient
import app.shengxin.shopping.sync.SyncChangeDto
import app.shengxin.shopping.sync.SyncManager
import app.shengxin.shopping.sync.SyncTables
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EvidenceFlowTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var db: ShengxinDatabase
    private lateinit var repository: ShengxinRepository
    private lateinit var fakeServer: FakeShengxinServer
    private lateinit var apiClient: ShengxinApiClient

    private val extraDbs = mutableListOf<ShengxinDatabase>()
    private val extraScopes = mutableListOf<CoroutineScope>()
    private val extraManagers = mutableListOf<SyncManager>()
    private val extraViewModelStores = mutableListOf<ViewModelStore>()

    private fun createTrackedViewModel(
        repo: ShengxinRepository = repository,
        sync: SyncManager? = null,
        seedPackProvider: () -> EvidenceCardSeedPack = { sampleSeedPack() },
    ): MainViewModel {
        val store = ViewModelStore().also(extraViewModelStores::add)
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MainViewModel(
                    application = app,
                    repository = repo,
                    ocrEngine = null,
                    syncManager = sync,
                    evidenceSeedPackProvider = seedPackProvider,
                ) as T
            }
        }
        return ViewModelProvider(store, factory)[MainViewModel::class.java]
    }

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
        fakeServer = FakeShengxinServer().also { it.start() }
        apiClient = ShengxinApiClient()
    }

    @After
    fun tearDown() {
        extraManagers.forEach { it.disconnectWebSocket(cancelReconnect = true) }
        extraViewModelStores.forEach { it.clear() }
        runBlocking {
            extraScopes.forEach { scope ->
                scope.coroutineContext[Job]?.cancelAndJoin()
            }
        }
        extraDbs.forEach { it.close() }
        db.close()
        fakeServer.shutdown()
        Dispatchers.resetMain()
    }

    private fun sampleSeedPack(): EvidenceCardSeedPack = EvidenceCardSeedPack(
        version = 1,
        checkedBy = "省心购物整理",
        cards = listOf(
            EvidenceCardSeed(
                id = "vinda-chaoren-3c",
                category = Category.TISSUE,
                brand = "维达",
                name = "超韧抽纸",
                spec = Spec(layers = 3, pulls = 130, packs = 24),
                stores = listOf("京东", "山姆"),
                brandIcon = "vinda.png",
                evidence = listOf(
                    EvidenceSeedEntry(
                        type = "执行标准",
                        status = EvidenceStatus.VERIFIED,
                        number = "GB/T 20808-2022",
                        excerpt = "纸巾产品执行标准原文",
                        sourceLink = "https://openstd.samr.gov.cn/bzgk/gb/",
                        checkedOn = "2026-12-25",
                    ),
                    EvidenceSeedEntry(type = "卫生标准", status = EvidenceStatus.UNKNOWN),
                    EvidenceSeedEntry(type = "生产许可证", status = EvidenceStatus.UNKNOWN),
                    EvidenceSeedEntry(type = "抽检·召回", status = EvidenceStatus.UNKNOWN),
                ),
            ),
            EvidenceCardSeed(
                id = "tempo-wipes-48",
                category = Category.WIPES,
                brand = "得宝",
                name = "卫生湿巾",
                spec = Spec(pieces = 48),
                stores = listOf("京东"),
                brandIcon = "tempo.png",
                evidence = evidenceTypesFor(Category.WIPES).map {
                    EvidenceSeedEntry(type = it, status = EvidenceStatus.UNKNOWN)
                },
            ),
            EvidenceCardSeed(
                id = "hema-kitchen",
                category = Category.KITCHEN_PAPER,
                brand = "盒马",
                name = "厨房纸巾",
                spec = Spec(pulls = 180),
                stores = listOf("盒马"),
                brandIcon = "hema.png",
                evidence = evidenceTypesFor(Category.KITCHEN_PAPER).map {
                    EvidenceSeedEntry(type = it, status = EvidenceStatus.UNKNOWN)
                },
            ),
        ),
    )

    @Test
    fun seedLoaderParsesEmptyValidAndDowngradesInvalidVerifiedEntries() {
        val empty = EvidenceSeedLoader.parse("""{"version":1,"checkedBy":"省心购物整理","cards":[]}""")
        assertTrue(empty.isEmpty)
        assertEquals("省心购物整理", empty.checkedBy)

        // 缺少 sourceLink / checkedOn 或状态为 PENDING 的预置证据条目必须降为 UNKNOWN
        val json = """
            {
              "version": 1,
              "checkedBy": "省心购物整理",
              "cards": [
                {
                  "id": "card-1",
                  "category": "TISSUE",
                  "brand": "维达",
                  "name": "超韧抽纸",
                  "spec": {"layers": 3, "pulls": 130, "packs": 24},
                  "stores": ["京东"],
                  "brandIcon": "vinda.png",
                  "evidence": [
                    {
                      "type": "执行标准",
                      "status": "VERIFIED",
                      "number": "GB/T 20808-2022",
                      "excerpt": "官方原文",
                      "sourceLink": "https://openstd.samr.gov.cn/bzgk/gb/",
                      "checkedOn": "2026-12-25"
                    },
                    {
                      "type": "卫生标准",
                      "status": "VERIFIED",
                      "number": "GB 15979-2024",
                      "excerpt": "缺链接",
                      "sourceLink": null,
                      "checkedOn": "2026-12-25"
                    },
                    {
                      "type": "生产许可证",
                      "status": "PENDING",
                      "number": "SC10144010600001"
                    },
                    {
                      "type": "抽检·召回",
                      "status": "UNKNOWN"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val parsed = EvidenceSeedLoader.parse(json)
        assertEquals(1, parsed.cards.size)
        val card = parsed.cards.single()
        val byType = card.evidence.associateBy { it.type }
        assertEquals(EvidenceStatus.VERIFIED, byType["执行标准"]?.status)
        assertEquals(EvidenceStatus.UNKNOWN, byType["卫生标准"]?.status)
        assertEquals(EvidenceStatus.UNKNOWN, byType["生产许可证"]?.status)
        assertEquals(EvidenceStatus.UNKNOWN, byType["抽检·召回"]?.status)

        // 验证 assets 打包文件可读（无 seed/ 时自动打空列表，有 seed/ 时打对应卡片）
        val assetPack = EvidenceSeedLoader.loadFromAssets(app)
        assertEquals(1, assetPack.version)
    }

    @Test
    fun addEvidenceCardsGeneratesSyncedRecordsAndPreventsDuplicates() = runTest(testDispatcher) {
        val pack = sampleSeedPack()
        val added = repository.addEvidenceCards(pack.cards, checkedBy = pack.checkedBy)
        assertEquals(3, added.size)

        val summaries = repository.observeItemSummaries().first()
        assertEquals(3, summaries.size)
        val tissueSummary = summaries.first { it.item.name == "维达 超韧抽纸" }
        assertEquals(CompareBasis.PER_100_PULLS, tissueSummary.item.basis)
        assertEquals("提", tissueSummary.item.purchaseUnit)
        assertEquals("vinda-chaoren-3c", tissueSummary.preferredProduct?.evidenceCardId)
        assertEquals("vinda.png", tissueSummary.preferredProduct?.brandIcon)
        // 4 条证据里 1 条 VERIFIED + 3 条 UNKNOWN -> 汇总仍为 UNKNOWN（绝不虚标已核）
        assertEquals(EvidenceSummary.UNKNOWN, tissueSummary.evidenceSummary)

        val tissueDetail = repository.observeItemDetail(tissueSummary.item.id).first()!!
        assertEquals(4, tissueDetail.evidence.size)
        assertTrue(tissueDetail.evidence.all { it.source == EvidenceSource.PRESET })
        val stdEv = tissueDetail.evidence.first { it.type == "执行标准" }
        assertEquals(EvidenceStatus.VERIFIED, stdEv.status)
        assertEquals("省心购物整理", stdEv.checkedBy)
        assertEquals(LocalDate.of(2026, 12, 25), stdEv.checkedOn)
        assertNotNull(stdEv.officialOpenedAt)
        assertEquals("GB/T 20808-2022", stdEv.number)

        // 所有生成的 Product / Item / Evidence 均已进入同步队列（3 items + 3 products + 12 evidence = 18）
        val outbox = repository.getAllOutbox()
        assertEquals(18, outbox.size)
        assertEquals(3, outbox.count { it.tableName == SyncTables.ITEMS })
        assertEquals(3, outbox.count { it.tableName == SyncTables.PRODUCTS })
        assertEquals(12, outbox.count { it.tableName == SyncTables.EVIDENCE })

        // 已加入卡片集合包含这 3 张，再次加入全部跳过、绝不重复
        val addedIds = repository.observeAddedEvidenceCardIds().first()
        assertEquals(setOf("vinda-chaoren-3c", "tempo-wipes-48", "hema-kitchen"), addedIds)
        val duplicateAdd = repository.addEvidenceCards(pack.cards, checkedBy = pack.checkedBy)
        assertTrue(duplicateAdd.isEmpty())
        assertEquals(3, repository.observeItemSummaries().first().size)
    }

    @Test
    fun evidenceStateTransitionsEnforceOfficialOpenGuardMismatchAndEditReset() = runTest(testDispatcher) {
        val item = repository.createItem(
            name = "维达超韧抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = null,
            manualUsual = null,
        )
        val productId = item.preferredProductId!!

        // 1. 数据层硬挡：未打开官方页调用 saveEvidence 标已核直接报错
        assertFailsWith<IllegalArgumentException> {
            repository.saveEvidence(
                Evidence(
                    updatedBy = "我",
                    productId = productId,
                    type = "执行标准",
                    status = EvidenceStatus.VERIFIED,
                    source = EvidenceSource.PACKAGING,
                    number = "GB/T 20808-2022",
                    officialOpenedAt = null,
                )
            )
        }
        // 数据层硬挡：AI 来源不允许直接标已核（即使带 officialOpenedAt）
        assertFailsWith<IllegalArgumentException> {
            repository.saveEvidence(
                Evidence(
                    updatedBy = "我",
                    productId = productId,
                    type = "执行标准",
                    status = EvidenceStatus.VERIFIED,
                    source = EvidenceSource.AI,
                    number = "GB/T 20808-2022",
                    officialOpenedAt = Instant.now(),
                )
            )
        }

        // 2. 拍包装识字 -> 写对应条目为 PACKAGING + PENDING，未读到的项保持 UNKNOWN
        val vm = createTrackedViewModel()
        vm.openEvidenceVerify(item.id)
        vm.applyPackagingOcrLines(
            itemId = item.id,
            useAlternate = false,
            packagingPath = "/tmp/pkg_back.jpg",
            thumbnailPath = null,
            ocrLines = listOf(
                OcrLine("执行标准：GB/T 20808-2022", 0, 0, 400, 30),
                OcrLine("卫生标准 GB 15979-2024", 0, 40, 400, 70),
                OcrLine("生产许可证 SC10144010600001", 0, 80, 400, 110),
            ),
        )
        advanceUntilIdle()

        val afterScan = repository.observeItemDetail(item.id).first()!!
        val byTypeAfterScan = afterScan.evidence.associateBy { it.type }
        assertEquals(EvidenceStatus.PENDING, byTypeAfterScan["执行标准"]?.status)
        assertEquals(EvidenceSource.PACKAGING, byTypeAfterScan["执行标准"]?.source)
        assertEquals("GB/T 20808-2022", byTypeAfterScan["执行标准"]?.number)
        assertEquals("GB 15979-2024", byTypeAfterScan["卫生标准"]?.number)
        assertEquals("SC10144010600001", byTypeAfterScan["生产许可证"]?.number)
        assertEquals(EvidenceStatus.UNKNOWN, byTypeAfterScan["抽检·召回"]?.status)
        assertEquals(listOf("/tmp/pkg_back.jpg"), afterScan.packagingPaths)

        // 3. 未打开官方页直接调用 markEvidenceVerified / markEvidenceMismatch 必须抛出异常
        assertFailsWith<IllegalArgumentException> {
            repository.markEvidenceVerified(
                itemId = item.id,
                useAlternate = false,
                type = "执行标准",
                excerpt = "GB/T 20808-2022 现行",
            )
        }
        assertFailsWith<IllegalArgumentException> {
            repository.markEvidenceMismatch(item.id, useAlternate = false, type = "卫生标准")
        }

        // 4. 打开官方页后：不填原文不能保存；填原文后点「一致」-> 已核，来源保持 PACKAGING
        val openedAt = Instant.parse("2026-12-25T08:00:00Z")
        repository.recordOfficialPageOpened(
            itemId = item.id,
            useAlternate = false,
            type = "执行标准",
            openedUrl = "https://openstd.samr.gov.cn/bzgk/gb/",
            openedAt = openedAt,
        )
        assertFailsWith<IllegalArgumentException> {
            repository.markEvidenceVerified(
                itemId = item.id,
                useAlternate = false,
                type = "执行标准",
                excerpt = "   ",
                checkedBy = "小林",
                checkedOn = LocalDate.of(2026, 12, 25),
            )
        }
        // 未填原文保存失败后，状态仍保持 PENDING
        assertEquals(
            EvidenceStatus.PENDING,
            repository.observeItemDetail(item.id).first()!!.evidence.first { it.type == "执行标准" }.status,
        )

        val verified = repository.markEvidenceVerified(
            itemId = item.id,
            useAlternate = false,
            type = "执行标准",
            excerpt = "GB/T 20808-2022 纸巾 现行",
            checkedBy = "小林",
            checkedOn = LocalDate.of(2026, 12, 25),
        )
        assertEquals(EvidenceStatus.VERIFIED, verified.status)
        assertEquals(EvidenceSource.PACKAGING, verified.source)
        assertEquals("GB/T 20808-2022 纸巾 现行", verified.excerpt)
        assertEquals("小林", verified.checkedBy)
        assertEquals(LocalDate.of(2026, 12, 25), verified.checkedOn)
        assertEquals("https://openstd.samr.gov.cn/bzgk/gb/", verified.sourceLink)

        // 空编号条目即使打开了官方页也不能标已核
        repository.recordOfficialPageOpened(
            itemId = item.id,
            useAlternate = false,
            type = "抽检·召回",
            openedUrl = "https://www.samrdprc.org.cn/qxzh/",
            openedAt = openedAt,
        )
        assertFailsWith<IllegalArgumentException> {
            repository.markEvidenceVerified(
                itemId = item.id,
                useAlternate = false,
                type = "抽检·召回",
                excerpt = "查询首页无召回记录",
                checkedBy = "小林",
                checkedOn = LocalDate.of(2026, 12, 25),
            )
        }

        // 5. 手改编号 -> 回到 PENDING 并清空核对人和 officialOpenedAt，再次直接标已核报错
        val edited = repository.updateEvidenceNumber(item.id, useAlternate = false, type = "执行标准", newNumber = "GB/T 20808-2011")
        assertEquals(EvidenceStatus.PENDING, edited.status)
        assertEquals("GB/T 20808-2011", edited.number)
        assertNull(edited.checkedBy)
        assertNull(edited.checkedOn)
        assertNull(edited.officialOpenedAt)
        assertNull(edited.excerpt)
        assertFailsWith<IllegalArgumentException> {
            repository.markEvidenceVerified(
                itemId = item.id,
                useAlternate = false,
                type = "执行标准",
                excerpt = "旧标准原文",
            )
        }

        // 6. 打开官方页后点「不一致」-> UNKNOWN 且 notes = "与官方不符"
        repository.recordOfficialPageOpened(
            itemId = item.id,
            useAlternate = false,
            type = "卫生标准",
            openedUrl = "https://openstd.samr.gov.cn/bzgk/gb/",
            openedAt = openedAt,
        )
        val mismatched = repository.markEvidenceMismatch(item.id, useAlternate = false, type = "卫生标准")
        assertEquals(EvidenceStatus.UNKNOWN, mismatched.status)
        assertEquals("与官方不符", mismatched.notes)
        assertNull(mismatched.checkedBy)
        assertNull(mismatched.officialOpenedAt)
    }

    @Test
    fun c4_3_pullDowngradesIncompleteVerifiedAndPeerOpenDoesNotUnlockConfirmAndAiSourcePreserved(): Unit = runBlocking {
        // 设备 A（用户 A）与设备 B（用户 B）同属一个家庭
        val storeA = InMemorySessionStore(initialServerUrl = fakeServer.baseUrl)
        val repoA = ShengxinRepository(
            db = db,
            userIdProvider = { storeA.session.value?.user?.id ?: "local" },
        ) {
            val s = storeA.session.value
            (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
        }
        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(extraScopes::add)
        val syncA = SyncManager(storeA, repoA, apiClient, FakeNetworkMonitor(true), scopeA).also(extraManagers::add)
        val authA = syncA.register("w34_user_a", "password123", "小林")
        syncA.createFamily("核对家")
        val invite = syncA.createInvite()

        val dbB = Room.inMemoryDatabaseBuilder(app, ShengxinDatabase::class.java)
            .allowMainThreadQueries()
            .build().also(extraDbs::add)
        val storeB = InMemorySessionStore(initialServerUrl = fakeServer.baseUrl)
        val repoB = ShengxinRepository(
            db = dbB,
            userIdProvider = { storeB.session.value?.user?.id ?: "local" },
        ) {
            val s = storeB.session.value
            (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
        }
        val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(extraScopes::add)
        val syncB = SyncManager(storeB, repoB, apiClient, FakeNetworkMonitor(true), scopeB).also(extraManagers::add)
        val authB = syncB.register("w34_user_b", "password123", "家人")
        syncB.joinFamily(invite.code)

        // A 建商品并同步到 B
        val item = repoA.createItem("维达抽纸", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, null, null)
        val productId = item.preferredProductId!!
        assertTrue(syncA.syncNow())
        assertTrue(syncB.syncNow())

        // 1. 模拟旧服务端/家人推送不完整 VERIFIED（缺 openedAt / excerpt / checkedBy 等）
        val forgedIncomplete = SyncChangeDto(
            table = SyncTables.EVIDENCE,
            id = "ev-forged-incomplete",
            clientModifiedAt = System.currentTimeMillis(),
            deleted = false,
            data = JsonObject().apply {
                addProperty("productId", productId)
                addProperty("type", "卫生标准")
                addProperty("status", "VERIFIED")
                addProperty("source", "AI")
                addProperty("number", "GB 15979-2024")
                // 故意缺少 excerpt / sourceLink / officialOpenedAt / checkedBy / checkedOn
            },
        )
        val validAiVerified = SyncChangeDto(
            table = SyncTables.EVIDENCE,
            id = "ev-valid-ai-verified",
            clientModifiedAt = System.currentTimeMillis() + 1,
            deleted = false,
            data = JsonObject().apply {
                addProperty("productId", productId)
                addProperty("type", "生产许可证")
                addProperty("status", "VERIFIED")
                addProperty("source", "AI")
                addProperty("number", "SC10144010600001")
                addProperty("excerpt", "省局公示有效证书原文")
                addProperty("sourceLink", "https://psp.e-cqs.cn/aeaPP/pp/query/certificateQuery/publicityInfo.jsp")
                addProperty("officialOpenedAt", 1766640000000L)
                addProperty("checkedBy", "家人")
                addProperty("checkedOn", "2026-12-25")
            },
        )
        val aiPendingClue = SyncChangeDto(
            table = SyncTables.EVIDENCE,
            id = "ev-ai-clue",
            clientModifiedAt = System.currentTimeMillis() + 2,
            deleted = false,
            data = JsonObject().apply {
                addProperty("productId", productId)
                addProperty("type", "执行标准")
                addProperty("status", "PENDING")
                addProperty("source", "AI")
                addProperty("number", "GB/T 20808-2022")
            },
        )
        apiClient.push(fakeServer.baseUrl, authB.token, listOf(forgedIncomplete, validAiVerified, aiPendingClue))

        // A 拉取：不完整 VERIFIED 必须降为 PENDING 且 notes="核对信息不完整"；完整的 AI VERIFIED 保持 VERIFIED+AI
        assertTrue(syncA.syncNow())
        val detailAAfterPull = repoA.observeItemDetail(item.id).first()!!
        val byTypeA = detailAAfterPull.evidence.associateBy { it.type }
        assertEquals(EvidenceStatus.PENDING, byTypeA["卫生标准"]?.status)
        assertEquals(INCOMPLETE_EVIDENCE_NOTE, byTypeA["卫生标准"]?.notes)
        assertEquals(EvidenceSource.AI, byTypeA["卫生标准"]?.source)
        assertEquals(EvidenceStatus.VERIFIED, byTypeA["生产许可证"]?.status)
        assertEquals(EvidenceSource.AI, byTypeA["生产许可证"]?.source)

        // 2. R3：B 打开「执行标准」官方页并推送到服务端；A 拉取到 officialOpenedAt!=null，但 A 本机没有打开记录
        assertTrue(syncB.syncNow())
        repoB.recordOfficialPageOpened(
            itemId = item.id,
            useAlternate = false,
            type = "执行标准",
            openedUrl = "https://openstd.samr.gov.cn/bzgk/gb/",
            openedAt = Instant.parse("2026-12-25T09:00:00Z"),
        )
        assertTrue(syncB.syncNow())
        assertTrue(syncA.syncNow())

        val detailAWithPeerOpen = repoA.observeItemDetail(item.id).first()!!
        val stdOnA = detailAWithPeerOpen.evidence.first { it.type == "执行标准" }
        assertNotNull(stdOnA.officialOpenedAt) // 同步表里记录了 B 的打开时间
        assertNull(detailAWithPeerOpen.localEvidenceOpens["执行标准"]) // 本机 A 没打开过，界面不出「一致」
        assertFailsWith<IllegalArgumentException> {
            repoA.markEvidenceVerified(
                itemId = item.id,
                useAlternate = false,
                type = "执行标准",
                excerpt = "企图借别人打开时间直接确认",
            )
        }

        // 3. A 自己打开官方页 -> 填原文点一致 -> 已核，且来源保持 AI 不改写，sourceLink 记为实际打开的地址
        repoA.recordOfficialPageOpened(
            itemId = item.id,
            useAlternate = false,
            type = "执行标准",
            openedUrl = "https://openstd.samr.gov.cn/bzgk/gb/",
            openedAt = Instant.parse("2026-12-25T10:00:00Z"),
        )
        val detailAOpened = repoA.observeItemDetail(item.id).first()!!
        assertNotNull(detailAOpened.localEvidenceOpens["执行标准"])

        // 不填原文不能保存
        assertFailsWith<IllegalArgumentException> {
            repoA.markEvidenceVerified(
                itemId = item.id,
                useAlternate = false,
                type = "执行标准",
                excerpt = "",
            )
        }

        val verifiedOnA = repoA.markEvidenceVerified(
            itemId = item.id,
            useAlternate = false,
            type = "执行标准",
            excerpt = "GB/T 20808-2022 纸巾 现行 实施日期2023-02-01",
            checkedBy = authA.user.nickname,
            checkedOn = LocalDate.of(2026, 12, 25),
        )
        assertEquals(EvidenceStatus.VERIFIED, verifiedOnA.status)
        assertEquals(EvidenceSource.AI, verifiedOnA.source) // 保持 AI 不改写为 PACKAGING
        assertEquals("GB/T 20808-2022 纸巾 现行 实施日期2023-02-01", verifiedOnA.excerpt)
        assertEquals("https://openstd.samr.gov.cn/bzgk/gb/", verifiedOnA.sourceLink)
        assertEquals("小林", verifiedOnA.checkedBy)
        assertEquals(LocalDate.of(2026, 12, 25), verifiedOnA.checkedOn)
        Unit
    }

    @Test
    fun c4_3_legacyPhotoUploadUpdatesProductImageToMediaRefEnqueuesSyncAndRestoresOnPeer(): Unit = runBlocking {
        val jpegBytes = ByteArrayOutputStream().apply {
            val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, this)
            bmp.recycle()
        }.toByteArray()
        val legacyThumb = File(app.filesDir, "thumbs/legacy_v5_thumb.jpg").apply {
            parentFile?.mkdirs()
            writeBytes(jpegBytes)
        }
        val mediaIo = AndroidProductMediaIo(app)

        val storeA = InMemorySessionStore(initialServerUrl = fakeServer.baseUrl)
        val repoA = ShengxinRepository(db, userIdProvider = { storeA.session.value?.user?.id ?: "local" }) {
            val s = storeA.session.value
            (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
        }
        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(extraScopes::add)
        val syncA = SyncManager(storeA, repoA, apiClient, FakeNetworkMonitor(true), scopeA, productMediaIo = mediaIo)
            .also(extraManagers::add)
        val authA = syncA.register("w34_legacy_a", "password123", "小林")
        val family = syncA.createFamily("升级图家")
        val invite = syncA.createInvite()

        // 模拟 82434bf 旧版已把绝对路径推上服务端，且本机刚完成 MIGRATION_6_7 -> v8（无待推 Product，仅有 pendingUpload=true）
        val item = repoA.createItem("旧版带图抽纸", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, null, null)
        val productId = item.preferredProductId!!
        assertTrue(syncA.syncNow())
        val baseProd = db.productDao().getById(productId)!!
        val legacyPath = legacyThumb.absolutePath
        // 服务端模拟旧版保存了绝对路径
        apiClient.push(
            fakeServer.baseUrl,
            authA.token,
            listOf(
                SyncChangeDto(
                    table = SyncTables.PRODUCTS,
                    id = productId,
                    clientModifiedAt = baseProd.clientModifiedAt + 10,
                    deleted = false,
                    data = JsonObject().apply {
                        addProperty("brand", baseProd.brand)
                        addProperty("name", baseProd.name)
                        add("spec", JsonObject())
                        addProperty("image", legacyPath)
                    },
                )
            ),
        )
        // 本地模拟迁移后的状态：products.image 仍是旧路径，local_product_media 标记待上传，sync_outbox 为空
        db.productDao().upsert(baseProd.copy(image = legacyPath, clientModifiedAt = baseProd.clientModifiedAt + 10))
        db.localProductMediaDao().upsert(
            LocalProductMediaEntity(
                productId = productId,
                photoPath = legacyPath,
                pendingUpload = true,
                remoteVersion = baseProd.clientModifiedAt + 10,
                packagingPaths = "",
            )
        )
        db.syncOutboxDao().deleteAll()

        // 一次 syncNow：上传旧图 -> R6 更新 Product.image 为 media:<id> 入队并立即推上服务端
        assertTrue(syncA.syncNow())
        assertEquals(productMediaRef(productId), db.productDao().getById(productId)?.image)
        assertFalse(db.localProductMediaDao().getByProductId(productId)!!.pendingUpload)
        val serverProd = fakeServer.getFamilyRecords(family.id)
            .first { it.table == SyncTables.PRODUCTS && it.id == productId }
        assertEquals(productMediaRef(productId), serverProd.data.get("image").asString)
        assertNotNull(fakeServer.getStoredMedia(family.id, productId))

        // 家人重新登录（全新空库）同步后能自动下载并显示旧图
        val dbB = Room.inMemoryDatabaseBuilder(app, ShengxinDatabase::class.java)
            .allowMainThreadQueries()
            .build().also(extraDbs::add)
        val storeB = InMemorySessionStore(initialServerUrl = fakeServer.baseUrl)
        val repoB = ShengxinRepository(dbB, userIdProvider = { storeB.session.value?.user?.id ?: "local" }) {
            val s = storeB.session.value
            (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
        }
        val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(extraScopes::add)
        val syncB = SyncManager(storeB, repoB, apiClient, FakeNetworkMonitor(true), scopeB, productMediaIo = mediaIo)
            .also(extraManagers::add)
        syncB.register("w34_legacy_b", "password123", "家人")
        syncB.joinFamily(invite.code)
        assertTrue(syncB.syncNow())

        val peerSummary = repoB.observeItemSummaries().first().single()
        val peerPhotoPath = peerSummary.preferredProduct?.image
        assertNotNull(peerPhotoPath)
        assertTrue(File(peerPhotoPath).isFile)
        assertTrue(File(peerPhotoPath).length() > 0L)

        legacyThumb.delete()
        File(peerPhotoPath).delete()
        Unit
    }

    @Test
    fun c4_3_applianceCategoryHas3cEvidenceAndRecognizesCccNumber() = runTest(testDispatcher) {
        val item = repository.createItem(
            name = "小熊恒温电水壶",
            category = Category.APPLIANCE,
            purchaseUnit = Category.APPLIANCE.defaultPurchaseUnit(),
            basis = Category.APPLIANCE.defaultBasis(),
            manualGood = null,
            manualUsual = null,
        )
        assertEquals("件", item.purchaseUnit)
        assertEquals(CompareBasis.PER_PIECE, item.basis)
        assertEquals(listOf("3C证书号", "抽检·召回"), evidenceTypesFor(Category.APPLIANCE))
        assertEquals("https://cx.cnca.cn/", officialQueryUrl("3C证书号"))

        val scan = repository.recordPackagingScan(
            itemId = item.id,
            useAlternate = false,
            packagingPath = "/tmp/kettle_label.jpg",
            thumbnailPath = null,
            recognized = listOf(
                EvidenceNumber("3C证书号", "2023010707123456", OcrLine("CCC认证证书编号：2023010707123456", 0, 0, 300, 30))
            ),
        )
        assertEquals(listOf("3C证书号"), scan.matchedTypes)
        val detail = repository.observeItemDetail(item.id).first()!!
        val ccc = detail.evidence.first { it.type == "3C证书号" }
        assertEquals(EvidenceStatus.PENDING, ccc.status)
        assertEquals(EvidenceSource.PACKAGING, ccc.source)
        assertEquals("2023010707123456", ccc.number)
    }

    @Test
    fun aiLookupOnlyQueriesUnknownEntersPendingAndErrorsNeverTouchPackagingEvidence(): Unit = runBlocking {
        val store = InMemorySessionStore(initialServerUrl = fakeServer.baseUrl)
        val network = FakeNetworkMonitor(initialOnline = true)
        val repo = ShengxinRepository(
            db = db,
            identityProvider = {
                val s = store.session.value
                (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
            },
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(extraScopes::add)
        val sync = SyncManager(store, repo, apiClient, network, scope).also(extraManagers::add)
        sync.register("w33_ai_tester", "password123", "小林")
        sync.createFamily("测试家")
        // 等 createFamily 触发的后台首同步落稳，再开始后续测例避免与测试写库争用
        waitUntil(
            message = { "initial sync stuck: status=${sync.status.value}" },
        ) {
            !sync.status.value.isSyncing && sync.status.value.lastSyncedAtMs != null
        }

        val item = repo.createItem("云南白药牙膏", Category.TOOTHPASTE, "支", CompareBasis.PER_GRAM, null, null)
        // 包装已读出「执行标准」，其余 3 项为 UNKNOWN
        repo.recordPackagingScan(
            itemId = item.id,
            useAlternate = false,
            packagingPath = "/tmp/tp.jpg",
            thumbnailPath = null,
            recognized = listOf(
                EvidenceNumber("执行标准", "GB/T 8372-2017", OcrLine("GB/T 8372-2017", 0, 0, 100, 20))
            ),
        )

        val vm = createTrackedViewModel(repo = repo, sync = sync)
        vm.openEvidenceVerify(item.id)
        testDispatcher.scheduler.advanceUntilIdle()

        // 情况 1：AI 补查返回 504 超时 -> 显示报错，包装已读出的「执行标准」完全不受影响
        fakeServer.lookupHandler = {
            MockResponse()
                .setResponseCode(504)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"error":"ai_timeout","message":"补查超时，请稍后重试"}""")
        }
        vm.triggerAiEvidenceLookup()
        waitUntil(
            message = { "case1 504 state=${vm.evidenceVerifyState.value}, lookupReqs=${fakeServer.lookupRequestCount.get()}" },
        ) {
            !vm.evidenceVerifyState.value.isAiLoading && vm.evidenceVerifyState.value.aiError != null
        }
        assertTrue(vm.evidenceVerifyState.value.aiError!!.contains("超时"))
        val afterErr = repo.observeItemDetail(item.id).first()!!.evidence.associateBy { it.type }
        assertEquals("GB/T 8372-2017", afterErr["执行标准"]?.number)
        assertEquals(EvidenceSource.PACKAGING, afterErr["执行标准"]?.source)
        assertEquals(EvidenceStatus.PENDING, afterErr["执行标准"]?.status)

        // 情况 2：AI 补查返回 429 额度用完 -> 显示额度报错并保留 remainingToday = 0
        fakeServer.lookupHandler = {
            MockResponse()
                .setResponseCode(429)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"error":"ai_quota","message":"补查额度已用完，请稍后再试","remainingToday":0}""")
        }
        vm.triggerAiEvidenceLookup()
        waitUntil(
            message = { "case2 429 state=${vm.evidenceVerifyState.value}" },
        ) {
            !vm.evidenceVerifyState.value.isAiLoading && vm.evidenceVerifyState.value.aiRemainingToday == 0
        }
        assertTrue(vm.evidenceVerifyState.value.aiError!!.contains("额度"))

        // 情况 3：AI 补查成功 -> 只请求了 3 个未知项，命中项进入 PENDING + AI（绝不为 VERIFIED），未知项保持 UNKNOWN
        var requestedMissing: List<String> = emptyList()
        fakeServer.lookupHandler = { req ->
            requestedMissing = req.getAsJsonArray("missingTypes").map { it.asString }
            val respItems = JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("type", "备案号")
                    addProperty("number", "云牙膏网备字2023000054")
                    addProperty("excerpt", "国家药监局牙膏备案原文")
                    addProperty("sourceLink", "https://www.nmpa.gov.cn/datasearch/home-index.html")
                })
                add(JsonObject().apply {
                    addProperty("type", "生产许可证")
                    add("number", JsonNull.INSTANCE)
                    add("excerpt", JsonNull.INSTANCE)
                    add("sourceLink", JsonNull.INSTANCE)
                })
                add(JsonObject().apply {
                    addProperty("type", "抽检·召回")
                    add("number", JsonNull.INSTANCE)
                    add("excerpt", JsonNull.INSTANCE)
                    add("sourceLink", JsonNull.INSTANCE)
                })
            }
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody(JsonObject().apply {
                    add("items", respItems)
                    addProperty("remainingToday", 18)
                }.toString())
        }
        vm.triggerAiEvidenceLookup()
        waitUntil(
            message = { "case3 200 state=${vm.evidenceVerifyState.value}" },
        ) {
            !vm.evidenceVerifyState.value.isAiLoading && vm.evidenceVerifyState.value.aiRemainingToday == 18
        }

        assertEquals(listOf("备案号", "生产许可证", "抽检·召回"), requestedMissing)
        assertNull(vm.evidenceVerifyState.value.aiError)

        val afterOk = repo.observeItemDetail(item.id).first()!!.evidence.associateBy { it.type }
        // 包装条原封不动
        assertEquals(EvidenceSource.PACKAGING, afterOk["执行标准"]?.source)
        assertEquals("GB/T 8372-2017", afterOk["执行标准"]?.number)
        // AI 查到的备案号只能是 PENDING + AI，且 officialOpenedAt 为空
        val filing = afterOk["备案号"]!!
        assertEquals(EvidenceSource.AI, filing.source)
        assertEquals(EvidenceStatus.PENDING, filing.status)
        assertEquals("云牙膏网备字2023000054", filing.number)
        assertNull(filing.officialOpenedAt)
        assertNull(filing.checkedBy)
        // AI 查不到的仍保持 UNKNOWN
        assertEquals(EvidenceStatus.UNKNOWN, afterOk["生产许可证"]?.status)
        assertEquals(EvidenceStatus.UNKNOWN, afterOk["抽检·召回"]?.status)
    }

    @Test
    fun onboardingEntersEvidenceCardsWhenEmptyAndSkipsWhenFamilyAlreadyHasItems(): Unit = runBlocking {
        val storeA = InMemorySessionStore(initialServerUrl = fakeServer.baseUrl)
        val repoA = ShengxinRepository(db) {
            val s = storeA.session.value
            (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
        }
        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(extraScopes::add)
        val syncA = SyncManager(storeA, repoA, apiClient, FakeNetworkMonitor(true), scopeA).also(extraManagers::add)
        syncA.register("w33_owner", "password123", "小林")
        syncA.createFamily("空家")
        val invite = syncA.createInvite()

        val vmA = createTrackedViewModel(repo = repoA, sync = syncA)
        vmA.proceedAfterFamilyCreation()
        waitUntil { vmA.uiState.value.screen is AppScreen.EvidenceCards }
        assertEquals(AppScreen.EvidenceCards(fromOnboarding = true), vmA.uiState.value.screen)

        // 家人加入空家庭 -> 直接进证据卡页
        val dbB = Room.inMemoryDatabaseBuilder(app, ShengxinDatabase::class.java)
            .allowMainThreadQueries()
            .build().also(extraDbs::add)
        val storeB = InMemorySessionStore(initialServerUrl = fakeServer.baseUrl)
        val repoB = ShengxinRepository(dbB) {
            val s = storeB.session.value
            (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
        }
        val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(extraScopes::add)
        val syncB = SyncManager(storeB, repoB, apiClient, FakeNetworkMonitor(true), scopeB).also(extraManagers::add)
        syncB.register("w33_member_empty", "password123", "家人")
        val vmB = createTrackedViewModel(repo = repoB, sync = syncB)
        vmB.onInviteCodeChange(invite.code)
        waitUntil { vmB.joinFamilyState.value.preview != null }
        vmB.submitJoinFamily()
        waitUntil { vmB.uiState.value.screen is AppScreen.EvidenceCards }

        // A 加入一张证据卡并同步后，新家人 C 加入非空家庭 -> 直接进清单页
        repoA.addEvidenceCards(listOf(sampleSeedPack().cards.first()))
        assertTrue(syncA.syncNow())
        val dbC = Room.inMemoryDatabaseBuilder(app, ShengxinDatabase::class.java)
            .allowMainThreadQueries()
            .build().also(extraDbs::add)
        val storeC = InMemorySessionStore(initialServerUrl = fakeServer.baseUrl)
        val repoC = ShengxinRepository(dbC) {
            val s = storeC.session.value
            (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
        }
        val scopeC = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(extraScopes::add)
        val syncC = SyncManager(storeC, repoC, apiClient, FakeNetworkMonitor(true), scopeC).also(extraManagers::add)
        syncC.register("w33_member_filled", "password123", "家人2")
        val vmC = createTrackedViewModel(repo = repoC, sync = syncC)
        vmC.onInviteCodeChange(invite.code)
        waitUntil { vmC.joinFamilyState.value.preview != null }
        vmC.submitJoinFamily()
        waitUntil { vmC.uiState.value.screen is AppScreen.ItemList }
    }

    @Test
    fun productPhotoUploadsDownloadsAcrossFamilyWithoutSyncingLocalPathsAndBrandIconsCache(): Unit = runBlocking {
        // 生成真实 JPEG 与 PNG 字节供上传与图标缓存测试
        val jpegBytes = ByteArrayOutputStream().apply {
            val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, this)
            bmp.recycle()
        }.toByteArray()
        val pngBytes = ByteArrayOutputStream().apply {
            val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            bmp.compress(Bitmap.CompressFormat.PNG, 100, this)
            bmp.recycle()
        }.toByteArray()
        fakeServer.putBrandIcon("vinda.png", pngBytes)

        val localThumb = File(app.filesDir, "thumbs/test_upload_thumb.jpg").apply {
            parentFile?.mkdirs()
            writeBytes(jpegBytes)
        }

        val mediaIo = AndroidProductMediaIo(app)

        // 设备 A
        val storeA = InMemorySessionStore(initialServerUrl = fakeServer.baseUrl)
        val repoA = ShengxinRepository(db) {
            val s = storeA.session.value
            (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
        }
        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(extraScopes::add)
        val syncA = SyncManager(storeA, repoA, apiClient, FakeNetworkMonitor(true), scopeA, productMediaIo = mediaIo)
            .also(extraManagers::add)
        syncA.register("w33_media_a", "password123", "小林")
        val family = syncA.createFamily("图库家")
        val invite = syncA.createInvite()

        val item = repoA.createItem("维达抽纸", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, null, null)
        val productId = item.preferredProductId!!
        repoA.saveQuote(
            itemId = item.id,
            productId = productId,
            priceFen = 4590L,
            spec = Spec(layers = 3, pulls = 130, packs = 24),
            store = "京东",
            link = null,
            screenshotPath = null,
            croppedProductImagePath = localThumb.absolutePath,
        )

        assertTrue(syncA.syncNow())
        // 验证同步到服务器的 Product.image 是 media:<id>，绝不是本机绝对路径
        val serverProd = fakeServer.getFamilyRecords(family.id)
            .first { it.table == SyncTables.PRODUCTS && it.id == productId }
        assertEquals(productMediaRef(productId), serverProd.data.get("image").asString)
        assertFalse(serverProd.data.get("image").asString.startsWith("/"))
        // 验证已执行 PUT /media/{productId} 且本地 pendingUpload 清零
        assertNotNull(fakeServer.getStoredMedia(family.id, productId))
        assertTrue(repoA.getPendingProductMediaUploads().isEmpty())

        // 设备 B 加入同一家庭 -> 自动 GET /media/{productId} 并缓存到本地
        val dbB = Room.inMemoryDatabaseBuilder(app, ShengxinDatabase::class.java)
            .allowMainThreadQueries()
            .build().also(extraDbs::add)
        val storeB = InMemorySessionStore(initialServerUrl = fakeServer.baseUrl)
        val repoB = ShengxinRepository(dbB) {
            val s = storeB.session.value
            (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
        }
        val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(extraScopes::add)
        val syncB = SyncManager(storeB, repoB, apiClient, FakeNetworkMonitor(true), scopeB, productMediaIo = mediaIo)
            .also(extraManagers::add)
        syncB.register("w33_media_b", "password123", "妈妈")
        syncB.joinFamily(invite.code)
        assertTrue(syncB.syncNow())

        val summaryB = repoB.observeItemSummaries().first().single()
        val downloadedPath = summaryB.preferredProduct?.image
        assertNotNull(downloadedPath)
        assertTrue(File(downloadedPath).isFile)
        assertTrue(File(downloadedPath).length() > 0L)

        // 品牌图标缓存：首次拉取，第二次命中磁盘缓存不再发网络请求，缺失/非法名安全返回 null
        val iconCache = BrandIconCache(app as Context, apiClient, storeA)
        File(app.cacheDir, "brand_icons").deleteRecursively()
        val beforeIconReqs = fakeServer.iconRequestCount.get()
        val firstPath = iconCache.getOrFetchPath("vinda.png")
        assertNotNull(firstPath)
        assertTrue(File(firstPath).isFile)
        assertEquals(beforeIconReqs + 1, fakeServer.iconRequestCount.get())

        val secondPath = iconCache.getOrFetchPath("vinda.png")
        assertEquals(firstPath, secondPath)
        assertEquals(beforeIconReqs + 1, fakeServer.iconRequestCount.get())

        assertNull(iconCache.getOrFetchPath("happy-monkey.png"))
        assertNull(iconCache.getOrFetchPath("../secrets.env"))

        localThumb.delete()
        File(downloadedPath).delete()
        Unit
    }

    @Test
    fun presetUnknownCardTakePackagingOpensVerifyAndDoesNotDuplicateItem() = runTest(testDispatcher) {
        val unknownCard = sampleSeedPack().cards.first { it.id == "tempo-wipes-48" }
        val vm = createTrackedViewModel()
        vm.openEvidenceCards(fromOnboarding = false)

        // R7：从证据卡页点击 UNKNOWN 预置卡旁的「拍包装」-> 自动入清单、进入 U5 核查页并弹出选图提示
        vm.openPackagingVerifyForEvidenceCard(unknownCard)
        advanceUntilIdle()

        val firstScreen = vm.uiState.value.screen as AppScreen.EvidenceVerify
        val createdItemId = assertNotNull(firstScreen.itemId)
        assertFalse(firstScreen.useAlternate)
        assertTrue(vm.evidenceVerifyState.value.packagingPromptToken > 0)

        vm.consumePackagingPrompt()
        assertEquals(0, vm.evidenceVerifyState.value.packagingPromptToken)

        val detail = repository.observeItemDetail(createdItemId).first()!!
        assertEquals(4, detail.evidence.size)
        assertTrue(detail.evidence.all { it.source == EvidenceSource.PRESET && it.status == EvidenceStatus.UNKNOWN })
        assertTrue(detail.evidence.all { formatEvidenceStatusLabel(it.source, it.status) == PRESET_UNKNOWN_EVIDENCE_LABEL })

        // 再次对同一张已加过的预置卡点击「拍包装」-> 复用原商品，绝不重复建项
        vm.openEvidenceCards(fromOnboarding = false)
        vm.openPackagingVerifyForEvidenceCard(unknownCard)
        advanceUntilIdle()

        val secondScreen = vm.uiState.value.screen as AppScreen.EvidenceVerify
        assertEquals(createdItemId, secondScreen.itemId)
        assertTrue(vm.evidenceVerifyState.value.packagingPromptToken > 0)
        assertEquals(1, repository.observeItemSummaries().first().size)
    }

    private suspend fun waitUntil(
        timeoutMs: Long = 10_000L,
        message: () -> String = { "" },
        predicate: suspend () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.runCurrent()
            if (predicate()) return
            kotlinx.coroutines.delay(25)
        }
        testDispatcher.scheduler.runCurrent()
        val extra = message().takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        assertTrue(predicate(), "Timed out waiting for condition after ${timeoutMs}ms$extra")
    }
}
