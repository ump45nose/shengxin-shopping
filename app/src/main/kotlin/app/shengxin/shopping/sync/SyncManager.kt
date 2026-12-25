package app.shengxin.shopping.sync

import app.shengxin.core.Category
import app.shengxin.core.Spec
import app.shengxin.shopping.data.LOCAL_FAMILY_ID
import app.shengxin.shopping.data.LOCAL_USER_ID
import app.shengxin.shopping.data.ShengxinRepository
import app.shengxin.shopping.data.SpecEmbedded
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import kotlin.math.min

data class SyncStatusState(
    val isOnline: Boolean = true,
    val isSyncing: Boolean = false,
    val isWsConnected: Boolean = false,
    val errorReason: String? = null,
    val errorSinceMs: Long? = null,
    val lastSyncedAtMs: Long? = null,
    val sessionExpired: Boolean = false,
) {
    val showOfflineBanner: Boolean
        get() = !isOnline || errorReason != null
}

class SyncManager(
    val sessionStore: SessionStore,
    private val repository: ShengxinRepository,
    private val apiClient: ShengxinApiClient,
    private val networkMonitor: NetworkStateProvider,
    private val scope: CoroutineScope,
    private val pushBaseBackoffMs: Long = 2_000L,
    private val pushMaxBackoffMs: Long = 60_000L,
    private val wsBaseReconnectDelayMs: Long = 5_000L,
    private val wsMaxReconnectDelayMs: Long = 60_000L,
    private val pullPageLimit: Int = 200,
    private val onCancelAllReminders: (suspend () -> Unit)? = null,
    private val productMediaIo: ProductMediaIo? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val _status = MutableStateFlow(initialStatusFor(sessionStore, networkMonitor))
    val status: StateFlow<SyncStatusState> = _status.asStateFlow()

    private val authMutex = Mutex()
    private val syncMutex = Mutex()
    private val wsLock = Any()
    private val lifecycleLock = Any()
    private val inFlightSyncJobs = mutableSetOf<Job>()

    @Volatile
    private var currentEpoch: String? = sessionStore.session.value?.sessionEpoch

    @Volatile
    private var inForeground: Boolean = false

    @Volatile
    private var started: Boolean = false

    private var activeWebSocket: WebSocket? = null
    private var wsReconnectJob: Job? = null
    private var wsReconnectAttempt: Int = 0

    private var pushRetryJob: Job? = null
    private var pushFailureCount: Int = 0
    private var outboxTriggerJob: Job? = null

    init {
        repository.bindFamilyIdFlow(
            sessionStore.session
                .map { it?.family?.id ?: LOCAL_FAMILY_ID }
                .distinctUntilChanged()
        )
        repository.bindUserIdFlow(
            sessionStore.session
                .map { it?.user?.id?.takeIf { id -> id.isNotBlank() } ?: LOCAL_USER_ID }
                .distinctUntilChanged()
        )
    }

    fun start() {
        if (started) return
        started = true

        scope.launch {
            var wasOnline = networkMonitor.isOnline.value
            networkMonitor.isOnline.collect { online ->
                _status.update { current ->
                    if (!online) {
                        current.copy(
                            isOnline = false,
                            isWsConnected = false,
                            errorReason = current.errorReason ?: "网络已断开",
                            errorSinceMs = current.errorSinceMs ?: clock(),
                        )
                    } else {
                        current.copy(isOnline = true)
                    }
                }
                if (online && !wasOnline) {
                    pushFailureCount = 0
                    wsReconnectAttempt = 0
                    pushRetryJob?.cancel()
                    if (hasActiveFamilySession()) {
                        requestSync()
                        if (inForeground) {
                            connectWebSocketNow()
                        }
                    }
                } else if (!online) {
                    disconnectWebSocket(cancelReconnect = true)
                }
                wasOnline = online
            }
        }

        scope.launch {
            repository.observeOutbox().drop(1).collectLatest { outbox ->
                if (outbox.isNotEmpty() && hasActiveFamilySession()) {
                    outboxTriggerJob?.cancel()
                    outboxTriggerJob = scope.launch {
                        delay(150)
                        if (!hasActiveFamilySession()) return@launch
                        if (networkMonitor.isOnline.value) {
                            syncNow(pullAfterPush = false)
                        } else {
                            _status.update {
                                it.copy(
                                    isOnline = false,
                                    errorReason = it.errorReason ?: "网络已断开",
                                    errorSinceMs = it.errorSinceMs ?: clock(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun onForeground() {
        inForeground = true
        if (hasActiveFamilySession()) {
            requestSync()
            if (networkMonitor.isOnline.value) {
                connectWebSocketNow()
            }
        }
    }

    fun onBackground() {
        inForeground = false
        disconnectWebSocket(cancelReconnect = true)
    }

    fun requestSync() {
        if (!hasActiveFamilySession()) return
        pushRetryJob?.cancel()
        scope.launch {
            syncNow(pullAfterPush = true)
        }
    }

    suspend fun checkHealthz(url: String? = null): Result<HealthzResponse> {
        val target = url ?: sessionStore.serverUrl.value
        val normalized = normalizeServerUrl(target)
            ?: return Result.failure(IllegalArgumentException("服务器地址格式不正确"))
        return runCatching { apiClient.healthz(normalized) }
    }

    suspend fun register(account: String, password: String, nickname: String): AuthSession = authMutex.withLock {
        val baseUrl = sessionStore.serverUrl.value
        val resp = apiClient.register(baseUrl, account.trim(), password, nickname.trim())
        val epoch = newSessionEpoch()
        repository.setSessionEpoch(epoch)
        synchronized(lifecycleLock) {
            currentEpoch = epoch
        }
        val auth = AuthSession(
            token = resp.token,
            user = resp.user,
            family = resp.family,
            reauthRequired = false,
            sessionEpoch = epoch,
        )
        sessionStore.saveSession(auth)
        pushFailureCount = 0
        wsReconnectAttempt = 0
        _status.update {
            it.copy(
                sessionExpired = false,
                errorReason = null,
                errorSinceMs = null,
            )
        }
        auth
    }

    suspend fun login(account: String, password: String): AuthSession = authMutex.withLock {
        val baseUrl = sessionStore.serverUrl.value
        val previous = sessionStore.session.value
        val resp = apiClient.login(baseUrl, account.trim(), password)

        val sameUserAndFamily = previous != null &&
            previous.user.id == resp.user.id &&
            previous.family?.id == resp.family?.id

        // 若此前持有另一个账号或家庭的本地数据，切入新身份前彻底停同步、取消闹钟并清库，防止串数据
        if (previous != null && previous.family != null && !sameUserAndFamily) {
            stopSyncLocked(invalidateDbEpoch = true)
            runCatching { onCancelAllReminders?.invoke() }
            repository.clearAllDataForLogout()
        }

        val epoch = newSessionEpoch()
        repository.setSessionEpoch(epoch)
        synchronized(lifecycleLock) {
            currentEpoch = epoch
        }

        val auth = AuthSession(
            token = resp.token,
            user = resp.user,
            family = resp.family,
            cachedInvite = if (sameUserAndFamily) previous?.cachedInvite else null,
            reauthRequired = false,
            sessionEpoch = epoch,
        )
        if (auth.family != null) {
            repository.adoptLocalDataIntoFamily(auth.family.id, auth.user.nickname)
        }
        sessionStore.saveSession(auth)
        pushFailureCount = 0
        wsReconnectAttempt = 0
        _status.update {
            it.copy(
                sessionExpired = false,
                errorReason = null,
                errorSinceMs = null,
            )
        }
        if (auth.family != null) {
            requestSync()
            if (inForeground && networkMonitor.isOnline.value) {
                connectWebSocketNow()
            }
        }
        auth
    }

    suspend fun refreshMe(): AuthSession? {
        val current = sessionStore.session.value?.takeIf { it.hasValidToken } ?: return null
        val baseUrl = sessionStore.serverUrl.value
        return try {
            val me = apiClient.me(baseUrl, current.token)
            val latest = sessionStore.session.value
            if (latest == null || latest.token != current.token || !latest.hasValidToken) {
                return null
            }
            val updated = latest.copy(user = me.user, family = me.family)
            sessionStore.saveSession(updated)
            updated
        } catch (e: ApiException) {
            if (e.httpCode == 401) {
                handleUnauthorized(expectedEpoch = current.sessionEpoch, expectedToken = current.token)
            }
            throw e
        }
    }

    suspend fun createFamily(name: String): FamilyInfo = authMutex.withLock {
        val current = sessionStore.session.value?.takeIf { it.hasValidToken }
            ?: throw ApiException(401, "unauthorized", "请先登录")
        val family = try {
            apiClient.createFamily(sessionStore.serverUrl.value, current.token, name.trim())
        } catch (e: ApiException) {
            if (e.httpCode == 401) {
                handleUnauthorized(expectedEpoch = current.sessionEpoch, expectedToken = current.token)
            }
            throw e
        }
        repository.adoptLocalDataIntoFamily(family.id, current.user.nickname)
        sessionStore.updateFamily(family)
        _status.update { it.copy(errorReason = null, errorSinceMs = null) }
        requestSync()
        if (inForeground && networkMonitor.isOnline.value) {
            connectWebSocketNow()
        }
        family
    }

    suspend fun previewInvite(code: String): InvitePreview {
        val current = sessionStore.session.value?.takeIf { it.hasValidToken }
            ?: throw ApiException(401, "unauthorized", "请先登录")
        return try {
            apiClient.previewInvite(sessionStore.serverUrl.value, current.token, code)
        } catch (e: ApiException) {
            if (e.httpCode == 401) {
                handleUnauthorized(expectedEpoch = current.sessionEpoch, expectedToken = current.token)
            }
            throw e
        }
    }

    suspend fun joinFamily(code: String): FamilyInfo = authMutex.withLock {
        val current = sessionStore.session.value?.takeIf { it.hasValidToken }
            ?: throw ApiException(401, "unauthorized", "请先登录")
        val family = try {
            apiClient.joinFamily(sessionStore.serverUrl.value, current.token, code)
        } catch (e: ApiException) {
            if (e.httpCode == 401) {
                handleUnauthorized(expectedEpoch = current.sessionEpoch, expectedToken = current.token)
            }
            throw e
        }
        repository.adoptLocalDataIntoFamily(family.id, current.user.nickname)
        sessionStore.updateFamily(family)
        _status.update { it.copy(errorReason = null, errorSinceMs = null) }
        requestSync()
        if (inForeground && networkMonitor.isOnline.value) {
            connectWebSocketNow()
        }
        family
    }

    suspend fun createInvite(): InviteInfo {
        val current = sessionStore.session.value?.takeIf { it.hasValidToken }
            ?: throw ApiException(401, "unauthorized", "请先登录")
        val invite = try {
            apiClient.createInvite(sessionStore.serverUrl.value, current.token)
        } catch (e: ApiException) {
            if (e.httpCode == 401) {
                handleUnauthorized(expectedEpoch = current.sessionEpoch, expectedToken = current.token)
            }
            throw e
        }
        sessionStore.updateCachedInvite(invite)
        return invite
    }

    suspend fun lookupEvidence(
        brand: String,
        name: String,
        spec: Spec,
        category: Category,
        missingTypes: List<String>,
    ): EvidenceLookupResponseDto {
        val current = sessionStore.session.value?.takeIf { it.hasValidToken }
            ?: throw ApiException(401, "unauthorized", "请先登录")
        if (current.family == null) {
            throw ApiException(403, "not_in_family", "请先创建或加入家庭")
        }
        return try {
            apiClient.evidenceLookup(
                baseUrl = sessionStore.serverUrl.value,
                token = current.token,
                brand = brand,
                name = name,
                spec = SpecEmbedded.from(spec),
                category = category,
                missingTypes = missingTypes,
            )
        } catch (e: ApiException) {
            if (e.httpCode == 401) {
                handleUnauthorized(expectedEpoch = current.sessionEpoch, expectedToken = current.token)
            }
            throw e
        }
    }

    suspend fun logout(clearLocalData: Boolean) = authMutex.withLock {
        val current = sessionStore.session.value
        val baseUrl = sessionStore.serverUrl.value

        // R2：先停掉所有同步并作废会话代号，等待进行中的同步结束/取消后再取消本机闹钟与清库
        sessionStore.clearSession()
        stopSyncLocked(invalidateDbEpoch = true)
        runCatching { onCancelAllReminders?.invoke() }

        if (clearLocalData) {
            repository.clearAllDataForLogout()
        }
        if (current != null && current.token.isNotBlank()) {
            withTimeoutOrNull(3_000L) {
                runCatching { apiClient.logout(baseUrl, current.token) }
            }
        }
        pushFailureCount = 0
        wsReconnectAttempt = 0
        _status.value = SyncStatusState(isOnline = networkMonitor.isOnline.value)
    }

    suspend fun syncNow(pullAfterPush: Boolean = true): Boolean {
        return runCancellableSync {
            syncMutex.withLock {
                val initialSession = sessionStore.session.value ?: return@withLock false
                if (!initialSession.hasValidToken) return@withLock false
                val family = initialSession.family ?: return@withLock false
                val epoch = ensureActiveSessionEpoch(initialSession) ?: return@withLock false
                val baseUrl = sessionStore.serverUrl.value

                if (!networkMonitor.isOnline.value) {
                    _status.update {
                        it.copy(
                            isOnline = false,
                            isSyncing = false,
                            errorReason = it.errorReason ?: "网络已断开",
                            errorSinceMs = it.errorSinceMs ?: clock(),
                        )
                    }
                    return@withLock false
                }

                _status.update { it.copy(isSyncing = true) }
                try {
                    val pushOutcome = pushAllPendingLocked(baseUrl, initialSession.token, epoch)
                    if (!pushOutcome.applied || !isEpochCurrent(epoch)) {
                        return@withLock false
                    }
                    if (pullAfterPush || pushOutcome.hadConflict) {
                        val pullApplied = pullAllPagesLocked(baseUrl, initialSession.token, family.id, epoch)
                        if (!pullApplied || !isEpochCurrent(epoch)) {
                            return@withLock false
                        }
                    }
                    val mediaEnqueuedProducts = syncProductMediaLocked(baseUrl, initialSession.token, epoch)
                    if (!isEpochCurrent(epoch)) return@withLock false
                    if (mediaEnqueuedProducts) {
                        val mediaPushOutcome = pushAllPendingLocked(baseUrl, initialSession.token, epoch)
                        if (!mediaPushOutcome.applied || !isEpochCurrent(epoch)) {
                            return@withLock false
                        }
                    }
                    pushFailureCount = 0
                    pushRetryJob?.cancel()
                    _status.update {
                        it.copy(
                            isOnline = true,
                            isSyncing = false,
                            errorReason = null,
                            errorSinceMs = null,
                            lastSyncedAtMs = clock(),
                        )
                    }
                    if (inForeground && !isWebSocketOpen()) {
                        connectWebSocketNow()
                    }
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiException) {
                    if (!isEpochCurrent(epoch)) return@withLock false
                    when (e.httpCode) {
                        401 -> {
                            handleUnauthorized(expectedEpoch = epoch, expectedToken = initialSession.token)
                            false
                        }
                        403 -> {
                            _status.update {
                                it.copy(
                                    isSyncing = false,
                                    errorReason = e.message,
                                    errorSinceMs = it.errorSinceMs ?: clock(),
                                )
                            }
                            false
                        }
                        else -> {
                            onSyncFailure(e.message, expectedEpoch = epoch)
                            false
                        }
                    }
                } catch (e: Exception) {
                    if (!isEpochCurrent(epoch)) return@withLock false
                    val reason = when (e) {
                        is NetworkException -> e.message
                        else -> ShengxinApiClient.friendlyNetworkError(e)
                    }
                    onSyncFailure(reason, expectedEpoch = epoch)
                    false
                }
            }
        } ?: false
    }

    suspend fun pullOnly(): Boolean {
        return runCancellableSync {
            syncMutex.withLock {
                val initialSession = sessionStore.session.value ?: return@withLock false
                if (!initialSession.hasValidToken) return@withLock false
                val family = initialSession.family ?: return@withLock false
                val epoch = ensureActiveSessionEpoch(initialSession) ?: return@withLock false
                val baseUrl = sessionStore.serverUrl.value
                if (!networkMonitor.isOnline.value) return@withLock false

                _status.update { it.copy(isSyncing = true) }
                try {
                    val applied = pullAllPagesLocked(baseUrl, initialSession.token, family.id, epoch)
                    if (!applied || !isEpochCurrent(epoch)) {
                        return@withLock false
                    }
                    val mediaEnqueuedProducts = syncProductMediaLocked(baseUrl, initialSession.token, epoch)
                    if (!isEpochCurrent(epoch)) return@withLock false
                    if (mediaEnqueuedProducts) {
                        pushAllPendingLocked(baseUrl, initialSession.token, epoch)
                        if (!isEpochCurrent(epoch)) return@withLock false
                    }
                    _status.update {
                        it.copy(
                            isOnline = true,
                            isSyncing = false,
                            errorReason = null,
                            errorSinceMs = null,
                            lastSyncedAtMs = clock(),
                        )
                    }
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiException) {
                    if (!isEpochCurrent(epoch)) return@withLock false
                    if (e.httpCode == 401) {
                        handleUnauthorized(expectedEpoch = epoch, expectedToken = initialSession.token)
                    } else {
                        onSyncFailure(e.message, expectedEpoch = epoch)
                    }
                    false
                } catch (e: Exception) {
                    if (!isEpochCurrent(epoch)) return@withLock false
                    val reason = if (e is NetworkException) e.message else ShengxinApiClient.friendlyNetworkError(e)
                    onSyncFailure(reason, expectedEpoch = epoch)
                    false
                }
            }
        } ?: false
    }

    private data class PushLoopResult(
        val applied: Boolean,
        val hadConflict: Boolean,
    )

    private suspend fun pushAllPendingLocked(
        baseUrl: String,
        token: String,
        expectedEpoch: String,
    ): PushLoopResult {
        var anyConflict = false
        while (true) {
            if (!isEpochCurrent(expectedEpoch)) {
                return PushLoopResult(applied = false, hadConflict = false)
            }
            val batch = repository.getOutboxBatch(MAX_PUSH_BATCH)
            if (batch.isEmpty()) break
            val dtos = batch.map { row ->
                SyncChangeDto(
                    table = row.tableName,
                    id = row.recordId,
                    clientModifiedAt = row.clientModifiedAt,
                    deleted = row.deleted,
                    data = SyncCodec.parseJsonObject(row.payloadJson),
                )
            }
            val results = apiClient.push(baseUrl, token, dtos)
            val markResult = repository.markPushedBatch(batch, results, expectedSessionEpoch = expectedEpoch)
            if (!markResult.applied) {
                return PushLoopResult(applied = false, hadConflict = false)
            }
            if (markResult.hadConflict) anyConflict = true
            if (batch.size < MAX_PUSH_BATCH) break
        }
        return PushLoopResult(applied = true, hadConflict = anyConflict)
    }

    private suspend fun pullAllPagesLocked(
        baseUrl: String,
        token: String,
        familyId: String,
        expectedEpoch: String,
    ): Boolean {
        while (true) {
            if (!isEpochCurrent(expectedEpoch)) return false
            val since = repository.getLastServerSeq()
            val page = apiClient.pull(baseUrl, token, since = since, limit = pullPageLimit)
            val applied = repository.applyPulledPage(familyId, page, expectedSessionEpoch = expectedEpoch)
            if (!applied) return false
            if (!page.hasMore) break
            if (page.nextSince <= since && page.changes.isEmpty()) break
        }
        return true
    }

    private suspend fun syncProductMediaLocked(
        baseUrl: String,
        token: String,
        expectedEpoch: String,
    ): Boolean {
        val io = productMediaIo ?: return false
        var enqueuedProducts = false
        // 1. 上传本机有主图且尚未上传的商品图
        val pendingUploads = repository.getPendingProductMediaUploads()
        for (entry in pendingUploads) {
            if (!isEpochCurrent(expectedEpoch)) return enqueuedProducts
            val path = entry.photoPath ?: continue
            val bytes = runCatching { io.encodeForUpload(path) }.getOrNull() ?: continue
            try {
                apiClient.uploadProductMedia(baseUrl, token, entry.productId, bytes)
                if (isEpochCurrent(expectedEpoch)) {
                    if (repository.markProductMediaUploaded(entry.productId, path)) {
                        enqueuedProducts = true
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.httpCode == 401) throw e
                // 400/413 不重复重试且不改写 Product.image；其他错误留待下次同步继续传
                if (e.httpCode == 400 || e.httpCode == 413) {
                    repository.clearProductMediaPendingUpload(entry.productId, path)
                }
            } catch (_: Exception) {
                // 网络瞬断不影响主数据同步，留待下次联网重试
            }
        }

        // 2. 拉取家庭其他设备上传、本机尚未缓存的商品主图
        val needDownloads = repository.getProductsNeedingMediaDownload(io::fileExists)
        for (prod in needDownloads) {
            if (!isEpochCurrent(expectedEpoch)) return enqueuedProducts
            try {
                val bytes = apiClient.downloadProductMedia(baseUrl, token, prod.id) ?: continue
                if (!isEpochCurrent(expectedEpoch)) return enqueuedProducts
                val savedPath = io.saveDownloaded(prod.id, bytes) ?: continue
                if (isEpochCurrent(expectedEpoch)) {
                    repository.saveDownloadedProductMedia(prod.id, savedPath, prod.clientModifiedAt)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.httpCode == 401) throw e
            } catch (_: Exception) {
                // 网络错误下次同步再拉
            }
        }
        return enqueuedProducts
    }

    private suspend fun <T> runCancellableSync(block: suspend () -> T): T? {
        val childJob = Job(currentCoroutineContext()[Job])
        synchronized(lifecycleLock) {
            inFlightSyncJobs.add(childJob)
        }
        return try {
            withContext(childJob) {
                block()
            }
        } catch (e: CancellationException) {
            // 若是调用方自身被取消则向上抛出；若是 logout/401 取消了 childJob 则安静返回 null
            currentCoroutineContext().ensureActive()
            null
        } finally {
            synchronized(lifecycleLock) {
                inFlightSyncJobs.remove(childJob)
            }
            childJob.cancel()
        }
    }

    private suspend fun stopSyncLocked(invalidateDbEpoch: Boolean) {
        pushRetryJob?.cancel()
        pushRetryJob = null
        outboxTriggerJob?.cancel()
        outboxTriggerJob = null
        disconnectWebSocket(cancelReconnect = true)

        val jobsToCancel: List<Job>
        synchronized(lifecycleLock) {
            currentEpoch = null
            jobsToCancel = inFlightSyncJobs.toList()
        }
        jobsToCancel.forEach { it.cancel() }

        if (invalidateDbEpoch) {
            repository.clearSessionEpoch()
        }

        if (jobsToCancel.isNotEmpty()) {
            withTimeoutOrNull(1_000L) {
                jobsToCancel.forEach { it.join() }
            }
        }
    }

    private suspend fun ensureActiveSessionEpoch(session: AuthSession): String? {
        val existing = session.sessionEpoch?.takeIf { it.isNotBlank() }
        if (existing != null) {
            synchronized(lifecycleLock) {
                if (currentEpoch == null && sessionStore.session.value?.sessionEpoch == existing) {
                    currentEpoch = existing
                }
            }
            return if (isEpochCurrent(existing)) existing else null
        }
        // 兼容从 818c636 覆盖升级或旧格式会话：首次同步时补发一个会话代号并持久化
        return authMutex.withLock {
            val latest = sessionStore.session.value ?: return@withLock null
            if (!latest.hasValidToken || latest.token != session.token) return@withLock null
            val already = latest.sessionEpoch?.takeIf { it.isNotBlank() }
            if (already != null) {
                synchronized(lifecycleLock) { currentEpoch = already }
                return@withLock already
            }
            val epoch = newSessionEpoch()
            repository.setSessionEpoch(epoch)
            synchronized(lifecycleLock) {
                currentEpoch = epoch
            }
            sessionStore.saveSession(latest.copy(sessionEpoch = epoch))
            epoch
        }
    }

    private fun isEpochCurrent(expectedEpoch: String?): Boolean {
        if (expectedEpoch.isNullOrBlank()) return false
        val session = sessionStore.session.value ?: return false
        return session.hasValidToken &&
            session.sessionEpoch == expectedEpoch &&
            currentEpoch == expectedEpoch
    }

    private fun isSessionTokenCurrent(expectedEpoch: String?, expectedToken: String): Boolean {
        val session = sessionStore.session.value ?: return false
        if (!session.hasValidToken || session.token != expectedToken) return false
        if (expectedEpoch != null && session.sessionEpoch != expectedEpoch) return false
        return true
    }

    private fun onSyncFailure(reason: String, expectedEpoch: String) {
        if (!isEpochCurrent(expectedEpoch)) return
        pushFailureCount += 1
        _status.update {
            it.copy(
                isSyncing = false,
                errorReason = reason,
                errorSinceMs = it.errorSinceMs ?: clock(),
            )
        }
        schedulePushRetry()
    }

    private fun schedulePushRetry() {
        if (!hasActiveFamilySession() || !networkMonitor.isOnline.value) return
        pushRetryJob?.cancel()
        val shift = (pushFailureCount - 1).coerceIn(0, 6)
        val delayMs = min(pushBaseBackoffMs * (1L shl shift), pushMaxBackoffMs)
        pushRetryJob = scope.launch {
            delay(delayMs)
            if (hasActiveFamilySession() && networkMonitor.isOnline.value) {
                syncNow(pullAfterPush = true)
            }
        }
    }

    private fun connectWebSocketNow() {
        val session = sessionStore.session.value ?: return
        if (!session.hasValidToken || session.family == null || !inForeground || !networkMonitor.isOnline.value) return
        val baseUrl = sessionStore.serverUrl.value
        val wsEpoch = session.sessionEpoch
        val wsToken = session.token

        synchronized(wsLock) {
            wsReconnectJob?.cancel()
            wsReconnectJob = null
            if (activeWebSocket != null) return
            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (!isSessionTokenCurrent(wsEpoch, wsToken)) {
                        webSocket.close(1000, "stale")
                        return
                    }
                    wsReconnectAttempt = 0
                    val hadError = _status.value.errorReason != null
                    _status.update { it.copy(isWsConnected = true) }
                    if (hadError) {
                        requestSync()
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (!isSessionTokenCurrent(wsEpoch, wsToken)) return
                    val event = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return
                    val type = event.get("type")?.takeIf { !it.isJsonNull }?.asString
                    if (type == "changed") {
                        val seq = event.get("seq")?.takeIf { !it.isJsonNull }?.asLong
                        scope.launch {
                            if (!isSessionTokenCurrent(wsEpoch, wsToken)) return@launch
                            val currentSeq = repository.getLastServerSeq()
                            if (seq == null || seq > currentSeq) {
                                pullOnly()
                            }
                        }
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onSocketDisconnected(
                        webSocket = webSocket,
                        expectedEpoch = wsEpoch,
                        expectedToken = wsToken,
                        httpCode = null,
                        closeCode = code,
                        closeReason = reason,
                        failure = null,
                    )
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onSocketDisconnected(
                        webSocket = webSocket,
                        expectedEpoch = wsEpoch,
                        expectedToken = wsToken,
                        httpCode = response?.code,
                        closeCode = null,
                        closeReason = null,
                        failure = t,
                    )
                }
            }
            activeWebSocket = apiClient.openSyncWebSocket(baseUrl, wsToken, listener)
        }
    }

    private fun onSocketDisconnected(
        webSocket: WebSocket,
        expectedEpoch: String?,
        expectedToken: String,
        httpCode: Int?,
        closeCode: Int?,
        closeReason: String?,
        failure: Throwable?,
    ) {
        val wasCurrent = synchronized(wsLock) {
            if (activeWebSocket === webSocket) {
                activeWebSocket = null
                true
            } else {
                false
            }
        }
        if (!wasCurrent) return
        if (!isSessionTokenCurrent(expectedEpoch, expectedToken)) {
            _status.update { it.copy(isWsConnected = false) }
            return
        }
        _status.update { current ->
            val nextError = if (failure != null && inForeground && hasActiveFamilySession()) {
                current.errorReason ?: ShengxinApiClient.friendlyNetworkError(failure)
            } else {
                current.errorReason
            }
            current.copy(
                isWsConnected = false,
                errorReason = nextError,
                errorSinceMs = if (nextError != null) current.errorSinceMs ?: clock() else current.errorSinceMs,
            )
        }
        if (httpCode == 401 || (closeCode == 1008 && closeReason == "unauthorized")) {
            handleUnauthorized(expectedEpoch = expectedEpoch, expectedToken = expectedToken)
            return
        }
        if (inForeground && hasActiveFamilySession() && networkMonitor.isOnline.value) {
            scheduleWsReconnect()
        }
    }

    private fun scheduleWsReconnect() {
        synchronized(wsLock) {
            wsReconnectJob?.cancel()
            val shift = wsReconnectAttempt.coerceIn(0, 5)
            val delayMs = min(wsBaseReconnectDelayMs * (1L shl shift), wsMaxReconnectDelayMs)
            wsReconnectAttempt += 1
            wsReconnectJob = scope.launch {
                delay(delayMs)
                if (inForeground && hasActiveFamilySession() && networkMonitor.isOnline.value) {
                    connectWebSocketNow()
                }
            }
        }
    }

    fun disconnectWebSocket(cancelReconnect: Boolean = true) {
        synchronized(wsLock) {
            if (cancelReconnect) {
                wsReconnectJob?.cancel()
                wsReconnectJob = null
            }
            activeWebSocket?.close(1000, "disconnect")
            activeWebSocket = null
        }
        _status.update { it.copy(isWsConnected = false) }
    }

    private fun isWebSocketOpen(): Boolean = synchronized(wsLock) { activeWebSocket != null }

    /**
     * R1：收到 401 时不清本机数据、不清待推送队列和游标，只暂停同步并标记会话待重新登录。
     */
    private fun handleUnauthorized(expectedEpoch: String?, expectedToken: String?) {
        val jobsToCancel: List<Job>
        synchronized(lifecycleLock) {
            val current = sessionStore.session.value ?: return
            if (!current.hasValidToken) return
            if (expectedEpoch != null && current.sessionEpoch != expectedEpoch) return
            if (expectedToken != null && current.token != expectedToken) return
            currentEpoch = null
            jobsToCancel = inFlightSyncJobs.toList()
        }
        pushRetryJob?.cancel()
        pushRetryJob = null
        outboxTriggerJob?.cancel()
        outboxTriggerJob = null
        disconnectWebSocket(cancelReconnect = true)
        sessionStore.markSessionExpired()
        jobsToCancel.forEach { it.cancel() }
        _status.update {
            it.copy(
                isSyncing = false,
                isWsConnected = false,
                sessionExpired = true,
                errorReason = "登录已失效，请重新登录",
                errorSinceMs = it.errorSinceMs ?: clock(),
            )
        }
    }

    private fun hasActiveFamilySession(): Boolean {
        val s = sessionStore.session.value
        return s != null && s.hasValidToken && s.family != null
    }

    private fun newSessionEpoch(): String = UUID.randomUUID().toString()

    companion object {
        const val MAX_PUSH_BATCH = 200

        private fun initialStatusFor(
            sessionStore: SessionStore,
            networkMonitor: NetworkStateProvider,
        ): SyncStatusState {
            val expired = sessionStore.session.value?.reauthRequired == true
            return SyncStatusState(
                isOnline = networkMonitor.isOnline.value,
                sessionExpired = expired,
                errorReason = if (expired) "登录已失效，请重新登录" else null,
            )
        }
    }
}
