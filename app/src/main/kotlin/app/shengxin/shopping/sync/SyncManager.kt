package app.shengxin.shopping.sync

import app.shengxin.shopping.data.ShengxinRepository
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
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
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val _status = MutableStateFlow(SyncStatusState(isOnline = networkMonitor.isOnline.value))
    val status: StateFlow<SyncStatusState> = _status.asStateFlow()

    private val syncMutex = Mutex()
    private val wsLock = Any()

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

    suspend fun register(account: String, password: String, nickname: String): AuthSession {
        val baseUrl = sessionStore.serverUrl.value
        val resp = apiClient.register(baseUrl, account.trim(), password, nickname.trim())
        val auth = AuthSession(token = resp.token, user = resp.user, family = resp.family)
        sessionStore.saveSession(auth)
        _status.update { it.copy(sessionExpired = false, errorReason = null, errorSinceMs = null) }
        return auth
    }

    suspend fun login(account: String, password: String): AuthSession {
        val baseUrl = sessionStore.serverUrl.value
        val resp = apiClient.login(baseUrl, account.trim(), password)
        val auth = AuthSession(token = resp.token, user = resp.user, family = resp.family)
        if (auth.family != null) {
            repository.adoptLocalDataIntoFamily(auth.family.id, auth.user.nickname)
        }
        sessionStore.saveSession(auth)
        _status.update { it.copy(sessionExpired = false, errorReason = null, errorSinceMs = null) }
        if (auth.family != null) {
            requestSync()
            if (inForeground && networkMonitor.isOnline.value) {
                connectWebSocketNow()
            }
        }
        return auth
    }

    suspend fun refreshMe(): AuthSession? {
        val current = sessionStore.session.value ?: return null
        val baseUrl = sessionStore.serverUrl.value
        return try {
            val me = apiClient.me(baseUrl, current.token)
            val updated = current.copy(user = me.user, family = me.family)
            sessionStore.saveSession(updated)
            updated
        } catch (e: ApiException) {
            if (e.httpCode == 401) {
                handleUnauthorized()
            }
            throw e
        }
    }

    suspend fun createFamily(name: String): FamilyInfo {
        val current = sessionStore.session.value
            ?: throw ApiException(401, "unauthorized", "请先登录")
        val family = apiClient.createFamily(sessionStore.serverUrl.value, current.token, name.trim())
        repository.adoptLocalDataIntoFamily(family.id, current.user.nickname)
        sessionStore.updateFamily(family)
        _status.update { it.copy(errorReason = null, errorSinceMs = null) }
        requestSync()
        if (inForeground && networkMonitor.isOnline.value) {
            connectWebSocketNow()
        }
        return family
    }

    suspend fun previewInvite(code: String): InvitePreview {
        val current = sessionStore.session.value
            ?: throw ApiException(401, "unauthorized", "请先登录")
        return apiClient.previewInvite(sessionStore.serverUrl.value, current.token, code)
    }

    suspend fun joinFamily(code: String): FamilyInfo {
        val current = sessionStore.session.value
            ?: throw ApiException(401, "unauthorized", "请先登录")
        val family = apiClient.joinFamily(sessionStore.serverUrl.value, current.token, code)
        repository.adoptLocalDataIntoFamily(family.id, current.user.nickname)
        sessionStore.updateFamily(family)
        _status.update { it.copy(errorReason = null, errorSinceMs = null) }
        requestSync()
        if (inForeground && networkMonitor.isOnline.value) {
            connectWebSocketNow()
        }
        return family
    }

    suspend fun createInvite(): InviteInfo {
        val current = sessionStore.session.value
            ?: throw ApiException(401, "unauthorized", "请先登录")
        val invite = apiClient.createInvite(sessionStore.serverUrl.value, current.token)
        sessionStore.updateCachedInvite(invite)
        return invite
    }

    suspend fun logout(clearLocalData: Boolean) {
        val current = sessionStore.session.value
        val baseUrl = sessionStore.serverUrl.value
        pushRetryJob?.cancel()
        outboxTriggerJob?.cancel()
        disconnectWebSocket(cancelReconnect = true)
        if (current != null) {
            runCatching { apiClient.logout(baseUrl, current.token) }
        }
        sessionStore.clearSession()
        if (clearLocalData) {
            repository.clearAllDataForLogout()
        }
        pushFailureCount = 0
        wsReconnectAttempt = 0
        _status.value = SyncStatusState(isOnline = networkMonitor.isOnline.value)
    }

    suspend fun syncNow(pullAfterPush: Boolean = true): Boolean = syncMutex.withLock {
        val session = sessionStore.session.value ?: return false
        val family = session.family ?: return false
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
            return false
        }

        _status.update { it.copy(isSyncing = true) }
        try {
            val hadConflict = pushAllPendingLocked(baseUrl, session.token)
            if (pullAfterPush || hadConflict) {
                pullAllPagesLocked(baseUrl, session.token, family.id)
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
            return true
        } catch (e: ApiException) {
            when (e.httpCode) {
                401 -> {
                    handleUnauthorized()
                    return false
                }
                403 -> {
                    _status.update {
                        it.copy(
                            isSyncing = false,
                            errorReason = e.message,
                            errorSinceMs = it.errorSinceMs ?: clock(),
                        )
                    }
                    return false
                }
                else -> {
                    onSyncFailure(e.message)
                    return false
                }
            }
        } catch (e: Exception) {
            val reason = when (e) {
                is NetworkException -> e.message
                else -> ShengxinApiClient.friendlyNetworkError(e)
            }
            onSyncFailure(reason)
            return false
        }
    }

    suspend fun pullOnly(): Boolean = syncMutex.withLock {
        val session = sessionStore.session.value ?: return false
        val family = session.family ?: return false
        val baseUrl = sessionStore.serverUrl.value
        if (!networkMonitor.isOnline.value) return false

        _status.update { it.copy(isSyncing = true) }
        try {
            pullAllPagesLocked(baseUrl, session.token, family.id)
            _status.update {
                it.copy(
                    isOnline = true,
                    isSyncing = false,
                    errorReason = null,
                    errorSinceMs = null,
                    lastSyncedAtMs = clock(),
                )
            }
            return true
        } catch (e: ApiException) {
            if (e.httpCode == 401) {
                handleUnauthorized()
            } else {
                onSyncFailure(e.message)
            }
            return false
        } catch (e: Exception) {
            val reason = if (e is NetworkException) e.message else ShengxinApiClient.friendlyNetworkError(e)
            onSyncFailure(reason)
            return false
        }
    }

    private suspend fun pushAllPendingLocked(baseUrl: String, token: String): Boolean {
        var anyConflict = false
        while (true) {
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
            val conflictInBatch = repository.markPushedBatch(batch, results)
            if (conflictInBatch) anyConflict = true
            if (batch.size < MAX_PUSH_BATCH) break
        }
        return anyConflict
    }

    private suspend fun pullAllPagesLocked(baseUrl: String, token: String, familyId: String) {
        while (true) {
            val since = repository.getLastServerSeq()
            val page = apiClient.pull(baseUrl, token, since = since, limit = pullPageLimit)
            repository.applyPulledPage(familyId, page)
            if (!page.hasMore) break
            if (page.nextSince <= since && page.changes.isEmpty()) break
        }
    }

    private fun onSyncFailure(reason: String) {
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
        if (session.family == null || !inForeground || !networkMonitor.isOnline.value) return
        val baseUrl = sessionStore.serverUrl.value

        synchronized(wsLock) {
            wsReconnectJob?.cancel()
            wsReconnectJob = null
            if (activeWebSocket != null) return
            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    wsReconnectAttempt = 0
                    val hadError = _status.value.errorReason != null
                    _status.update { it.copy(isWsConnected = true) }
                    if (hadError) {
                        requestSync()
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val event = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return
                    val type = event.get("type")?.takeIf { !it.isJsonNull }?.asString
                    if (type == "changed") {
                        val seq = event.get("seq")?.takeIf { !it.isJsonNull }?.asLong
                        scope.launch {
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
                    onSocketDisconnected(webSocket, httpCode = null, closeCode = code, closeReason = reason, failure = null)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onSocketDisconnected(webSocket, httpCode = response?.code, closeCode = null, closeReason = null, failure = t)
                }
            }
            activeWebSocket = apiClient.openSyncWebSocket(baseUrl, session.token, listener)
        }
    }

    private fun onSocketDisconnected(
        webSocket: WebSocket,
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
            handleUnauthorized()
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

    private fun handleUnauthorized() {
        pushRetryJob?.cancel()
        disconnectWebSocket(cancelReconnect = true)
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
        return s != null && s.family != null
    }

    companion object {
        const val MAX_PUSH_BATCH = 200
    }
}
