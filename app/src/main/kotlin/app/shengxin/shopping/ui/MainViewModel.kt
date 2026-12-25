package app.shengxin.shopping.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.OcrLine
import app.shengxin.core.ParsedQuote
import app.shengxin.core.Spec
import app.shengxin.core.SpecField
import app.shengxin.core.UnitPriceResult
import app.shengxin.core.parseScreenshot
import app.shengxin.core.unitPrice
import app.shengxin.shopping.ShengxinApp
import app.shengxin.shopping.data.ImageStorage
import app.shengxin.shopping.data.ItemDetailData
import app.shengxin.shopping.data.ItemSummary
import app.shengxin.shopping.data.ShengxinRepository
import app.shengxin.shopping.data.extractSuspiciousSpecFields
import app.shengxin.shopping.data.isAutoConfirmable
import app.shengxin.shopping.share.OcrEngine
import app.shengxin.shopping.share.QaScreenRoute
import app.shengxin.shopping.share.ShareIntentParser
import app.shengxin.shopping.share.SharePayload
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

sealed interface AppScreen {
    data object ItemList : AppScreen
    data class ItemForm(
        val editingItemId: String? = null,
        val forPendingShare: Boolean = false,
    ) : AppScreen

    data object SharePick : AppScreen
    data class ItemDetail(
        val itemId: String,
        val useAlternate: Boolean = false,
        val focusToken: Int = 0,
    ) : AppScreen

    data class QaPreview(val route: QaScreenRoute) : AppScreen
}

data class PendingShareState(
    val isRecognizing: Boolean = false,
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
) : AndroidViewModel(application) {
    constructor(application: Application) : this(
        application = application,
        repository = (application as ShengxinApp).repository,
        ocrEngine = OcrEngine(application),
    )

    private val _uiState = MutableStateFlow(AppUiState())
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    val itemSummaries: StateFlow<List<ItemSummary>> = repository.observeItemSummaries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val detailRequest = MutableStateFlow<Pair<String, Boolean>?>(null)

    val itemDetail: StateFlow<ItemDetailData?> = detailRequest
        .flatMapLatest { req ->
            if (req == null) flowOf(null)
            else repository.observeItemDetail(req.first, req.second)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var focusCounter = 0
    private val draftMutex = Mutex()
    private val draftSeqCounter = AtomicLong(0L)
    private val latestDraftSeq = ConcurrentHashMap<Pair<String, Boolean>, Long>()

    private fun nextDraftSeq(itemId: String, useAlternate: Boolean): Long {
        val seq = draftSeqCounter.incrementAndGet()
        latestDraftSeq[itemId to useAlternate] = seq
        return seq
    }

    fun openList() {
        detailRequest.value = null
        _uiState.update { it.copy(screen = AppScreen.ItemList, pendingShare = null) }
    }

    fun openNewItem(forPendingShare: Boolean = false) {
        _uiState.update { it.copy(screen = AppScreen.ItemForm(editingItemId = null, forPendingShare = forPendingShare)) }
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

    fun openQaRoute(route: QaScreenRoute) {
        detailRequest.value = null
        _uiState.update { it.copy(screen = AppScreen.QaPreview(route), pendingShare = null) }
    }

    fun handleShare(payload: SharePayload) {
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
            is AppScreen.ItemList -> false
            is AppScreen.QaPreview -> {
                openList()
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
}
