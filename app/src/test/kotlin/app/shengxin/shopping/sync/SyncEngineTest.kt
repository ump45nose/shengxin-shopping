package app.shengxin.shopping.sync

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Evidence
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.Purchase
import app.shengxin.core.Spec
import app.shengxin.core.Verdict
import app.shengxin.shopping.data.ImageStorage
import app.shengxin.shopping.data.LOCAL_FAMILY_ID
import app.shengxin.shopping.data.LOCAL_NICKNAME
import app.shengxin.shopping.data.ShengxinDatabase
import app.shengxin.shopping.data.ShengxinRepository
import app.shengxin.shopping.data.toCore
import app.shengxin.shopping.data.toEntity
import app.shengxin.shopping.ui.AppScreen
import app.shengxin.shopping.ui.MainViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncEngineTest {
    private lateinit var context: Context
    private lateinit var fakeServer: FakeShengxinServer
    private lateinit var apiClient: ShengxinApiClient

    private val openDbs = mutableListOf<ShengxinDatabase>()
    private val openScopes = mutableListOf<CoroutineScope>()
    private val openManagers = mutableListOf<SyncManager>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        fakeServer = FakeShengxinServer().also { it.start() }
        apiClient = ShengxinApiClient()
    }

    @After
    fun tearDown() {
        openManagers.forEach { it.disconnectWebSocket(cancelReconnect = true) }
        openScopes.forEach { it.cancel() }
        openDbs.forEach { it.close() }
        fakeServer.shutdown()
    }

    private data class TestDevice(
        val db: ShengxinDatabase,
        val store: InMemorySessionStore,
        val network: FakeNetworkMonitor,
        val repo: ShengxinRepository,
        val sync: SyncManager,
    )

    private fun createDevice(
        pullPageLimit: Int = 200,
        pushBaseBackoffMs: Long = 60_000L,
        customApiClient: ShengxinApiClient = apiClient,
        onClearLocalMedia: (() -> Unit)? = null,
    ): TestDevice {
        val db = Room.inMemoryDatabaseBuilder(context, ShengxinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        openDbs.add(db)
        val store = InMemorySessionStore(initialServerUrl = fakeServer.baseUrl)
        val network = FakeNetworkMonitor(initialOnline = true)
        val repo = ShengxinRepository(
            db = db,
            identityProvider = {
                val s = store.session.value
                (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
            },
            onClearLocalMedia = onClearLocalMedia,
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        openScopes.add(scope)
        val sync = SyncManager(
            sessionStore = store,
            repository = repo,
            apiClient = customApiClient,
            networkMonitor = network,
            scope = scope,
            pushBaseBackoffMs = pushBaseBackoffMs,
            wsBaseReconnectDelayMs = 100L,
            pullPageLimit = pullPageLimit,
        )
        openManagers.add(sync)
        return TestDevice(db, store, network, repo, sync)
    }

    @Test
    fun outboxWrittenInSameTransactionAsBusinessWritesAndDraftsNeverEnqueued() = runBlocking {
        val dev = createDevice()
        val item = dev.repo.createItem(
            name = "维达超韧抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.55"),
            manualUsual = BigDecimal("1.79"),
        )
        val productId = item.preferredProductId!!

        // createItem 同事务写入 product + item 两条待推送
        val outboxAfterCreate = dev.repo.getAllOutbox()
        assertEquals(
            setOf(SyncTables.PRODUCTS to productId, SyncTables.ITEMS to item.id),
            outboxAfterCreate.map { it.tableName to it.recordId }.toSet(),
        )

        // 本机草稿（saveDraft / upsertDraftForEdit）绝不进入待推送队列
        dev.repo.saveDraft(
            itemId = item.id,
            productId = productId,
            priceFen = 4590L,
            priceSuspicious = true,
            priceSuspiciousReason = "可疑",
            spec = Spec(layers = 3, pulls = 130, packs = 24),
            suspiciousSpecFields = emptyMap(),
            store = "京东",
            link = "https://item.jd.com/1.html",
            screenshotPath = "/tmp/shot.jpg",
            thumbnailPath = "/tmp/thumb.jpg",
        )
        assertEquals(2, dev.repo.getAllOutbox().size)

        // 草稿确认后正式报价（+ 主图更新）写入同步表并同事务入队
        val quote = dev.repo.promoteDraft(
            itemId = item.id,
            productId = productId,
            priceFen = 4590L,
            spec = Spec(layers = 3, pulls = 130, packs = 24),
            store = "京东",
            link = "https://item.jd.com/1.html",
        )!!
        assertTrue(dev.repo.getAllOutbox().any { it.tableName == SyncTables.QUOTES && it.recordId == quote.id })

        // 证据与买入记录也同事务入队
        val ev = dev.repo.saveEvidence(
            Evidence(
                updatedBy = "小林",
                productId = productId,
                type = "执行标准",
                status = EvidenceStatus.VERIFIED,
                source = EvidenceSource.PACKAGING,
                number = "GB/T 20808",
                excerpt = "纸巾执行标准原文",
                sourceLink = "https://openstd.samr.gov.cn/bzgk/gb/",
                officialOpenedAt = Instant.now(),
                checkedBy = "小林",
                checkedOn = LocalDate.of(2026, 12, 25),
            )
        )
        val pur = dev.repo.savePurchase(
            Purchase(
                updatedBy = "小林",
                itemId = item.id,
                productId = productId,
                spec = Spec(layers = 3, pulls = 130, packs = 24),
                priceFen = 4590L,
                quantity = 1,
                unitPrice = BigDecimal("1.47"),
                date = LocalDate.of(2026, 12, 25),
            )
        )
        val keys = dev.repo.getAllOutbox().map { it.tableName to it.recordId }.toSet()
        assertTrue((SyncTables.EVIDENCE to ev.id) in keys)
        assertTrue((SyncTables.PURCHASES to pur.id) in keys)

        // 验证同事务回滚原子性：事务中途抛异常时业务表和待推送队列都不落盘
        val beforeCount = dev.db.itemDao().observeActive().first().size
        val beforeOutbox = dev.repo.getAllOutbox().size
        runCatching {
            dev.db.withTransaction {
                val rollbackItem = item.copy(id = "rollback-id", name = "不应落盘").toEntity()
                dev.db.itemDao().upsert(rollbackItem)
                dev.db.syncOutboxDao().upsert(
                    app.shengxin.shopping.data.SyncOutboxEntity(
                        tableName = SyncTables.ITEMS,
                        recordId = rollbackItem.id,
                        clientModifiedAt = rollbackItem.clientModifiedAt,
                        deleted = false,
                        payloadJson = SyncCodec.encodeItemData(rollbackItem),
                        queuedAt = rollbackItem.clientModifiedAt,
                    )
                )
                error("模拟事务失败")
            }
        }
        assertEquals(beforeCount, dev.db.itemDao().observeActive().first().size)
        assertEquals(beforeOutbox, dev.repo.getAllOutbox().size)
        assertNull(dev.db.itemDao().getById("rollback-id"))
    }

    @Test
    fun pushRetryUsesSameIdAndClientModifiedAtWithoutAllocatingDuplicateSeq(): Unit = runBlocking {
        val dev = createDevice(pushBaseBackoffMs = 60_000L)
        dev.sync.register("alice", "password123", "小林")
        val family = dev.sync.createFamily("小林家")
        // 等待建家庭触发的初始空同步完成，再开始故障注入
        waitUntil { !dev.sync.status.value.isSyncing && dev.sync.status.value.lastSyncedAtMs != null }

        val item = dev.repo.createItem(
            name = "心相印抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.40"),
            manualUsual = null,
        )

        // 模拟服务端已落库但响应在网络途中丢失（502）：客户端保留原 outbox 并以同一 id + clientModifiedAt 重试
        fakeServer.failPushAfterApplyCount.set(1)
        val firstAttemptOk = dev.sync.syncNow()
        assertFalse(firstAttemptOk)
        assertTrue(dev.sync.status.value.showOfflineBanner)
        val seqAfterFirst = fakeServer.getFamilySeq(family.id)
        assertEquals(2L, seqAfterFirst) // 1 product + 1 item
        assertEquals(2, dev.repo.getAllOutbox().size)

        // 第二次重试携带相同的 id + clientModifiedAt，服务端去重不分配新 serverSeq
        val retryOk = dev.sync.syncNow()
        assertTrue(retryOk)
        assertFalse(dev.sync.status.value.showOfflineBanner)
        assertTrue(dev.repo.getAllOutbox().isEmpty())
        assertEquals(seqAfterFirst, fakeServer.getFamilySeq(family.id))
        assertEquals(2, fakeServer.getFamilyRecords(family.id).size)
        assertNotNull(dev.db.itemDao().getById(item.id)?.serverSeq)
        Unit
    }

    @Test
    fun pullMergeDoesNotOverwriteNewerLocalPendingChangeAndAppliesNewerRemote() = runBlocking {
        val devA = createDevice()
        val devB = createDevice()

        devA.sync.register("alice", "password123", "小林")
        val family = devA.sync.createFamily("小林家")
        val invite = devA.sync.createInvite()

        devB.sync.register("mom", "password123", "妈妈")
        devB.sync.joinFamily(invite.code)

        // A 先建两项并推送，B 拉下来
        val itemKeepLocal = devA.repo.createItem("抽纸旧名", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, null, null)
        val itemTakeRemote = devA.repo.createItem("牙膏旧名", Category.TOOTHPASTE, "支", CompareBasis.PER_GRAM, null, null)
        assertTrue(devA.sync.syncNow())
        assertTrue(devB.sync.syncNow())

        // B 改两项并推送（时间 t1）
        devB.repo.updateItem(itemKeepLocal.id, "妈妈改的抽纸", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, null, null)
        devB.repo.updateItem(itemTakeRemote.id, "妈妈改的牙膏", Category.TOOTHPASTE, "支", CompareBasis.PER_GRAM, null, null)
        assertTrue(devB.sync.syncNow())

        // A 本地对 itemKeepLocal 做了一个更晚的离线修改（强制更晚时间戳写入，留在 outbox 未推送）
        val serverTime = fakeServer.getFamilyRecords(family.id)
            .first { it.table == SyncTables.ITEMS && it.id == itemKeepLocal.id }.clientModifiedAt
        val newerLocalTime = serverTime + 10_000L
        val localEntity = devA.db.itemDao().getById(itemKeepLocal.id)!!.copy(
            name = "小林更新的抽纸",
            clientModifiedAt = newerLocalTime,
            updatedBy = "小林",
        )
        devA.db.withTransaction {
            devA.db.itemDao().upsert(localEntity)
            devA.db.syncOutboxDao().upsert(
                app.shengxin.shopping.data.SyncOutboxEntity(
                    tableName = SyncTables.ITEMS,
                    recordId = localEntity.id,
                    clientModifiedAt = newerLocalTime,
                    deleted = false,
                    payloadJson = SyncCodec.encodeItemData(localEntity),
                    queuedAt = newerLocalTime,
                )
            )
        }

        // A 先只拉取：itemKeepLocal 不能被 B 较旧的改动覆盖，itemTakeRemote 应被更新为 B 的改动
        assertTrue(devA.sync.pullOnly())
        assertEquals("小林更新的抽纸", devA.db.itemDao().getById(itemKeepLocal.id)?.name)
        assertTrue(devA.repo.getAllOutbox().any { it.recordId == itemKeepLocal.id })
        assertEquals("妈妈改的牙膏", devA.db.itemDao().getById(itemTakeRemote.id)?.name)
        assertEquals("妈妈", devA.db.itemDao().getById(itemTakeRemote.id)?.updatedBy)

        // A 随后推送，较新的本地改动生效并同步到 B
        assertTrue(devA.sync.syncNow())
        assertTrue(devB.sync.syncNow())
        assertEquals("小林更新的抽纸", devB.db.itemDao().getById(itemKeepLocal.id)?.name)
        // 冲突推送：本地旧改动 (applied=false) 应自动拉取服务器更新版本覆盖并清空过期队列
        val devC = createDevice()
        devC.sync.register("dad", "password123", "爸爸")
        devC.sync.joinFamily(invite.code)
        assertTrue(devC.sync.syncNow())
        val currentServerModified = devC.db.itemDao().getById(itemKeepLocal.id)!!.clientModifiedAt
        // B 先推送一个更新版本
        val newerOnServer = currentServerModified + 5_000L
        val bNewer = devB.db.itemDao().getById(itemKeepLocal.id)!!.copy(
            name = "妈妈最新抽纸",
            clientModifiedAt = newerOnServer,
            updatedBy = "妈妈",
        )
        devB.db.withTransaction {
            devB.db.itemDao().upsert(bNewer)
            devB.db.syncOutboxDao().upsert(
                app.shengxin.shopping.data.SyncOutboxEntity(
                    tableName = SyncTables.ITEMS,
                    recordId = bNewer.id,
                    clientModifiedAt = newerOnServer,
                    deleted = false,
                    payloadJson = SyncCodec.encodeItemData(bNewer),
                    queuedAt = newerOnServer,
                )
            )
        }
        assertTrue(devB.sync.syncNow())
        // C 本地写一个更早的时间戳再推送 -> 服务端返回 applied=false -> C 立即拉回“妈妈最新抽纸”
        val olderOnC = currentServerModified + 1_000L
        val cOlder = devC.db.itemDao().getById(itemKeepLocal.id)!!.copy(
            name = "爸爸旧抽纸",
            clientModifiedAt = olderOnC,
            updatedBy = "爸爸",
        )
        devC.db.withTransaction {
            devC.db.itemDao().upsert(cOlder)
            devC.db.syncOutboxDao().upsert(
                app.shengxin.shopping.data.SyncOutboxEntity(
                    tableName = SyncTables.ITEMS,
                    recordId = cOlder.id,
                    clientModifiedAt = olderOnC,
                    deleted = false,
                    payloadJson = SyncCodec.encodeItemData(cOlder),
                    queuedAt = olderOnC,
                )
            )
        }
        assertTrue(devC.sync.syncNow(pullAfterPush = false))
        assertEquals("妈妈最新抽纸", devC.db.itemDao().getById(itemKeepLocal.id)?.name)
        assertTrue(devC.repo.getAllOutbox().isEmpty())
    }

    @Test
    fun pullCursorPaginatesAcrossMultiplePagesUntilHasMoreFalse() = runBlocking {
        val devA = createDevice()
        val devB = createDevice(pullPageLimit = 2)

        devA.sync.register("alice", "password123", "小林")
        devA.sync.createFamily("小林家")
        waitUntil { !devA.sync.status.value.isSyncing && devA.sync.status.value.lastSyncedAtMs != null }
        val invite = devA.sync.createInvite()

        devB.sync.register("bob", "password123", "爸爸")
        devB.sync.joinFamily(invite.code)
        waitUntil { !devB.sync.status.value.isSyncing && devB.sync.status.value.lastSyncedAtMs != null }

        // A 写入 3 个清单项（含 3 个商品 = 6 条记录）并推送
        devA.repo.createItem("项1", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, null, null)
        devA.repo.createItem("项2", Category.WIPES, "包", CompareBasis.PER_PIECE, null, null)
        devA.repo.createItem("项3", Category.TOOTHPASTE, "支", CompareBasis.PER_GRAM, null, null)
        assertTrue(devA.sync.syncNow())

        val pullsBefore = fakeServer.pullRequestCount.get()
        assertTrue(devB.sync.pullOnly())
        val pullsUsed = fakeServer.pullRequestCount.get() - pullsBefore

        assertTrue(pullsUsed >= 3, "Expected at least 3 paginated pulls for 6 records with limit=2, got $pullsUsed")
        assertEquals(6L, devB.repo.getLastServerSeq())
        val pulledNames = devB.repo.observeItemSummaries().first().map { it.item.name }.toSet()
        assertEquals(setOf("项1", "项2", "项3"), pulledNames)
    }

    @Test
    fun offlineEditsWorkLocallyAndAutoUploadWhenNetworkRecovers() = runBlocking {
        val devA = createDevice()
        val devB = createDevice()
        devA.sync.start()

        devA.sync.register("alice", "password123", "小林")
        devA.sync.createFamily("小林家")
        waitUntil { !devA.sync.status.value.isSyncing && devA.sync.status.value.lastSyncedAtMs != null }
        val invite = devA.sync.createInvite()

        devB.sync.register("mom", "password123", "妈妈")
        devB.sync.joinFamily(invite.code)

        // A 断网
        devA.network.setOnline(false)
        waitUntil { devA.sync.status.value.showOfflineBanner }
        assertFalse(devA.sync.status.value.isOnline)

        // 断网期间本地照常新增和修改，清单行标待同步
        val item = devA.repo.createItem("离线抽纸", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, BigDecimal("1.50"), null)
        val summariesOffline = devA.repo.observeItemSummaries().first()
        assertEquals(1, summariesOffline.size)
        assertTrue(summariesOffline.single().hasPendingSync)
        assertEquals(1, devA.repo.observePendingSyncInfo().first().pendingItemCount)

        // 恢复网络后自动上传，离线提示自动消失，B 拉取得到同一清单项
        devA.network.setOnline(true)
        waitUntil { !devA.sync.status.value.showOfflineBanner && devA.repo.getAllOutbox().isEmpty() }

        assertFalse(devA.repo.observeItemSummaries().first().single().hasPendingSync)
        assertTrue(devB.sync.syncNow())
        assertEquals("离线抽纸", devB.db.itemDao().getById(item.id)?.name)
    }

    @Test
    fun preLoginLocalDataIsAdoptedIntoFamilyAndUploaded() = runBlocking {
        val devA = createDevice()
        val devB = createDevice()

        // 登录前已有本机 local 数据
        val localItem = devA.repo.createItem(
            name = "本地已有抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.55"),
            manualUsual = BigDecimal("1.79"),
        )
        devA.repo.saveQuote(
            itemId = localItem.id,
            productId = localItem.preferredProductId!!,
            priceFen = 4590L,
            spec = Spec(layers = 3, pulls = 130, packs = 24),
            store = "京东自营",
            link = "https://item.jd.com/10001.html",
            screenshotPath = "/tmp/local-only.jpg",
            croppedProductImagePath = null,
        )
        assertEquals(LOCAL_FAMILY_ID, devA.db.itemDao().getById(localItem.id)?.familyId)

        // 注册并建家庭，local 数据自动归入家庭并上传
        devA.sync.register("alice", "password123", "小林")
        val family = devA.sync.createFamily("小林家")
        assertTrue(devA.sync.syncNow())

        assertEquals(family.id, devA.db.itemDao().getById(localItem.id)?.familyId)
        assertEquals("小林", devA.db.itemDao().getById(localItem.id)?.updatedBy)

        // 家人加入后能拉到登录前本机数据（且不含本机截图路径表）
        val invite = devA.sync.createInvite()
        devB.sync.register("mom", "password123", "妈妈")
        devB.sync.joinFamily(invite.code)
        assertTrue(devB.sync.syncNow())

        val detailOnB = devB.repo.observeItemDetail(localItem.id).first()
        assertNotNull(detailOnB)
        assertEquals("本地已有抽纸", detailOnB.item.name)
        assertEquals(4590L, detailOnB.latestQuote?.priceFen)
        assertNull(detailOnB.screenshotPath)
    }

    @Test
    fun foregroundWebSocketReceivesChangedEventAndDisconnectsInBackground() = runBlocking {
        val devA = createDevice()
        val devB = createDevice()
        devA.sync.start()

        devA.sync.register("alice", "password123", "小林")
        devA.sync.createFamily("小林家")
        waitUntil { !devA.sync.status.value.isSyncing && devA.sync.status.value.lastSyncedAtMs != null }
        val invite = devA.sync.createInvite()

        devB.sync.register("mom", "password123", "妈妈")
        devB.sync.joinFamily(invite.code)

        // A 进前台，自动连 WS
        devA.sync.onForeground()
        waitUntil { devA.sync.status.value.isWsConnected }

        // B 推送一条新项，服务器经 WS 推 changed，A 自动拉取
        devB.repo.createItem("WS实时同步牙膏", Category.TOOTHPASTE, "支", CompareBasis.PER_GRAM, BigDecimal("0.12"), null)
        assertTrue(devB.sync.syncNow())

        waitUntil { devA.repo.observeItemSummaries().first().any { it.item.name == "WS实时同步牙膏" } }

        // A 退后台，断开 WS
        devA.sync.onBackground()
        waitUntil { !devA.sync.status.value.isWsConnected }
    }

    @Test
    fun authLockoutInviteErrorsTokenRedactionAndLogoutClearLocalData() = runBlocking {
        val dev = createDevice()
        val session = dev.sync.register("alice", "password123", "小林")
        assertFalse(session.toString().contains(session.token))

        val family = dev.sync.createFamily("小林家")
        val invite = dev.sync.createInvite()
        assertEquals(6, invite.code.length)

        val preview = dev.sync.previewInvite(invite.code.lowercase())
        assertEquals(family.name, preview.familyName)
        assertEquals("小林", preview.ownerNickname)

        val invalidErr = assertFailsWith<ApiException> {
            dev.sync.previewInvite("ZZZZZZ")
        }
        assertEquals(404, invalidErr.httpCode)
        assertEquals("invite_invalid", invalidErr.errorCode)

        // 写入数据后退出登录，清空全部本地表与会话
        dev.repo.createItem("退出应清空", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, null, null)
        dev.sync.logout(clearLocalData = true)
        assertNull(dev.store.session.value)
        assertTrue(dev.repo.observeItemSummaries().first().isEmpty())
        assertTrue(dev.repo.getAllOutbox().isEmpty())

        // 错 5 次锁定返回 423 + retryAfterSeconds
        repeat(4) {
            val bad = assertFailsWith<ApiException> { dev.sync.login("alice", "wrongpass") }
            assertEquals(401, bad.httpCode)
            assertEquals("bad_credentials", bad.errorCode)
        }
        val locked = assertFailsWith<ApiException> { dev.sync.login("alice", "wrongpass") }
        assertEquals(423, locked.httpCode)
        assertEquals("locked", locked.errorCode)
        assertEquals(300L, locked.retryAfterSeconds)
    }

    @Test
    fun syncCodecRoundTripsAllFiveTablesWithExactCoreFieldNames() {
        val now = Instant.ofEpochMilli(1766640000000L)
        val item = app.shengxin.core.Item(
            id = "item-1",
            familyId = "fam-1",
            clientModifiedAt = now,
            serverSeq = 1L,
            updatedBy = "小林",
            name = "维达抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            preferredProductId = "prod-1",
            alternateProductId = "prod-2",
            manualGood = BigDecimal("1.55"),
            manualUsual = BigDecimal("1.79"),
            manualRestock = LocalDate.of(2026, 12, 30),
        )
        val itemJson = SyncCodec.parseJsonObject(SyncCodec.encodeItemData(item.toEntity()))
        assertEquals("维达抽纸", itemJson.get("name").asString)
        assertEquals("PER_100_PULLS", itemJson.get("basis").asString)
        assertFalse(itemJson.has("familyId"))
        assertFalse(itemJson.has("serverSeq"))
        val decodedItem = SyncCodec.decodeItem(
            SyncChangeDto(SyncTables.ITEMS, item.id, now.toEpochMilli(), false, itemJson, 1L, "小林"),
            familyId = "fam-1",
        ).toCore()
        assertEquals(item, decodedItem)

        val product = app.shengxin.core.Product(
            id = "prod-1",
            familyId = "fam-1",
            clientModifiedAt = now,
            serverSeq = 2L,
            updatedBy = "小林",
            brand = "维达",
            name = "维达超韧",
            spec = Spec(layers = 3, pulls = 130, packs = 24, lengthMm = 195, widthMm = 133),
            barcode = "6901234567890",
            image = null,
            evidenceCardId = "card-1",
            brandIcon = "vinda.png",
        )
        val prodJson = SyncCodec.parseJsonObject(SyncCodec.encodeProductData(product.toEntity()))
        val decodedProduct = SyncCodec.decodeProduct(
            SyncChangeDto(SyncTables.PRODUCTS, product.id, now.toEpochMilli(), false, prodJson, 2L, "小林"),
            familyId = "fam-1",
        ).toCore()
        assertEquals(product, decodedProduct)

        val quote = app.shengxin.core.Quote(
            id = "quote-1",
            familyId = "fam-1",
            clientModifiedAt = now,
            serverSeq = 3L,
            updatedBy = "小林",
            itemId = "item-1",
            productId = "prod-1",
            priceFen = 4590L,
            spec = Spec(layers = 3, pulls = 130, packs = 24),
            store = "京东自营",
            link = "https://item.jd.com/1.html",
            quotedAt = now,
            recordedBy = "小林",
        )
        val quoteJson = SyncCodec.parseJsonObject(SyncCodec.encodeQuoteData(quote.toEntity()))
        val decodedQuote = SyncCodec.decodeQuote(
            SyncChangeDto(SyncTables.QUOTES, quote.id, now.toEpochMilli(), false, quoteJson, 3L, "小林"),
            familyId = "fam-1",
        ).toCore()
        assertEquals(quote, decodedQuote)

        val evidence = Evidence(
            id = "ev-1",
            familyId = "fam-1",
            clientModifiedAt = now,
            serverSeq = 4L,
            updatedBy = "小林",
            productId = "prod-1",
            type = "执行标准",
            status = EvidenceStatus.VERIFIED,
            source = EvidenceSource.PACKAGING,
            number = "GB/T 20808",
            excerpt = "合格",
            sourceLink = "https://std.samr.gov.cn",
            officialOpenedAt = now,
            checkedBy = "小林",
            checkedOn = LocalDate.of(2026, 12, 24),
            notes = "一致",
        )
        val evJson = SyncCodec.parseJsonObject(SyncCodec.encodeEvidenceData(evidence.toEntity()))
        val decodedEv = SyncCodec.decodeEvidence(
            SyncChangeDto(SyncTables.EVIDENCE, evidence.id, now.toEpochMilli(), false, evJson, 4L, "小林"),
            familyId = "fam-1",
        ).toCore()
        assertEquals(evidence, decodedEv)

        val purchase = Purchase(
            id = "pur-1",
            familyId = "fam-1",
            clientModifiedAt = now,
            serverSeq = 5L,
            updatedBy = "小林",
            itemId = "item-1",
            productId = "prod-1",
            spec = Spec(layers = 3, pulls = 130, packs = 24),
            priceFen = 4590L,
            quantity = 1,
            unitPrice = BigDecimal("1.47"),
            date = LocalDate.of(2026, 12, 24),
            store = "京东自营",
            recordedBy = "小林",
        )
        val purJson = SyncCodec.parseJsonObject(SyncCodec.encodePurchaseData(purchase.toEntity()))
        val decodedPur = SyncCodec.decodePurchase(
            SyncChangeDto(SyncTables.PURCHASES, purchase.id, now.toEpochMilli(), false, purJson, 5L, "小林"),
            familyId = "fam-1",
        ).toCore()
        assertEquals(purchase, decodedPur)
    }

    @Test
    fun c5_1_tokenExpiredPreservesOfflineDataOutboxCursorAndUploadsAfterSameAccountRelogin() = runBlocking {
        val dev = createDevice()
        val session = dev.sync.register("alice", "password123", "小林")
        val family = dev.sync.createFamily("小林家")
        dev.repo.createItem("基线抽纸", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, BigDecimal("1.50"), null)
        assertTrue(dev.sync.syncNow())
        val seqBeforeOffline = dev.repo.getLastServerSeq()
        assertTrue(seqBeforeOffline >= 2L)

        // 断网新建记录
        dev.network.setOnline(false)
        val offlineItem = dev.repo.createItem("OnlyOffline", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, BigDecimal("1.20"), null)
        assertEquals(2, dev.repo.getAllOutbox().size)
        assertTrue(dev.repo.observeItemSummaries().first().any { it.item.id == offlineItem.id })

        // 服务端使旧 token 失效（模拟 401 / token 过期），恢复联网触发同步
        fakeServer.revokeToken(session.token)
        dev.network.setOnline(true)
        assertFalse(dev.sync.syncNow())

        // R1：收到 401 后不清本机数据、不清待推送队列和游标，只暂停同步并标记待重新登录
        assertTrue(dev.sync.status.value.sessionExpired)
        val expiredSession = dev.store.session.value
        assertNotNull(expiredSession)
        assertTrue(expiredSession.reauthRequired)
        assertEquals("", expiredSession.token)
        assertEquals("alice", expiredSession.user.account)
        assertEquals(family.id, expiredSession.family?.id)
        assertTrue(dev.repo.observeItemSummaries().first().any { it.item.id == offlineItem.id })
        assertEquals(2, dev.repo.getAllOutbox().size)
        assertEquals(seqBeforeOffline, dev.repo.getLastServerSeq())

        // 原账号重新登录后（同一 userId 和 familyId），记录仍在并接着上传到服务器
        val relogged = dev.sync.login("alice", "password123")
        assertFalse(relogged.reauthRequired)
        assertEquals(session.user.id, relogged.user.id)
        assertEquals(family.id, relogged.family?.id)
        waitUntil { !dev.sync.status.value.sessionExpired && dev.repo.getAllOutbox().isEmpty() }

        assertTrue(dev.repo.observeItemSummaries().first().any { it.item.id == offlineItem.id })
        assertTrue(fakeServer.getFamilyRecords(family.id).any { it.table == SyncTables.ITEMS && it.id == offlineItem.id })
    }

    @Test
    fun c5_1_viewModelOn401EntersLockedLoginWithoutClearingAndSwitchAccountClearsAll() = runBlocking {
        val dev = createDevice(onClearLocalMedia = { ImageStorage.clearAllLocalMedia(context) })
        val app = context as Application
        val session = dev.sync.register("alice", "password123", "小林")
        dev.sync.createFamily("小林家")
        assertTrue(dev.sync.syncNow())

        val vm = MainViewModel(app, dev.repo, ocrEngine = null, syncManager = dev.sync)
        assertEquals(AppScreen.ItemList, vm.uiState.value.screen)

        // 离线新建并写入一张私有目录截图与缩略图
        dev.network.setOnline(false)
        val item = dev.repo.createItem("离线项", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, null, null)
        val shotsDir = File(context.filesDir, ImageStorage.SCREENSHOTS_DIR).apply { mkdirs() }
        val thumbsDir = File(context.filesDir, ImageStorage.THUMBS_DIR).apply { mkdirs() }
        val shotFile = File(shotsDir, "shot_r1_test.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val thumbFile = File(thumbsDir, "thumb_r1_test.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        dev.repo.saveQuote(
            itemId = item.id,
            productId = item.preferredProductId!!,
            priceFen = 1900L,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            store = "京东",
            link = null,
            screenshotPath = shotFile.absolutePath,
            croppedProductImagePath = thumbFile.absolutePath,
        )

        // 触发 401 -> ViewModel 进入登录页但保留全部本地数据与待推送队列
        fakeServer.revokeToken(session.token)
        dev.network.setOnline(true)
        assertFalse(dev.sync.syncNow())
        waitUntil { vm.uiState.value.screen is AppScreen.Login }

        assertEquals(true, vm.session.value?.reauthRequired)
        assertEquals("alice", vm.session.value?.user?.account)
        assertTrue(dev.repo.observeItemSummaries().first().any { it.item.id == item.id })
        assertTrue(dev.repo.getAllOutbox().isNotEmpty())
        assertTrue(shotFile.exists())
        assertTrue(thumbFile.exists())

        // 重建 ViewModel（模拟杀进程重开）仍落在锁定登录页且数据未丢
        val relaunchedVm = MainViewModel(app, dev.repo, ocrEngine = null, syncManager = dev.sync)
        assertEquals(AppScreen.Login, relaunchedVm.uiState.value.screen)
        assertEquals(true, relaunchedVm.session.value?.reauthRequired)

        // 用户在确认弹窗后点击「换账号」-> 按主动退出处理，清会话、清库、清私有图片
        relaunchedVm.switchAccountFromReauth()
        waitUntil { relaunchedVm.uiState.value.toastMessage == "已切换账号" }
        assertNull(dev.store.session.value)
        assertTrue(dev.repo.getAllOutbox().isEmpty())
        assertTrue(dev.repo.observeItemSummaries().first().isEmpty())
        assertEquals(0L, dev.repo.getLastServerSeq())
        assertFalse(shotFile.exists())
        assertFalse(thumbFile.exists())
    }

    @Test
    fun c5_2_delayedPullResponseAfterLogoutIsDiscardedAndNewFamilyStartsEmpty() = runBlocking {
        val pullHeldLatch = CountDownLatch(1)
        val releasePullLatch = CountDownLatch(1)
        val holdNextPull = AtomicBoolean(false)

        val interceptingHttp = ShengxinApiClient.defaultHttpClient().newBuilder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val response = chain.proceed(req)
                if (req.url.encodedPath == "/api/v1/sync/pull" && holdNextPull.compareAndSet(true, false)) {
                    pullHeldLatch.countDown()
                    releasePullLatch.await(10, TimeUnit.SECONDS)
                }
                response
            })
            .build()

        val devA = createDevice(customApiClient = ShengxinApiClient(interceptingHttp))
        val devB = createDevice()

        devA.sync.register("alice", "password123", "小林")
        val family1 = devA.sync.createFamily("旧家庭")
        val invite = devA.sync.createInvite()
        devB.sync.register("bob", "password123", "爸爸")
        devB.sync.joinFamily(invite.code)

        // 先让旧家庭有一条私有图片记录，以及 B 在远端写入新记录 OldFamily
        val shotsDir = File(context.filesDir, ImageStorage.SCREENSHOTS_DIR).apply { mkdirs() }
        val thumbsDir = File(context.filesDir, ImageStorage.THUMBS_DIR).apply { mkdirs() }
        val shotFile = File(shotsDir, "shot_c52.jpg").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        val thumbFile = File(thumbsDir, "thumb_c52.jpg").apply { writeBytes(byteArrayOf(10, 11, 12)) }
        val localBeforeLogout = devA.repo.createItem("旧家庭本机项", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, null, null)
        devA.repo.saveQuote(
            itemId = localBeforeLogout.id,
            productId = localBeforeLogout.preferredProductId!!,
            priceFen = 1800L,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            store = "京东",
            link = null,
            screenshotPath = shotFile.absolutePath,
            croppedProductImagePath = thumbFile.absolutePath,
        )
        assertTrue(devA.sync.syncNow())
        val oldEpoch = devA.store.session.value!!.sessionEpoch!!

        val oldFamilyRemote = devB.repo.createItem("OldFamily", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, null, null)
        assertTrue(devB.sync.syncNow())

        // 发起拉取并让响应暂缓交付
        holdNextPull.set(true)
        val delayedPullJob = launch(Dispatchers.IO) {
            devA.sync.pullOnly()
        }
        assertTrue(pullHeldLatch.await(5, TimeUnit.SECONDS), "Pull response should have been intercepted")

        // 拉取仍在路上时主动退出
        devA.sync.logout(clearLocalData = true)
        assertNull(devA.store.session.value)
        assertTrue(devA.repo.observeItemSummaries().first().isEmpty())
        assertTrue(devA.db.itemDao().observeActive().first().isEmpty())
        assertTrue(devA.repo.getAllOutbox().isEmpty())
        assertEquals(0L, devA.repo.getLastServerSeq())
        assertFalse(shotFile.exists(), "退出时应删除私有目录原图")
        assertFalse(thumbFile.exists(), "退出时应删除私有目录缩略图")

        // 放行延迟返回的拉取响应，本机库和游标必须仍为空
        releasePullLatch.countDown()
        delayedPullJob.join()
        assertTrue(devA.db.itemDao().observeActive().first().isEmpty())
        assertEquals(0L, devA.repo.getLastServerSeq())

        // 再直接模拟旧会话代号绕过取消尝试写库：事务内核对会话代号必须丢弃
        val stalePage = PullResponseDto(
            changes = listOf(
                SyncChangeDto(
                    table = SyncTables.ITEMS,
                    id = oldFamilyRemote.id,
                    clientModifiedAt = System.currentTimeMillis(),
                    deleted = false,
                    data = SyncCodec.parseJsonObject(SyncCodec.encodeItemData(oldFamilyRemote.toEntity())),
                    serverSeq = 99L,
                    updatedBy = "爸爸",
                )
            ),
            nextSince = 99L,
            hasMore = false,
        )
        assertFalse(devA.repo.applyPulledPage(family1.id, stalePage, expectedSessionEpoch = oldEpoch))
        assertTrue(devA.db.itemDao().observeActive().first().isEmpty())
        assertEquals(0L, devA.repo.getLastServerSeq())

        // 换新账号注册并建新家庭：清单必须为空
        devA.sync.register("frank", "password123", "小张")
        val family2 = devA.sync.createFamily("新家庭")
        assertTrue(devA.sync.syncNow())
        assertTrue(family2.id != family1.id)
        assertTrue(devA.repo.observeItemSummaries().first().isEmpty())
        assertTrue(devA.db.itemDao().observeActive().first().isEmpty())
    }

    @Test
    fun c5_3_localQueriesReturnOnlyCurrentFamilyAndLocalWhenNotInFamily() = runBlocking {
        val dev = createDevice()
        // 未加入家庭（默认 local）建一项
        val localItem = dev.repo.createItem("本机未入家庭项", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, null, null)

        // 直接向同一 Room 库写入 fam-a 和 fam-b 的记录，验证所有查询严格按当前 familyId 过滤
        val now = Instant.now()
        val prodA = app.shengxin.core.Product(familyId = "fam-a", clientModifiedAt = now, updatedBy = "甲", brand = "", name = "A抽纸", spec = Spec())
        val itemA = app.shengxin.core.Item(familyId = "fam-a", clientModifiedAt = now, updatedBy = "甲", name = "家庭A抽纸", category = Category.TISSUE, purchaseUnit = "提", basis = CompareBasis.PER_100_PULLS, preferredProductId = prodA.id)
        val quoteA = app.shengxin.core.Quote(familyId = "fam-a", clientModifiedAt = now, updatedBy = "甲", itemId = itemA.id, productId = prodA.id, priceFen = 1500L, spec = Spec(layers = 3, pulls = 100, packs = 24), quotedAt = now, recordedBy = "甲")

        val prodB = app.shengxin.core.Product(familyId = "fam-b", clientModifiedAt = now, updatedBy = "乙", brand = "", name = "B牙膏", spec = Spec())
        val itemB = app.shengxin.core.Item(familyId = "fam-b", clientModifiedAt = now, updatedBy = "乙", name = "家庭B牙膏", category = Category.TOOTHPASTE, purchaseUnit = "支", basis = CompareBasis.PER_GRAM, preferredProductId = prodB.id)
        val quoteB = app.shengxin.core.Quote(familyId = "fam-b", clientModifiedAt = now, updatedBy = "乙", itemId = itemB.id, productId = prodB.id, priceFen = 2200L, spec = Spec(grams = 200), quotedAt = now, recordedBy = "乙")

        dev.db.withTransaction {
            dev.db.productDao().upsert(prodA.toEntity())
            dev.db.itemDao().upsert(itemA.toEntity())
            dev.db.quoteDao().upsert(quoteA.toEntity())
            dev.db.productDao().upsert(prodB.toEntity())
            dev.db.itemDao().upsert(itemB.toEntity())
            dev.db.quoteDao().upsert(quoteB.toEntity())
        }

        // 未加入家庭：只看到 local
        assertEquals(listOf(localItem.id), dev.repo.observeItemSummaries().first().map { it.item.id })
        assertNotNull(dev.repo.observeItemDetail(localItem.id).first())
        assertNull(dev.repo.observeItemDetail(itemA.id).first())
        assertNull(dev.repo.getItem(itemA.id))
        assertNull(dev.repo.getLatestQuote(itemA.id, prodA.id))

        // 切到 fam-a：只看到 fam-a
        dev.store.saveSession(
            AuthSession(
                token = "tok-a",
                user = UserInfo("u-a", "user_a", "甲"),
                family = FamilyInfo("fam-a", "A家", listOf(FamilyMember("u-a", "甲"))),
            )
        )
        assertEquals(listOf(itemA.id), dev.repo.observeItemSummaries().first().map { it.item.id })
        assertNotNull(dev.repo.observeItemDetail(itemA.id).first())
        assertEquals(1500L, dev.repo.getLatestQuote(itemA.id, prodA.id)?.priceFen)
        assertNull(dev.repo.observeItemDetail(itemB.id).first())
        assertNull(dev.repo.observeItemDetail(localItem.id).first())

        // 切到 fam-b：只看到 fam-b
        dev.store.saveSession(
            AuthSession(
                token = "tok-b",
                user = UserInfo("u-b", "user_b", "乙"),
                family = FamilyInfo("fam-b", "B家", listOf(FamilyMember("u-b", "乙"))),
            )
        )
        assertEquals(listOf(itemB.id), dev.repo.observeItemSummaries().first().map { it.item.id })
        assertNotNull(dev.repo.observeItemDetail(itemB.id).first())
        assertNull(dev.repo.observeItemDetail(itemA.id).first())
    }

    @Test
    fun c5_4_setAlternateAsPreferredSyncsToPeerAndPreservesDraftsOnOriginalProducts() = runBlocking {
        val devA = createDevice()
        val devB = createDevice()

        devA.sync.register("alice", "password123", "小林")
        devA.sync.createFamily("小林家")
        val invite = devA.sync.createInvite()
        devB.sync.register("mom", "password123", "妈妈")
        devB.sync.joinFamily(invite.code)

        // A 建项，首选 60 元（等），备用 18 元（囤），推送给 B
        val item = devA.repo.createItem(
            name = "维达抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.00"),
            manualUsual = BigDecimal("2.00"),
        )
        val originalPrefId = item.preferredProductId!!
        val originalAlt = devA.repo.ensureProductForSlot(item.id, useAlternate = true)!!
        devA.repo.saveQuote(
            itemId = item.id,
            productId = originalPrefId,
            priceFen = 6000L,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            store = "拼多多",
            link = null,
            screenshotPath = null,
            croppedProductImagePath = null,
        )
        devA.repo.saveQuote(
            itemId = item.id,
            productId = originalAlt.id,
            priceFen = 1800L,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            store = "京东",
            link = null,
            screenshotPath = null,
            croppedProductImagePath = null,
        )
        assertTrue(devA.sync.syncNow())
        assertTrue(devB.sync.syncNow())
        assertEquals(originalPrefId, devB.repo.getItem(item.id)?.preferredProductId)
        assertEquals(Verdict.WAIT, devB.repo.observeItemSummaries().first().single().verdict)

        // A 在首选和备用上各自留一份草稿
        devA.repo.upsertDraftForEdit(
            itemId = item.id,
            productId = originalPrefId,
            priceFen = 1900L,
            priceSuspicious = true,
            spec = Spec(layers = 3, pulls = 100, packs = 24),
            suspiciousSpecFields = emptyMap(),
            store = "拼多多",
            link = null,
            screenshotPath = null,
        )
        devA.repo.upsertDraftForEdit(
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
        assertTrue(devA.repo.getAllOutbox().isEmpty())

        // R3：将备用设为首选 -> 只产生一次 Item 同步修改，且各自草稿跟着原商品走
        val swapped = devA.repo.swapPreferredAndAlternate(item.id)
        assertNotNull(swapped)
        assertEquals(originalAlt.id, swapped.preferredProductId)
        assertEquals(originalPrefId, swapped.alternateProductId)
        val outboxAfterSwap = devA.repo.getAllOutbox()
        assertEquals(1, outboxAfterSwap.size)
        assertEquals(SyncTables.ITEMS, outboxAfterSwap.single().tableName)
        assertEquals(item.id, outboxAfterSwap.single().recordId)

        val prefDetailA = devA.repo.observeItemDetail(item.id, useAlternate = false).first()!!
        val altDetailA = devA.repo.observeItemDetail(item.id, useAlternate = true).first()!!
        assertEquals(originalAlt.id, prefDetailA.activeProduct?.id)
        assertEquals(1800L, prefDetailA.latestQuote?.priceFen)
        assertEquals(500L, prefDetailA.pendingDraft?.priceFen)
        assertEquals(originalPrefId, altDetailA.activeProduct?.id)
        assertEquals(6000L, altDetailA.latestQuote?.priceFen)
        assertEquals(1900L, altDetailA.pendingDraft?.priceFen)

        // 同步到另一端 B：B 看到首选已换且结论立即重算为「囤」
        assertTrue(devA.sync.syncNow())
        assertTrue(devB.sync.syncNow())
        val itemOnB = devB.repo.getItem(item.id)!!
        assertEquals(originalAlt.id, itemOnB.preferredProductId)
        assertEquals(originalPrefId, itemOnB.alternateProductId)
        val summaryOnB = devB.repo.observeItemSummaries().first().single()
        assertEquals(1800L, summaryOnB.latestQuote?.priceFen)
        assertEquals(Verdict.STOCK_UP, summaryOnB.verdict)
    }

    @Test
    fun c5_5_legacy818c636SessionJsonAndDbUpgradePreservesLoginAndData() = runBlocking {
        // 模拟 818c636 写入的会话 JSON（无 reauthRequired、无 sessionEpoch 字段）与无 session_epoch 的 v5 数据库
        val devSeed = createDevice()
        val liveSession = devSeed.sync.register("alice", "password123", "小林")
        val family = devSeed.sync.createFamily("小林家")
        val item = devSeed.repo.createItem("升级前抽纸", Category.TISSUE, "提", CompareBasis.PER_100_PULLS, BigDecimal("1.50"), null)
        assertTrue(devSeed.sync.syncNow())
        val savedSeq = devSeed.repo.getLastServerSeq()

        // 按 818c636 结构序列化 AuthSession（不含新字段）并用 Gson 反序列化
        val legacyJson = """
            {
              "token": "${liveSession.token}",
              "user": {"id": "${liveSession.user.id}", "account": "alice", "nickname": "小林"},
              "family": {"id": "${family.id}", "name": "${family.name}", "members": [{"userId": "${liveSession.user.id}", "nickname": "小林"}]}
            }
        """.trimIndent()
        val parsed = com.google.gson.Gson().fromJson(legacyJson, AuthSession::class.java)
        assertFalse(parsed.reauthRequired)
        assertNull(parsed.sessionEpoch)
        assertTrue(parsed.hasValidToken)

        // 清掉 DB 里的 session_epoch 模拟 818c636 升级前状态，但保留数据和 last_server_seq
        devSeed.repo.clearSessionEpoch()
        assertNull(devSeed.repo.getSessionEpoch())
        devSeed.store.saveSession(parsed)

        // 用新版本 SyncManager + MainViewModel 打开，登录态与数据都在且首次同步自动补齐会话代号
        val upgradedSync = SyncManager(
            sessionStore = devSeed.store,
            repository = devSeed.repo,
            apiClient = apiClient,
            networkMonitor = devSeed.network,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(openScopes::add),
        ).also(openManagers::add)
        val upgradedVm = MainViewModel(context as Application, devSeed.repo, ocrEngine = null, syncManager = upgradedSync)

        assertEquals(AppScreen.ItemList, upgradedVm.uiState.value.screen)
        assertEquals(listOf(item.id), devSeed.repo.observeItemSummaries().first().map { it.item.id })
        assertEquals(savedSeq, devSeed.repo.getLastServerSeq())

        // 升级后继续新增并同步到服务端
        val afterUpgrade = devSeed.repo.createItem("升级后新项", Category.WIPES, "包", CompareBasis.PER_PIECE, null, null)
        assertTrue(upgradedSync.syncNow())
        assertNotNull(devSeed.store.session.value?.sessionEpoch)
        assertEquals(devSeed.store.session.value?.sessionEpoch, devSeed.repo.getSessionEpoch())
        assertTrue(fakeServer.getFamilyRecords(family.id).any { it.table == SyncTables.ITEMS && it.id == afterUpgrade.id })
    }

    private suspend fun waitUntil(timeoutMs: Long = 4_000L, predicate: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            delay(40)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(predicate(), "Timed out after ${timeoutMs}ms")
    }
}
