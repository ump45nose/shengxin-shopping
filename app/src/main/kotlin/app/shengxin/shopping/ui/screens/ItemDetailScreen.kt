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
import app.shengxin.core.CompareBasis
import app.shengxin.core.Evidence
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.Spec
import app.shengxin.core.SpecField
import app.shengxin.core.UnitPriceResult
import app.shengxin.core.Verdict
import app.shengxin.core.unitPrice
import app.shengxin.core.verdict
import app.shengxin.shopping.data.ItemDetailData
import app.shengxin.shopping.ui.components.PaperAlertBanner
import app.shengxin.shopping.ui.components.PaperButton
import app.shengxin.shopping.ui.components.PaperIconButton
import app.shengxin.shopping.ui.components.PaperLabeledInput
import app.shengxin.shopping.ui.components.PaperSectionHeader
import app.shengxin.shopping.ui.components.PaperStoreTag
import app.shengxin.shopping.ui.components.ProductThumbnail
import app.shengxin.shopping.ui.components.rememberLocalImageBitmap
import app.shengxin.shopping.ui.computeRulerPosition
import app.shengxin.shopping.ui.formatDeltaVsGood
import app.shengxin.shopping.ui.formatFenToYuan
import app.shengxin.shopping.ui.formatQuoteTime
import app.shengxin.shopping.ui.formatTotalAmount
import app.shengxin.shopping.ui.formatUnitPrice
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

@Composable
fun ItemDetailScreen(
    detail: ItemDetailData,
    focusToken: Int,
    isQaMode: Boolean = false,
    onBack: () -> Unit,
    onSwitchSlot: (Boolean) -> Unit,
    onEditItem: () -> Unit,
    onDeleteItem: () -> Unit,
    onCopyLink: (String) -> Unit,
    onOpenLink: (String) -> Unit,
    onUpdateDraft: (
        priceFen: Long?,
        priceSuspicious: Boolean,
        spec: Spec,
        suspiciousSpecFields: Map<SpecField, String>,
    ) -> Unit,
    onConfirmDraft: (
        priceFen: Long,
        spec: Spec,
        store: String?,
        link: String?,
    ) -> Unit,
    onDiscardDraft: () -> Unit,
    onSaveQuoteEdit: (
        existingQuoteId: String?,
        priceFen: Long,
        spec: Spec,
        store: String?,
        link: String?,
        screenshotPath: String?,
    ) -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = detail.item
    val useAlternate = detail.useAlternate
    val formalQuote = detail.latestQuote
    val activeDraft = detail.pendingDraft
    val draftTimestamp = activeDraft?.createdAt?.toEpochMilli() ?: 0L
    val stateKey = "${item.id}_${useAlternate}_${draftTimestamp}_${focusToken}"

    var activeQuoteId by remember(stateKey) { mutableStateOf(formalQuote?.id) }

    val initialSpec = activeDraft?.spec ?: formalQuote?.spec
    var priceText by remember(stateKey) {
        val initial = when {
            activeDraft != null -> activeDraft.priceFen?.takeIf { it > 0L }?.let(::formatFenToYuan).orEmpty()
            formalQuote != null && formalQuote.priceFen > 0L -> formatFenToYuan(formalQuote.priceFen)
            else -> ""
        }
        mutableStateOf(initial)
    }
    var layersText by remember(stateKey) { mutableStateOf(initialSpec?.layers?.toString().orEmpty()) }
    var pullsText by remember(stateKey) { mutableStateOf(initialSpec?.pulls?.toString().orEmpty()) }
    var packsText by remember(stateKey) { mutableStateOf(initialSpec?.packs?.toString().orEmpty()) }
    var packsPerUnitText by remember(stateKey) { mutableStateOf(initialSpec?.packsPerUnit?.toString().orEmpty()) }
    var quantityText by remember(stateKey) {
        mutableStateOf(
            initialSpec?.quantity?.takeIf {
                it > 1 || SpecField.QUANTITY in activeDraft?.suspiciousSpecFields.orEmpty()
            }?.toString().orEmpty()
        )
    }
    var lengthMmText by remember(stateKey) { mutableStateOf(initialSpec?.lengthMm?.toString().orEmpty()) }
    var widthMmText by remember(stateKey) { mutableStateOf(initialSpec?.widthMm?.toString().orEmpty()) }
    var gramsText by remember(stateKey) { mutableStateOf(initialSpec?.grams?.toString().orEmpty()) }
    var mlText by remember(stateKey) { mutableStateOf(initialSpec?.milliliters?.toString().orEmpty()) }
    var piecesText by remember(stateKey) { mutableStateOf(initialSpec?.pieces?.toString().orEmpty()) }

    var priceSuspicious by remember(stateKey) {
        mutableStateOf(activeDraft?.priceSuspicious == true)
    }
    val priceSuspiciousReason = remember(stateKey) { activeDraft?.priceSuspiciousReason }
    var suspiciousSpecs by remember(stateKey) {
        mutableStateOf(activeDraft?.suspiciousSpecFields.orEmpty())
    }
    var userEdited by remember(stateKey) { mutableStateOf(false) }

    // 草稿确认写入新 Quote 时，local_quote_drafts 与 quotes 两个 Room Flow 可能先后触发；
    // 当正式报价切换到新 id 且用户未手动输入时，同步表单字段到新正式报价。
    LaunchedEffect(formalQuote?.id, activeDraft?.createdAt) {
        if (activeDraft != null || formalQuote == null) return@LaunchedEffect
        if (activeQuoteId != formalQuote.id) {
            activeQuoteId = formalQuote.id
            if (!userEdited) {
                priceText = formalQuote.priceFen.takeIf { it > 0L }?.let(::formatFenToYuan).orEmpty()
                layersText = formalQuote.spec.layers?.toString().orEmpty()
                pullsText = formalQuote.spec.pulls?.toString().orEmpty()
                packsText = formalQuote.spec.packs?.toString().orEmpty()
                packsPerUnitText = formalQuote.spec.packsPerUnit?.toString().orEmpty()
                quantityText = formalQuote.spec.quantity?.takeIf { it > 1 }?.toString().orEmpty()
                lengthMmText = formalQuote.spec.lengthMm?.toString().orEmpty()
                widthMmText = formalQuote.spec.widthMm?.toString().orEmpty()
                gramsText = formalQuote.spec.grams?.toString().orEmpty()
                mlText = formalQuote.spec.milliliters?.toString().orEmpty()
                piecesText = formalQuote.spec.pieces?.toString().orEmpty()
                priceSuspicious = false
                suspiciousSpecs = emptyMap()
            }
        }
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

    // 草稿尚未确认或未填完时，结论与单位价按上一条正式报价显示，不被未确认草稿覆盖
    val formalOkPrice = formalQuote
        ?.takeIf { it.priceFen > 0L }
        ?.let { unitPrice(it.priceFen, it.spec, item.basis) as? UnitPriceResult.Ok }
        ?.value
    val heroUnitPrice = if (activeDraft != null) formalOkPrice else okUnitPrice?.value
    val heroVerdict = heroUnitPrice?.let { verdict(it, goodLine, usual) }

    val fromDraftOrEdit = activeDraft != null || userEdited
    val showPriceError = (fromDraftOrEdit && !validPrice) || priceSuspicious
    val showBundleRow = packsPerUnitText.isNotEmpty() ||
        (quantityText.toIntOrNull() ?: 0) > 1 ||
        SpecField.QUANTITY in suspiciousSpecs ||
        SpecField.PACKS_PER_UNIT in suspiciousSpecs
    val showBundlePerUnitError = suspiciousSpecs[SpecField.QUANTITY]?.contains("包数") == true &&
        packsPerUnitText.toIntOrNull() == null &&
        packsText.toIntOrNull() == null
    val hasUnresolvedSuspicious = priceSuspicious || suspiciousSpecs.isNotEmpty()

    val canConfirmDraft = activeDraft != null && validPrice && missingFields.isEmpty() && !showBundlePerUnitError

    val alertMessage = buildDetailAlertMessage(
        hasDraft = activeDraft != null,
        showPriceMissing = fromDraftOrEdit && !validPrice,
        priceSuspicious = priceSuspicious,
        priceSuspiciousReason = priceSuspiciousReason,
        missingFields = if (fromDraftOrEdit) missingFields else emptySet(),
        suspiciousSpecs = suspiciousSpecs,
    )

    val priceFocusRequester = remember(stateKey) { FocusRequester() }
    LaunchedEffect(stateKey) {
        if (!isQaMode && activeDraft != null && (!validPrice || priceSuspicious)) {
            delay(150)
            runCatching { priceFocusRequester.requestFocus() }
        }
    }

    // 草稿仅在价格与规格齐全且没有任何未解决可疑项后升级为正式 Quote；否则仅更新本机草稿表
    LaunchedEffect(userEdited, priceFen, currentSpec, priceSuspicious, suspiciousSpecs, draftTimestamp) {
        if (isQaMode || !userEdited) return@LaunchedEffect
        if (activeDraft != null) {
            delay(250)
            if (validPrice && missingFields.isEmpty() && !hasUnresolvedSuspicious && !showBundlePerUnitError) {
                onConfirmDraft(priceFen!!, currentSpec, activeDraft.store, activeDraft.link)
            } else {
                onUpdateDraft(priceFen, priceSuspicious, currentSpec, suspiciousSpecs)
            }
        } else if (validPrice && missingFields.isEmpty()) {
            delay(200)
            onSaveQuoteEdit(
                activeQuoteId ?: formalQuote?.id,
                priceFen!!,
                currentSpec,
                formalQuote?.store,
                formalQuote?.link,
                detail.screenshotPath,
            )
        }
    }

    var menuExpanded by remember { mutableStateOf(false) }
    val activeScreenshotPath = activeDraft?.screenshotPath ?: detail.screenshotPath
    val shotBitmap = rememberLocalImageBitmap(activeScreenshotPath, maxDim = 360)
    val link = activeDraft?.link ?: formalQuote?.link

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PaperTokens.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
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
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 104.dp),
            ) {
                // 商品头：64dp 主图 + 28sp 衬线名称
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ProductThumbnail(
                        imagePath = detail.activeProduct?.image ?: detail.preferredProduct?.image,
                        category = item.category,
                        size = 64.dp,
                        cornerRadius = PaperTokens.RadiusLg,
                    )
                    Text(
                        text = item.name,
                        fontFamily = PaperTokens.DisplayFont,
                        fontWeight = FontWeight.Normal,
                        fontSize = 28.sp,
                        lineHeight = 33.sp,
                        color = PaperTokens.Foreground,
                    )
                }

                // 首选 / 备用 胶囊 + 证据状态汇总
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SlotCapsule(
                        useAlternate = useAlternate,
                        onSelect = onSwitchSlot,
                    )
                    Spacer(Modifier.weight(1f))
                    EvidenceBadge(summary = detail.evidenceSummary)
                }

                // 识别失败 / 可疑出错条（U3-manual / 草稿待确认）
                if (alertMessage != null) {
                    PaperAlertBanner(
                        message = alertMessage,
                        actionLabel = if (!isQaMode && canConfirmDraft) "确认" else null,
                        onAction = if (!isQaMode && canConfirmDraft) {
                            {
                                priceSuspicious = false
                                suspiciousSpecs = emptyMap()
                                onConfirmDraft(
                                    priceFen!!,
                                    currentSpec,
                                    activeDraft?.store,
                                    activeDraft?.link,
                                )
                            }
                        } else null,
                        secondaryActionLabel = if (!isQaMode && activeDraft != null) "放弃" else null,
                        onSecondaryAction = if (!isQaMode && activeDraft != null) {
                            onDiscardDraft
                        } else null,
                        modifier = Modifier.padding(top = 20.dp),
                    )
                }

                // 主结论区 + 价尺（草稿未完成时按上一条正式报价显示）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (alertMessage != null) 24.dp else 28.dp),
                ) {
                    if (goodLine == null) {
                        // C2.3：没设好价线时只显示单位价和「设好价线」，不出囤/买/等
                        NoGoodLineHero(
                            unitPrice = heroUnitPrice,
                            unitSuffix = item.basis.unitSuffix(),
                            onSetGoodLine = onEditItem,
                        )
                    } else {
                        VerdictHero(
                            verdict = heroVerdict,
                            unitPrice = heroUnitPrice,
                            priceSuspicious = false,
                            goodLine = goodLine,
                            unitSuffix = item.basis.unitSuffix(),
                        )
                        PriceRuler(
                            unitPrice = heroUnitPrice,
                            verdict = heroVerdict,
                            goodLine = goodLine,
                            usual = usual,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 28.dp),
                        )
                    }
                }

                // 「这次」可编辑报价区（草稿存在时编辑草稿，确认后升级为正式报价）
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
                        if (!isQaMode && activeDraft != null) {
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
                                basis = item.basis,
                                priceText = priceText,
                                onPriceChange = {
                                    if (it != priceText) {
                                        priceText = it
                                        priceSuspicious = false
                                        userEdited = true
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
                                        layersText = next
                                        suspiciousSpecs = suspiciousSpecs - SpecField.LAYERS
                                        userEdited = true
                                    }
                                },
                                layersError = layersError,
                                layersErrorText = layersErrorText,
                                pullsText = pullsText,
                                onPullsChange = {
                                    val next = digitsOnly(it)
                                    if (next != pullsText) {
                                        pullsText = next
                                        suspiciousSpecs = suspiciousSpecs - SpecField.PULLS
                                        userEdited = true
                                    }
                                },
                                pullsError = pullsError,
                                pullsErrorText = pullsErrorText,
                                packsText = packsText,
                                onPacksChange = {
                                    val next = digitsOnly(it)
                                    if (next != packsText) {
                                        packsText = next
                                        suspiciousSpecs = clearSpecSuspicious(
                                            suspiciousSpecs,
                                            SpecField.PACKS,
                                            clearMissingPerUnit = next.isNotEmpty(),
                                        )
                                        userEdited = true
                                    }
                                },
                                packsError = packsError,
                                packsErrorText = packsErrorText,
                                gramsText = gramsText,
                                onGramsChange = {
                                    val next = digitsOnly(it)
                                    if (next != gramsText) {
                                        gramsText = next
                                        suspiciousSpecs = suspiciousSpecs - SpecField.GRAMS
                                        userEdited = true
                                    }
                                },
                                gramsError = gramsError,
                                gramsErrorText = gramsErrorText,
                                mlText = mlText,
                                onMlChange = {
                                    val next = digitsOnly(it)
                                    if (next != mlText) {
                                        mlText = next
                                        suspiciousSpecs = suspiciousSpecs - SpecField.MILLILITERS
                                        userEdited = true
                                    }
                                },
                                mlError = mlError,
                                mlErrorText = mlErrorText,
                                piecesText = piecesText,
                                onPiecesChange = {
                                    val next = digitsOnly(it)
                                    if (next != piecesText) {
                                        piecesText = next
                                        suspiciousSpecs = suspiciousSpecs - SpecField.PIECES
                                        userEdited = true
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
                                                lengthMmText = next
                                                suspiciousSpecs = suspiciousSpecs - SpecField.LENGTH_MM
                                                userEdited = true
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
                                                widthMmText = next
                                                suspiciousSpecs = suspiciousSpecs - SpecField.WIDTH_MM
                                                userEdited = true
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
                                                packsPerUnitText = next
                                                suspiciousSpecs = clearSpecSuspicious(
                                                    suspiciousSpecs,
                                                    SpecField.PACKS_PER_UNIT,
                                                    clearMissingPerUnit = next.isNotEmpty(),
                                                )
                                                userEdited = true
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
                                                quantityText = next
                                                suspiciousSpecs = suspiciousSpecs - SpecField.QUANTITY
                                                userEdited = true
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
                    val displayTime = activeDraft?.createdAt ?: formalQuote?.quotedAt ?: Instant.now()
                    val displayStore = activeDraft?.store ?: formalQuote?.store
                    val metaParts = buildList {
                        add(formatQuoteTime(displayTime))
                        if (okUnitPrice != null) {
                            add(formatTotalAmount(okUnitPrice.totalAmount, item.basis))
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

                // 「证据」区（阶段 1 默认显示「未知」）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 32.dp),
                ) {
                    PaperSectionHeader(icon = PcIconName.CHECK, title = "证据")
                    EvidenceSectionList(evidence = detail.evidence)
                }
            }
        }

        // 底部悬浮玻璃操作条（复制链接 + 去买）
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(12.dp)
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
private fun EvidenceBadge(summary: EvidenceSummary) {
    val (icon, color) = when (summary) {
        EvidenceSummary.VERIFIED -> PcIconName.OK to PaperTokens.Success
        EvidenceSummary.PARTIAL, EvidenceSummary.UNKNOWN -> PcIconName.WARNING to PaperTokens.Warning
    }
    Row(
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
                    label = "片",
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
private fun EvidenceSectionList(evidence: List<Evidence>) {
    if (evidence.isEmpty()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                PcIcon(name = PcIconName.WARNING, size = 18.dp, tint = PaperTokens.Warning)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "安全证据",
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 15.sp,
                        color = PaperTokens.Foreground,
                    )
                    Text(
                        text = "—",
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 12.sp,
                        color = PaperTokens.MutedForeground,
                    )
                }
                Text(
                    text = "未知",
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 13.sp,
                    color = PaperTokens.Warning,
                )
            }
            HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
        }
        return
    }

    val sorted = evidence.sortedBy {
        when (it.status) {
            EvidenceStatus.UNKNOWN -> 0
            EvidenceStatus.PENDING -> 1
            EvidenceStatus.VERIFIED -> 2
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        sorted.forEachIndexed { idx, entry ->
            HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
            val (icon, tint, label) = when (entry.status) {
                EvidenceStatus.UNKNOWN -> Triple(PcIconName.WARNING, PaperTokens.Warning, "未知")
                EvidenceStatus.PENDING -> Triple(PcIconName.CLOCK, PaperTokens.Info, "待核")
                EvidenceStatus.VERIFIED -> Triple(PcIconName.OK, PaperTokens.Success, "已核")
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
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
                        text = entry.number ?: "—",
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
            }
            if (idx == sorted.lastIndex) {
                HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
            }
        }
    }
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
        return if (hasDraft) "新报价待确认" else null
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
