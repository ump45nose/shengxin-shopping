package app.shengxin.shopping.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Evidence
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.OcrLine
import app.shengxin.core.ParsedQuote
import app.shengxin.core.Purchase
import app.shengxin.core.Spec
import app.shengxin.core.SpecField
import app.shengxin.core.UnitPriceResult
import app.shengxin.core.applyAiClue
import app.shengxin.core.changeNumber
import app.shengxin.core.evidenceTypesFor
import app.shengxin.core.markMismatch
import app.shengxin.core.markVerified
import app.shengxin.core.parseScreenshot
import app.shengxin.core.recognizeNumbers
import app.shengxin.core.restockEstimate
import app.shengxin.core.unitPrice
import app.shengxin.shopping.ShengxinApp
import app.shengxin.shopping.data.EvidenceCardSeed
import app.shengxin.shopping.data.EvidenceCardSeedPack
import app.shengxin.shopping.data.EvidenceSeedLoader
import app.shengxin.shopping.data.ImageStorage
import app.shengxin.shopping.data.ItemDetailData
import app.shengxin.shopping.data.ItemSummary
import app.shengxin.shopping.data.LOCAL_NICKNAME
import app.shengxin.shopping.data.LocalEvidenceOpen
import app.shengxin.shopping.data.PendingSyncInfo
import app.shengxin.shopping.data.ShengxinRepository
import app.shengxin.shopping.data.extractSuspiciousSpecFields
import app.shengxin.shopping.data.isAutoConfirmable
import app.shengxin.shopping.reminder.ReminderNavigation
import app.shengxin.shopping.reminder.ReminderPermissionHelper
import app.shengxin.shopping.reminder.ReminderPermissionState
import app.shengxin.shopping.reminder.ReminderScheduler
import app.shengxin.shopping.share.OcrEngine
import app.shengxin.shopping.share.QaScreenRoute
import app.shengxin.shopping.share.ShareIntentParser
import app.shengxin.shopping.share.SharePayload
import app.shengxin.shopping.sync.ApiException
import app.shengxin.shopping.sync.AuthSession
import app.shengxin.shopping.sync.DEFAULT_SERVER_URL
import app.shengxin.shopping.sync.NetworkException
import app.shengxin.shopping.sync.SyncManager
import app.shengxin.shopping.sync.SyncStatusState
import app.shengxin.shopping.ui.screens.AuthErrorTarget
import app.shengxin.shopping.ui.screens.AuthFormState
import app.shengxin.shopping.ui.screens.EvidenceVerifyUiState
import app.shengxin.shopping.ui.screens.FamilyInviteUiState
import app.shengxin.shopping.ui.screens.JoinFamilyUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class PurchasePrefill(
    val priceFen: Long? = null,
    val priceSuspicious: Boolean = false,
    val priceSuspiciousReason: String? = null,
    val spec: Spec = Spec(),
    val suspiciousSpecFields: Map<SpecField, String> = emptyMap(),
    val quantity: Int = 1,
    val store: String? = null,
    val screenshotPath: String? = null,
)

sealed interface AppScreen {
    data object Login : AppScreen
    data object JoinFamily : AppScreen
    data class FamilyInvite(val fromCreation: Boolean = false) : AppScreen
    data class EvidenceCards(val fromOnboarding: Boolean = false) : AppScreen
    data object ItemList : AppScreen
    data class ItemForm(
        val editingItemId: String? = null,
        val forPendingShare: Boolean = false,
        val asPurchase: Boolean = false,
    ) : AppScreen

    data object SharePick : AppScreen
    data class ItemDetail(
        val itemId: String,
        val useAlternate: Boolean = false,
        val focusToken: Int = 0,
    ) : AppScreen

    data class EvidenceVerify(
        val itemId: String? = null,
        val useAlternate: Boolean = false,
    ) : AppScreen

    data class PurchaseLog(
        val itemId: String,
        val initialUseAlternate: Boolean = false,
        val prefill: PurchasePrefill? = null,
    ) : AppScreen

    data class QaPreview(val route: QaScreenRoute) : AppScreen
}

sealed interface ServerCheckState {
    data object Idle : ServerCheckState
    data object Checking : ServerCheckState
    data class Ok(val version: String) : ServerCheckState
    data class Failed(val reason: String) : ServerCheckState
}

data class PendingShareState(
    val isRecognizing: Boolean = false,
    val isPurchaseMode: Boolean = false,
    val screenshotPath: String? = null,
    val thumbnailPath: String? = null,
    val rawText: String? = null,
    val parsed: ParsedQuote? = null,
    val link: String? = null,
    val storeHint: String? = null,
    val errorMessage: String? = null,
)

data class AppUiState(
    val screen: AppScreen = AppScreen.ItemList,
    val pendingShare: PendingShareState? = null,
    val toastMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel internal constructor(
    application: Application,
    private val repository: ShengxinRepository,
    private val ocrEngine: OcrEngine?,
    private val syncManager: SyncManager? = null,
    private val reminderScheduler: ReminderScheduler? = null,
    private val isXiaomiDevice: Boolean = ReminderPermissionHelper.isXiaomiDevice(),
    private val evidenceSeedPackProvider: () -> EvidenceCardSeedPack = { EvidenceSeedLoader.loadFromAssets(application) },
) : AndroidViewModel(application) {
    constructor(application: Application) : this(
        application = application,
        repository = (application as ShengxinApp).repository,
        ocrEngine = OcrEngine(application),
        syncManager = (application as ShengxinApp).syncManager,
        reminderScheduler = (application as ShengxinApp).reminderScheduler,
    )

    private val _uiState = MutableStateFlow(AppUiState(screen = initialScreenFor(syncManager)))
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    val itemSummaries: StateFlow<List<ItemSummary>> = repository.observeItemSummaries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val addedEvidenceCardIds: StateFlow<Set<String>> = repository.observeAddedEvidenceCardIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val _evidenceSeedPack = MutableStateFlow(evidenceSeedPackProvider())
    val evidenceSeedPack: StateFlow<EvidenceCardSeedPack> = _evidenceSeedPack.asStateFlow()

    private val _isAddingEvidenceCards = MutableStateFlow(false)
    val isAddingEvidenceCards: StateFlow<Boolean> = _isAddingEvidenceCards.asStateFlow()

    private val _evidenceVerifyState = MutableStateFlow(EvidenceVerifyUiState())
    val evidenceVerifyState: StateFlow<EvidenceVerifyUiState> = _evidenceVerifyState.asStateFlow()

    val pendingSyncInfo: StateFlow<PendingSyncInfo> = repository.observePendingSyncInfo()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PendingSyncInfo())

    val session: StateFlow<AuthSession?> = syncManager?.sessionStore?.session
        ?: MutableStateFlow<AuthSession?>(null).asStateFlow()

    val serverUrl: StateFlow<String> = syncManager?.sessionStore?.serverUrl
        ?: MutableStateFlow(DEFAULT_SERVER_URL).asStateFlow()

    val syncStatus: StateFlow<SyncStatusState> = syncManager?.status
        ?: MutableStateFlow(SyncStatusState()).asStateFlow()

    private val _serverCheck = MutableStateFlow<ServerCheckState>(ServerCheckState.Idle)
    val serverCheck: StateFlow<ServerCheckState> = _serverCheck.asStateFlow()

    private val _authForm = MutableStateFlow(AuthFormState())
    val authForm: StateFlow<AuthFormState> = _authForm.asStateFlow()

    private val _joinFamilyState = MutableStateFlow(JoinFamilyUiState())
    val joinFamilyState: StateFlow<JoinFamilyUiState> = _joinFamilyState.asStateFlow()

    private val _familyInviteState = MutableStateFlow(FamilyInviteUiState())
    val familyInviteState: StateFlow<FamilyInviteUiState> = _familyInviteState.asStateFlow()

    private val _reminderPermissions = MutableStateFlow(ReminderPermissionHelper.checkPermissions(application))
    val reminderPermissions: StateFlow<ReminderPermissionState> = _reminderPermissions.asStateFlow()

    private val _showXiaomiGuide = MutableStateFlow(false)
    val showXiaomiGuide: StateFlow<Boolean> = _showXiaomiGuide.asStateFlow()

    val isXiaomiPlatform: Boolean
        get() = isXiaomiDevice

    private val detailRequest = MutableStateFlow<Pair<String, Boolean>?>(null)

    val itemDetail: StateFlow<ItemDetailData?> = detailRequest
        .flatMapLatest { req ->
            if (req == null) flowOf(null)
            else repository.observeItemDetail(req.first, req.second)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var focusCounter = 0
    private var packagingPromptCounter = 0
    private val draftMutex = Mutex()
    private val draftSeqCounter = AtomicLong(0L)
    private val latestDraftSeq = ConcurrentHashMap<Pair<String, Boolean>, Long>()
    private var inviteLookupJob: Job? = null
    private var serverCheckJob: Job? = null
    private var aiLookupJob: Job? = null
    private var deferredShare: SharePayload? = null

    init {
        if (syncManager != null) {
            viewModelScope.launch {
                syncManager.status.collect { st ->
                    val currentSession = syncManager.sessionStore.session.value
                    if ((st.sessionExpired || currentSession?.reauthRequired == true) &&
                        _uiState.value.screen !is AppScreen.Login
                    ) {
                        // R1：收到 401 时不清本机数据、不清待推送队列和游标，只暂停同步并进登录页
                        detailRequest.value = null
                        _joinFamilyState.value = JoinFamilyUiState()
                        _authForm.value = AuthFormState(isRegisterMode = false)
                        _uiState.update { it.copy(screen = AppScreen.Login, pendingShare = null) }
                    }
                }
            }
        }
    }

    private fun nextDraftSeq(itemId: String, useAlternate: Boolean): Long {
        val seq = draftSeqCounter.incrementAndGet()
        latestDraftSeq[itemId to useAlternate] = seq
        return seq
    }

    // ---- 生命周期 & 同步 ----

    fun onForeground() {
        syncManager?.onForeground()
        refreshReminderPermissions(reschedule = true)
    }

    fun onBackground() {
        syncManager?.onBackground()
    }

    fun refreshReminderPermissions(reschedule: Boolean = true) {
        val prev = _reminderPermissions.value
        val current = ReminderPermissionHelper.checkPermissions(getApplication())
        _reminderPermissions.value = current
        if (reschedule && current.isAvailable) {
            viewModelScope.launch {
                val scheduled = reminderScheduler?.rescheduleAll() ?: 0
                if (scheduled > 0 || (!prev.isAvailable && current.isAvailable)) {
                    maybeShowXiaomiGuide()
                }
            }
        }
    }

    fun dismissXiaomiGuide() {
        ReminderPermissionHelper.markXiaomiGuideShown(getApplication())
        _showXiaomiGuide.value = false
    }

    fun openXiaomiGuide() {
        _showXiaomiGuide.value = true
    }

    private fun maybeShowXiaomiGuide() {
        if (!isXiaomiDevice) return
        if (ReminderPermissionHelper.hasShownXiaomiGuide(getApplication())) return
        if (!_reminderPermissions.value.isAvailable) return
        _showXiaomiGuide.value = true
    }

    fun handleReminderNavigation(nav: ReminderNavigation) {
        val currentSession = syncManager?.sessionStore?.session?.value
        if (syncManager != null && (currentSession == null || !currentSession.hasValidToken || currentSession.family == null)) {
            return
        }
        when (nav) {
            is ReminderNavigation.OpenItem -> openItemDetail(nav.itemId)
            is ReminderNavigation.OpenPurchaseLog -> openPurchaseLog(nav.itemId)
        }
    }

    fun scheduleDebugReminder(itemId: String, minutes: Int = 2) {
        val scheduler = reminderScheduler ?: return
        val perms = ReminderPermissionHelper.checkPermissions(getApplication())
        _reminderPermissions.value = perms
        if (!perms.isAvailable) {
            showToast("请先开启通知和精确闹钟权限")
            return
        }
        viewModelScope.launch {
            val triggerAtMs = scheduler.scheduleDebugReminder(itemId, minutes * 60_000L)
            if (triggerAtMs != null) {
                showToast("已设 ${minutes} 分钟后提醒（${formatTimeHms(triggerAtMs)}）")
            } else {
                showToast("设置提醒失败")
            }
        }
    }

    fun triggerManualSync() {
        val manager = syncManager ?: return
        viewModelScope.launch {
            val ok = manager.syncNow(pullAfterPush = true)
            if (ok) {
                showToast("已同步")
            }
        }
    }

    fun checkServerHealth(overrideUrl: String? = null) {
        val manager = syncManager ?: return
        serverCheckJob?.cancel()
        serverCheckJob = viewModelScope.launch {
            _serverCheck.value = ServerCheckState.Checking
            val result = manager.checkHealthz(overrideUrl)
            _serverCheck.value = result.fold(
                onSuccess = { resp ->
                    if (resp.ok) ServerCheckState.Ok(resp.version)
                    else ServerCheckState.Failed("服务状态异常")
                },
                onFailure = { err ->
                    ServerCheckState.Failed(err.message ?: "无法连接")
                },
            )
        }
    }

    fun saveServerUrl(normalizedUrl: String) {
        val manager = syncManager ?: return
        manager.sessionStore.setServerUrl(normalizedUrl)
        showToast("已保存服务器地址")
        checkServerHealth(normalizedUrl)
        val currentSession = manager.sessionStore.session.value
        if (currentSession != null && currentSession.hasValidToken && currentSession.family != null) {
            manager.disconnectWebSocket(cancelReconnect = true)
            manager.onForeground()
        }
    }

    // ---- 登录 & 注册 ----

    fun switchAuthMode(registerMode: Boolean) {
        _authForm.update {
            it.copy(
                isRegisterMode = registerMode,
                errorTarget = null,
                errorMessage = null,
            )
        }
    }

    fun clearAuthError() {
        _authForm.update { it.copy(errorTarget = null, errorMessage = null) }
    }

    fun submitLogin(account: String, password: String) {
        val manager = syncManager ?: return
        if (_authForm.value.isSubmitting) return
        viewModelScope.launch {
            _authForm.update { it.copy(isSubmitting = true, errorTarget = null, errorMessage = null) }
            try {
                val auth = manager.login(account, password)
                _authForm.value = AuthFormState()
                _joinFamilyState.value = JoinFamilyUiState()
                if (auth.family != null) {
                    enterListOrDeferredShare()
                } else {
                    _uiState.update { it.copy(screen = AppScreen.JoinFamily) }
                }
            } catch (e: ApiException) {
                val target = when (e.errorCode) {
                    "invalid_input" -> AuthErrorTarget.ACCOUNT
                    else -> AuthErrorTarget.PASSWORD
                }
                _authForm.update {
                    it.copy(isSubmitting = false, errorTarget = target, errorMessage = e.message)
                }
            } catch (e: NetworkException) {
                _authForm.update {
                    it.copy(isSubmitting = false, errorTarget = AuthErrorTarget.PASSWORD, errorMessage = e.message)
                }
            } catch (e: Exception) {
                _authForm.update {
                    it.copy(
                        isSubmitting = false,
                        errorTarget = AuthErrorTarget.PASSWORD,
                        errorMessage = e.message ?: "登录失败",
                    )
                }
            }
        }
    }

    fun submitRegister(account: String, password: String, nickname: String) {
        val manager = syncManager ?: return
        if (_authForm.value.isSubmitting) return
        viewModelScope.launch {
            _authForm.update { it.copy(isSubmitting = true, errorTarget = null, errorMessage = null) }
            try {
                manager.register(account, password, nickname)
                _authForm.value = AuthFormState()
                _joinFamilyState.value = JoinFamilyUiState()
                _uiState.update { it.copy(screen = AppScreen.JoinFamily) }
            } catch (e: ApiException) {
                val target = when (e.errorCode) {
                    "account_taken" -> AuthErrorTarget.ACCOUNT
                    "invalid_input" -> AuthErrorTarget.ACCOUNT
                    else -> AuthErrorTarget.PASSWORD
                }
                _authForm.update {
                    it.copy(isSubmitting = false, errorTarget = target, errorMessage = e.message)
                }
            } catch (e: NetworkException) {
                _authForm.update {
                    it.copy(isSubmitting = false, errorTarget = AuthErrorTarget.PASSWORD, errorMessage = e.message)
                }
            } catch (e: Exception) {
                _authForm.update {
                    it.copy(
                        isSubmitting = false,
                        errorTarget = AuthErrorTarget.PASSWORD,
                        errorMessage = e.message ?: "注册失败",
                    )
                }
            }
        }
    }

    // ---- 家庭创建、邀请码与加入 ----

    fun onInviteCodeChange(cleanedCode: String) {
        inviteLookupJob?.cancel()
        if (cleanedCode.length < 6) {
            _joinFamilyState.update {
                it.copy(
                    code = cleanedCode,
                    isLookingUp = false,
                    preview = null,
                    inviteError = null,
                )
            }
            return
        }
        val manager = syncManager ?: return
        _joinFamilyState.update {
            it.copy(
                code = cleanedCode,
                isLookingUp = true,
                preview = null,
                inviteError = null,
            )
        }
        inviteLookupJob = viewModelScope.launch {
            try {
                val preview = manager.previewInvite(cleanedCode)
                if (_joinFamilyState.value.code == cleanedCode) {
                    _joinFamilyState.update {
                        it.copy(isLookingUp = false, preview = preview, inviteError = null)
                    }
                }
            } catch (e: ApiException) {
                if (_joinFamilyState.value.code == cleanedCode) {
                    val msg = if (e.errorCode == "invite_invalid") "邀请码无效" else e.message
                    _joinFamilyState.update {
                        it.copy(isLookingUp = false, preview = null, inviteError = msg)
                    }
                }
            } catch (e: Exception) {
                if (_joinFamilyState.value.code == cleanedCode) {
                    _joinFamilyState.update {
                        it.copy(
                            isLookingUp = false,
                            preview = null,
                            inviteError = e.message ?: "查询邀请码失败",
                        )
                    }
                }
            }
        }
    }

    fun clearCreateFamilyError() {
        _joinFamilyState.update { it.copy(createError = null) }
    }

    fun submitJoinFamily() {
        val manager = syncManager ?: return
        val state = _joinFamilyState.value
        if (state.isSubmitting || state.preview == null || state.code.length != 6) return
        viewModelScope.launch {
            _joinFamilyState.update { it.copy(isSubmitting = true, inviteError = null) }
            try {
                val family = manager.joinFamily(state.code)
                _joinFamilyState.value = JoinFamilyUiState()
                runCatching { manager.syncNow(pullAfterPush = true) }
                enterOnboardingOrList()
                showToast("已加入「${family.name}」")
            } catch (e: ApiException) {
                if (e.errorCode == "already_in_family") {
                    runCatching { manager.refreshMe() }
                    if (manager.sessionStore.session.value?.family != null) {
                        enterListOrDeferredShare()
                        return@launch
                    }
                }
                val msg = if (e.errorCode == "invite_invalid") "邀请码无效" else e.message
                _joinFamilyState.update { it.copy(isSubmitting = false, preview = null, inviteError = msg) }
            } catch (e: Exception) {
                _joinFamilyState.update {
                    it.copy(isSubmitting = false, inviteError = e.message ?: "加入家庭失败")
                }
            }
        }
    }

    fun submitCreateFamily(name: String) {
        val manager = syncManager ?: return
        if (_joinFamilyState.value.isSubmitting) return
        viewModelScope.launch {
            _joinFamilyState.update { it.copy(isSubmitting = true, createError = null) }
            try {
                manager.createFamily(name)
                _joinFamilyState.value = JoinFamilyUiState()
                _familyInviteState.value = FamilyInviteUiState()
                _uiState.update { it.copy(screen = AppScreen.FamilyInvite(fromCreation = true)) }
            } catch (e: ApiException) {
                if (e.errorCode == "already_in_family") {
                    runCatching { manager.refreshMe() }
                    if (manager.sessionStore.session.value?.family != null) {
                        enterListOrDeferredShare()
                        return@launch
                    }
                }
                _joinFamilyState.update { it.copy(isSubmitting = false, createError = e.message) }
            } catch (e: Exception) {
                _joinFamilyState.update {
                    it.copy(isSubmitting = false, createError = e.message ?: "创建家庭失败")
                }
            }
        }
    }

    fun openFamilyInvite() {
        _familyInviteState.value = FamilyInviteUiState()
        _uiState.update { it.copy(screen = AppScreen.FamilyInvite(fromCreation = false)) }
    }

    fun ensureInviteLoaded() {
        val manager = syncManager ?: return
        viewModelScope.launch {
            runCatching { manager.refreshMe() }
            val cached = manager.sessionStore.session.value?.cachedInvite
            val now = System.currentTimeMillis()
            if (cached != null && cached.expiresAt > now + 60_000L) {
                return@launch
            }
            regenerateInvite(silentToast = true)
        }
    }

    fun regenerateInvite(silentToast: Boolean = false) {
        val manager = syncManager ?: return
        if (_familyInviteState.value.isLoadingInvite) return
        viewModelScope.launch {
            _familyInviteState.update { it.copy(isLoadingInvite = true, errorMessage = null) }
            try {
                manager.createInvite()
                _familyInviteState.update { it.copy(isLoadingInvite = false, errorMessage = null) }
                if (!silentToast) {
                    showToast("已生成新邀请码")
                }
            } catch (e: Exception) {
                _familyInviteState.update {
                    it.copy(isLoadingInvite = false, errorMessage = e.message ?: "获取邀请码失败")
                }
            }
        }
    }

    fun logoutFromFamily() {
        val manager = syncManager ?: return
        viewModelScope.launch {
            manager.logout(clearLocalData = true)
            detailRequest.value = null
            deferredShare = null
            _joinFamilyState.value = JoinFamilyUiState()
            _authForm.value = AuthFormState()
            _uiState.update { it.copy(screen = AppScreen.Login, pendingShare = null) }
            showToast("已退出登录")
        }
    }

    fun logoutFromJoinScreen() {
        val manager = syncManager ?: return
        viewModelScope.launch {
            // 尚未加入家庭时退出不清除未归属家庭的本地草创数据
            manager.logout(clearLocalData = false)
            _joinFamilyState.value = JoinFamilyUiState()
            _authForm.value = AuthFormState()
            _uiState.update { it.copy(screen = AppScreen.Login) }
        }
    }

    /**
     * R1：登录失效页点击「换账号」并确认后，按主动退出处理（清会话与本机数据）。
     */
    fun switchAccountFromReauth() {
        val manager = syncManager ?: return
        viewModelScope.launch {
            val hadFamily = manager.sessionStore.session.value?.family != null
            val hasPending = repository.getAllOutbox().isNotEmpty()
            manager.logout(clearLocalData = hadFamily || hasPending)
            detailRequest.value = null
            deferredShare = null
            _joinFamilyState.value = JoinFamilyUiState()
            _authForm.value = AuthFormState()
            _uiState.update { it.copy(screen = AppScreen.Login, pendingShare = null) }
            showToast("已切换账号")
        }
    }

    private fun enterListOrDeferredShare() {
        val stashed = deferredShare
        deferredShare = null
        if (stashed != null) {
            handleShare(stashed)
        } else {
            openList()
        }
    }

    fun proceedAfterFamilyCreation() {
        viewModelScope.launch {
            enterOnboardingOrList()
        }
    }

    private suspend fun enterOnboardingOrList() {
        val stashed = deferredShare
        deferredShare = null
        if (stashed != null) {
            handleShare(stashed)
            return
        }
        if (!repository.hasActiveItems()) {
            detailRequest.value = null
            _uiState.update {
                it.copy(
                    screen = AppScreen.EvidenceCards(fromOnboarding = true),
                    pendingShare = null,
                )
            }
        } else {
            openList()
        }
    }

    // ---- 阶段 3 证据卡开箱与新品核查 ----

    fun openEvidenceCards(fromOnboarding: Boolean = false) {
        aiLookupJob?.cancel()
        detailRequest.value = null
        _uiState.update {
            it.copy(
                screen = AppScreen.EvidenceCards(fromOnboarding = fromOnboarding),
                pendingShare = null,
            )
        }
    }

    fun addSelectedEvidenceCards(cards: List<EvidenceCardSeed>) {
        if (cards.isEmpty() || _isAddingEvidenceCards.value) return
        viewModelScope.launch {
            _isAddingEvidenceCards.value = true
            try {
                val created = repository.addEvidenceCards(
                    cards = cards,
                    checkedBy = _evidenceSeedPack.value.checkedBy,
                )
                openList()
                if (created.isNotEmpty()) {
                    showToast("已加入 ${created.size} 项")
                } else {
                    showToast("所选商品已在清单中")
                }
            } finally {
                _isAddingEvidenceCards.value = false
            }
        }
    }

    fun openPackagingVerifyForEvidenceCard(card: EvidenceCardSeed) {
        if (_isAddingEvidenceCards.value) return
        viewModelScope.launch {
            _isAddingEvidenceCards.value = true
            try {
                val (item, useAlternate) = repository.ensureEvidenceCardItem(
                    card = card,
                    checkedBy = _evidenceSeedPack.value.checkedBy,
                )
                openEvidenceVerify(
                    itemId = item.id,
                    useAlternate = useAlternate,
                    promptPackagingPhoto = true,
                )
            } finally {
                _isAddingEvidenceCards.value = false
            }
        }
    }

    fun openEvidenceVerify(
        itemId: String,
        useAlternate: Boolean = false,
        promptPackagingPhoto: Boolean = false,
    ) {
        aiLookupJob?.cancel()
        detailRequest.value = itemId to useAlternate
        val promptToken = if (promptPackagingPhoto) ++packagingPromptCounter else 0
        _evidenceVerifyState.value = EvidenceVerifyUiState(
            isNewProductMode = false,
            packagingPromptToken = promptToken,
        )
        _uiState.update {
            it.copy(
                screen = AppScreen.EvidenceVerify(itemId = itemId, useAlternate = useAlternate),
                pendingShare = null,
            )
        }
    }

    fun consumePackagingPrompt() {
        _evidenceVerifyState.update { state ->
            if (state.packagingPromptToken == 0) state else state.copy(packagingPromptToken = 0)
        }
    }

    fun openNewProductVerify() {
        aiLookupJob?.cancel()
        detailRequest.value = null
        _evidenceVerifyState.value = EvidenceVerifyUiState(
            isNewProductMode = true,
            draftCategory = Category.TISSUE,
            draftEvidence = defaultDraftEvidenceFor(Category.TISSUE),
        )
        _uiState.update {
            it.copy(
                screen = AppScreen.EvidenceVerify(itemId = null, useAlternate = false),
                pendingShare = null,
            )
        }
    }

    fun updateVerifyDraftName(name: String) {
        _evidenceVerifyState.update { it.copy(draftName = name, nameError = null) }
    }

    fun updateVerifyDraftCategory(category: Category) {
        _evidenceVerifyState.update { state ->
            if (!state.isNewProductMode || state.draftCategory == category) return@update state
            val existingByType = state.draftEvidence.associateBy { it.type }
            val nextEvidence = evidenceTypesFor(category).map { type ->
                existingByType[type] ?: Evidence(
                    id = "draft_$type",
                    updatedBy = currentActorNickname(),
                    productId = "draft",
                    type = type,
                    status = EvidenceStatus.UNKNOWN,
                    source = EvidenceSource.PACKAGING,
                )
            }
            state.copy(draftCategory = category, draftEvidence = nextEvidence)
        }
    }

    fun handlePackagingImageUri(uri: Uri) {
        val screen = _uiState.value.screen as? AppScreen.EvidenceVerify ?: return
        if (_evidenceVerifyState.value.isBusy) return
        viewModelScope.launch {
            _evidenceVerifyState.update {
                it.copy(isRecognizingPackaging = true, ocrError = null, aiError = null)
            }
            val imported = ImageStorage.importPackagingPhoto(getApplication(), uri)
            if (imported == null) {
                _evidenceVerifyState.update {
                    it.copy(isRecognizingPackaging = false, ocrError = "读取包装照片失败，请重试")
                }
                return@launch
            }
            val ocrLines = ocrEngine?.let { engine ->
                runCatching { engine.recognizeFile(imported.screenshotPath) }.getOrElse { emptyList() }
            }.orEmpty()
            applyPackagingOcrLines(
                itemId = screen.itemId,
                useAlternate = screen.useAlternate,
                packagingPath = imported.screenshotPath,
                thumbnailPath = imported.thumbnailPath,
                ocrLines = ocrLines,
            )
        }
    }

    internal suspend fun applyPackagingOcrLines(
        itemId: String?,
        useAlternate: Boolean,
        packagingPath: String,
        thumbnailPath: String?,
        ocrLines: List<OcrLine>,
    ) {
        val recognized = recognizeNumbers(ocrLines)
        if (itemId != null) {
            val scanResult = repository.recordPackagingScan(
                itemId = itemId,
                useAlternate = useAlternate,
                packagingPath = packagingPath,
                thumbnailPath = thumbnailPath,
                recognized = recognized,
            )
            if (scanResult.matchedTypes.isEmpty()) {
                _evidenceVerifyState.update {
                    it.copy(
                        isRecognizingPackaging = false,
                        ocrError = "未读到编号 · 照片模糊",
                    )
                }
            } else {
                _evidenceVerifyState.update {
                    it.copy(isRecognizingPackaging = false, ocrError = null)
                }
                showToast("已读出 ${scanResult.matchedTypes.size} 项编号")
            }
        } else {
            val current = _evidenceVerifyState.value
            val requiredTypes = evidenceTypesFor(current.draftCategory)
            val hitsByType = linkedMapOf<String, String>()
            for (hit in recognized) {
                if (hit.type in requiredTypes && hit.type !in hitsByType) {
                    hitsByType[hit.type] = hit.number
                }
            }
            val actor = currentActorNickname()
            val byType = current.draftEvidence.associateBy { it.type }
            val nextEvidence = requiredTypes.map { type ->
                val existing = byType[type] ?: Evidence(
                    id = "draft_$type",
                    updatedBy = actor,
                    productId = "draft",
                    type = type,
                    status = EvidenceStatus.UNKNOWN,
                    source = EvidenceSource.PACKAGING,
                )
                val number = hitsByType[type]
                if (number == null) {
                    existing
                } else if (existing.status == EvidenceStatus.VERIFIED && existing.number == number) {
                    existing
                } else {
                    existing.copy(
                        source = EvidenceSource.PACKAGING,
                        status = EvidenceStatus.PENDING,
                        number = number,
                        officialOpenedAt = null,
                        checkedBy = null,
                        checkedOn = null,
                        excerpt = null,
                        sourceLink = null,
                        notes = null,
                    )
                }
            }
            _evidenceVerifyState.update { state ->
                state.copy(
                    isRecognizingPackaging = false,
                    draftPackagingPaths = (state.draftPackagingPaths + packagingPath).distinct(),
                    draftThumbnailPath = state.draftThumbnailPath ?: thumbnailPath,
                    draftEvidence = nextEvidence,
                    draftLocalOpens = state.draftLocalOpens - hitsByType.keys,
                    ocrError = if (hitsByType.isEmpty()) "未读到编号 · 照片模糊" else null,
                )
            }
            if (hitsByType.isNotEmpty()) {
                showToast("已读出 ${hitsByType.size} 项编号")
            }
        }
    }

    fun recordOfficialPageOpened(type: String, openedUrl: String) {
        val screen = _uiState.value.screen as? AppScreen.EvidenceVerify ?: return
        val now = Instant.now()
        if (screen.itemId != null) {
            viewModelScope.launch {
                repository.recordOfficialPageOpened(
                    itemId = screen.itemId,
                    useAlternate = screen.useAlternate,
                    type = type,
                    openedUrl = openedUrl,
                    openedAt = now,
                )
            }
        } else {
            val cleanUrl = openedUrl.trim()
            _evidenceVerifyState.update { state ->
                val target = state.draftEvidence.firstOrNull { it.type == type }
                val resolvedUrl = cleanUrl.takeIf { it.isNotEmpty() } ?: target?.sourceLink.orEmpty()
                val updated = state.draftEvidence.map { ev ->
                    if (ev.type == type) {
                        ev.copy(
                            officialOpenedAt = now,
                            sourceLink = resolvedUrl.takeIf { it.isNotEmpty() } ?: ev.sourceLink,
                        )
                    } else ev
                }
                val nextOpens = state.draftLocalOpens + (
                    type to LocalEvidenceOpen(
                        evidenceType = type,
                        openedAt = now,
                        openedUrl = resolvedUrl,
                        openedNumber = target?.number?.trim()?.takeIf { it.isNotEmpty() },
                    )
                )
                state.copy(draftEvidence = updated, draftLocalOpens = nextOpens)
            }
        }
    }

    fun markEvidenceVerified(type: String, excerpt: String) {
        val screen = _uiState.value.screen as? AppScreen.EvidenceVerify ?: return
        if (screen.itemId != null) {
            viewModelScope.launch {
                runCatching {
                    repository.markEvidenceVerified(
                        itemId = screen.itemId,
                        useAlternate = screen.useAlternate,
                        type = type,
                        excerpt = excerpt,
                    )
                }.onSuccess {
                    showToast("已标为已核")
                }.onFailure { err ->
                    showToast(err.message ?: "请先打开官方查询页")
                }
            }
        } else {
            val actor = currentActorNickname()
            val current = _evidenceVerifyState.value
            val target = current.draftEvidence.firstOrNull { it.type == type } ?: return
            val currentNumber = target.number?.trim()?.takeIf { it.isNotEmpty() }
            val result = runCatching {
                val localOpen = current.draftLocalOpens[type]
                    ?.takeIf { it.openedNumber == currentNumber }
                    ?: throw IllegalArgumentException("请先打开官方查询页")
                target.copy(officialOpenedAt = localOpen.openedAt).markVerified(
                    checkedBy = actor,
                    excerpt = excerpt,
                    sourceLink = localOpen.openedUrl,
                    checkedOn = LocalDate.now(),
                )
            }
            result.onSuccess { verified ->
                _evidenceVerifyState.update { state ->
                    state.copy(
                        draftEvidence = state.draftEvidence.map { if (it.type == type) verified else it },
                        draftLocalOpens = state.draftLocalOpens - type,
                    )
                }
                showToast("已标为已核")
            }.onFailure { err ->
                showToast(err.message ?: "请先打开官方查询页")
            }
        }
    }

    fun markEvidenceMismatch(type: String) {
        val screen = _uiState.value.screen as? AppScreen.EvidenceVerify ?: return
        if (screen.itemId != null) {
            viewModelScope.launch {
                runCatching {
                    repository.markEvidenceMismatch(
                        itemId = screen.itemId,
                        useAlternate = screen.useAlternate,
                        type = type,
                    )
                }.onSuccess {
                    showToast("已标为未知（与官方不符）")
                }.onFailure { err ->
                    showToast(err.message ?: "请先打开官方查询页")
                }
            }
        } else {
            val current = _evidenceVerifyState.value
            val target = current.draftEvidence.firstOrNull { it.type == type } ?: return
            val currentNumber = target.number?.trim()?.takeIf { it.isNotEmpty() }
            runCatching {
                val localOpen = current.draftLocalOpens[type]
                    ?.takeIf { it.openedNumber == currentNumber }
                    ?: throw IllegalArgumentException("请先打开官方查询页")
                target.copy(officialOpenedAt = localOpen.openedAt).markMismatch()
            }.onSuccess { mismatched ->
                _evidenceVerifyState.update { state ->
                    state.copy(
                        draftEvidence = state.draftEvidence.map { if (it.type == type) mismatched else it },
                        draftLocalOpens = state.draftLocalOpens - type,
                    )
                }
                showToast("已标为未知（与官方不符）")
            }.onFailure { err ->
                showToast(err.message ?: "请先打开官方查询页")
            }
        }
    }

    fun updateEvidenceNumber(type: String, newNumber: String?) {
        val screen = _uiState.value.screen as? AppScreen.EvidenceVerify ?: return
        if (screen.itemId != null) {
            viewModelScope.launch {
                repository.updateEvidenceNumber(
                    itemId = screen.itemId,
                    useAlternate = screen.useAlternate,
                    type = type,
                    newNumber = newNumber,
                )
                showToast(if (newNumber.isNullOrBlank()) "已清空编号" else "编号已更新，状态回到待核")
            }
        } else {
            val cleaned = newNumber?.trim()?.takeIf { it.isNotEmpty() }
            _evidenceVerifyState.update { state ->
                val next = state.draftEvidence.map { ev ->
                    if (ev.type != type) {
                        ev
                    } else if (ev.number?.trim()?.takeIf { it.isNotEmpty() } == cleaned) {
                        ev
                    } else {
                        val nextSource = if (ev.number.isNullOrBlank() && cleaned != null) {
                            EvidenceSource.PACKAGING
                        } else {
                            ev.source
                        }
                        ev.changeNumber(cleaned).copy(source = nextSource)
                    }
                }
                state.copy(
                    draftEvidence = next,
                    draftLocalOpens = state.draftLocalOpens - type,
                    ocrError = null,
                )
            }
            showToast(if (cleaned == null) "已清空编号" else "编号已更新，状态回到待核")
        }
    }

    fun triggerAiEvidenceLookup() {
        val screen = _uiState.value.screen as? AppScreen.EvidenceVerify ?: return
        if (_evidenceVerifyState.value.isBusy) return
        val manager = syncManager
        val currentSession = manager?.sessionStore?.session?.value
        if (manager == null || currentSession == null || !currentSession.hasValidToken || currentSession.family == null) {
            _evidenceVerifyState.update { it.copy(aiError = "请先登录并加入家庭后再使用 AI 补查") }
            return
        }

        aiLookupJob?.cancel()
        aiLookupJob = viewModelScope.launch {
            val category: Category
            val brand: String
            val productName: String
            val spec: Spec
            val currentEvidence: List<Evidence>

            if (screen.itemId != null) {
                val lookupContext = repository.getEvidenceLookupContext(screen.itemId, screen.useAlternate)
                    ?: return@launch
                category = lookupContext.category
                brand = lookupContext.brand
                productName = lookupContext.productName
                spec = lookupContext.spec
                currentEvidence = lookupContext.evidence
            } else {
                val state = _evidenceVerifyState.value
                val cleanName = state.draftName.trim()
                if (cleanName.isEmpty()) {
                    _evidenceVerifyState.update { it.copy(nameError = "请先填写商品名") }
                    return@launch
                }
                category = state.draftCategory
                brand = ""
                productName = cleanName
                spec = Spec()
                currentEvidence = state.draftEvidence
            }

            val byType = currentEvidence.filterNot { it.deleted }.associateBy { it.type }
            val missingTypes = evidenceTypesFor(category).filter { type ->
                val ev = byType[type]
                ev == null || ev.status == EvidenceStatus.UNKNOWN
            }
            if (missingTypes.isEmpty()) {
                showToast("所有证据项已有线索或已核对")
                return@launch
            }

            _evidenceVerifyState.update {
                it.copy(
                    aiLoadingTypes = missingTypes.toSet(),
                    aiError = null,
                    ocrError = null,
                )
            }
            try {
                val resp = manager.lookupEvidence(
                    brand = brand,
                    name = productName,
                    spec = spec,
                    category = category,
                    missingTypes = missingTypes,
                )
                val updatedCount = if (screen.itemId != null) {
                    repository.applyAiLookupResults(
                        itemId = screen.itemId,
                        useAlternate = screen.useAlternate,
                        items = resp.items,
                    )
                } else {
                    val clueByType = resp.items.associateBy { it.type }
                    var count = 0
                    val updatedTypes = mutableSetOf<String>()
                    _evidenceVerifyState.update { state ->
                        val next = state.draftEvidence.map { ev ->
                            if (ev.status != EvidenceStatus.UNKNOWN) return@map ev
                            val clue = clueByType[ev.type] ?: return@map ev
                            val updated = runCatching {
                                ev.applyAiClue(
                                    number = clue.number,
                                    excerpt = clue.excerpt,
                                    sourceLink = clue.sourceLink,
                                )
                            }.getOrNull() ?: return@map ev
                            count++
                            updatedTypes.add(ev.type)
                            updated
                        }
                        state.copy(
                            draftEvidence = next,
                            draftLocalOpens = state.draftLocalOpens - updatedTypes,
                        )
                    }
                    count
                }
                _evidenceVerifyState.update {
                    it.copy(
                        aiLoadingTypes = emptySet(),
                        aiError = null,
                        aiRemainingToday = resp.remainingToday,
                    )
                }
                if (updatedCount > 0) {
                    showToast("AI 补充 $updatedCount 项待核 · 今日剩余 ${resp.remainingToday} 次")
                } else {
                    showToast("AI 未查到公开依据 · 今日剩余 ${resp.remainingToday} 次")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                _evidenceVerifyState.update {
                    it.copy(
                        aiLoadingTypes = emptySet(),
                        aiError = formatEvidenceLookupError(e),
                        aiRemainingToday = e.remainingToday ?: it.aiRemainingToday,
                    )
                }
            } catch (e: Exception) {
                _evidenceVerifyState.update {
                    it.copy(
                        aiLoadingTypes = emptySet(),
                        aiError = formatEvidenceLookupError(e),
                    )
                }
            }
        }
    }

    fun saveNewProductFromVerify() {
        val state = _evidenceVerifyState.value
        if (!state.isNewProductMode || state.isBusy) return
        val cleanName = state.draftName.trim()
        if (cleanName.isEmpty()) {
            _evidenceVerifyState.update { it.copy(nameError = "请填写商品名") }
            return
        }
        viewModelScope.launch {
            _evidenceVerifyState.update { it.copy(isSavingNewItem = true, nameError = null) }
            try {
                val created = repository.createItemFromVerification(
                    name = cleanName,
                    brand = "",
                    category = state.draftCategory,
                    spec = Spec(),
                    evidenceDrafts = state.draftEvidence,
                    packagingPaths = state.draftPackagingPaths,
                    thumbnailPath = state.draftThumbnailPath,
                    localOpens = state.draftLocalOpens,
                )
                _evidenceVerifyState.value = EvidenceVerifyUiState()
                openItemDetail(created.id)
                showToast("已加入清单")
            } catch (e: Exception) {
                _evidenceVerifyState.update { it.copy(isSavingNewItem = false) }
                showToast(e.message ?: "保存失败")
            }
        }
    }

    private fun currentActorNickname(): String =
        syncManager?.sessionStore?.session?.value?.user?.nickname?.takeIf { it.isNotBlank() }
            ?: LOCAL_NICKNAME

    private fun defaultDraftEvidenceFor(category: Category): List<Evidence> {
        val actor = currentActorNickname()
        return evidenceTypesFor(category).map { type ->
            Evidence(
                id = "draft_$type",
                updatedBy = actor,
                productId = "draft",
                type = type,
                status = EvidenceStatus.UNKNOWN,
                source = EvidenceSource.PACKAGING,
            )
        }
    }

    // ---- 阶段 1 清单与算价导航及操作 ----

    fun openList() {
        detailRequest.value = null
        _uiState.update { it.copy(screen = AppScreen.ItemList, pendingShare = null) }
    }

    fun openNewItem(forPendingShare: Boolean = false, asPurchase: Boolean = false) {
        _uiState.update {
            it.copy(
                screen = AppScreen.ItemForm(
                    editingItemId = null,
                    forPendingShare = forPendingShare,
                    asPurchase = asPurchase,
                )
            )
        }
    }

    fun openEditItem(itemId: String) {
        _uiState.update { it.copy(screen = AppScreen.ItemForm(editingItemId = itemId, forPendingShare = false)) }
    }

    fun openItemDetail(itemId: String, useAlternate: Boolean = false) {
        detailRequest.value = itemId to useAlternate
        _uiState.update {
            it.copy(
                screen = AppScreen.ItemDetail(
                    itemId = itemId,
                    useAlternate = useAlternate,
                )
            )
        }
    }

    fun openPurchaseLog(
        itemId: String,
        useAlternate: Boolean = false,
        prefill: PurchasePrefill? = null,
    ) {
        detailRequest.value = itemId to useAlternate
        _uiState.update {
            it.copy(
                screen = AppScreen.PurchaseLog(
                    itemId = itemId,
                    initialUseAlternate = useAlternate,
                    prefill = prefill,
                ),
                pendingShare = null,
            )
        }
    }

    fun setSharePurchaseMode(asPurchase: Boolean) {
        _uiState.update { state ->
            val pending = state.pendingShare ?: return@update state
            state.copy(pendingShare = pending.copy(isPurchaseMode = asPurchase))
        }
    }

    fun savePurchase(
        itemId: String,
        useAlternate: Boolean,
        priceFen: Long,
        quantity: Int,
        date: LocalDate,
        store: String?,
        spec: Spec,
        onSaved: (() -> Unit)? = null,
    ) {
        if (priceFen <= 0L || quantity <= 0) return
        viewModelScope.launch {
            val item = repository.getItem(itemId) ?: return@launch
            val effectiveSpec = spec.copy(quantity = quantity)
            val calc = unitPrice(priceFen, effectiveSpec, item.basis) as? UnitPriceResult.Ok ?: return@launch
            val product = repository.ensureProductForSlot(itemId, useAlternate = useAlternate) ?: return@launch
            val actor = syncManager?.sessionStore?.session?.value?.user?.nickname
                ?.takeIf { it.isNotBlank() }
                ?: LOCAL_NICKNAME
            val purchase = Purchase(
                updatedBy = actor,
                itemId = item.id,
                productId = product.id,
                spec = effectiveSpec,
                priceFen = priceFen,
                quantity = quantity,
                unitPrice = calc.value,
                date = date,
                store = store?.trim()?.takeIf { it.isNotEmpty() },
                recordedBy = actor,
            )
            repository.savePurchase(purchase)
            // 清掉一次性分享预填，避免重组时重新填回旧值
            _uiState.update { state ->
                val screen = state.screen as? AppScreen.PurchaseLog
                if (screen != null && screen.itemId == itemId && screen.prefill != null) {
                    state.copy(screen = screen.copy(prefill = null))
                } else {
                    state
                }
            }
            onSaved?.invoke()
            showToast("已记一笔")
            val allPurchases = itemDetail.value?.purchases.orEmpty() + purchase
            if (restockEstimate(allPurchases, item.manualRestock) != null) {
                maybeShowXiaomiGuide()
            }
        }
    }

    fun deletePurchase(purchaseId: String) {
        viewModelScope.launch {
            val deleted = repository.softDeletePurchase(purchaseId)
            if (deleted != null) {
                showToast("已删除记录")
            }
        }
    }

    fun updateManualRestock(itemId: String, manualRestock: LocalDate?) {
        viewModelScope.launch {
            val updated = repository.updateManualRestock(itemId, manualRestock)
            if (updated != null) {
                showToast(if (manualRestock != null) "已设置补货日" else "已恢复自动推算")
                if (manualRestock != null) {
                    maybeShowXiaomiGuide()
                }
            }
        }
    }

    fun switchProductSlot(useAlternate: Boolean) {
        val current = _uiState.value.screen as? AppScreen.ItemDetail ?: return
        if (current.useAlternate == useAlternate) return
        detailRequest.value = current.itemId to useAlternate
        _uiState.update {
            it.copy(
                screen = current.copy(
                    useAlternate = useAlternate,
                )
            )
        }
    }

    /**
     * R3：将备用商品设为首选，互换 Item 的 preferredProductId 与 alternateProductId，
     * 完成后切到「首选」页签查看刚提升的商品，各自草稿留在原商品上。
     */
    fun promoteAlternateToPreferred(itemId: String) {
        viewModelScope.launch {
            val swapped = draftMutex.withLock {
                repository.swapPreferredAndAlternate(itemId)
            }
            if (swapped != null) {
                detailRequest.value = itemId to false
                _uiState.update { state ->
                    val current = state.screen as? AppScreen.ItemDetail
                    if (current != null && current.itemId == itemId) {
                        state.copy(screen = current.copy(useAlternate = false))
                    } else {
                        state
                    }
                }
                showToast("已设为首选")
            }
        }
    }

    fun openQaRoute(route: QaScreenRoute) {
        detailRequest.value = null
        _uiState.update { it.copy(screen = AppScreen.QaPreview(route), pendingShare = null) }
    }

    fun handleShare(payload: SharePayload) {
        val currentSession = syncManager?.sessionStore?.session?.value
        if (syncManager != null && (currentSession == null || !currentSession.hasValidToken || currentSession.family == null)) {
            deferredShare = payload
            showToast(if (currentSession?.reauthRequired == true) "登录已失效，请重新登录" else "请先登录并加入家庭")
            return
        }
        when (payload) {
            is SharePayload.Image -> handleSharedImage(payload.uri, payload.link, payload.storeHint)
            is SharePayload.Text -> handleSharedText(payload.rawText, payload.link, payload.storeHint)
        }
    }

    private fun handleSharedImage(uri: Uri, extraLink: String?, storeHint: String?) {
        _uiState.update {
            it.copy(
                screen = AppScreen.SharePick,
                pendingShare = PendingShareState(
                    isRecognizing = true,
                    link = extraLink,
                    storeHint = storeHint,
                ),
            )
        }
        viewModelScope.launch {
            val imported = ImageStorage.importSharedImage(getApplication(), uri)
            if (imported == null) {
                _uiState.update {
                    it.copy(
                        pendingShare = PendingShareState(
                            isRecognizing = false,
                            link = extraLink,
                            storeHint = storeHint,
                            parsed = ParsedQuote(price = null, spec = emptyMap(), link = extraLink),
                            errorMessage = "读取截图失败，请直接手填",
                        )
                    )
                }
                return@launch
            }
            val ocrLines = ocrEngine?.let { engine ->
                runCatching { engine.recognizeFile(imported.screenshotPath) }.getOrElse { emptyList() }
            }.orEmpty()
            val parsed = parseScreenshot(ocrLines)
            val mergedLink = extraLink ?: parsed.link
            val fullText = ocrLines.joinToString(" ") { it.text }
            val detectedStore = storeHint ?: ShareIntentParser.detectStore(fullText, mergedLink)
            _uiState.update {
                it.copy(
                    pendingShare = PendingShareState(
                        isRecognizing = false,
                        screenshotPath = imported.screenshotPath,
                        thumbnailPath = imported.thumbnailPath,
                        parsed = parsed.copy(link = mergedLink),
                        link = mergedLink,
                        storeHint = detectedStore,
                    )
                )
            }
        }
    }

    private fun handleSharedText(rawText: String, link: String?, storeHint: String?) {
        val lines = rawText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { idx, line -> OcrLine(line, 0, idx * 32, 300, idx * 32 + 20) }
        val parsed = parseScreenshot(lines)
        val mergedLink = link ?: parsed.link
        _uiState.update {
            it.copy(
                screen = AppScreen.SharePick,
                pendingShare = PendingShareState(
                    isRecognizing = false,
                    rawText = rawText,
                    parsed = parsed.copy(link = mergedLink),
                    link = mergedLink,
                    storeHint = storeHint ?: ShareIntentParser.detectStore(rawText, mergedLink),
                ),
            )
        }
    }

    fun selectShareTargetItem(itemId: String, useAlternate: Boolean = false) {
        val pending = _uiState.value.pendingShare ?: return
        if (pending.isRecognizing) return
        if (pending.isPurchaseMode) {
            viewModelScope.launch {
                val item = repository.getItem(itemId) ?: return@launch
                val parsed = pending.parsed ?: ParsedQuote(price = null, spec = emptyMap(), link = pending.link)
                val parsedSpec = Spec.from(parsed.spec)
                val prefill = PurchasePrefill(
                    priceFen = parsed.price?.value?.takeIf { it > 0L },
                    priceSuspicious = parsed.price?.suspicious == true,
                    priceSuspiciousReason = parsed.price?.reason,
                    spec = parsedSpec.copy(quantity = null),
                    suspiciousSpecFields = extractSuspiciousSpecFields(parsed, item.basis),
                    quantity = parsedSpec.quantity?.takeIf { it > 0 } ?: 1,
                    store = pending.storeHint,
                    screenshotPath = pending.screenshotPath,
                )
                openPurchaseLog(
                    itemId = itemId,
                    useAlternate = useAlternate,
                    prefill = prefill,
                )
            }
            return
        }
        nextDraftSeq(itemId, useAlternate)
        viewModelScope.launch {
            var linkOnlyShare = false
            var targetExists = false
            draftMutex.withLock {
                val item = repository.getItem(itemId) ?: return@withLock
                val product = repository.ensureProductForSlot(itemId, useAlternate = useAlternate) ?: return@withLock
                targetExists = true
                val existingQuote = repository.getLatestQuote(itemId, product.id)
                val parsed = pending.parsed ?: ParsedQuote(price = null, spec = emptyMap(), link = pending.link)
                val incomingLink = pending.link ?: parsed.link
                linkOnlyShare = pending.screenshotPath == null &&
                    incomingLink != null &&
                    parsed.price == null &&
                    parsed.spec.isEmpty() &&
                    existingQuote != null &&
                    existingQuote.priceFen > 0L

                when {
                    linkOnlyShare -> {
                        repository.saveQuote(
                            itemId = itemId,
                            productId = product.id,
                            priceFen = existingQuote!!.priceFen,
                            spec = existingQuote.spec,
                            store = pending.storeHint ?: existingQuote.store,
                            link = incomingLink,
                            screenshotPath = null,
                            croppedProductImagePath = null,
                            existingQuoteId = existingQuote.id,
                        )
                    }
                    isAutoConfirmable(parsed, item.basis) -> {
                        repository.discardDraft(itemId, product.id)
                        repository.saveQuote(
                            itemId = itemId,
                            productId = product.id,
                            priceFen = parsed.price!!.value,
                            spec = Spec.from(parsed.spec),
                            store = pending.storeHint,
                            link = incomingLink ?: existingQuote?.link,
                            screenshotPath = pending.screenshotPath,
                            croppedProductImagePath = pending.thumbnailPath,
                        )
                    }
                    else -> {
                        // 未齐全或存在任意可疑字段时只写本机草稿表，不写入同步报价表
                        repository.saveDraft(
                            itemId = itemId,
                            productId = product.id,
                            priceFen = parsed.price?.value,
                            priceSuspicious = parsed.price?.suspicious == true,
                            priceSuspiciousReason = parsed.price?.reason,
                            spec = Spec.from(parsed.spec),
                            suspiciousSpecFields = extractSuspiciousSpecFields(parsed, item.basis),
                            store = pending.storeHint,
                            link = incomingLink,
                            screenshotPath = pending.screenshotPath,
                            thumbnailPath = pending.thumbnailPath,
                        )
                    }
                }
            }
            if (!targetExists) return@launch
            focusCounter += 1
            detailRequest.value = itemId to useAlternate
            _uiState.update {
                it.copy(
                    screen = AppScreen.ItemDetail(
                        itemId = itemId,
                        useAlternate = useAlternate,
                        focusToken = focusCounter,
                    ),
                    pendingShare = null,
                )
            }
            if (linkOnlyShare) {
                showToast("已保存链接")
            }
        }
    }

    fun saveItemForm(
        editingItemId: String?,
        forPendingShare: Boolean,
        name: String,
        category: Category,
        purchaseUnit: String,
        basis: CompareBasis,
        manualGood: BigDecimal?,
        manualUsual: BigDecimal?,
    ) {
        viewModelScope.launch {
            if (editingItemId != null) {
                repository.updateItem(
                    itemId = editingItemId,
                    name = name,
                    category = category,
                    purchaseUnit = purchaseUnit,
                    basis = basis,
                    manualGood = manualGood,
                    manualUsual = manualUsual,
                )
                detailRequest.value = editingItemId to false
                _uiState.update {
                    it.copy(screen = AppScreen.ItemDetail(itemId = editingItemId))
                }
                showToast("已保存")
            } else {
                val created = repository.createItem(
                    name = name,
                    category = category,
                    purchaseUnit = purchaseUnit,
                    basis = basis,
                    manualGood = manualGood,
                    manualUsual = manualUsual,
                )
                if (forPendingShare && _uiState.value.pendingShare != null) {
                    selectShareTargetItem(created.id)
                } else {
                    detailRequest.value = created.id to false
                    _uiState.update {
                        it.copy(screen = AppScreen.ItemDetail(itemId = created.id))
                    }
                }
            }
        }
    }

    fun deleteItem(itemId: String) {
        nextDraftSeq(itemId, false)
        nextDraftSeq(itemId, true)
        viewModelScope.launch {
            draftMutex.withLock {
                repository.deleteItem(itemId)
            }
            detailRequest.value = null
            _uiState.update { it.copy(screen = AppScreen.ItemList) }
            showToast("已删除")
        }
    }

    fun saveQuoteDraft(
        itemId: String,
        useAlternate: Boolean,
        priceFen: Long?,
        priceSuspicious: Boolean,
        spec: Spec,
        suspiciousSpecFields: Map<SpecField, String>,
        store: String?,
        link: String?,
        screenshotPath: String?,
    ) {
        val seq = nextDraftSeq(itemId, useAlternate)
        viewModelScope.launch {
            draftMutex.withLock {
                if (latestDraftSeq[itemId to useAlternate] != seq) return@withLock
                val product = repository.ensureProductForSlot(itemId, useAlternate) ?: return@withLock
                repository.upsertDraftForEdit(
                    itemId = itemId,
                    productId = product.id,
                    priceFen = priceFen,
                    priceSuspicious = priceSuspicious,
                    spec = spec,
                    suspiciousSpecFields = suspiciousSpecFields,
                    store = store,
                    link = link,
                    screenshotPath = screenshotPath,
                )
            }
        }
    }

    fun confirmDraft(
        itemId: String,
        useAlternate: Boolean,
        priceFen: Long,
        spec: Spec,
        store: String?,
        link: String?,
        screenshotPath: String?,
    ) {
        nextDraftSeq(itemId, useAlternate)
        viewModelScope.launch {
            draftMutex.withLock {
                val item = repository.getItem(itemId) ?: return@withLock
                if (priceFen <= 0L || unitPrice(priceFen, spec, item.basis) !is UnitPriceResult.Ok) return@withLock
                val product = repository.ensureProductForSlot(itemId, useAlternate) ?: return@withLock
                repository.confirmEditDraft(
                    itemId = itemId,
                    productId = product.id,
                    priceFen = priceFen,
                    spec = spec,
                    store = store,
                    link = link,
                    screenshotPath = screenshotPath,
                )
            }
        }
    }

    fun discardDraft(itemId: String, useAlternate: Boolean) {
        nextDraftSeq(itemId, useAlternate)
        viewModelScope.launch {
            draftMutex.withLock {
                repository.discardDraftForSlot(itemId, useAlternate)
            }
            showToast("已放弃草稿")
        }
    }

    fun handleBack(): Boolean {
        return when (val current = _uiState.value.screen) {
            is AppScreen.Login -> false
            is AppScreen.ItemList -> false
            is AppScreen.JoinFamily -> {
                logoutFromJoinScreen()
                true
            }
            is AppScreen.FamilyInvite -> {
                if (current.fromCreation) {
                    proceedAfterFamilyCreation()
                } else {
                    enterListOrDeferredShare()
                }
                true
            }
            is AppScreen.EvidenceCards -> {
                openList()
                true
            }
            is AppScreen.EvidenceVerify -> {
                aiLookupJob?.cancel()
                _evidenceVerifyState.value = EvidenceVerifyUiState()
                if (current.itemId != null) {
                    openItemDetail(current.itemId, current.useAlternate)
                } else {
                    openList()
                }
                true
            }
            is AppScreen.QaPreview -> {
                val target = initialScreenFor(syncManager)
                _uiState.update { it.copy(screen = target, pendingShare = null) }
                true
            }
            is AppScreen.ItemForm -> {
                when {
                    current.forPendingShare && _uiState.value.pendingShare != null -> {
                        _uiState.update { it.copy(screen = AppScreen.SharePick) }
                    }
                    current.editingItemId != null -> {
                        openItemDetail(current.editingItemId)
                    }
                    else -> openList()
                }
                true
            }
            is AppScreen.SharePick -> {
                openList()
                true
            }
            is AppScreen.ItemDetail -> {
                openList()
                true
            }
            is AppScreen.PurchaseLog -> {
                openItemDetail(current.itemId, current.initialUseAlternate)
                true
            }
        }
    }

    fun showToast(message: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(toastMessage = message) }
            delay(2000)
            _uiState.update { state ->
                if (state.toastMessage == message) state.copy(toastMessage = null) else state
            }
        }
    }

    companion object {
        private fun initialScreenFor(syncManager: SyncManager?): AppScreen {
            if (syncManager == null) return AppScreen.ItemList
            val session = syncManager.sessionStore.session.value
            return when {
                session == null || !session.hasValidToken -> AppScreen.Login
                session.family == null -> AppScreen.JoinFamily
                else -> AppScreen.ItemList
            }
        }
    }
}
