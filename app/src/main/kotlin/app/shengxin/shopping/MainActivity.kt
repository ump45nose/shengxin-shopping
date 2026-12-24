package app.shengxin.shopping

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shengxin.core.Item
import app.shengxin.shopping.share.QaScreenRoute
import app.shengxin.shopping.share.ShareIntentParser
import app.shengxin.shopping.ui.AppScreen
import app.shengxin.shopping.ui.MainViewModel
import app.shengxin.shopping.ui.QaFixtures
import app.shengxin.shopping.ui.components.PaperToast
import app.shengxin.shopping.ui.screens.ItemDetailScreen
import app.shengxin.shopping.ui.screens.ItemFormScreen
import app.shengxin.shopping.ui.screens.ItemListScreen
import app.shengxin.shopping.ui.screens.ShareTargetScreen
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
            PaperTheme {
                ShengxinRoot(
                    viewModel = viewModel,
                    onCopyLink = ::copyToClipboard,
                    onOpenLink = ::openExternalUrl,
                )
            }
        }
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
        ShareIntentParser.parseShare(intent)?.let { payload ->
            viewModel.handleShare(payload)
        }
    }

    private fun copyToClipboard(link: String) {
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("商品链接", link))
        viewModel.showToast("已复制")
    }

    private fun openExternalUrl(link: String) {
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
    }
}

@Composable
private fun ShengxinRoot(
    viewModel: MainViewModel,
    onCopyLink: (String) -> Unit,
    onOpenLink: (String) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val summaries by viewModel.itemSummaries.collectAsStateWithLifecycle()
    val detail by viewModel.itemDetail.collectAsStateWithLifecycle()

    BackHandler(enabled = uiState.screen !is AppScreen.ItemList) {
        viewModel.handleBack()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when (val screen = uiState.screen) {
            is AppScreen.ItemList -> {
                ItemListScreen(
                    summaries = summaries,
                    onAddItem = { viewModel.openNewItem(forPendingShare = false) },
                    onSelectItem = { itemId -> viewModel.openItemDetail(itemId) },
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
                        onCreateNewItem = { viewModel.openNewItem(forPendingShare = true) },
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
                        onEditItem = { viewModel.openEditItem(currentDetail.item.id) },
                        onDeleteItem = { viewModel.deleteItem(currentDetail.item.id) },
                        onCopyLink = onCopyLink,
                        onOpenLink = onOpenLink,
                        onUpdateDraft = { fen, suspicious, spec, suspiciousSpecs ->
                            viewModel.updateDraft(
                                itemId = currentDetail.item.id,
                                priceFen = fen,
                                priceSuspicious = suspicious,
                                spec = spec,
                                suspiciousSpecFields = suspiciousSpecs,
                            )
                        },
                        onConfirmDraft = { fen, spec, store, link ->
                            viewModel.confirmDraft(
                                itemId = currentDetail.item.id,
                                priceFen = fen,
                                spec = spec,
                                store = store,
                                link = link,
                            )
                        },
                        onDiscardDraft = { viewModel.discardDraft(currentDetail.item.id) },
                        onSaveQuoteEdit = { quoteId, fen, spec, store, link, shotPath ->
                            viewModel.saveQuoteEdit(
                                itemId = currentDetail.item.id,
                                useAlternate = currentDetail.useAlternate,
                                existingQuoteId = quoteId,
                                priceFen = fen,
                                spec = spec,
                                store = store,
                                link = link,
                                screenshotPath = shotPath,
                            )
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
                            onCopyLink = onCopyLink,
                            onOpenLink = onOpenLink,
                            onUpdateDraft = { _, _, _, _ -> },
                            onConfirmDraft = { _, _, _, _ -> },
                            onDiscardDraft = {},
                            onSaveQuoteEdit = { _, _, _, _, _, _ -> },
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
                            onCopyLink = onCopyLink,
                            onOpenLink = onOpenLink,
                            onUpdateDraft = { _, _, _, _ -> },
                            onConfirmDraft = { _, _, _, _ -> },
                            onDiscardDraft = {},
                            onSaveQuoteEdit = { _, _, _, _, _, _ -> },
                        )
                    }
                }
            }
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
