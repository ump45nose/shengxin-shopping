package app.shengxin.shopping.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Evidence
import app.shengxin.core.EvidenceSource
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.Quote
import app.shengxin.core.Spec
import app.shengxin.core.SpecField
import app.shengxin.core.UnitPriceResult
import app.shengxin.core.Verdict
import app.shengxin.core.evidenceTypesFor
import app.shengxin.core.unitPrice
import app.shengxin.core.verdict
import app.shengxin.shopping.data.ItemDetailData
import app.shengxin.shopping.data.QuoteDraft
import app.shengxin.shopping.ui.components.PaperAlertBanner
import app.shengxin.shopping.ui.components.PaperButton
import app.shengxin.shopping.ui.components.PaperIconButton
import app.shengxin.shopping.ui.components.PaperLabeledInput
import app.shengxin.shopping.ui.components.PaperSectionHeader
import app.shengxin.shopping.ui.components.PaperStoreTag
import app.shengxin.shopping.ui.components.ProductThumbnail
import app.shengxin.shopping.ui.components.rememberLocalImageBitmap
import app.shengxin.shopping.ui.computeRulerPosition
import app.shengxin.shopping.ui.formatDaysUntilLabel
import app.shengxin.shopping.ui.formatDeltaVsGood
import app.shengxin.shopping.ui.formatEvidenceAdditionalNotes
import app.shengxin.shopping.ui.formatFenToYuan
import app.shengxin.shopping.ui.formatIntervalDays
import app.shengxin.shopping.ui.formatItemModifiedLine
import app.shengxin.shopping.ui.formatMonthDay
import app.shengxin.shopping.ui.formatQuoteTime
import app.shengxin.shopping.ui.formatTotalAmount
import app.shengxin.shopping.ui.formatUnitPrice
import app.shengxin.shopping.ui.formatVerifiedEvidenceBadge
import app.shengxin.shopping.ui.isPresetUnknownEvidence
import app.shengxin.shopping.ui.label
import app.shengxin.shopping.ui.parseYuanToFen
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIcon
import app.shengxin.shopping.ui.theme.PcIconName
import app.shengxin.shopping.ui.unitSuffix
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.time.Instant
import kotlin.math.roundToInt

private const val NO_QUOTE_SENTINEL = "__NO_QUOTE__"

@Composable
fun ItemDetailScreen(
    detail: ItemDetailData,
    focusToken: Int,
    isQaMode: Boolean = false,
    onBack: () -> Unit,
    onSwitchSlot: (Boolean) -> Unit,
    onPromoteAlternateToPreferred: () -> Unit = {},
    onOpenPurchaseLog: () -> Unit = {},
    onOpenEvidenceVerify: () -> Unit = {},
    onScheduleDebugReminder: (() -> Unit)? = null,
    onEditItem: () -> Unit,
    onDeleteItem: () -> Unit,
    onCopyLink: (String) -> Unit,
    onOpenLink: (String) -> Unit,
    onSaveQuoteDraft: (
        priceFen: Long?,
        priceSuspicious: Boolean,
        spec: Spec,
        suspiciousSpecFields: Map<SpecField, String>,
        store: String?,
        link: String?,
        screenshotPath: String?,
    ) -> Unit,
    onConfirmDraft: (
        priceFen: Long,
        spec: Spec,
        store: String?,
        link: String?,
        screenshotPath: String?,
    ) -> Unit,
    onDiscardDraft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = detail.item
    val useAlternate = detail.useAlternate
    val formalQuote = detail.latestQuote
    val activeDraft = detail.pendingDraft
    val baseKey = "${item.id}_${useAlternate}_${focusToken}"

    val initialSpec = activeDraft?.spec ?: formalQuote?.spec
    var priceText by remember(baseKey) {
        val initial = when {
            activeDraft != null -> activeDraft.priceFen?.takeIf { it > 0L }?.let(::formatFenToYuan).orEmpty()
            formalQuote != null && formalQuote.priceFen > 0L -> formatFenToYuan(formalQuote.priceFen)
            else -> ""
        }
        mutableStateOf(initial)
    }
    var layersText by remember(baseKey) { mutableStateOf(initialSpec?.layers?.toString().orEmpty()) }
    var pullsText by remember(baseKey) { mutableStateOf(initialSpec?.pulls?.toString().orEmpty()) }
    var packsText by remember(baseKey) { mutableStateOf(initialSpec?.packs?.toString().orEmpty()) }
    var packsPerUnitText by remember(baseKey) { mutableStateOf(initialSpec?.packsPerUnit?.toString().orEmpty()) }
    var quantityText by remember(baseKey) {
        mutableStateOf(
            initialSpec?.quantity?.takeIf {
                it > 1 || SpecField.QUANTITY in activeDraft?.suspiciousSpecFields.orEmpty()
            }?.toString().orEmpty()
        )
    }
    var lengthMmText by remember(baseKey) { mutableStateOf(initialSpec?.lengthMm?.toString().orEmpty()) }
    var widthMmText by remember(baseKey) { mutableStateOf(initialSpec?.widthMm?.toString().orEmpty()) }
    var gramsText by remember(baseKey) { mutableStateOf(initialSpec?.grams?.toString().orEmpty()) }
    var mlText by remember(baseKey) { mutableStateOf(initialSpec?.milliliters?.toString().orEmpty()) }
    var piecesText by remember(baseKey) { mutableStateOf(initialSpec?.pieces?.toString().orEmpty()) }

    var priceSuspicious by remember(baseKey) {
        mutableStateOf(activeDraft?.priceSuspicious == true)
    }
    var suspiciousSpecs by remember(baseKey) {
        mutableStateOf(activeDraft?.suspiciousSpecFields.orEmpty())
    }
    var editingDraftActive by remember(baseKey) { mutableStateOf(false) }
    var discardingDraft by remember(baseKey) { mutableStateOf(false) }
    var confirmingPrevQuoteId by remember(baseKey) { mutableStateOf<String?>(null) }
    var lastAppliedDraftTs by remember(baseKey) { mutableStateOf(activeDraft?.createdAt?.toEpochMilli()) }
    var lastAppliedQuoteId by remember(baseKey) { mutableStateOf(formalQuote?.id) }
    var lastActiveProductId by remember(baseKey) { mutableStateOf(detail.activeProduct?.id) }
    val fallbackTime = remember(baseKey) { Instant.now() }

    fun syncFieldsFromQuote(quote: Quote?) {
        val spec = quote?.spec
        priceText = quote?.priceFen?.takeIf { it > 0L }?.let(::formatFenToYuan).orEmpty()
        layersText = spec?.layers?.toString().orEmpty()
        pullsText = spec?.pulls?.toString().orEmpty()
        packsText = spec?.packs?.toString().orEmpty()
        packsPerUnitText = spec?.packsPerUnit?.toString().orEmpty()
        quantityText = spec?.quantity?.takeIf { it > 1 }?.toString().orEmpty()
        lengthMmText = spec?.lengthMm?.toString().orEmpty()
        widthMmText = spec?.widthMm?.toString().orEmpty()
        gramsText = spec?.grams?.toString().orEmpty()
        mlText = spec?.milliliters?.toString().orEmpty()
        piecesText = spec?.pieces?.toString().orEmpty()
        priceSuspicious = false
        suspiciousSpecs = emptyMap()
    }

    fun syncFieldsFromDraft(draft: QuoteDraft) {
        val spec = draft.spec
        priceText = draft.priceFen?.takeIf { it > 0L }?.let(::formatFenToYuan).orEmpty()
        layersText = spec.layers?.toString().orEmpty()
        pullsText = spec.pulls?.toString().orEmpty()
        packsText = spec.packs?.toString().orEmpty()
        packsPerUnitText = spec.packsPerUnit?.toString().orEmpty()
        quantityText = spec.quantity?.takeIf {
            it > 1 || SpecField.QUANTITY in draft.suspiciousSpecFields
        }?.toString().orEmpty()
        lengthMmText = spec.lengthMm?.toString().orEmpty()
        widthMmText = spec.widthMm?.toString().orEmpty()
        gramsText = spec.grams?.toString().orEmpty()
        mlText = spec.milliliters?.toString().orEmpty()
        piecesText = spec.pieces?.toString().orEmpty()
        priceSuspicious = draft.priceSuspicious
        suspiciousSpecs = draft.suspiciousSpecFields
    }

    LaunchedEffect(detail.activeProduct?.id, activeDraft?.createdAt, formalQuote?.id) {
        val currentProductId = detail.activeProduct?.id
        if (lastActiveProductId != currentProductId) {
            val createdFromEmpty = lastActiveProductId == null && currentProductId != null
            lastActiveProductId = currentProductId
            if (!createdFromEmpty) {
                editingDraftActive = false
                discardingDraft = false
                confirmingPrevQuoteId = null
                lastAppliedDraftTs = activeDraft?.createdAt?.toEpochMilli()
                lastAppliedQuoteId = formalQuote?.id
                if (activeDraft != null) {
                    syncFieldsFromDraft(activeDraft)
                } else {
                    syncFieldsFromQuote(formalQuote)
                }
                return@LaunchedEffect
            }
        }
        if (discardingDraft && activeDraft == null) {
            discardingDraft = false
        }
        val prevId = confirmingPrevQuoteId
        if (prevId != null) {
            val currentId = formalQuote?.id ?: NO_QUOTE_SENTINEL
            if (activeDraft == null && currentId != prevId) {
                confirmingPrevQuoteId = null
                editingDraftActive = false
                lastAppliedDraftTs = null
                lastAppliedQuoteId = formalQuote?.id
                syncFieldsFromQuote(formalQuote)
            }
            return@LaunchedEffect
        }
        if (!discardingDraft && activeDraft != null) {
            val ts = activeDraft.createdAt.toEpochMilli()
            if (ts != lastAppliedDraftTs) {
                lastAppliedDraftTs = ts
                if (!editingDraftActive) {
                    syncFieldsFromDraft(activeDraft)
                }
            }
        } else if (!discardingDraft && activeDraft == null && !editingDraftActive) {
            if (formalQuote?.id != lastAppliedQuoteId) {
                lastAppliedQuoteId = formalQuote?.id
                syncFieldsFromQuote(formalQuote)
            }
        }
    }

    val effectiveDraft = if (discardingDraft) null else activeDraft
    val hasPendingDraft = effectiveDraft != null || editingDraftActive || confirmingPrevQuoteId != null
    val priceSuspiciousReason = if (priceSuspicious) effectiveDraft?.priceSuspiciousReason else null

    fun commitFieldEdit(
        nextPriceText: String = priceText,
        nextLayersText: String = layersText,
        nextPullsText: String = pullsText,
        nextPacksText: String = packsText,
        nextPacksPerUnitText: String = packsPerUnitText,
        nextQuantityText: String = quantityText,
        nextLengthMmText: String = lengthMmText,
        nextWidthMmText: String = widthMmText,
        nextGramsText: String = gramsText,
        nextMlText: String = mlText,
        nextPiecesText: String = piecesText,
        nextPriceSuspicious: Boolean = priceSuspicious,
        nextSuspiciousSpecs: Map<SpecField, String> = suspiciousSpecs,
    ) {
        priceText = nextPriceText
        layersText = nextLayersText
        pullsText = nextPullsText
        packsText = nextPacksText
        packsPerUnitText = nextPacksPerUnitText
        quantityText = nextQuantityText
        lengthMmText = nextLengthMmText
        widthMmText = nextWidthMmText
        gramsText = nextGramsText
        mlText = nextMlText
        piecesText = nextPiecesText
        priceSuspicious = nextPriceSuspicious
        suspiciousSpecs = nextSuspiciousSpecs

        if (isQaMode) return
        editingDraftActive = true
        discardingDraft = false
        val nextSpec = Spec(
            layers = nextLayersText.toIntOrNull(),
            pulls = nextPullsText.toIntOrNull(),
            packs = nextPacksText.toIntOrNull(),
            packsPerUnit = nextPacksPerUnitText.toIntOrNull(),
            quantity = nextQuantityText.toIntOrNull(),
            lengthMm = nextLengthMmText.toIntOrNull(),
            widthMm = nextWidthMmText.toIntOrNull(),
            grams = nextGramsText.toIntOrNull(),
            milliliters = nextMlText.toIntOrNull(),
            pieces = nextPiecesText.toIntOrNull(),
        )
        onSaveQuoteDraft(
            parseYuanToFen(nextPriceText),
            nextPriceSuspicious,
            nextSpec,
            nextSuspiciousSpecs,
            effectiveDraft?.store ?: formalQuote?.store,
            effectiveDraft?.link ?: formalQuote?.link,
            effectiveDraft?.screenshotPath ?: detail.screenshotPath,
        )
    }

    val currentSpec = remember(
        layersText, pullsText, packsText, packsPerUnitText, quantityText,
        lengthMmText, widthMmText, gramsText, mlText, piecesText,
    ) {
        Spec(
            layers = layersText.toIntOrNull(),
            pulls = pullsText.toIntOrNull(),
            packs = packsText.toIntOrNull(),
            packsPerUnit = packsPerUnitText.toIntOrNull(),
            quantity = quantityText.toIntOrNull(),
            lengthMm = lengthMmText.toIntOrNull(),
            widthMm = widthMmText.toIntOrNull(),
            grams = gramsText.toIntOrNull(),
            milliliters = mlText.toIntOrNull(),
            pieces = piecesText.toIntOrNull(),
        )
    }

    val priceFen = parseYuanToFen(priceText)
    val validPrice = priceFen != null && priceFen > 0L
    val specCalcResult = unitPrice(priceFen ?: 0L, currentSpec, item.basis)
    val missingFields = (specCalcResult as? UnitPriceResult.Missing)?.fields.orEmpty()
    val okUnitPrice = if (validPrice) specCalcResult as? UnitPriceResult.Ok else null

    val goodLine = detail.priceLines.goodLine
    val usual = detail.priceLines.usual

    // R1：待确认草稿存在时大字不显示旧结论，改为「?」「¥—」并在下方灰字提示上次正式报价
    val formalOkPrice = formalQuote
        ?.takeIf { it.priceFen > 0L }
        ?.let { unitPrice(it.priceFen, it.spec, item.basis) as? UnitPriceResult.Ok }
        ?.value
    val heroState = resolveHeroDisplay(
        hasPendingDraft = hasPendingDraft,
        formalUnitPrice = formalOkPrice,
        goodLine = goodLine,
        usual = usual,
        basis = item.basis,
        category = item.category,
    )

    val fromDraftOrEdit = hasPendingDraft
    val showPriceError = (fromDraftOrEdit && !validPrice) || priceSuspicious
    val showBundleRow = packsPerUnitText.isNotEmpty() ||
        (quantityText.toIntOrNull() ?: 0) > 1 ||
        SpecField.QUANTITY in suspiciousSpecs ||
        SpecField.PACKS_PER_UNIT in suspiciousSpecs
    val showBundlePerUnitError = suspiciousSpecs[SpecField.QUANTITY]?.contains("包数") == true &&
        packsPerUnitText.toIntOrNull() == null &&
        packsText.toIntOrNull() == null

    val canConfirmDraft = hasPendingDraft && validPrice && missingFields.isEmpty() && !showBundlePerUnitError

    val alertMessage = buildDetailAlertMessage(
        hasDraft = hasPendingDraft,
        showPriceMissing = fromDraftOrEdit && !validPrice,
        priceSuspicious = priceSuspicious,
        priceSuspiciousReason = priceSuspiciousReason,
        missingFields = if (fromDraftOrEdit) missingFields else emptySet(),
        suspiciousSpecs = suspiciousSpecs,
    )

    val priceFocusRequester = remember(baseKey) { FocusRequester() }
    LaunchedEffect(baseKey, lastAppliedDraftTs) {
        if (!isQaMode && !editingDraftActive && !discardingDraft &&
            effectiveDraft != null && (!validPrice || effectiveDraft.priceSuspicious)
        ) {
            delay(150)
            runCatching { priceFocusRequester.requestFocus() }
        }
    }

    var menuExpanded by remember { mutableStateOf(false) }
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val bottomClearance = if (bottomBarHeightPx > 0) {
        with(density) { bottomBarHeightPx.toDp() } + 20.dp
    } else {
        112.dp
    }
    val activeScreenshotPath = effectiveDraft?.screenshotPath ?: detail.screenshotPath
    val shotBitmap = rememberLocalImageBitmap(activeScreenshotPath, maxDim = 360)
    val link = effectiveDraft?.link ?: formalQuote?.link

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PaperTokens.Background)
            .statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部工具栏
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
                                    text = "记一笔",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Foreground,
                                )
                            },
                            leadingIcon = {
                                PcIcon(name = PcIconName.CALENDAR, size = 16.dp, tint = PaperTokens.Foreground)
                            },
                            onClick = {
                                menuExpanded = false
                                onOpenPurchaseLog()
                            },
                        )
                        if (onScheduleDebugReminder != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "调试：2 分钟后提醒",
                                        fontFamily = PaperTokens.UiFont,
                                        fontSize = 14.sp,
                                        color = PaperTokens.Primary,
                                    )
                                },
                                leadingIcon = {
                                    PcIcon(name = PcIconName.CLOCK, size = 16.dp, tint = PaperTokens.Primary)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onScheduleDebugReminder()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "编辑清单项",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Foreground,
                                )
                            },
                            leadingIcon = {
                                PcIcon(name = PcIconName.EDIT, size = 16.dp, tint = PaperTokens.Foreground)
                            },
                            onClick = {
                                menuExpanded = false
                                onEditItem()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "删除清单项",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Destructive,
                                )
                            },
                            leadingIcon = {
                                PcIcon(name = PcIconName.TRASH, size = 16.dp, tint = PaperTokens.Destructive)
                            },
                            onClick = {
                                menuExpanded = false
                                onDeleteItem()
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
                    .padding(start = 16.dp, end = 16.dp, top = 0.dp),
            ) {
                // 商品头：64dp 主图 + 28sp 衬线名称 + 最近修改人小字
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ProductThumbnail(
                        imagePath = detail.activeProduct?.image ?: detail.preferredProduct?.image,
                        brandIcon = detail.activeProduct?.brandIcon ?: detail.preferredProduct?.brandIcon,
                        category = item.category,
                        size = 64.dp,
                        cornerRadius = PaperTokens.RadiusLg,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = item.name,
                            fontFamily = PaperTokens.DisplayFont,
                            fontWeight = FontWeight.Normal,
                            fontSize = 28.sp,
                            lineHeight = 33.sp,
                            color = PaperTokens.Foreground,
                        )
                        Text(
                            text = formatItemModifiedLine(item.updatedBy, item.clientModifiedAt),
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = PaperTokens.MutedForeground,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }

                // 首选 / 备用 胶囊 + 设为首选（查看备用时）+ 证据状态汇总
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SlotCapsule(
                        useAlternate = useAlternate,
                        onSelect = onSwitchSlot,
                    )
                    if (useAlternate) {
                        PaperButton(
                            onClick = onPromoteAlternateToPreferred,
                            primary = false,
                            enabled = !isQaMode && detail.alternateProduct != null,
                            height = 34.dp,
                            horizontalPadding = 12.dp,
                        ) {
                            Text(
                                text = "设为首选",
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp,
                                color = PaperTokens.Primary,
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    EvidenceBadge(
                        summary = detail.evidenceSummary,
                        onClick = if (!isQaMode) onOpenEvidenceVerify else null,
                    )
                }

                // 识别失败 / 可疑出错条（U3-manual / 草稿待确认）
                if (alertMessage != null) {
                    PaperAlertBanner(
                        message = alertMessage,
                        actionLabel = if (!isQaMode && canConfirmDraft) "确认" else null,
                        onAction = if (!isQaMode && canConfirmDraft) {
                            {
                                confirmingPrevQuoteId = formalQuote?.id ?: NO_QUOTE_SENTINEL
                                priceSuspicious = false
                                suspiciousSpecs = emptyMap()
                                onConfirmDraft(
                                    priceFen!!,
                                    currentSpec,
                                    effectiveDraft?.store ?: formalQuote?.store,
                                    effectiveDraft?.link ?: formalQuote?.link,
                                    effectiveDraft?.screenshotPath ?: detail.screenshotPath,
                                )
                            }
                        } else null,
                        secondaryActionLabel = if (!isQaMode && hasPendingDraft) "放弃" else null,
                        onSecondaryAction = if (!isQaMode && hasPendingDraft) {
                            {
                                syncFieldsFromQuote(formalQuote)
                                editingDraftActive = false
                                confirmingPrevQuoteId = null
                                discardingDraft = activeDraft != null
                                lastAppliedDraftTs = null
                                lastAppliedQuoteId = formalQuote?.id
                                onDiscardDraft()
                            }
                        } else null,
                        modifier = Modifier.padding(top = 20.dp),
                    )
                }

                // 主结论区 + 价尺（待确认草稿期间按 R1 显示「?」「¥—」及「上次」小字）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (alertMessage != null) 24.dp else 28.dp),
                ) {
                    if (goodLine == null) {
                        // C2.3：没设好价线时只显示单位价和「设好价线」，不出囤/买/等
                        NoGoodLineHero(
                            unitPrice = heroState.unitPrice,
                            unitSuffix = item.basis.unitSuffix(item.category),
                            onSetGoodLine = onEditItem,
                        )
                        heroState.previousQuoteLine?.let { previousLine ->
                            PreviousQuoteHint(
                                text = previousLine,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    } else {
                        VerdictHero(
                            verdict = heroState.verdict,
                            unitPrice = heroState.unitPrice,
                            priceSuspicious = false,
                            goodLine = goodLine,
                            unitSuffix = item.basis.unitSuffix(item.category),
                        )
                        heroState.previousQuoteLine?.let { previousLine ->
                            PreviousQuoteHint(
                                text = previousLine,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        PriceRuler(
                            unitPrice = heroState.unitPrice,
                            verdict = heroState.verdict,
                            goodLine = goodLine,
                            usual = usual,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (heroState.previousQuoteLine != null) 18.dp else 28.dp),
                        )
                    }
                }

                // 补货日与「记一笔」入口（记满 2 笔后显示推算的补货日期）
                if (!isQaMode) {
                    val restock = detail.restockEstimate
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 20.dp)
                            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                            .background(PaperTokens.Secondary)
                            .clickable(role = Role.Button, onClick = onOpenPurchaseLog)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PcIcon(
                            name = PcIconName.CALENDAR,
                            size = 18.dp,
                            tint = PaperTokens.MutedForeground,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (restock != null) {
                                val titleColor = when {
                                    restock.daysUntil < 0L -> PaperTokens.Destructive
                                    restock.daysUntil <= 3L -> PaperTokens.Warning
                                    else -> PaperTokens.Foreground
                                }
                                Text(
                                    text = "补货 ${formatMonthDay(restock.restockDate)} · ${formatDaysUntilLabel(restock.daysUntil)}",
                                    fontFamily = PaperTokens.UiFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = titleColor,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                                val sub = buildList {
                                    restock.averageIntervalDays?.let { add(formatIntervalDays(it)) }
                                    if (restock.isManual) add("手动")
                                    add("已记 ${detail.purchases.size} 笔")
                                }.joinToString(" · ")
                                Text(
                                    text = sub,
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 12.sp,
                                    color = PaperTokens.MutedForeground,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                            } else {
                                Text(
                                    text = if (detail.purchases.isEmpty()) "尚未记录买入" else "已记 ${detail.purchases.size} 笔买入",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Foreground,
                                )
                                Text(
                                    text = "记满 2 笔自动推算补货日和好价线",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 12.sp,
                                    color = PaperTokens.MutedForeground,
                                )
                            }
                        }
                        PaperButton(
                            onClick = onOpenPurchaseLog,
                            primary = true,
                            height = 36.dp,
                            horizontalPadding = 14.dp,
                        ) {
                            Text(
                                text = "记一笔",
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp,
                                color = PaperTokens.PrimaryForeground,
                            )
                        }
                    }
                }

                // 「这次」可编辑报价区（任意改动先落草稿，点确认后才写入正式报价）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 32.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PaperSectionHeader(icon = PcIconName.TAG, title = "这次")
                        if (!isQaMode && hasPendingDraft) {
                            Box(
                                modifier = Modifier
                                    .padding(bottom = 10.dp)
                                    .height(20.dp)
                                    .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                    .background(PaperTokens.Warning.copy(alpha = 0.14f))
                                    .padding(horizontal = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "待确认",
                                    fontFamily = PaperTokens.UiFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    color = PaperTokens.Warning,
                                )
                            }
                        }
                    }

                    fun specErrorState(field: SpecField): Pair<Boolean, String?> {
                        val missing = fromDraftOrEdit && field in missingFields
                        val suspicious = field in suspiciousSpecs
                        return when {
                            missing -> true to "未识别"
                            suspicious -> true to "待确认"
                            else -> false to null
                        }
                    }

                    val (layersError, layersErrorText) = specErrorState(SpecField.LAYERS)
                    val (pullsError, pullsErrorText) = specErrorState(SpecField.PULLS)
                    val (packsError, packsErrorText) = specErrorState(SpecField.PACKS)
                    val (gramsError, gramsErrorText) = specErrorState(SpecField.GRAMS)
                    val (mlError, mlErrorText) = specErrorState(SpecField.MILLILITERS)
                    val (piecesError, piecesErrorText) = specErrorState(SpecField.PIECES)
                    val (lengthError, lengthErrorText) = specErrorState(SpecField.LENGTH_MM)
                    val (widthError, widthErrorText) = specErrorState(SpecField.WIDTH_MM)
                    val (packsPerUnitError, packsPerUnitErrorText) = specErrorState(SpecField.PACKS_PER_UNIT)
                    val (quantityError, quantityErrorText) = specErrorState(SpecField.QUANTITY)

                    val hasAnyError = showPriceError ||
                        (fromDraftOrEdit && missingFields.isNotEmpty()) ||
                        suspiciousSpecs.isNotEmpty() ||
                        showBundlePerUnitError

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = if (hasAnyError) Alignment.Top else Alignment.Bottom,
                    ) {
                        // 52x72dp 截图缩略图
                        Box(
                            modifier = Modifier
                                .size(width = 52.dp, height = 72.dp)
                                .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                                .background(PaperTokens.Muted),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (shotBitmap != null) {
                                Image(
                                    bitmap = shotBitmap,
                                    contentDescription = "报价截图",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Text(
                                    text = "截图",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 11.sp,
                                    color = PaperTokens.MutedForeground,
                                )
                            }
                        }

                        // 字段输入区
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            QuoteFieldsPrimaryRow(
                                category = item.category,
                                basis = item.basis,
                                priceText = priceText,
                                onPriceChange = {
                                    if (it != priceText) {
                                        commitFieldEdit(
                                            nextPriceText = it,
                                            nextPriceSuspicious = false,
                                        )
                                    }
                                },
                                priceError = showPriceError,
                                priceErrorText = when {
                                    fromDraftOrEdit && !validPrice -> "未识别"
                                    priceSuspicious -> "待确认"
                                    else -> null
                                },
                                priceFocusRequester = priceFocusRequester,
                                forcePriceFocusedVisual = isQaMode && showPriceError,
                                layersText = layersText,
                                onLayersChange = {
                                    val next = digitsOnly(it)
                                    if (next != layersText) {
                                        commitFieldEdit(
                                            nextLayersText = next,
                                            nextSuspiciousSpecs = suspiciousSpecs - SpecField.LAYERS,
                                        )
                                    }
                                },
                                layersError = layersError,
                                layersErrorText = layersErrorText,
                                pullsText = pullsText,
                                onPullsChange = {
                                    val next = digitsOnly(it)
                                    if (next != pullsText) {
                                        commitFieldEdit(
                                            nextPullsText = next,
                                            nextSuspiciousSpecs = suspiciousSpecs - SpecField.PULLS,
                                        )
                                    }
                                },
                                pullsError = pullsError,
                                pullsErrorText = pullsErrorText,
                                packsText = packsText,
                                onPacksChange = {
                                    val next = digitsOnly(it)
                                    if (next != packsText) {
                                        commitFieldEdit(
                                            nextPacksText = next,
                                            nextSuspiciousSpecs = clearSpecSuspicious(
                                                suspiciousSpecs,
                                                SpecField.PACKS,
                                                clearMissingPerUnit = next.isNotEmpty(),
                                            ),
                                        )
                                    }
                                },
                                packsError = packsError,
                                packsErrorText = packsErrorText,
                                gramsText = gramsText,
                                onGramsChange = {
                                    val next = digitsOnly(it)
                                    if (next != gramsText) {
                                        commitFieldEdit(
                                            nextGramsText = next,
                                            nextSuspiciousSpecs = suspiciousSpecs - SpecField.GRAMS,
                                        )
                                    }
                                },
                                gramsError = gramsError,
                                gramsErrorText = gramsErrorText,
                                mlText = mlText,
                                onMlChange = {
                                    val next = digitsOnly(it)
                                    if (next != mlText) {
                                        commitFieldEdit(
                                            nextMlText = next,
                                            nextSuspiciousSpecs = suspiciousSpecs - SpecField.MILLILITERS,
                                        )
                                    }
                                },
                                mlError = mlError,
                                mlErrorText = mlErrorText,
                                piecesText = piecesText,
                                onPiecesChange = {
                                    val next = digitsOnly(it)
                                    if (next != piecesText) {
                                        commitFieldEdit(
                                            nextPiecesText = next,
                                            nextSuspiciousSpecs = suspiciousSpecs - SpecField.PIECES,
                                        )
                                    }
                                },
                                piecesError = piecesError,
                                piecesErrorText = piecesErrorText,
                            )

                            if (item.basis == CompareBasis.PER_SQUARE_METER_SINGLE_LAYER) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    PaperLabeledInput(
                                        label = "长(mm)",
                                        value = lengthMmText,
                                        onValueChange = {
                                            val next = digitsOnly(it)
                                            if (next != lengthMmText) {
                                                commitFieldEdit(
                                                    nextLengthMmText = next,
                                                    nextSuspiciousSpecs = suspiciousSpecs - SpecField.LENGTH_MM,
                                                )
                                            }
                                        },
                                        isError = lengthError,
                                        errorText = lengthErrorText,
                                        tabularNums = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                    )
                                    PaperLabeledInput(
                                        label = "宽(mm)",
                                        value = widthMmText,
                                        onValueChange = {
                                            val next = digitsOnly(it)
                                            if (next != widthMmText) {
                                                commitFieldEdit(
                                                    nextWidthMmText = next,
                                                    nextSuspiciousSpecs = suspiciousSpecs - SpecField.WIDTH_MM,
                                                )
                                            }
                                        },
                                        isError = widthError,
                                        errorText = widthErrorText,
                                        tabularNums = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }

                            if (showBundleRow) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    PaperLabeledInput(
                                        label = "每${item.purchaseUnit}包数",
                                        value = packsPerUnitText,
                                        onValueChange = {
                                            val next = digitsOnly(it)
                                            if (next != packsPerUnitText) {
                                                commitFieldEdit(
                                                    nextPacksPerUnitText = next,
                                                    nextSuspiciousSpecs = clearSpecSuspicious(
                                                        suspiciousSpecs,
                                                        SpecField.PACKS_PER_UNIT,
                                                        clearMissingPerUnit = next.isNotEmpty(),
                                                    ),
                                                )
                                            }
                                        },
                                        isError = showBundlePerUnitError || packsPerUnitError,
                                        errorText = when {
                                            showBundlePerUnitError -> "缺每${item.purchaseUnit}包数"
                                            else -> packsPerUnitErrorText
                                        },
                                        tabularNums = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                    )
                                    PaperLabeledInput(
                                        label = "${item.purchaseUnit}数",
                                        value = quantityText,
                                        onValueChange = {
                                            val next = digitsOnly(it)
                                            if (next != quantityText) {
                                                commitFieldEdit(
                                                    nextQuantityText = next,
                                                    nextSuspiciousSpecs = suspiciousSpecs - SpecField.QUANTITY,
                                                )
                                            }
                                        },
                                        placeholder = "1",
                                        isError = quantityError,
                                        errorText = quantityErrorText,
                                        tabularNums = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    // 商店标签 + 时间 + 总量行
                    val displayTime = effectiveDraft?.createdAt ?: formalQuote?.quotedAt ?: fallbackTime
                    val displayStore = effectiveDraft?.store ?: formalQuote?.store
                    val metaParts = buildList {
                        add(formatQuoteTime(displayTime))
                        if (okUnitPrice != null) {
                            add(formatTotalAmount(okUnitPrice.totalAmount, item.basis, item.category))
                        }
                    }.joinToString(" · ")

                    Row(
                        modifier = Modifier.padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        displayStore?.takeIf { it.isNotBlank() }?.let { store ->
                            PaperStoreTag(name = store)
                        }
                        Text(
                            text = metaParts,
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 13.sp,
                            color = PaperTokens.MutedForeground,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }

                // 「证据」区（点击进入新品核查页 U5-verify）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 32.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PaperSectionHeader(icon = PcIconName.CHECK, title = "证据")
                        Spacer(Modifier.weight(1f))
                        if (!isQaMode) {
                            Row(
                                modifier = Modifier
                                    .padding(bottom = 10.dp)
                                    .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                    .clickable(role = Role.Button, onClick = onOpenEvidenceVerify)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "核查",
                                    fontFamily = PaperTokens.UiFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = PaperTokens.Primary,
                                )
                                PcIcon(
                                    name = PcIconName.CHEVRON_RIGHT,
                                    size = 14.dp,
                                    tint = PaperTokens.Primary,
                                )
                            }
                        }
                    }
                    EvidenceSectionList(
                        category = item.category,
                        evidence = detail.evidence,
                        onOpenVerify = if (!isQaMode) onOpenEvidenceVerify else null,
                    )
                }

                // R3：底部留出悬浮操作栏 + 系统导航栏高度，保证最后一行可完整滚到栏上方
                Spacer(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .height(bottomClearance),
                )
            }
        }

        // 底部悬浮玻璃操作条（复制链接 + 去买）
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
                PaperButton(
                    onClick = { link?.let(onCopyLink) },
                    primary = false,
                    enabled = link != null,
                    height = 48.dp,
                    horizontalPadding = 18.dp,
                ) {
                    Text(
                        text = "复制链接",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = PaperTokens.Foreground,
                    )
                }
                PaperButton(
                    onClick = { link?.let(onOpenLink) },
                    primary = true,
                    enabled = link != null,
                    height = 48.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "去买",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        color = PaperTokens.PrimaryForeground,
                    )
                    PcIcon(
                        name = PcIconName.EXTERNAL,
                        size = 16.dp,
                        tint = PaperTokens.PrimaryForeground,
                    )
                }
            }
        }
    }
}

@Composable
private fun SlotCapsule(
    useAlternate: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(11.dp))
            .background(PaperTokens.Muted)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        CapsuleTab(text = "首选", selected = !useAlternate, onClick = { onSelect(false) })
        CapsuleTab(text = "备用", selected = useAlternate, onClick = { onSelect(true) })
    }
}

@Composable
private fun CapsuleTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(PaperTokens.RadiusMd)
    Box(
        modifier = Modifier
            .height(28.dp)
            .then(
                if (selected) {
                    Modifier
                        .shadow(1.dp, shape, ambientColor = Color(0x14141413), spotColor = Color(0x14141413))
                        .clip(shape)
                        .background(PaperTokens.Card)
                } else {
                    Modifier.clip(shape)
                }
            )
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontFamily = PaperTokens.UiFont,
            fontSize = 13.sp,
            color = if (selected) PaperTokens.Foreground else PaperTokens.SubtleForeground,
        )
    }
}

@Composable
private fun EvidenceBadge(
    summary: EvidenceSummary,
    onClick: (() -> Unit)? = null,
) {
    val (icon, color) = when (summary) {
        EvidenceSummary.VERIFIED -> PcIconName.OK to PaperTokens.Success
        EvidenceSummary.PARTIAL, EvidenceSummary.UNKNOWN -> PcIconName.WARNING to PaperTokens.Warning
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(PaperTokens.RadiusSm))
            .then(
                if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier
            )
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PcIcon(name = icon, size = 16.dp, tint = color)
        Text(
            text = summary.label(),
            fontFamily = PaperTokens.UiFont,
            fontSize = 13.sp,
            color = color,
        )
    }
}

@Composable
private fun NoGoodLineHero(
    unitPrice: BigDecimal?,
    unitSuffix: String,
    onSetGoodLine: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (unitPrice != null) "¥${formatUnitPrice(unitPrice)}" else "¥—",
                fontFamily = PaperTokens.DisplayFont,
                fontWeight = FontWeight.Normal,
                fontSize = 44.sp,
                lineHeight = 46.sp,
                letterSpacing = (-0.8).sp,
                color = if (unitPrice != null) PaperTokens.Foreground else PaperTokens.Faint,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                text = unitSuffix,
                fontFamily = PaperTokens.UiFont,
                fontSize = 13.sp,
                color = PaperTokens.MutedForeground,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        PaperButton(
            onClick = onSetGoodLine,
            primary = false,
            height = 40.dp,
            horizontalPadding = 16.dp,
        ) {
            Text(
                text = "设好价线",
                fontFamily = PaperTokens.UiFont,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = PaperTokens.Foreground,
            )
        }
    }
}

@Composable
private fun VerdictHero(
    verdict: Verdict?,
    unitPrice: BigDecimal?,
    priceSuspicious: Boolean,
    goodLine: BigDecimal,
    unitSuffix: String,
) {
    val heroText = verdict?.label() ?: "?"
    val heroColor = when (verdict) {
        Verdict.STOCK_UP -> PaperTokens.Success
        Verdict.BUY -> PaperTokens.Info
        Verdict.WAIT -> PaperTokens.Warning
        null -> PaperTokens.Faint
    }
    val validDisplayPrice = if (unitPrice != null && !priceSuspicious) unitPrice else null
    val delta = validDisplayPrice?.let { formatDeltaVsGood(it, goodLine) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = heroText,
            fontFamily = PaperTokens.DisplayFont,
            fontWeight = FontWeight.Normal,
            fontSize = 112.sp,
            lineHeight = 104.sp,
            color = heroColor,
        )
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (validDisplayPrice != null) "¥${formatUnitPrice(validDisplayPrice)}" else "¥—",
                    fontFamily = PaperTokens.DisplayFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 40.sp,
                    lineHeight = 40.sp,
                    letterSpacing = (-0.8).sp,
                    color = if (validDisplayPrice != null) PaperTokens.Foreground else PaperTokens.Faint,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
                Text(
                    text = unitSuffix,
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 13.sp,
                    color = PaperTokens.MutedForeground,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            if (delta != null) {
                val deltaColor = when {
                    delta.second -> PaperTokens.Success
                    verdict == Verdict.WAIT -> PaperTokens.Warning
                    else -> PaperTokens.MutedForeground
                }
                Text(
                    text = delta.first,
                    fontFamily = PaperTokens.UiFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    color = deltaColor,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

@Composable
private fun PriceRuler(
    unitPrice: BigDecimal?,
    verdict: Verdict?,
    goodLine: BigDecimal,
    usual: BigDecimal?,
    modifier: Modifier = Modifier,
) {
    val hasThreeSegments = usual != null && usual > goodLine
    val goodSplit = if (hasThreeSegments) 0.4375f else 0.50f
    val usualSplit = if (hasThreeSegments) 0.7375f else 1.0f

    val targetDotPos = unitPrice?.let { computeRulerPosition(it, goodLine, usual) }
    val animatedPos by animateFloatAsState(
        targetValue = targetDotPos ?: goodSplit,
        animationSpec = tween(PaperTokens.DurationBase, easing = PaperTokens.EaseStandard),
        label = "rulerDot",
    )

    val activeColor = when (verdict) {
        Verdict.STOCK_UP -> PaperTokens.Success
        Verdict.BUY -> PaperTokens.Info
        Verdict.WAIT -> PaperTokens.Warning
        null -> PaperTokens.Accent
    }

    val desc = buildString {
        append("价尺：好价线 ¥${formatUnitPrice(goodLine)}")
        if (hasThreeSegments) append("，常价 ¥${formatUnitPrice(usual!!)}")
        if (unitPrice != null) append("，这次 ¥${formatUnitPrice(unitPrice)}")
    }

    Column(
        modifier = modifier.semantics { contentDescription = desc },
    ) {
        // 上方区段文字
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.weight(goodSplit), contentAlignment = Alignment.Center) {
                Text(
                    text = "囤",
                    fontFamily = PaperTokens.UiFont,
                    fontWeight = if (verdict == Verdict.STOCK_UP) FontWeight.Medium else FontWeight.Normal,
                    fontSize = 13.sp,
                    color = if (verdict == Verdict.STOCK_UP) PaperTokens.Success else PaperTokens.MutedForeground,
                )
            }
            if (hasThreeSegments) {
                Box(modifier = Modifier.weight(usualSplit - goodSplit), contentAlignment = Alignment.Center) {
                    Text(
                        text = "买",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = if (verdict == Verdict.BUY) FontWeight.Medium else FontWeight.Normal,
                        fontSize = 13.sp,
                        color = if (verdict == Verdict.BUY) PaperTokens.Info else PaperTokens.MutedForeground,
                    )
                }
                Box(modifier = Modifier.weight(1f - usualSplit), contentAlignment = Alignment.Center) {
                    Text(
                        text = "等",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = if (verdict == Verdict.WAIT) FontWeight.Medium else FontWeight.Normal,
                        fontSize = 13.sp,
                        color = if (verdict == Verdict.WAIT) PaperTokens.Warning else PaperTokens.MutedForeground,
                    )
                }
            } else {
                Box(modifier = Modifier.weight(1f - goodSplit), contentAlignment = Alignment.Center) {
                    Text(
                        text = "买",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = if (verdict == Verdict.BUY) FontWeight.Medium else FontWeight.Normal,
                        fontSize = 13.sp,
                        color = if (verdict == Verdict.BUY) PaperTokens.Info else PaperTokens.MutedForeground,
                    )
                }
            }
        }

        // 轨道 + 当前价圆点
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .height(22.dp),
        ) {
            val trackH = 8.dp.toPx()
            val trackTop = (size.height - trackH) / 2f
            val gap = 4.dp.toPx()
            val radius = CornerRadius(trackH / 2f, trackH / 2f)

            val seg1W = (size.width * goodSplit - gap / 2f).coerceAtLeast(0f)
            val seg1Color = if (verdict == Verdict.STOCK_UP) activeColor.copy(alpha = 0.34f) else PaperTokens.Accent
            val seg1Path = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = 0f,
                        top = trackTop,
                        right = seg1W,
                        bottom = trackTop + trackH,
                        topLeftCornerRadius = radius,
                        bottomLeftCornerRadius = radius,
                        topRightCornerRadius = CornerRadius.Zero,
                        bottomRightCornerRadius = CornerRadius.Zero,
                    )
                )
            }
            drawPath(path = seg1Path, color = seg1Color)

            if (hasThreeSegments) {
                val seg2Start = size.width * goodSplit + gap / 2f
                val seg2W = (size.width * (usualSplit - goodSplit) - gap).coerceAtLeast(0f)
                val seg2Color = if (verdict == Verdict.BUY) activeColor.copy(alpha = 0.34f) else PaperTokens.Accent
                drawRect(
                    color = seg2Color,
                    topLeft = Offset(seg2Start, trackTop),
                    size = Size(seg2W, trackH),
                )

                val seg3Start = size.width * usualSplit + gap / 2f
                val seg3Color = if (verdict == Verdict.WAIT) activeColor.copy(alpha = 0.34f) else PaperTokens.Accent
                val seg3Path = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = seg3Start,
                            top = trackTop,
                            right = size.width,
                            bottom = trackTop + trackH,
                            topLeftCornerRadius = CornerRadius.Zero,
                            bottomLeftCornerRadius = CornerRadius.Zero,
                            topRightCornerRadius = radius,
                            bottomRightCornerRadius = radius,
                        )
                    )
                }
                drawPath(path = seg3Path, color = seg3Color)
            } else {
                val seg2Start = size.width * goodSplit + gap / 2f
                val seg2Color = if (verdict == Verdict.BUY) activeColor.copy(alpha = 0.34f) else PaperTokens.Accent
                val seg2Path = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = seg2Start,
                            top = trackTop,
                            right = size.width,
                            bottom = trackTop + trackH,
                            topLeftCornerRadius = CornerRadius.Zero,
                            bottomLeftCornerRadius = CornerRadius.Zero,
                            topRightCornerRadius = radius,
                            bottomRightCornerRadius = radius,
                        )
                    )
                }
                drawPath(path = seg2Path, color = seg2Color)
            }

            if (targetDotPos != null && verdict != null) {
                val cx = (size.width * animatedPos).coerceIn(11.dp.toPx(), size.width - 11.dp.toPx())
                val cy = size.height / 2f
                drawCircle(
                    color = PaperTokens.Background,
                    radius = 12.dp.toPx(),
                    center = Offset(cx, cy),
                )
                drawCircle(
                    color = activeColor,
                    radius = 9.dp.toPx(),
                    center = Offset(cx, cy),
                )
            }
        }

        // 下方刻度标签
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .height(18.dp),
        ) {
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.toPx() }
            val goodLabelX = (widthPx * goodSplit - with(density) { 42.dp.toPx() })
                .coerceIn(0f, (widthPx - with(density) { 96.dp.toPx() }).coerceAtLeast(0f))
            Text(
                text = "好价线 ¥${formatUnitPrice(goodLine)}",
                fontFamily = PaperTokens.UiFont,
                fontSize = 12.sp,
                color = PaperTokens.MutedForeground,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.offset { IntOffset(goodLabelX.roundToInt(), 0) },
            )
            if (hasThreeSegments) {
                val usualLabelX = (widthPx * usualSplit - with(density) { 26.dp.toPx() })
                    .coerceIn(0f, (widthPx - with(density) { 80.dp.toPx() }).coerceAtLeast(0f))
                Text(
                    text = "常价 ¥${formatUnitPrice(usual!!)}",
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 12.sp,
                    color = PaperTokens.MutedForeground,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.offset { IntOffset(usualLabelX.roundToInt(), 0) },
                )
            }
        }
    }
}

@Composable
private fun QuoteFieldsPrimaryRow(
    category: Category,
    basis: CompareBasis,
    priceText: String,
    onPriceChange: (String) -> Unit,
    priceError: Boolean,
    priceErrorText: String?,
    priceFocusRequester: FocusRequester,
    forcePriceFocusedVisual: Boolean,
    layersText: String,
    onLayersChange: (String) -> Unit,
    layersError: Boolean,
    layersErrorText: String?,
    pullsText: String,
    onPullsChange: (String) -> Unit,
    pullsError: Boolean,
    pullsErrorText: String?,
    packsText: String,
    onPacksChange: (String) -> Unit,
    packsError: Boolean,
    packsErrorText: String?,
    gramsText: String,
    onGramsChange: (String) -> Unit,
    gramsError: Boolean,
    gramsErrorText: String?,
    mlText: String,
    onMlChange: (String) -> Unit,
    mlError: Boolean,
    mlErrorText: String?,
    piecesText: String,
    onPiecesChange: (String) -> Unit,
    piecesError: Boolean,
    piecesErrorText: String?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PaperLabeledInput(
            label = "价格",
            value = priceText,
            onValueChange = onPriceChange,
            placeholder = "¥",
            prefix = "¥",
            isError = priceError,
            errorText = priceErrorText,
            tabularNums = true,
            forceFocusedVisual = forcePriceFocusedVisual,
            focusRequester = priceFocusRequester,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1.5f),
        )

        when (basis) {
            CompareBasis.PER_100_PULLS, CompareBasis.PER_SQUARE_METER_SINGLE_LAYER -> {
                PaperLabeledInput(
                    label = "层",
                    value = layersText,
                    onValueChange = onLayersChange,
                    isError = layersError,
                    errorText = layersErrorText,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                PaperLabeledInput(
                    label = "抽",
                    value = pullsText,
                    onValueChange = onPullsChange,
                    isError = pullsError,
                    errorText = pullsErrorText,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                PaperLabeledInput(
                    label = "包",
                    value = packsText,
                    onValueChange = onPacksChange,
                    isError = packsError,
                    errorText = packsErrorText,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            CompareBasis.PER_GRAM -> {
                PaperLabeledInput(
                    label = "克",
                    value = gramsText,
                    onValueChange = onGramsChange,
                    isError = gramsError,
                    errorText = gramsErrorText,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1.2f),
                )
                PaperLabeledInput(
                    label = "包",
                    value = packsText,
                    onValueChange = onPacksChange,
                    placeholder = "1",
                    isError = packsError,
                    errorText = packsErrorText,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(0.9f),
                )
            }
            CompareBasis.PER_ML -> {
                PaperLabeledInput(
                    label = "毫升",
                    value = mlText,
                    onValueChange = onMlChange,
                    isError = mlError,
                    errorText = mlErrorText,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1.2f),
                )
                PaperLabeledInput(
                    label = "瓶",
                    value = packsText,
                    onValueChange = onPacksChange,
                    placeholder = "1",
                    isError = packsError,
                    errorText = packsErrorText,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(0.9f),
                )
            }
            CompareBasis.PER_PIECE -> {
                PaperLabeledInput(
                    label = if (category == Category.APPLIANCE) "件" else "片",
                    value = piecesText,
                    onValueChange = onPiecesChange,
                    isError = piecesError,
                    errorText = piecesErrorText,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1.2f),
                )
                PaperLabeledInput(
                    label = "包",
                    value = packsText,
                    onValueChange = onPacksChange,
                    placeholder = "1",
                    isError = packsError,
                    errorText = packsErrorText,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(0.9f),
                )
            }
        }
    }
}

@Composable
private fun EvidenceSectionList(
    category: app.shengxin.core.Category,
    evidence: List<Evidence>,
    onOpenVerify: (() -> Unit)? = null,
) {
    val byType = evidence.filterNot { it.deleted }.associateBy { it.type }
    val ordered = evidenceTypesFor(category).map { type ->
        byType[type] ?: Evidence(
            id = "detail_placeholder_$type",
            updatedBy = "我",
            productId = "",
            type = type,
            status = EvidenceStatus.UNKNOWN,
            source = EvidenceSource.PACKAGING,
        )
    } + evidence.filterNot { it.deleted || it.type in evidenceTypesFor(category) }

    Column(modifier = Modifier.fillMaxWidth()) {
        ordered.forEachIndexed { idx, entry ->
            HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
            val (icon, tint, label) = when (entry.status) {
                EvidenceStatus.UNKNOWN -> Triple(PcIconName.WARNING, PaperTokens.Warning, "未知")
                EvidenceStatus.PENDING -> Triple(PcIconName.CLOCK, PaperTokens.Info, "待核")
                EvidenceStatus.VERIFIED -> Triple(PcIconName.OK, PaperTokens.Success, "已核")
            }
            val isPresetUnknown = isPresetUnknownEvidence(entry.source, entry.status)
            val extraNotes = formatEvidenceAdditionalNotes(entry.source, entry.status, entry.notes)
            val subText = buildList {
                entry.number?.takeIf { it.isNotBlank() }?.let(::add)
                if (entry.status == EvidenceStatus.VERIFIED) {
                    add(formatVerifiedEvidenceBadge(entry.source, entry.checkedBy, entry.checkedOn))
                } else {
                    if (isPresetUnknown) add("买到后拍包装核")
                    extraNotes?.let(::add)
                }
            }.joinToString(" · ").ifEmpty { "—" }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (onOpenVerify != null) Modifier.clickable(role = Role.Button, onClick = onOpenVerify)
                        else Modifier
                    )
                    .defaultMinSize(minHeight = 56.dp)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                PcIcon(name = icon, size = 18.dp, tint = tint)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.type,
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 15.sp,
                        color = PaperTokens.Foreground,
                    )
                    Text(
                        text = subText,
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 12.sp,
                        color = PaperTokens.MutedForeground,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
                Text(
                    text = label,
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 13.sp,
                    color = tint,
                )
                if (onOpenVerify != null) {
                    PcIcon(name = PcIconName.CHEVRON_RIGHT, size = 14.dp, tint = PaperTokens.Faint)
                }
            }
            if (idx == ordered.lastIndex) {
                HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
            }
        }
    }
}

@Composable
private fun PreviousQuoteHint(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        fontFamily = PaperTokens.UiFont,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = PaperTokens.MutedForeground,
        maxLines = 1,
        style = TextStyle(fontFeatureSettings = "tnum"),
        modifier = modifier,
    )
}

internal data class HeroDisplayState(
    val unitPrice: BigDecimal?,
    val verdict: Verdict?,
    val previousQuoteLine: String?,
)

internal fun resolveHeroDisplay(
    hasPendingDraft: Boolean,
    formalUnitPrice: BigDecimal?,
    goodLine: BigDecimal?,
    usual: BigDecimal?,
    basis: CompareBasis,
    category: Category? = null,
): HeroDisplayState {
    val formalVerdict = formalUnitPrice?.let { verdict(it, goodLine, usual) }
    return if (hasPendingDraft) {
        HeroDisplayState(
            unitPrice = null,
            verdict = null,
            previousQuoteLine = formatPreviousQuoteLine(formalUnitPrice, formalVerdict, basis, category),
        )
    } else {
        HeroDisplayState(
            unitPrice = formalUnitPrice,
            verdict = formalVerdict,
            previousQuoteLine = null,
        )
    }
}

internal fun formatPreviousQuoteLine(
    formalUnitPrice: BigDecimal?,
    formalVerdict: Verdict?,
    basis: CompareBasis,
    category: Category? = null,
): String? {
    if (formalUnitPrice == null) return null
    val base = "上次 ¥${formatUnitPrice(formalUnitPrice)}${basis.unitSuffix(category)}"
    return if (formalVerdict != null) "$base · ${formalVerdict.label()}" else base
}

internal fun buildDetailAlertMessage(
    hasDraft: Boolean,
    showPriceMissing: Boolean,
    priceSuspicious: Boolean,
    priceSuspiciousReason: String?,
    missingFields: Set<SpecField>,
    suspiciousSpecs: Map<SpecField, String>,
): String? {
    val missingNames = buildList {
        if (showPriceMissing) add("价格")
        missingFields.sortedBy { it.ordinal }.forEach { add(it.label()) }
    }
    val activeSuspicious = buildList<Pair<String, String?>> {
        if (priceSuspicious && !showPriceMissing) {
            add("价格" to priceSuspiciousReason?.trim()?.takeIf { it.isNotEmpty() })
        }
        suspiciousSpecs.entries
            .filter { (field, _) -> field !in missingFields }
            .sortedBy { it.key.ordinal }
            .forEach { (field, reason) ->
                add(field.label() to reason.trim().takeIf { it.isNotEmpty() })
            }
    }
    val suspiciousNames = activeSuspicious.map { it.first }

    val headlineParts = buildList {
        if (missingNames.isNotEmpty()) add("未识别到${missingNames.joinToString("、")}")
        if (suspiciousNames.isNotEmpty()) add("${suspiciousNames.joinToString("、")}待确认")
    }

    if (headlineParts.isEmpty()) {
        return if (hasDraft) "报价待确认" else null
    }

    if (missingNames.isEmpty() && activeSuspicious.size == 1) {
        val (name, reason) = activeSuspicious.single()
        return if (reason != null) "${name}待确认 · $reason" else "${name}待确认"
    }

    val headline = headlineParts.joinToString("；")
    val detailLines = activeSuspicious.mapNotNull { (name, reason) ->
        reason?.let { "$name：$it" }
    }
    return if (detailLines.isEmpty()) {
        headline
    } else {
        buildString {
            append(headline)
            detailLines.forEach { line ->
                append('\n')
                append(line)
            }
        }
    }
}

private fun clearSpecSuspicious(
    current: Map<SpecField, String>,
    field: SpecField,
    clearMissingPerUnit: Boolean,
): Map<SpecField, String> {
    var next = current - field
    if (clearMissingPerUnit && next[SpecField.QUANTITY]?.contains("包数") == true) {
        next = next - SpecField.QUANTITY
    }
    return next
}

private fun digitsOnly(raw: String): String = raw.filter { it.isDigit() }
