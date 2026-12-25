package app.shengxin.shopping

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shengxin.core.Item
import app.shengxin.shopping.data.ImageStorage
import app.shengxin.shopping.data.LOCAL_NICKNAME
import app.shengxin.shopping.reminder.ReminderContract
import app.shengxin.shopping.reminder.ReminderPermissionHelper
import app.shengxin.shopping.reminder.ReminderPermissionState
import app.shengxin.shopping.share.QaScreenRoute
import app.shengxin.shopping.share.ShareIntentParser
import app.shengxin.shopping.ui.AppScreen
import app.shengxin.shopping.ui.MainViewModel
import app.shengxin.shopping.ui.QaFixtures
import app.shengxin.shopping.ui.components.LocalBrandIconCache
import app.shengxin.shopping.ui.components.PaperToast
import app.shengxin.shopping.ui.screens.EvidenceCardsScreen
import app.shengxin.shopping.ui.screens.EvidenceVerifyScreen
import app.shengxin.shopping.ui.screens.FamilyInviteScreen
import app.shengxin.shopping.ui.screens.ItemDetailScreen
import app.shengxin.shopping.ui.screens.ItemFormScreen
import app.shengxin.shopping.ui.screens.ItemListScreen
import app.shengxin.shopping.ui.screens.JoinFamilyScreen
import app.shengxin.shopping.ui.screens.LoginScreen
import app.shengxin.shopping.ui.screens.PurchaseLogScreen
import app.shengxin.shopping.ui.screens.ServerConfigDialog
import app.shengxin.shopping.ui.screens.ShareTargetScreen
import app.shengxin.shopping.ui.screens.XiaomiReminderGuideDialog
import app.shengxin.shopping.ui.theme.PaperTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(0xFFFAF9F5.toInt(), 0xFFFAF9F5.toInt()),
            navigationBarStyle = SystemBarStyle.light(0xFFFAF9F5.toInt(), 0xFFFAF9F5.toInt()),
        )
        if (savedInstanceState == null) {
            dispatchIncomingIntent(intent)
        }
        setContent {
            val brandIconCache = (applicationContext as ShengxinApp).brandIconCache
            CompositionLocalProvider(LocalBrandIconCache provides brandIconCache) {
                PaperTheme {
                    ShengxinRoot(
                        viewModel = viewModel,
                        onCopyText = ::copyToClipboard,
                        onOpenLink = ::openExternalUrl,
                        onShareInvite = ::shareInviteText,
                        onOpenReminderSettings = ::openReminderSettings,
                        onOpenXiaomiAutoStart = ::openXiaomiAutoStart,
                        onOpenXiaomiBattery = ::openXiaomiBattery,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onForeground()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshReminderPermissions(reschedule = true)
    }

    override fun onStop() {
        viewModel.onBackground()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchIncomingIntent(intent)
    }

    private fun dispatchIncomingIntent(intent: Intent?) {
        if (BuildConfig.DEBUG) {
            ShareIntentParser.parseQaRoute(intent)?.let { route ->
                viewModel.openQaRoute(route)
                return
            }
        }
        ReminderContract.parseNavigation(intent)?.let { parsed ->
            parsed.notificationId?.let { id ->
                NotificationManagerCompat.from(this).cancel(id)
            }
            viewModel.handleReminderNavigation(parsed.navigation)
            return
        }
        ShareIntentParser.parseShare(intent)?.let { payload ->
            viewModel.handleShare(payload)
        }
    }

    private fun openReminderSettings(state: ReminderPermissionState) {
        if (!ReminderPermissionHelper.openRecommendedPermissionSettings(this, state)) {
            viewModel.showToast("无法打开系统设置")
        }
    }

    private fun openXiaomiAutoStart() {
        if (!ReminderPermissionHelper.openXiaomiAutoStartSettings(this)) {
            viewModel.showToast("无法打开自启动设置，请在系统设置中放行")
        }
    }

    private fun openXiaomiBattery() {
        if (!ReminderPermissionHelper.openXiaomiBatterySettings(this)) {
            viewModel.showToast("无法打开省电策略，请在系统设置中选择无限制")
        }
    }

    private fun copyToClipboard(label: String, text: String, toast: String) {
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        viewModel.showToast(toast)
    }

    private fun openExternalUrl(link: String): Boolean {
        val opened = runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(viewIntent)
            true
        }.getOrDefault(false)
        if (!opened) {
            viewModel.showToast("无法打开链接")
        }
        return opened
    }

    private fun shareInviteText(familyName: String, code: String) {
        val text = "加入「$familyName」的省心购物家庭邀请码：$code（48 小时内有效）"
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(sendIntent, "分享家庭邀请码")
        runCatching { startActivity(chooser) }
            .onFailure { viewModel.showToast("无法打开系统分享") }
    }
}

@Composable
private fun ShengxinRoot(
    viewModel: MainViewModel,
    onCopyText: (label: String, text: String, toast: String) -> Unit,
    onOpenLink: (String) -> Boolean,
    onShareInvite: (familyName: String, code: String) -> Unit,
    onOpenReminderSettings: (ReminderPermissionState) -> Unit,
    onOpenXiaomiAutoStart: () -> Unit,
    onOpenXiaomiBattery: () -> Unit,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val summaries by viewModel.itemSummaries.collectAsStateWithLifecycle()
    val addedCardIds by viewModel.addedEvidenceCardIds.collectAsStateWithLifecycle()
    val seedPack by viewModel.evidenceSeedPack.collectAsStateWithLifecycle()
    val isAddingCards by viewModel.isAddingEvidenceCards.collectAsStateWithLifecycle()
    val verifyState by viewModel.evidenceVerifyState.collectAsStateWithLifecycle()
    val pendingSyncInfo by viewModel.pendingSyncInfo.collectAsStateWithLifecycle()
    val detail by viewModel.itemDetail.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val serverUrl by viewModel.serverUrl.collectAsStateWithLifecycle()
    val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()
    val serverCheck by viewModel.serverCheck.collectAsStateWithLifecycle()
    val authForm by viewModel.authForm.collectAsStateWithLifecycle()
    val joinFamilyState by viewModel.joinFamilyState.collectAsStateWithLifecycle()
    val familyInviteState by viewModel.familyInviteState.collectAsStateWithLifecycle()
    val reminderPermissions by viewModel.reminderPermissions.collectAsStateWithLifecycle()
    val showXiaomiGuide by viewModel.showXiaomiGuide.collectAsStateWithLifecycle()

    var showListServerDialog by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (success && uri != null) {
            viewModel.handlePackagingImageUri(uri)
        }
    }

    val pickGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            viewModel.handlePackagingImageUri(uri)
        }
    }

    fun launchCameraOrFallback() {
        val launched = runCatching {
            val (uri, _) = ImageStorage.createCameraCaptureTarget(context)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
            true
        }.getOrDefault(false)
        if (!launched) {
            pendingCameraUri = null
            viewModel.showToast("相机不可用，请从相册选图")
            runCatching { pickGalleryLauncher.launch("image/*") }
        }
    }

    fun launchGalleryPicker() {
        val launched = runCatching {
            pickGalleryLauncher.launch("image/*")
            true
        }.getOrDefault(false)
        if (!launched) {
            viewModel.showToast("无法打开相册")
        }
    }

    BackHandler(enabled = uiState.screen !is AppScreen.ItemList && uiState.screen !is AppScreen.Login) {
        viewModel.handleBack()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when (val screen = uiState.screen) {
            is AppScreen.Login -> {
                val expiredAccount = session?.takeIf { it.reauthRequired }?.user?.account
                LoginScreen(
                    formState = authForm,
                    serverUrl = serverUrl,
                    serverCheck = serverCheck,
                    onSwitchMode = viewModel::switchAuthMode,
                    onSubmitLogin = viewModel::submitLogin,
                    onSubmitRegister = viewModel::submitRegister,
                    onClearError = viewModel::clearAuthError,
                    onCheckServer = viewModel::checkServerHealth,
                    onSaveServerUrl = viewModel::saveServerUrl,
                    reauthAccount = expiredAccount,
                    pendingUploadCount = pendingSyncInfo.pendingItemCount,
                    onSwitchAccount = viewModel::switchAccountFromReauth,
                )
            }

            is AppScreen.JoinFamily -> {
                val hint = session?.user?.nickname?.takeIf { it.isNotBlank() }?.let { "例：${it}家" } ?: "例：小林家"
                JoinFamilyScreen(
                    state = joinFamilyState,
                    defaultFamilyNameHint = hint,
                    onBack = viewModel::logoutFromJoinScreen,
                    onCodeChange = viewModel::onInviteCodeChange,
                    onJoin = viewModel::submitJoinFamily,
                    onCreateFamily = viewModel::submitCreateFamily,
                    onClearCreateError = viewModel::clearCreateFamilyError,
                )
            }

            is AppScreen.FamilyInvite -> {
                val currentSession = session
                val family = currentSession?.family
                if (family != null) {
                    FamilyInviteScreen(
                        family = family,
                        currentUserId = currentSession.user.id,
                        invite = currentSession.cachedInvite,
                        uiState = familyInviteState,
                        fromCreation = screen.fromCreation,
                        onBack = { viewModel.handleBack() },
                        onEnsureInviteLoaded = viewModel::ensureInviteLoaded,
                        onRegenerateInvite = { viewModel.regenerateInvite(silentToast = false) },
                        onCopyCode = { code -> onCopyText("家庭邀请码", code, "已复制邀请码") },
                        onShareCode = onShareInvite,
                        onProceedToList = {
                            if (screen.fromCreation) {
                                viewModel.proceedAfterFamilyCreation()
                            } else {
                                viewModel.handleBack()
                            }
                        },
                    )
                }
            }

            is AppScreen.EvidenceCards -> {
                EvidenceCardsScreen(
                    seedPack = seedPack,
                    addedCardIds = addedCardIds,
                    fromOnboarding = screen.fromOnboarding,
                    isSubmitting = isAddingCards,
                    onBack = { viewModel.handleBack() },
                    onSkip = { viewModel.openList() },
                    onAddSelected = viewModel::addSelectedEvidenceCards,
                    onTakePackaging = viewModel::openPackagingVerifyForEvidenceCard,
                )
            }

            is AppScreen.ItemList -> {
                ItemListScreen(
                    summaries = summaries,
                    onAddItem = { viewModel.openNewItem(forPendingShare = false) },
                    onSelectItem = { itemId -> viewModel.openItemDetail(itemId) },
                    syncStatus = syncStatus,
                    pendingSyncInfo = pendingSyncInfo,
                    isAuthenticatedFamily = session?.let { it.hasValidToken && it.family != null } == true,
                    reminderPermissionState = reminderPermissions,
                    isXiaomiDevice = viewModel.isXiaomiPlatform,
                    onRetrySync = viewModel::triggerManualSync,
                    onOpenEvidenceCards = { viewModel.openEvidenceCards(fromOnboarding = false) },
                    onOpenNewProductVerify = viewModel::openNewProductVerify,
                    onOpenFamilyInvite = viewModel::openFamilyInvite,
                    onOpenServerConfig = {
                        viewModel.checkServerHealth(null)
                        showListServerDialog = true
                    },
                    onOpenReminderSettings = { onOpenReminderSettings(reminderPermissions) },
                    onOpenXiaomiGuide = viewModel::openXiaomiGuide,
                    onLogout = viewModel::logoutFromFamily,
                )
            }

            is AppScreen.ItemForm -> {
                val repo = (androidx.compose.ui.platform.LocalContext.current.applicationContext as ShengxinApp).repository
                var existingItem by remember(screen.editingItemId) { mutableStateOf<Item?>(null) }
                var loaded by remember(screen.editingItemId) { mutableStateOf(screen.editingItemId == null) }
                LaunchedEffect(screen.editingItemId) {
                    if (screen.editingItemId != null) {
                        existingItem = repo.getItem(screen.editingItemId)
                        loaded = true
                    }
                }
                if (loaded) {
                    ItemFormScreen(
                        existingItem = existingItem,
                        forPendingShare = screen.forPendingShare,
                        asPurchase = screen.asPurchase,
                        onBack = { viewModel.handleBack() },
                        onSave = { name, category, unit, basis, good, usual ->
                            viewModel.saveItemForm(
                                editingItemId = screen.editingItemId,
                                forPendingShare = screen.forPendingShare,
                                name = name,
                                category = category,
                                purchaseUnit = unit,
                                basis = basis,
                                manualGood = good,
                                manualUsual = usual,
                            )
                        },
                    )
                }
            }

            is AppScreen.SharePick -> {
                val pending = uiState.pendingShare
                if (pending != null) {
                    ShareTargetScreen(
                        pending = pending,
                        summaries = summaries,
                        onBack = { viewModel.openList() },
                        onSelectItem = { itemId -> viewModel.selectShareTargetItem(itemId) },
                        onCreateNewItem = {
                            viewModel.openNewItem(
                                forPendingShare = true,
                                asPurchase = pending.isPurchaseMode,
                            )
                        },
                        onTogglePurchaseMode = viewModel::setSharePurchaseMode,
                    )
                }
            }

            is AppScreen.ItemDetail -> {
                val currentDetail = detail
                if (currentDetail != null &&
                    currentDetail.item.id == screen.itemId &&
                    currentDetail.useAlternate == screen.useAlternate
                ) {
                    ItemDetailScreen(
                        detail = currentDetail,
                        focusToken = screen.focusToken,
                        onBack = { viewModel.openList() },
                        onSwitchSlot = { alt -> viewModel.switchProductSlot(alt) },
                        onPromoteAlternateToPreferred = {
                            viewModel.promoteAlternateToPreferred(currentDetail.item.id)
                        },
                        onOpenPurchaseLog = {
                            viewModel.openPurchaseLog(currentDetail.item.id, currentDetail.useAlternate)
                        },
                        onOpenEvidenceVerify = {
                            viewModel.openEvidenceVerify(currentDetail.item.id, currentDetail.useAlternate)
                        },
                        onScheduleDebugReminder = if (BuildConfig.DEBUG) {
                            { viewModel.scheduleDebugReminder(currentDetail.item.id, minutes = 2) }
                        } else null,
                        onEditItem = { viewModel.openEditItem(currentDetail.item.id) },
                        onDeleteItem = { viewModel.deleteItem(currentDetail.item.id) },
                        onCopyLink = { link -> onCopyText("商品链接", link, "已复制") },
                        onOpenLink = { link -> onOpenLink(link) },
                        onSaveQuoteDraft = { fen, suspicious, spec, suspiciousSpecs, store, link, shotPath ->
                            viewModel.saveQuoteDraft(
                                itemId = currentDetail.item.id,
                                useAlternate = currentDetail.useAlternate,
                                priceFen = fen,
                                priceSuspicious = suspicious,
                                spec = spec,
                                suspiciousSpecFields = suspiciousSpecs,
                                store = store,
                                link = link,
                                screenshotPath = shotPath,
                            )
                        },
                        onConfirmDraft = { fen, spec, store, link, shotPath ->
                            viewModel.confirmDraft(
                                itemId = currentDetail.item.id,
                                useAlternate = currentDetail.useAlternate,
                                priceFen = fen,
                                spec = spec,
                                store = store,
                                link = link,
                                screenshotPath = shotPath,
                            )
                        },
                        onDiscardDraft = {
                            viewModel.discardDraft(currentDetail.item.id, currentDetail.useAlternate)
                        },
                    )
                }
            }

            is AppScreen.EvidenceVerify -> {
                val activeDetail = if (screen.itemId != null) {
                    detail?.takeIf {
                        it.item.id == screen.itemId && it.useAlternate == screen.useAlternate
                    }
                } else null
                if (screen.itemId == null || activeDetail != null) {
                    EvidenceVerifyScreen(
                        detail = activeDetail,
                        uiState = verifyState,
                        isAuthenticatedFamily = session?.let { it.hasValidToken && it.family != null } == true,
                        onBack = { viewModel.handleBack() },
                        onDraftNameChange = viewModel::updateVerifyDraftName,
                        onDraftCategoryChange = viewModel::updateVerifyDraftCategory,
                        onTakePackagingPhoto = ::launchCameraOrFallback,
                        onPickPackagingPhoto = ::launchGalleryPicker,
                        onCheckOfficial = { entry, officialUrl, copyText ->
                            if (!copyText.isNullOrBlank()) {
                                val label = if (!entry.number.isNullOrBlank()) entry.type else "商品名"
                                val toast = if (!entry.number.isNullOrBlank()) "已复制编号，正在打开官方页" else "已复制商品名，正在打开官方页"
                                onCopyText(label, copyText, toast)
                            }
                            if (onOpenLink(officialUrl)) {
                                viewModel.recordOfficialPageOpened(entry.type, officialUrl)
                            }
                        },
                        onOpenSourceLink = { url -> onOpenLink(url) },
                        onMarkVerified = viewModel::markEvidenceVerified,
                        onMarkMismatch = viewModel::markEvidenceMismatch,
                        onEditNumber = viewModel::updateEvidenceNumber,
                        onTriggerAiLookup = viewModel::triggerAiEvidenceLookup,
                        onSaveNewProduct = viewModel::saveNewProductFromVerify,
                        onConsumePackagingPrompt = viewModel::consumePackagingPrompt,
                    )
                }
            }

            is AppScreen.PurchaseLog -> {
                val currentDetail = detail
                if (currentDetail != null && currentDetail.item.id == screen.itemId) {
                    val actorName = session?.user?.nickname?.takeIf { it.isNotBlank() } ?: LOCAL_NICKNAME
                    PurchaseLogScreen(
                        detail = currentDetail,
                        initialUseAlternate = screen.initialUseAlternate,
                        prefill = screen.prefill,
                        actorNickname = actorName,
                        onBack = { viewModel.handleBack() },
                        onSavePurchase = { alt, fen, qty, date, store, spec, onSaved ->
                            viewModel.savePurchase(
                                itemId = currentDetail.item.id,
                                useAlternate = alt,
                                priceFen = fen,
                                quantity = qty,
                                date = date,
                                store = store,
                                spec = spec,
                                onSaved = onSaved,
                            )
                        },
                        onDeletePurchase = viewModel::deletePurchase,
                        onUpdateManualRestock = { date ->
                            viewModel.updateManualRestock(currentDetail.item.id, date)
                        },
                    )
                }
            }

            is AppScreen.QaPreview -> {
                when (screen.route) {
                    QaScreenRoute.U1_LIST -> {
                        val qaSummaries = remember { QaFixtures.listSummaries() }
                        ItemListScreen(
                            summaries = qaSummaries,
                            onAddItem = {},
                            onSelectItem = {},
                        )
                    }
                    QaScreenRoute.U3_DETAIL -> {
                        val qaDetail = remember { QaFixtures.detailOk() }
                        ItemDetailScreen(
                            detail = qaDetail,
                            focusToken = 0,
                            isQaMode = true,
                            onBack = { viewModel.openList() },
                            onSwitchSlot = {},
                            onEditItem = {},
                            onDeleteItem = {},
                            onCopyLink = { link -> onCopyText("商品链接", link, "已复制") },
                            onOpenLink = { link -> onOpenLink(link) },
                            onSaveQuoteDraft = { _, _, _, _, _, _, _ -> },
                            onConfirmDraft = { _, _, _, _, _ -> },
                            onDiscardDraft = {},
                        )
                    }
                    QaScreenRoute.U3_MANUAL -> {
                        val qaDetail = remember { QaFixtures.detailManual() }
                        ItemDetailScreen(
                            detail = qaDetail,
                            focusToken = 1,
                            isQaMode = true,
                            onBack = { viewModel.openList() },
                            onSwitchSlot = {},
                            onEditItem = {},
                            onDeleteItem = {},
                            onCopyLink = { link -> onCopyText("商品链接", link, "已复制") },
                            onOpenLink = { link -> onOpenLink(link) },
                            onSaveQuoteDraft = { _, _, _, _, _, _, _ -> },
                            onConfirmDraft = { _, _, _, _, _ -> },
                            onDiscardDraft = {},
                        )
                    }
                }
            }
        }

        if (showListServerDialog) {
            ServerConfigDialog(
                currentUrl = serverUrl,
                checkState = serverCheck,
                onDismiss = { showListServerDialog = false },
                onTest = { url -> viewModel.checkServerHealth(url) },
                onSave = { url ->
                    viewModel.saveServerUrl(url)
                    showListServerDialog = false
                },
            )
        }

        if (showXiaomiGuide) {
            XiaomiReminderGuideDialog(
                onOpenAutoStart = onOpenXiaomiAutoStart,
                onOpenBatterySettings = onOpenXiaomiBattery,
                onDismiss = viewModel::dismissXiaomiGuide,
            )
        }

        PaperToast(
            message = uiState.toastMessage,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 86.dp),
        )
    }
}
