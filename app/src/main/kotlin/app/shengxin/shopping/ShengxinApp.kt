package app.shengxin.shopping

import android.app.Application
import app.shengxin.shopping.data.ImageStorage
import app.shengxin.shopping.data.LOCAL_FAMILY_ID
import app.shengxin.shopping.data.LOCAL_NICKNAME
import app.shengxin.shopping.data.LOCAL_USER_ID
import app.shengxin.shopping.data.ShengxinDatabase
import app.shengxin.shopping.data.ShengxinRepository
import app.shengxin.shopping.reminder.AndroidAlarmPlatform
import app.shengxin.shopping.reminder.ReminderScheduler
import app.shengxin.shopping.sync.AndroidNetworkMonitor
import app.shengxin.shopping.sync.AndroidProductMediaIo
import app.shengxin.shopping.sync.BrandIconCache
import app.shengxin.shopping.sync.EncryptedSessionStore
import app.shengxin.shopping.sync.SessionStore
import app.shengxin.shopping.sync.ShengxinApiClient
import app.shengxin.shopping.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class ShengxinApp : Application() {
    val appScope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    val sessionStore: SessionStore by lazy { EncryptedSessionStore(this) }
    val database: ShengxinDatabase by lazy { ShengxinDatabase.open(this) }
    val alarmPlatform: AndroidAlarmPlatform by lazy { AndroidAlarmPlatform(this) }
    val reminderScheduler: ReminderScheduler by lazy {
        ReminderScheduler(
            db = database,
            platform = alarmPlatform,
            activeFamilyIdProvider = { sessionStore.session.value?.family?.id },
        )
    }
    val repository: ShengxinRepository by lazy {
        ShengxinRepository(
            db = database,
            identityProvider = {
                val session = sessionStore.session.value
                val familyId = session?.family?.id ?: LOCAL_FAMILY_ID
                val nickname = session?.user?.nickname?.takeIf { it.isNotBlank() } ?: LOCAL_NICKNAME
                familyId to nickname
            },
            familyIdFlow = sessionStore.session
                .map { it?.family?.id ?: LOCAL_FAMILY_ID }
                .distinctUntilChanged(),
            userIdFlow = sessionStore.session
                .map { it?.user?.id?.takeIf { id -> id.isNotBlank() } ?: LOCAL_USER_ID }
                .distinctUntilChanged(),
            userIdProvider = {
                sessionStore.session.value?.user?.id?.takeIf { it.isNotBlank() } ?: LOCAL_USER_ID
            },
            onClearLocalMedia = { ImageStorage.clearAllLocalMedia(this) },
            onReminderDataChanged = { reminderScheduler.rescheduleAll() },
        )
    }
    val apiClient: ShengxinApiClient by lazy { ShengxinApiClient() }
    val brandIconCache: BrandIconCache by lazy { BrandIconCache(this, apiClient, sessionStore) }
    val productMediaIo: AndroidProductMediaIo by lazy { AndroidProductMediaIo(this) }
    val networkMonitor: AndroidNetworkMonitor by lazy { AndroidNetworkMonitor(this) }
    val syncManager: SyncManager by lazy {
        SyncManager(
            sessionStore = sessionStore,
            repository = repository,
            apiClient = apiClient,
            networkMonitor = networkMonitor,
            scope = appScope,
            onCancelAllReminders = { reminderScheduler.cancelAll() },
            productMediaIo = productMediaIo,
        ).also { it.start() }
    }

    override fun onCreate() {
        super.onCreate()
        alarmPlatform.ensureNotificationChannel()
    }
}
