package app.shengxin.shopping.ui.screens

import android.content.ClipboardManager
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.shengxin.core.Category
import app.shengxin.core.Evidence
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.evidenceTypesFor
import app.shengxin.core.officialQueryUrl
import app.shengxin.shopping.data.ItemDetailData
import app.shengxin.shopping.data.LocalEvidenceOpen
import app.shengxin.shopping.data.computeEvidenceSummary
import app.shengxin.shopping.ui.components.PaperAlertBanner
import app.shengxin.shopping.ui.components.PaperButton
import app.shengxin.shopping.ui.components.PaperIconButton
import app.shengxin.shopping.ui.components.PaperLabeledInput
import app.shengxin.shopping.ui.components.ProductThumbnail
import app.shengxin.shopping.ui.components.rememberLocalImageBitmap
import app.shengxin.shopping.ui.extractUrlHost
import app.shengxin.shopping.ui.formatCardSpecSummary
import app.shengxin.shopping.ui.formatEvidenceAdditionalNotes
import app.shengxin.shopping.ui.formatEvidenceStatusLabel
import app.shengxin.shopping.ui.formatTimeHm
import app.shengxin.shopping.ui.formatVerifiedEvidenceBadge
import app.shengxin.shopping.ui.isPresetUnknownEvidence
import app.shengxin.shopping.ui.label
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIcon
import app.shengxin.shopping.ui.theme.PcIconName

data class EvidenceVerifyUiState(
    val isNewProductMode: Boolean = false,
    val draftName: String = "",
    val draftCategory: Category = Category.TISSUE,
    val draftPackagingPaths: List<String> = emptyList(),
    val draftThumbnailPath: String? = null,
    val draftEvidence: List<Evidence> = emptyList(),
    val draftLocalOpens: Map<String, LocalEvidenceOpen> = emptyMap(),
    val isRecognizingPackaging: Boolean = false,
    val ocrError: String? = null,
    val aiLoadingTypes: Set<String> = emptySet(),
    val aiError: String? = null,
    val aiRemainingToday: Int? = null,
    val nameError: String? = null,
    val isSavingNewItem: Boolean = false,
    val packagingPromptToken: Int = 0,
) {
    val isAiLoading: Boolean get() = aiLoadingTypes.isNotEmpty()
    val isBusy: Boolean get() = isRecognizingPackaging || isAiLoading || isSavingNewItem
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EvidenceVerifyScreen(
    detail: ItemDetailData?,
    uiState: EvidenceVerifyUiState,
    isAuthenticatedFamily: Boolean,
    onBack: () -> Unit,
    onDraftNameChange: (String) -> Unit,
    onDraftCategoryChange: (Category) -> Unit,
    onTakePackagingPhoto: () -> Unit,
    onPickPackagingPhoto: () -> Unit,
    onCheckOfficial: (entry: Evidence, officialUrl: String, copyText: String?) -> Unit,
    onOpenSourceLink: (String) -> Unit,
    onMarkVerified: (type: String, excerpt: String) -> Unit,
    onMarkMismatch: (type: String) -> Unit,
    onEditNumber: (type: String, number: String?) -> Unit,
    onTriggerAiLookup: () -> Unit,
    onSaveNewProduct: () -> Unit,
    onConsumePackagingPrompt: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val isNewMode = uiState.isNewProductMode || detail == null
    val category = if (isNewMode) uiState.draftCategory else detail!!.item.category
    val productTitle = if (isNewMode) {
        uiState.draftName.trim().ifEmpty { "新商品" }
    } else {
        val active = detail!!.activeProduct
        if (active != null && active.brand.isNotBlank() && !active.name.startsWith(active.brand)) {
            "${active.brand} ${active.name}"
        } else {
            active?.name?.takeIf { it.isNotBlank() } ?: detail.item.name
        }
    }
    val productSubline = if (isNewMode) {
        category.label()
    } else {
        val spec = detail!!.activeProduct?.spec ?: detail.latestQuote?.spec
        if (spec != null) formatCardSpecSummary(spec, category) else category.label()
    }
    val mainImagePath = if (isNewMode) {
        uiState.draftThumbnailPath
    } else {
        detail!!.activeProduct?.image ?: detail.preferredProduct?.image
    }
    val brandIcon = if (isNewMode) {
        null
    } else {
        detail!!.activeProduct?.brandIcon ?: detail.preferredProduct?.brandIcon
    }
    val packagingPaths = if (isNewMode) uiState.draftPackagingPaths else detail!!.packagingPaths

    val rawEvidence = if (isNewMode) uiState.draftEvidence else detail!!.evidence
    val checklist = remember(category, rawEvidence) {
        buildOrderedChecklist(category, rawEvidence)
    }
    val evidenceSummary = remember(category, checklist) {
        computeEvidenceSummary(category, checklist)
    }
    val hasUnknownTypes = remember(checklist) {
        checklist.any { it.status == EvidenceStatus.UNKNOWN }
    }

    var menuExpanded by remember { mutableStateOf(false) }
    var showPhotoSourceDialog by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<Evidence?>(null) }
    var confirmingVerified by remember { mutableStateOf<Pair<Evidence, LocalEvidenceOpen>?>(null) }
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    LaunchedEffect(uiState.packagingPromptToken) {
        if (uiState.packagingPromptToken > 0) {
            showPhotoSourceDialog = true
            onConsumePackagingPrompt()
        }
    }
    val localOpens = if (isNewMode) uiState.draftLocalOpens else detail!!.localEvidenceOpens
    val density = LocalDensity.current
    val bottomClearance = if (bottomBarHeightPx > 0) {
        with(density) { bottomBarHeightPx.toDp() } + 18.dp
    } else {
        104.dp
    }

    val bannerMessage = uiState.aiError ?: uiState.ocrError
    val isErrorState = bannerMessage != null && !uiState.isAiLoading && !uiState.isRecognizingPackaging

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PaperTokens.Background)
            .statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PaperIconButton(
                    icon = PcIconName.CHEVRON_LEFT,
                    contentDescription = "返回",
                    onClick = onBack,
                )
                Spacer(Modifier.weight(1f))
                if (isNewMode && isErrorState && uiState.draftName.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                            .clickable(enabled = !uiState.isBusy, role = Role.Button, onClick = onSaveNewProduct)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "加入清单",
                            fontFamily = PaperTokens.UiFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp,
                            color = PaperTokens.Primary,
                        )
                    }
                }
                Box {
                    PaperIconButton(
                        icon = PcIconName.MORE,
                        contentDescription = "更多",
                        onClick = { menuExpanded = true },
                    )
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        modifier = Modifier.background(PaperTokens.Popover),
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "拍包装照片",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Foreground,
                                )
                            },
                            leadingIcon = {
                                PcIcon(name = PcIconName.IMAGE, size = 16.dp, tint = PaperTokens.Foreground)
                            },
                            onClick = {
                                menuExpanded = false
                                onTakePackagingPhoto()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "从相册选包装",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Foreground,
                                )
                            },
                            leadingIcon = {
                                PcIcon(name = PcIconName.STACK, size = 16.dp, tint = PaperTokens.Foreground)
                            },
                            onClick = {
                                menuExpanded = false
                                onPickPackagingPhoto()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "AI 补查未知项",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 14.sp,
                                    color = if (hasUnknownTypes) PaperTokens.Foreground else PaperTokens.Faint,
                                )
                            },
                            enabled = hasUnknownTypes && !uiState.isBusy,
                            leadingIcon = {
                                PcIcon(
                                    name = PcIconName.SPARK,
                                    size = 16.dp,
                                    tint = if (hasUnknownTypes) PaperTokens.Foreground else PaperTokens.Faint,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onTriggerAiLookup()
                            },
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                // 商品头（对齐 U5-verify / U5-loading / U5-error）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (isNewMode && mainImagePath == null) {
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(PaperTokens.RadiusLg))
                                .background(PaperTokens.Muted)
                                .clickable(enabled = !uiState.isBusy) { showPhotoSourceDialog = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            PcIcon(name = PcIconName.IMAGE, size = 24.dp, tint = PaperTokens.MutedForeground)
                        }
                    } else {
                        ProductThumbnail(
                            imagePath = mainImagePath,
                            brandIcon = brandIcon,
                            category = category,
                            size = 58.dp,
                            cornerRadius = PaperTokens.RadiusLg,
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = productTitle,
                            fontFamily = PaperTokens.DisplayFont,
                            fontWeight = FontWeight.Normal,
                            fontSize = 26.sp,
                            lineHeight = 32.sp,
                            color = if (isNewMode && uiState.draftName.isBlank()) PaperTokens.Faint else PaperTokens.Foreground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!isNewMode || uiState.draftName.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = productSubline,
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 13.sp,
                                    color = PaperTokens.MutedForeground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!uiState.isAiLoading) {
                                    VerifySummaryBadge(summary = evidenceSummary)
                                }
                            }
                        }
                    }
                }

                // 包装照缩略图区（背面 + 「+」，对齐 U5-verify / U5-loading / U5-error）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (packagingPaths.isEmpty()) {
                        PackagingPlaceholderTile(
                            label = if (uiState.isRecognizingPackaging) "识别中" else "背面",
                            isError = uiState.ocrError != null,
                            enabled = !uiState.isBusy,
                            onClick = { showPhotoSourceDialog = true },
                        )
                    } else {
                        packagingPaths.forEachIndexed { index, path ->
                            PackagingPhotoTile(
                                path = path,
                                isError = uiState.ocrError != null && index == packagingPaths.lastIndex,
                                onClick = { if (!uiState.isBusy) showPhotoSourceDialog = true },
                            )
                        }
                    }

                    if (!uiState.isAiLoading) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                                .background(PaperTokens.Card)
                                .border(1.dp, PaperTokens.Border, RoundedCornerShape(PaperTokens.RadiusMd))
                                .clickable(enabled = !uiState.isBusy, role = Role.Button) {
                                    showPhotoSourceDialog = true
                                }
                                .semantics { contentDescription = "添加包装照" },
                            contentAlignment = Alignment.Center,
                        ) {
                            PcIcon(name = PcIconName.PLUS, size = 18.dp, tint = PaperTokens.Foreground)
                        }
                    }
                }

                // 识别失败 / AI 补查出错提示条（对齐 U5-error.png）
                if (bannerMessage != null && !uiState.isAiLoading) {
                    val canRetryAi = uiState.aiError != null && !uiState.aiError.contains("暂未配置")
                    PaperAlertBanner(
                        message = bannerMessage,
                        actionLabel = if (canRetryAi) "重试" else null,
                        onAction = if (canRetryAi) onTriggerAiLookup else null,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }

                // 「拍包装新建」模式下的商品名与品类输入（对齐 U5-error.png）
                if (isNewMode) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PaperLabeledInput(
                            label = "商品名",
                            value = uiState.draftName,
                            onValueChange = onDraftNameChange,
                            placeholder = "品牌 + 品名 + 规格",
                            isError = uiState.nameError != null || uiState.ocrError != null,
                            errorText = uiState.nameError,
                            forceFocusedVisual = uiState.ocrError != null && uiState.draftName.isBlank(),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Category.entries.forEach { cat ->
                                val selected = cat == uiState.draftCategory
                                val chipShape = RoundedCornerShape(PaperTokens.RadiusMd)
                                Box(
                                    modifier = Modifier
                                        .height(30.dp)
                                        .clip(chipShape)
                                        .background(if (selected) PaperTokens.Brand.copy(alpha = 0.14f) else PaperTokens.Secondary)
                                        .border(
                                            width = 1.dp,
                                            color = if (selected) PaperTokens.Primary else Color.Transparent,
                                            shape = chipShape,
                                        )
                                        .clickable(enabled = !uiState.isBusy) { onDraftCategoryChange(cat) }
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = cat.label(),
                                        fontFamily = PaperTokens.UiFont,
                                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                        fontSize = 12.sp,
                                        color = if (selected) PaperTokens.Primary else PaperTokens.SubtleForeground,
                                    )
                                }
                            }
                        }
                    }
                }

                // 「证据」标题与列表（对齐 U5-verify / U5-loading / U5-error）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PcIcon(name = PcIconName.CHECK, size = 20.dp, tint = PaperTokens.Foreground)
                            Text(
                                text = "证据",
                                fontFamily = PaperTokens.DisplayFont,
                                fontWeight = FontWeight.Normal,
                                fontSize = 20.sp,
                                lineHeight = 24.sp,
                                color = PaperTokens.Foreground,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (uiState.aiRemainingToday != null) {
                            Text(
                                text = "今日 AI 剩余 ${uiState.aiRemainingToday} 次",
                                fontFamily = PaperTokens.UiFont,
                                fontSize = 12.sp,
                                color = PaperTokens.MutedForeground,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                    }

                    checklist.forEachIndexed { idx, entry ->
                        val isLoadingThis = entry.type in uiState.aiLoadingTypes
                        val localOpen = localOpens[entry.type]
                        EvidenceChecklistRow(
                            entry = entry,
                            localOpen = localOpen,
                            isAiLoading = isLoadingThis,
                            isBusy = uiState.isBusy,
                            isLast = idx == checklist.lastIndex,
                            onEditNumber = { editingEntry = entry },
                            onTakePackaging = { showPhotoSourceDialog = true },
                            onCheckOfficial = {
                                val url = officialQueryUrl(entry.type, entry.number)
                                    ?: entry.sourceLink
                                if (url != null) {
                                    val copyText = entry.number?.takeIf { it.isNotBlank() }
                                        ?: productTitle.takeUnless { it == "新商品" }
                                    onCheckOfficial(entry, url, copyText)
                                }
                            },
                            onOpenSourceLink = onOpenSourceLink,
                            onRequestMarkVerified = { open ->
                                confirmingVerified = entry to open
                            },
                            onMarkMismatch = { onMarkMismatch(entry.type) },
                        )
                    }

                    // 加载中底部提示（对齐 U5-loading.png）
                    if (uiState.isAiLoading || uiState.isRecognizingPackaging) {
                        Row(
                            modifier = Modifier.padding(top = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PcIcon(
                                name = if (uiState.isAiLoading) PcIconName.SPARK else PcIconName.IMAGE,
                                size = 14.dp,
                                tint = PaperTokens.MutedForeground,
                            )
                            Text(
                                text = if (uiState.isAiLoading) "AI 补查 · 约 12 秒" else "正在识别包装上的标准编号…",
                                fontFamily = PaperTokens.UiFont,
                                fontSize = 13.sp,
                                color = PaperTokens.MutedForeground,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                }

                Spacer(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .height(bottomClearance),
                )
            }
        }

        // 底部悬浮玻璃操作条（对齐 U5-verify / U5-loading / U5-error）
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .onSizeChanged { bottomBarHeightPx = it.height }
                .padding(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 10.dp,
                        shape = RoundedCornerShape(PaperTokens.RadiusXl),
                        ambientColor = Color(0x18141413),
                        spotColor = Color(0x18141413),
                    )
                    .clip(RoundedCornerShape(PaperTokens.RadiusXl))
                    .background(PaperTokens.Glass)
                    .border(1.dp, PaperTokens.GlassEdge, RoundedCornerShape(PaperTokens.RadiusXl))
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    isErrorState -> {
                        PaperButton(
                            onClick = onTriggerAiLookup,
                            primary = false,
                            enabled = hasUnknownTypes && !uiState.isBusy && isAuthenticatedFamily,
                            height = 48.dp,
                            horizontalPadding = 16.dp,
                        ) {
                            PcIcon(name = PcIconName.SPARK, size = 16.dp, tint = PaperTokens.Foreground)
                            Text(
                                text = "AI 补查",
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = PaperTokens.Foreground,
                            )
                        }
                        PaperButton(
                            onClick = { showPhotoSourceDialog = true },
                            primary = true,
                            enabled = !uiState.isBusy,
                            height = 48.dp,
                            modifier = Modifier.weight(1f),
                        ) {
                            PcIcon(name = PcIconName.IMAGE, size = 16.dp, tint = PaperTokens.PrimaryForeground)
                            Text(
                                text = "重拍",
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                                color = PaperTokens.PrimaryForeground,
                            )
                        }
                    }

                    isNewMode -> {
                        PaperButton(
                            onClick = onTriggerAiLookup,
                            primary = false,
                            enabled = hasUnknownTypes && !uiState.isBusy && isAuthenticatedFamily,
                            height = 48.dp,
                            horizontalPadding = 14.dp,
                        ) {
                            PcIcon(name = PcIconName.SPARK, size = 15.dp, tint = PaperTokens.Foreground)
                            Text(
                                text = "AI 补查",
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = PaperTokens.Foreground,
                            )
                        }
                        PaperButton(
                            onClick = onSaveNewProduct,
                            primary = true,
                            enabled = !uiState.isBusy && uiState.draftName.isNotBlank(),
                            height = 48.dp,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = if (uiState.isSavingNewItem) "加入中…" else "加入清单",
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                                color = PaperTokens.PrimaryForeground,
                            )
                        }
                    }

                    else -> {
                        PaperButton(
                            onClick = onTriggerAiLookup,
                            primary = false,
                            enabled = hasUnknownTypes && !uiState.isBusy && isAuthenticatedFamily,
                            height = 48.dp,
                            horizontalPadding = 16.dp,
                        ) {
                            PcIcon(name = PcIconName.SPARK, size = 16.dp, tint = PaperTokens.Foreground)
                            Text(
                                text = if (uiState.isAiLoading) "补查中…" else "AI 补查",
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = PaperTokens.Foreground,
                            )
                        }
                        PaperButton(
                            onClick = { showPhotoSourceDialog = true },
                            primary = true,
                            enabled = !uiState.isBusy,
                            height = 48.dp,
                            modifier = Modifier.weight(1f),
                        ) {
                            PcIcon(name = PcIconName.IMAGE, size = 16.dp, tint = PaperTokens.PrimaryForeground)
                            Text(
                                text = if (uiState.isRecognizingPackaging) "识别中…" else "拍包装",
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                                color = PaperTokens.PrimaryForeground,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPhotoSourceDialog) {
        PackagingPhotoSourceDialog(
            onDismiss = { showPhotoSourceDialog = false },
            onTakePhoto = {
                showPhotoSourceDialog = false
                onTakePackagingPhoto()
            },
            onPickGallery = {
                showPhotoSourceDialog = false
                onPickPackagingPhoto()
            },
        )
    }

    editingEntry?.let { entry ->
        EditEvidenceNumberDialog(
            type = entry.type,
            initialNumber = entry.number.orEmpty(),
            wasVerified = entry.status == EvidenceStatus.VERIFIED,
            onDismiss = { editingEntry = null },
            onSave = { updated ->
                editingEntry = null
                onEditNumber(entry.type, updated)
            },
        )
    }

    confirmingVerified?.let { (entry, localOpen) ->
        ConfirmEvidenceVerifiedDialog(
            entry = entry,
            openedUrl = localOpen.openedUrl,
            onDismiss = { confirmingVerified = null },
            onConfirm = { excerpt ->
                confirmingVerified = null
                onMarkVerified(entry.type, excerpt)
            },
        )
    }
}

private fun buildOrderedChecklist(category: Category, existing: List<Evidence>): List<Evidence> {
    val byType = existing.filterNot { it.deleted }.associateBy { it.type }
    val ordered = evidenceTypesFor(category).map { type ->
        byType[type] ?: Evidence(
            id = "placeholder_$type",
            updatedBy = "我",
            productId = "",
            type = type,
            status = EvidenceStatus.UNKNOWN,
            source = EvidenceSource.PACKAGING,
        )
    }
    val extraTypes = existing.filterNot { it.deleted || it.type in evidenceTypesFor(category) }
    return ordered + extraTypes
}

@Composable
private fun VerifySummaryBadge(summary: EvidenceSummary) {
    val (icon, tint) = when (summary) {
        EvidenceSummary.VERIFIED -> PcIconName.OK to PaperTokens.Success
        EvidenceSummary.PARTIAL, EvidenceSummary.UNKNOWN -> PcIconName.WARNING to PaperTokens.Warning
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        PcIcon(name = icon, size = 15.dp, tint = tint)
        Text(
            text = summary.label(),
            fontFamily = PaperTokens.UiFont,
            fontSize = 13.sp,
            color = tint,
        )
    }
}

@Composable
private fun PackagingPlaceholderTile(
    label: String,
    isError: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(PaperTokens.RadiusMd)
    Box(
        modifier = Modifier
            .size(54.dp)
            .clip(shape)
            .background(PaperTokens.Secondary)
            .then(
                if (isError) Modifier.border(1.5.dp, PaperTokens.Destructive, shape)
                else Modifier
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontFamily = PaperTokens.UiFont,
            fontSize = 12.sp,
            color = PaperTokens.MutedForeground,
        )
    }
}

@Composable
private fun PackagingPhotoTile(
    path: String,
    isError: Boolean,
    onClick: () -> Unit,
) {
    val bitmap = rememberLocalImageBitmap(path, maxDim = 240)
    val shape = RoundedCornerShape(PaperTokens.RadiusMd)
    Box(
        modifier = Modifier
            .size(54.dp)
            .clip(shape)
            .background(PaperTokens.Muted)
            .border(
                width = if (isError) 1.5.dp else 1.dp,
                color = if (isError) PaperTokens.Destructive else PaperTokens.Border,
                shape = shape,
            )
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "包装照片",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = "背面",
                fontFamily = PaperTokens.UiFont,
                fontSize = 12.sp,
                color = PaperTokens.MutedForeground,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EvidenceChecklistRow(
    entry: Evidence,
    localOpen: LocalEvidenceOpen?,
    isAiLoading: Boolean,
    isBusy: Boolean,
    isLast: Boolean,
    onEditNumber: () -> Unit,
    onTakePackaging: () -> Unit,
    onCheckOfficial: () -> Unit,
    onOpenSourceLink: (String) -> Unit,
    onRequestMarkVerified: (LocalEvidenceOpen) -> Unit,
    onMarkMismatch: () -> Unit,
) {
    // R3：只有本机当前账号打开过该条官方页（且编号未变）时才展示「一致 / 不一致」
    val currentNumber = entry.number?.trim()?.takeIf { it.isNotEmpty() }
    val validLocalOpen = localOpen?.takeIf { it.openedNumber == currentNumber }
    val canConfirmOfficial = !isAiLoading &&
        entry.status != EvidenceStatus.VERIFIED &&
        validLocalOpen != null
    val isPresetUnknown = isPresetUnknownEvidence(entry.source, entry.status)
    val statusLabel = formatEvidenceStatusLabel(entry.source, entry.status)
    val additionalNotes = formatEvidenceAdditionalNotes(entry.source, entry.status, entry.notes)

    val rowBackground = if (canConfirmOfficial) {
        PaperTokens.Secondary.copy(alpha = 0.45f)
    } else {
        Color.Transparent
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBackground),
    ) {
        HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)

        if (isAiLoading) {
            AiLoadingEvidenceRow(type = entry.type)
        } else {
            val (leadingIcon, leadingTint) = when (entry.status) {
                EvidenceStatus.VERIFIED -> PcIconName.OK to PaperTokens.Success
                EvidenceStatus.PENDING -> PcIconName.CLOCK to PaperTokens.Info
                EvidenceStatus.UNKNOWN -> PcIconName.WARNING to PaperTokens.Warning
            }
            val officialLink = validLocalOpen?.openedUrl?.takeIf { it.isNotBlank() }
                ?: entry.sourceLink
                ?: officialQueryUrl(entry.type, entry.number)
            val displayHost = extractUrlHost(officialLink) ?: "官方查询页"

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp, horizontal = if (canConfirmOfficial) 4.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PcIcon(
                        name = leadingIcon,
                        size = 18.dp,
                        tint = leadingTint,
                        modifier = Modifier.padding(top = 2.dp),
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = entry.type,
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Normal,
                                fontSize = 15.sp,
                                lineHeight = 20.sp,
                                color = PaperTokens.Foreground,
                                modifier = Modifier.weight(1f),
                            )
                            if (entry.status == EvidenceStatus.VERIFIED) {
                                Text(
                                    text = "已核",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 13.sp,
                                    color = PaperTokens.Success,
                                )
                            }
                        }

                        // 编号 + 来源 + 状态行
                        if (currentNumber != null) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                    .clickable(role = Role.Button, onClick = onEditNumber)
                                    .padding(vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = currentNumber,
                                    fontFamily = PaperTokens.UiFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Foreground,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                                if (entry.status != EvidenceStatus.VERIFIED) {
                                    SourceChip(source = entry.source)
                                }
                                if (entry.status == EvidenceStatus.PENDING) {
                                    Text(
                                        text = statusLabel,
                                        fontFamily = PaperTokens.UiFont,
                                        fontSize = 12.sp,
                                        color = PaperTokens.Info,
                                    )
                                } else if (entry.status == EvidenceStatus.UNKNOWN) {
                                    Text(
                                        text = statusLabel,
                                        fontFamily = PaperTokens.UiFont,
                                        fontSize = 12.sp,
                                        color = PaperTokens.Warning,
                                    )
                                }
                                PcIcon(
                                    name = PcIconName.EDIT,
                                    size = 12.dp,
                                    tint = PaperTokens.Faint,
                                    contentDescription = "编辑编号",
                                )
                            }
                            if (entry.status != EvidenceStatus.VERIFIED && additionalNotes != null) {
                                Text(
                                    text = additionalNotes,
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = if (additionalNotes == "与官方不符") PaperTokens.Destructive else PaperTokens.Warning,
                                )
                            }
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = statusLabel,
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 13.sp,
                                    color = if (entry.status == EvidenceStatus.PENDING) PaperTokens.Info else PaperTokens.Warning,
                                )
                                if (entry.status == EvidenceStatus.PENDING) {
                                    SourceChip(source = entry.source)
                                }
                                if (entry.status != EvidenceStatus.VERIFIED) {
                                    Text(
                                        text = "手填",
                                        fontFamily = PaperTokens.UiFont,
                                        fontSize = 12.sp,
                                        color = PaperTokens.MutedForeground,
                                        textDecoration = TextDecoration.Underline,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                            .clickable(role = Role.Button, onClick = onEditNumber)
                                            .padding(horizontal = 2.dp, vertical = 1.dp),
                                    )
                                    if (isPresetUnknown && officialLink != null && !canConfirmOfficial) {
                                        Text(
                                            text = "核对",
                                            fontFamily = PaperTokens.UiFont,
                                            fontSize = 12.sp,
                                            color = PaperTokens.MutedForeground,
                                            textDecoration = TextDecoration.Underline,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                                .clickable(role = Role.Button, onClick = onCheckOfficial)
                                                .padding(horizontal = 2.dp, vertical = 1.dp),
                                        )
                                    }
                                    if (isPresetUnknown && canConfirmOfficial) {
                                        Text(
                                            text = "拍包装",
                                            fontFamily = PaperTokens.UiFont,
                                            fontSize = 12.sp,
                                            color = PaperTokens.Primary,
                                            textDecoration = TextDecoration.Underline,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                                .clickable(enabled = !isBusy, role = Role.Button, onClick = onTakePackaging)
                                                .padding(horizontal = 2.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }
                            if (entry.status != EvidenceStatus.VERIFIED && additionalNotes != null) {
                                Text(
                                    text = additionalNotes,
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = if (additionalNotes == "与官方不符") PaperTokens.Destructive else PaperTokens.SubtleForeground,
                                )
                            }
                        }

                        // 原文摘录（已核或 AI 返回）
                        if (!entry.excerpt.isNullOrBlank()) {
                            Text(
                                text = entry.excerpt!!,
                                fontFamily = PaperTokens.UiFont,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = PaperTokens.SubtleForeground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // 已打开官方页时间行（本机当前人打开后展示）
                        if (canConfirmOfficial && validLocalOpen != null) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                    .clickable(role = Role.Button, onClick = onCheckOfficial)
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "$displayHost · 已打开 ${formatTimeHm(validLocalOpen.openedAt.toEpochMilli())}",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 12.sp,
                                    color = PaperTokens.MutedForeground,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                                PcIcon(
                                    name = PcIconName.EXTERNAL,
                                    size = 12.dp,
                                    tint = PaperTokens.MutedForeground,
                                )
                            }
                        }

                        // R2：已核条目显示「<来源> · 已核 <核对人> · <日期>」+ 官方来源链接
                        if (entry.status == EvidenceStatus.VERIFIED) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(top = 2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    val srcIcon = when (entry.source) {
                                        EvidenceSource.AI -> PcIconName.SPARK
                                        EvidenceSource.PACKAGING -> PcIconName.IMAGE
                                        EvidenceSource.PRESET -> PcIconName.STACK
                                    }
                                    PcIcon(name = srcIcon, size = 12.dp, tint = PaperTokens.MutedForeground)
                                    Text(
                                        text = formatVerifiedEvidenceBadge(entry.source, entry.checkedBy, entry.checkedOn),
                                        fontFamily = PaperTokens.UiFont,
                                        fontSize = 12.sp,
                                        color = PaperTokens.MutedForeground,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                                if (officialLink != null) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                            .clickable(role = Role.Button) { onOpenSourceLink(officialLink) },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(
                                            text = displayHost,
                                            fontFamily = PaperTokens.UiFont,
                                            fontSize = 12.sp,
                                            color = PaperTokens.SubtleForeground,
                                            textDecoration = TextDecoration.Underline,
                                        )
                                        PcIcon(
                                            name = PcIconName.EXTERNAL,
                                            size = 12.dp,
                                            tint = PaperTokens.MutedForeground,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 未打开官方页且未标已核时：预置卡 UNKNOWN 条旁给「拍包装」入口，其余给「核对 ↗」
                    if (entry.status != EvidenceStatus.VERIFIED && !canConfirmOfficial) {
                        if (isPresetUnknown) {
                            PaperButton(
                                onClick = onTakePackaging,
                                primary = false,
                                enabled = !isBusy,
                                height = 36.dp,
                                horizontalPadding = 12.dp,
                            ) {
                                PcIcon(
                                    name = PcIconName.IMAGE,
                                    size = 14.dp,
                                    tint = PaperTokens.Foreground,
                                )
                                Text(
                                    text = "拍包装",
                                    fontFamily = PaperTokens.UiFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = PaperTokens.Foreground,
                                )
                            }
                        } else if (officialLink != null) {
                            PaperButton(
                                onClick = onCheckOfficial,
                                primary = false,
                                height = 36.dp,
                                horizontalPadding = 12.dp,
                            ) {
                                Text(
                                    text = "核对",
                                    fontFamily = PaperTokens.UiFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = PaperTokens.Foreground,
                                )
                                PcIcon(
                                    name = PcIconName.EXTERNAL,
                                    size = 13.dp,
                                    tint = PaperTokens.Foreground,
                                )
                            }
                        }
                    }
                }

                // 打开官方页返回后出现「✓ 一致」和「不一致」
                if (canConfirmOfficial && validLocalOpen != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 30.dp, top = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PaperButton(
                                onClick = { onRequestMarkVerified(validLocalOpen) },
                                primary = false,
                                enabled = currentNumber != null,
                                height = 42.dp,
                                modifier = Modifier.weight(1f),
                            ) {
                                PcIcon(name = PcIconName.CHECK, size = 15.dp, tint = PaperTokens.Foreground)
                                Text(
                                    text = "一致",
                                    fontFamily = PaperTokens.UiFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Foreground,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                                    .background(PaperTokens.Background)
                                    .border(1.dp, PaperTokens.Border, RoundedCornerShape(PaperTokens.RadiusMd))
                                    .clickable(role = Role.Button, onClick = onMarkMismatch),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "不一致",
                                    fontFamily = PaperTokens.UiFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Foreground,
                                )
                            }
                        }
                        if (currentNumber == null) {
                            Text(
                                text = "请先点「手填」补充编号，再确认一致",
                                fontFamily = PaperTokens.UiFont,
                                fontSize = 12.sp,
                                color = PaperTokens.MutedForeground,
                            )
                        }
                    }
                }
            }
        }

        if (isLast) {
            HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
        }
    }
}

@Composable
private fun AiLoadingEvidenceRow(type: String) {
    val transition = rememberInfiniteTransition(label = "aiShimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = PaperTokens.EaseStandard),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "shimmerAlpha",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 62.dp)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PcIcon(
            name = PcIconName.SPARK,
            size = 18.dp,
            tint = PaperTokens.MutedForeground,
            modifier = Modifier.padding(top = 2.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = type,
                fontFamily = PaperTokens.UiFont,
                fontSize = 15.sp,
                color = PaperTokens.Foreground,
            )
            Box(
                modifier = Modifier
                    .width(if (type.length > 4) 128.dp else 96.dp)
                    .height(14.dp)
                    .alpha(alpha)
                    .clip(RoundedCornerShape(7.dp))
                    .background(PaperTokens.Accent),
            )
        }
    }
}

@Composable
private fun SourceChip(source: EvidenceSource) {
    val icon = when (source) {
        EvidenceSource.AI -> PcIconName.SPARK
        EvidenceSource.PACKAGING -> PcIconName.IMAGE
        EvidenceSource.PRESET -> PcIconName.STACK
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        PcIcon(name = icon, size = 12.dp, tint = PaperTokens.MutedForeground)
        Text(
            text = source.label(),
            fontFamily = PaperTokens.UiFont,
            fontSize = 12.sp,
            color = PaperTokens.MutedForeground,
        )
    }
}

@Composable
private fun PackagingPhotoSourceDialog(
    onDismiss: () -> Unit,
    onTakePhoto: () -> Unit,
    onPickGallery: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PaperTokens.RadiusXl))
                .background(PaperTokens.Background)
                .border(1.dp, PaperTokens.Border, RoundedCornerShape(PaperTokens.RadiusXl))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "选择包装照片",
                fontFamily = PaperTokens.DisplayFont,
                fontSize = 22.sp,
                color = PaperTokens.Foreground,
            )
            Text(
                text = "拍商品背面印有执行标准、卫生标准或生产许可证的区域，离线识别编号。",
                fontFamily = PaperTokens.UiFont,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = PaperTokens.MutedForeground,
            )
            PaperButton(
                onClick = onTakePhoto,
                primary = true,
                height = 46.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PcIcon(name = PcIconName.IMAGE, size = 16.dp, tint = PaperTokens.PrimaryForeground)
                Text(
                    text = "拍照",
                    fontFamily = PaperTokens.UiFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = PaperTokens.PrimaryForeground,
                )
            }
            PaperButton(
                onClick = onPickGallery,
                primary = false,
                height = 46.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PcIcon(name = PcIconName.STACK, size = 16.dp, tint = PaperTokens.Foreground)
                Text(
                    text = "从相册选图",
                    fontFamily = PaperTokens.UiFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = PaperTokens.Foreground,
                )
            }
        }
    }
}

@Composable
private fun EditEvidenceNumberDialog(
    type: String,
    initialNumber: String,
    wasVerified: Boolean,
    onDismiss: () -> Unit,
    onSave: (String?) -> Unit,
) {
    var text by remember(initialNumber) { mutableStateOf(initialNumber) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PaperTokens.RadiusXl))
                .background(PaperTokens.Background)
                .border(1.dp, PaperTokens.Border, RoundedCornerShape(PaperTokens.RadiusXl))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "编辑$type",
                fontFamily = PaperTokens.DisplayFont,
                fontSize = 22.sp,
                color = PaperTokens.Foreground,
            )
            PaperLabeledInput(
                label = "编号",
                value = text,
                onValueChange = { text = it },
                placeholder = "例：GB/T 20808-2022",
            )
            if (wasVerified) {
                Text(
                    text = "修改编号后将回到「待核」，需重新打开官方查询页核对。",
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = PaperTokens.Warning,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PaperButton(
                    onClick = onDismiss,
                    primary = false,
                    height = 44.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "取消",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = PaperTokens.Foreground,
                    )
                }
                PaperButton(
                    onClick = { onSave(text.trim().takeIf { it.isNotEmpty() }) },
                    primary = true,
                    height = 44.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "保存",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = PaperTokens.PrimaryForeground,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfirmEvidenceVerifiedDialog(
    entry: Evidence,
    openedUrl: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val context = LocalContext.current
    var excerptText by remember(entry.id, entry.type) { mutableStateOf("") }
    var excerptError by remember { mutableStateOf<String?>(null) }
    var clipboardHint by remember { mutableStateOf<String?>(null) }
    val displayHost = extractUrlHost(openedUrl) ?: openedUrl

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PaperTokens.RadiusXl))
                .background(PaperTokens.Background)
                .border(1.dp, PaperTokens.Border, RoundedCornerShape(PaperTokens.RadiusXl))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "确认一致",
                fontFamily = PaperTokens.DisplayFont,
                fontSize = 22.sp,
                color = PaperTokens.Foreground,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${entry.type} · ${entry.number.orEmpty()}",
                    fontFamily = PaperTokens.UiFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = PaperTokens.Foreground,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
                Text(
                    text = "来源链接：$displayHost",
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 12.sp,
                    color = PaperTokens.MutedForeground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PaperLabeledInput(
                label = "官方页上和编号对应的原文（粘贴或照抄一句）",
                value = excerptText,
                onValueChange = {
                    excerptText = it
                    if (excerptError != null) excerptError = null
                    if (clipboardHint != null) clipboardHint = null
                },
                placeholder = "粘贴或照抄一句官方原文",
                isError = excerptError != null,
                errorText = excerptError,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PaperButton(
                    onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        val pasted = clipboard?.primaryClip
                            ?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)
                            ?.coerceToText(context)
                            ?.toString()
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                        if (pasted != null) {
                            excerptText = pasted
                            excerptError = null
                            clipboardHint = null
                        } else {
                            clipboardHint = "剪贴板里没有文字"
                        }
                    },
                    primary = false,
                    height = 36.dp,
                    horizontalPadding = 12.dp,
                ) {
                    PcIcon(name = PcIconName.COPY, size = 14.dp, tint = PaperTokens.Foreground)
                    Text(
                        text = "从剪贴板粘贴",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        color = PaperTokens.Foreground,
                    )
                }
                if (clipboardHint != null) {
                    Text(
                        text = clipboardHint!!,
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 12.sp,
                        color = PaperTokens.MutedForeground,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PaperButton(
                    onClick = onDismiss,
                    primary = false,
                    height = 44.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "取消",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = PaperTokens.Foreground,
                    )
                }
                PaperButton(
                    onClick = {
                        val clean = excerptText.trim()
                        if (clean.isEmpty()) {
                            excerptError = "请填写官方页上和编号对应的原文"
                        } else {
                            onConfirm(clean)
                        }
                    },
                    primary = true,
                    height = 44.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "保存",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = PaperTokens.PrimaryForeground,
                    )
                }
            }
        }
    }
}
