package app.shengxin.shopping.reminder

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Purchase
import app.shengxin.core.Spec
import app.shengxin.core.remindAt
import app.shengxin.shopping.data.LOCAL_FAMILY_ID
import app.shengxin.shopping.data.LOCAL_NICKNAME
import app.shengxin.shopping.data.ShengxinDatabase
import app.shengxin.shopping.data.ShengxinRepository
import app.shengxin.shopping.sync.FakeNetworkMonitor
import app.shengxin.shopping.sync.FakeShengxinServer
import app.shengxin.shopping.sync.InMemorySessionStore
import app.shengxin.shopping.sync.ShengxinApiClient
import app.shengxin.shopping.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReminderSchedulerTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private lateinit var context: Context
    private lateinit var db: ShengxinDatabase
    private lateinit var fakePlatform: FakeAlarmPlatform
    private var nowMs: Long = 0L
    private var activeFamilyId: String? = LOCAL_FAMILY_ID
    private lateinit var scheduler: ReminderScheduler
    private lateinit var repository: ShengxinRepository

    private class FakeAlarmPlatform : AlarmPlatform {
        var canExact: Boolean = true
        val scheduledAlarms = linkedMapOf<String, Long>()
        val shownNotifications = mutableListOf<Triple<String, String, String>>()
        val cancelledNotifications = mutableListOf<String>()

        override fun canScheduleExactAlarms(): Boolean = canExact

        override fun scheduleExact(itemId: String, triggerAtMs: Long): Boolean {
            if (!canExact) return false
            scheduledAlarms[itemId] = triggerAtMs
            return true
        }

        override fun cancel(itemId: String) {
            scheduledAlarms.remove(itemId)
        }

        override fun showNotification(itemId: String, title: String, body: String): Boolean {
            shownNotifications.add(Triple(itemId, title, body))
            return true
        }

        override fun cancelNotification(itemId: String) {
            cancelledNotifications.add(itemId)
        }

        fun simulateRebootClearOsAlarms() {
            scheduledAlarms.clear()
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ShengxinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fakePlatform = FakeAlarmPlatform()
        nowMs = ZonedDateTime.of(LocalDate.of(2026, 12, 24), LocalTime.of(10, 0), zone).toInstant().toEpochMilli()
        activeFamilyId = LOCAL_FAMILY_ID
        scheduler = ReminderScheduler(
            db = db,
            platform = fakePlatform,
            activeFamilyIdProvider = { activeFamilyId },
            clock = { nowMs },
            zoneProvider = { zone },
        )
        repository = ShengxinRepository(
            db = db,
            onReminderDataChanged = { scheduler.rescheduleAll() },
            todayProvider = { LocalDate.of(2026, 12, 24) },
            identityProvider = { (activeFamilyId ?: LOCAL_FAMILY_ID) to LOCAL_NICKNAME },
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun reschedulesOnPurchaseChangesAndCancelsWhenFewerThanTwoValid() = runTest {
        val item = repository.createItem(
            name = "维达超韧抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.55"),
            manualUsual = BigDecimal("1.79"),
        )
        val prodId = item.preferredProductId!!

        // 第 1 笔买入：尚无补货日，不排闹钟
        val p1 = repository.savePurchase(
            Purchase(
                updatedBy = "妈妈",
                itemId = item.id,
                productId = prodId,
                spec = Spec(layers = 3, pulls = 130, packs = 24),
                priceFen = 4740L,
                quantity = 1,
                unitPrice = BigDecimal("1.52"),
                date = LocalDate.of(2026, 10, 25),
                store = "山姆",
                recordedBy = "妈妈",
            )
        )
        assertTrue(fakePlatform.scheduledAlarms.isEmpty())
        assertNull(db.localReminderDao().getByItemId(item.id))

        // 第 2 笔买入（12/02，间隔 38 天）：推算补货日 2027-01-09，提醒时间 2027-01-06 09:00
        val p2 = repository.savePurchase(
            Purchase(
                updatedBy = "妈妈",
                itemId = item.id,
                productId = prodId,
                spec = Spec(layers = 3, pulls = 130, packs = 24),
                priceFen = 4740L,
                quantity = 1,
                unitPrice = BigDecimal("1.52"),
                date = LocalDate.of(2026, 12, 2),
                store = "山姆",
                recordedBy = "妈妈",
            )
        )
        val expectedTrigger1 = remindAt(LocalDate.of(2027, 1, 9), leadDays = 3, hour = 9, zone = zone).toEpochMilli()
        assertEquals(expectedTrigger1, fakePlatform.scheduledAlarms[item.id])
        assertEquals("2027-01-09", db.localReminderDao().getByItemId(item.id)?.restockDate)

        // 再记一笔囤货（12/20 买 2 提）：重算并重排闹钟
        val p3 = repository.savePurchase(
            Purchase(
                updatedBy = "我",
                itemId = item.id,
                productId = prodId,
                spec = Spec(layers = 3, pulls = 130, packs = 24),
                priceFen = 8780L,
                quantity = 2,
                unitPrice = BigDecimal("1.41"),
                date = LocalDate.of(2026, 12, 20),
                store = "京东自营",
                recordedBy = "我",
            )
        )
        // 10/25 -> 12/20 = 56 天，前序 2 提 -> 平均 28 天/提，最近买 2 提 -> 12/20 + 56 = 2027-02-14
        val expectedTrigger2 = remindAt(LocalDate.of(2027, 2, 14), leadDays = 3, hour = 9, zone = zone).toEpochMilli()
        assertEquals(expectedTrigger2, fakePlatform.scheduledAlarms[item.id])

        // 删除后只剩 1 笔有效记录 -> 取消闹钟并清理本机闹钟表
        repository.softDeletePurchase(p2.id)
        repository.softDeletePurchase(p3.id)
        assertNull(fakePlatform.scheduledAlarms[item.id])
        assertNull(db.localReminderDao().getByItemId(item.id))
        assertNotNull(db.purchaseDao().getById(p1.id))
    }

    @Test
    fun firesNotificationFormatsU7AndSupportsSnoozeAndBootRecovery() = runTest {
        val item = repository.createItem(
            name = "维达超韧抽纸",
            category = Category.TISSUE,
            purchaseUnit = "提",
            basis = CompareBasis.PER_100_PULLS,
            manualGood = BigDecimal("1.55"),
            manualUsual = BigDecimal("1.79"),
        )
        val prodId = item.preferredProductId!!

        repository.savePurchase(
            Purchase(
                updatedBy = "我",
                itemId = item.id,
                productId = prodId,
                spec = Spec(layers = 3, pulls = 130, packs = 24),
                priceFen = 4930L,
                quantity = 1,
                unitPrice = BigDecimal("1.58"),
                date = LocalDate.of(2026, 10, 25),
                store = "京东",
                recordedBy = "我",
            )
        )
        repository.savePurchase(
            Purchase(
                updatedBy = "妈妈",
                itemId = item.id,
                productId = prodId,
                spec = Spec(layers = 3, pulls = 130, packs = 24),
                priceFen = 4740L,
                quantity = 1,
                unitPrice = BigDecimal("1.52"),
                date = LocalDate.of(2026, 12, 2),
                store = "山姆",
                recordedBy = "妈妈",
            )
        )
        val expectedTrigger = remindAt(LocalDate.of(2027, 1, 9), 3, 9, zone).toEpochMilli()
        assertEquals(expectedTrigger, fakePlatform.scheduledAlarms[item.id])

        // 模拟手机重启：系统闹钟被清空，BOOT_COMPLETED 触发恢复
        fakePlatform.simulateRebootClearOsAlarms()
        assertTrue(fakePlatform.scheduledAlarms.isEmpty())
        val restored = scheduler.rescheduleAll(fromBoot = true)
        assertEquals(1, restored)
        assertEquals(expectedTrigger, fakePlatform.scheduledAlarms[item.id])

        // 时间来到 2027-01-06 09:00，闹钟触发
        nowMs = expectedTrigger
        assertTrue(scheduler.onAlarmFired(item.id))
        assertEquals(1, fakePlatform.shownNotifications.size)
        val (notifItemId, title, body) = fakePlatform.shownNotifications.single()
        assertEquals(item.id, notifItemId)
        assertEquals("维达超韧抽纸 · 3 天后用完", title)
        assertEquals("好价线 ¥1.55 · 妈妈 山姆 ¥1.52", body)

        // 触发后再重排不会重复排旧闹钟
        fakePlatform.simulateRebootClearOsAlarms()
        assertEquals(0, scheduler.rescheduleAll(fromBoot = true))
        assertTrue(fakePlatform.scheduledAlarms.isEmpty())

        // 点通知「推后 3 天」：本机闹钟推到 2027-01-09 09:00，重启后依然保留
        val snoozedMs = scheduler.snoozeItem(item.id, days = 3)
        val expectedSnooze = ZonedDateTime.of(LocalDate.of(2027, 1, 9), LocalTime.of(9, 0), zone).toInstant().toEpochMilli()
        assertEquals(expectedSnooze, snoozedMs)
        assertEquals(expectedSnooze, fakePlatform.scheduledAlarms[item.id])
        assertTrue(item.id in fakePlatform.cancelledNotifications)

        fakePlatform.simulateRebootClearOsAlarms()
        assertEquals(1, scheduler.rescheduleAll(fromBoot = true))
        assertEquals(expectedSnooze, fakePlatform.scheduledAlarms[item.id])
    }

    @Test
    fun syncPullPurchaseReschedulesAndLogoutCancelsAllAlarms() = runBlocking {
        val server = FakeShengxinServer().also { it.start() }
        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dbA = Room.inMemoryDatabaseBuilder(context, ShengxinDatabase::class.java).allowMainThreadQueries().build()
        val dbB = Room.inMemoryDatabaseBuilder(context, ShengxinDatabase::class.java).allowMainThreadQueries().build()
        try {
            val api = ShengxinApiClient()
            val storeA = InMemorySessionStore(initialServerUrl = server.baseUrl)
            val storeB = InMemorySessionStore(initialServerUrl = server.baseUrl)
            val platformB = FakeAlarmPlatform()
            val fixedNow = ZonedDateTime.of(LocalDate.of(2026, 12, 24), LocalTime.of(10, 0), zone).toInstant().toEpochMilli()
            val schedulerB = ReminderScheduler(
                db = dbB,
                platform = platformB,
                activeFamilyIdProvider = { storeB.session.value?.family?.id },
                clock = { fixedNow },
                zoneProvider = { zone },
            )
            val repoA = ShengxinRepository(
                db = dbA,
                identityProvider = {
                    val s = storeA.session.value
                    (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
                },
            )
            val repoB = ShengxinRepository(
                db = dbB,
                onReminderDataChanged = { schedulerB.rescheduleAll() },
                identityProvider = {
                    val s = storeB.session.value
                    (s?.family?.id ?: LOCAL_FAMILY_ID) to (s?.user?.nickname ?: LOCAL_NICKNAME)
                },
            )
            val syncA = SyncManager(storeA, repoA, api, FakeNetworkMonitor(true), scopeA)
            val syncB = SyncManager(
                sessionStore = storeB,
                repository = repoB,
                apiClient = api,
                networkMonitor = FakeNetworkMonitor(true),
                scope = scopeB,
                onCancelAllReminders = { schedulerB.cancelAll() },
            )

            syncA.register("w41_mom", "password123", "妈妈")
            syncA.createFamily("测试家")
            val invite = syncA.createInvite()
            syncB.register("w41_me", "password123", "我")
            syncB.joinFamily(invite.code)

            // 设备 A 创建清单项并记两笔买入，推送到服务端
            val item = repoA.createItem(
                name = "维达抽纸",
                category = Category.TISSUE,
                purchaseUnit = "提",
                basis = CompareBasis.PER_100_PULLS,
                manualGood = BigDecimal("1.55"),
                manualUsual = BigDecimal("1.79"),
            )
            val prodId = item.preferredProductId!!
            repoA.savePurchase(
                Purchase(
                    updatedBy = "妈妈",
                    itemId = item.id,
                    productId = prodId,
                    spec = Spec(layers = 3, pulls = 130, packs = 24),
                    priceFen = 4590L,
                    quantity = 1,
                    unitPrice = BigDecimal("1.47"),
                    date = LocalDate.of(2026, 10, 25),
                    store = "山姆",
                    recordedBy = "妈妈",
                )
            )
            repoA.savePurchase(
                Purchase(
                    updatedBy = "妈妈",
                    itemId = item.id,
                    productId = prodId,
                    spec = Spec(layers = 3, pulls = 130, packs = 24),
                    priceFen = 4590L,
                    quantity = 1,
                    unitPrice = BigDecimal("1.47"),
                    date = LocalDate.of(2026, 12, 2),
                    store = "山姆",
                    recordedBy = "妈妈",
                )
            )
            assertTrue(syncA.syncNow())

            // 设备 B 拉取同步后自动排好精确闹钟
            assertTrue(syncB.syncNow())
            val expectedTrigger = remindAt(LocalDate.of(2027, 1, 9), 3, 9, zone).toEpochMilli()
            assertEquals(expectedTrigger, platformB.scheduledAlarms[item.id])
            assertNotNull(dbB.localReminderDao().getByItemId(item.id))

            // 设备 B 退出登录：取消全部本机闹钟并清空 local_reminders
            syncB.logout(clearLocalData = true)
            assertTrue(platformB.scheduledAlarms.isEmpty())
            assertTrue(dbB.localReminderDao().getAll().isEmpty())
        } finally {
            scopeA.cancel()
            scopeB.cancel()
            dbA.close()
            dbB.close()
            server.shutdown()
        }
    }

    @Test
    fun androidAlarmPlatformRegistersAndCancelsExactAlarmViaAlarmManager() {
        val alarmManager = context.getSystemService(AlarmManager::class.java)!!
        val shadowAlarm = Shadows.shadowOf(alarmManager)
        val platform = AndroidAlarmPlatform(context)

        val triggerAt = System.currentTimeMillis() + 120_000L

        // Android 14+ 未授权精确闹钟时安全返回 false 且不抛 SecurityException
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertFalse(platform.canScheduleExactAlarms())
        assertFalse(platform.scheduleExact("item-alarm-test", triggerAt))
        assertTrue(shadowAlarm.scheduledAlarms.isEmpty())

        // 授权精确闹钟后可正常注册并取消
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        assertTrue(platform.canScheduleExactAlarms())
        assertTrue(platform.scheduleExact("item-alarm-test", triggerAt))
        val scheduled = shadowAlarm.scheduledAlarms
        assertEquals(1, scheduled.size)
        assertEquals(triggerAt, scheduled.single().triggerAtTime)

        platform.cancel("item-alarm-test")
        assertTrue(shadowAlarm.scheduledAlarms.isEmpty())
    }

    @Test
    fun parsesNotificationNavigationIntentsAndDetectsXiaomiDevices() {
        val openItemIntent = Intent(ReminderContract.ACTION_OPEN_ITEM).apply {
            putExtra(ReminderContract.EXTRA_ITEM_ID, "item-42")
            putExtra(ReminderContract.EXTRA_NOTIFICATION_ID, 12345)
        }
        val parsedOpen = ReminderContract.parseNavigation(openItemIntent)
        assertEquals(ReminderNavigation.OpenItem("item-42"), parsedOpen?.navigation)
        assertEquals(12345, parsedOpen?.notificationId)

        val boughtIntent = Intent(ReminderContract.ACTION_OPEN_PURCHASE_LOG).apply {
            putExtra(ReminderContract.EXTRA_ITEM_ID, "item-42")
        }
        val parsedBought = ReminderContract.parseNavigation(boughtIntent)
        assertEquals(ReminderNavigation.OpenPurchaseLog("item-42"), parsedBought?.navigation)
        assertNull(parsedBought?.notificationId)

        assertTrue(ReminderPermissionHelper.isXiaomiDevice("Xiaomi", "Xiaomi"))
        assertTrue(ReminderPermissionHelper.isXiaomiDevice("Xiaomi", "Redmi"))
        assertFalse(ReminderPermissionHelper.isXiaomiDevice("Google", "google"))
    }
}
