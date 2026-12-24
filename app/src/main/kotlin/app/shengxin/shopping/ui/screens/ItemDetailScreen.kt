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
import app.shengxin.core.ParsedQuote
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
    useAlternate: Boolean,
    incomingParse: ParsedQuote?,
    focusToken: Int,
    isQaMode: Boolean = false,
    onBack: () -> Unit,
    onSwitchSlot: (Boolean) -> Unit,
    onEditItem: () -> Unit,
    onDeleteItem: () -> Unit,
    onCopyLink: (String) -> Unit,
    onOpenLink: (String) -> Unit,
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
    val quote = detail.latestQuote
    val stateKey = "${item.id}_${useAlternate}_${focusToken}"
    var activeQuoteId by remember(stateKey) { mutableStateOf(quote?.id) }
    LaunchedEffect(quote?.id) {
        if (quote?.id != null && activeQuoteId == null) {
            activeQuoteId = quote.id
        }
    }

    var priceText by remember(stateKey) {
        val initial = when {
            incomingParse != null -> incomingParse.price?.value?.let(::formatFenToYuan).orEmpty()
            quote != null && quote.priceFen > 0L -> formatFenToYuan(quote.priceFen)
            else -> ""
        }
        mutableStateOf(initial)
    }
    var layersText by remember(stateKey) { mutableStateOf(quote?.spec?.layers?.toString().orEmpty()) }
    var pullsText by remember(stateKey) { mutableStateOf(quote?.spec?.pulls?.toString().orEmpty()) }
    var packsText by remember(stateKey) { mutableStateOf(quote?.spec?.packs?.toString().orEmpty()) }
    var packsPerUnitText by remember(stateKey) { mutableStateOf(quote?.spec?.packsPerUnit?.toString().orEmpty()) }
    var quantityText by remember(stateKey) {
        mutableStateOf(quote?.spec?.quantity?.takeIf { it > 1 || incomingParse?.spec?.get(SpecField.QUANTITY)?.suspicious == true }?.toString().orEmpty())
    }
    var lengthMmText by remember(stateKey) { mutableStateOf(quote?.spec?.lengthMm?.toString().orEmpty()) }
    var widthMmText by remember(stateKey) { mutableStateOf(quote?.spec?.widthMm?.toString().orEmpty()) }
    var gramsText by remember(stateKey) { mutableStateOf(quote?.spec?.grams?.toString().orEmpty()) }
    var mlText by remember(stateKey) { mutableStateOf(quote?.spec?.milliliters?.toString().orEmpty()) }
    var piecesText by remember(stateKey) { mutableStateOf(quote?.spec?.pieces?.toString().orEmpty()) }

    var priceSuspicious by remember(stateKey) {
        mutableStateOf(incomingParse?.price?.suspicious == true)
    }
    val priceSuspiciousReason = remember(stateKey) { incomingParse?.price?.reason }
    var bundleSuspicious by remember(stateKey) {
        mutableStateOf(incomingParse?.spec?.get(SpecField.QUANTITY)?.suspicious == true)
    }
    var userEdited by remember(stateKey) { mutableStateOf(false) }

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
    val computedVerdict = if (okUnitPrice != null && !priceSuspicious) {
        verdict(okUnitPrice.value, goodLine, usual)
    } else {
        null
    }

    val fromShareOrEdit = incomingParse != null || userEdited
    val showPriceError = (fromShareOrEdit && !validPrice) || priceSuspicious
    val showBundleRow = packsPerUnitText.isNotEmpty() ||
        (quantityText.toIntOrNull() ?: 0) > 1 ||
        bundleSuspicious
    val showBundlePerUnitError = bundleSuspicious && packsPerUnitText.toIntOrNull() == null && packsText.toIntOrNull() == null

    val alertMessage = buildDetailAlertMessage(
        showPriceMissing = fromShareOrEdit && !validPrice,
        priceSuspicious = priceSuspicious,
        priceSuspiciousReason = priceSuspiciousReason,
        missingFields = if (fromShareOrEdit) missingFields else emptySet(),
        bundleSuspicious = showBundlePerUnitError,
    )

    val priceFocusRequester = remember(stateKey) { FocusRequester() }
    LaunchedEffect(stateKey) {
        if (!isQaMode && incomingParse != null && (!validPrice || priceSuspicious)) {
            delay(150)
            runCatching { priceFocusRequester.requestFocus() }
        }
    }

    // 实时落库防抖：用户改价格或规格后立即持久化到 Room（满足 C2.5）
    LaunchedEffect(userEdited, priceFen, currentSpec) {
        if (!isQaMode && userEdited) {
            delay(160)
            onSaveQuoteEdit(
                activeQuoteId ?: quote?.id,
                priceFen ?: 0L,
                currentSpec,
                quote?.store,
                quote?.link,
                detail.screenshotPath,
            )
        }
    }

    var menuExpanded by remember { mutableStateOf(false) }
    val shotBitmap = rememberLocalImageBitmap(detail.screenshotPath, maxDim = 360)
    val link = quote?.link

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

                // 识别失败 / 可疑出错条（U3-manual）
                if (alertMessage != null) {
                    PaperAlertBanner(
                        message = alertMessage,
                        actionLabel = if (priceSuspicious && validPrice) "确认" else null,
                        onAction = if (priceSuspicious && validPrice) {
                            { priceSuspicious = false }
                        } else null,
                        modifier = Modifier.padding(top = 20.dp),
                    )
                }

                // 主结论区 + 价尺
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (alertMessage != null) 24.dp else 28.dp),
                ) {
                    if (goodLine == null) {
                        // C2.3：没设好价线时只显示单位价和「设好价线」，不出囤/买/等
                        NoGoodLineHero(
                            unitPrice = okUnitPrice?.value,
                            unitSuffix = item.basis.unitSuffix(),
                            onSetGoodLine = onEditItem,
                        )
                    } else {
                        VerdictHero(
                            verdict = computedVerdict,
                            unitPrice = okUnitPrice?.value,
                            priceSuspicious = priceSuspicious,
                            goodLine = goodLine,
                            unitSuffix = item.basis.unitSuffix(),
                        )
                        PriceRuler(
                            unitPrice = if (!priceSuspicious) okUnitPrice?.value else null,
                            verdict = computedVerdict,
                            goodLine = goodLine,
                            usual = usual,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 28.dp),
                        )
                    }
                }

                // 「这次」可编辑报价区
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 32.dp),
                ) {
                    PaperSectionHeader(icon = PcIconName.TAG, title = "这次")

                    val hasAnyError = showPriceError ||
                        (fromShareOrEdit && missingFields.isNotEmpty()) ||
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
                                    priceText = it
                                    priceSuspicious = false
                                    userEdited = true
                                },
                                priceError = showPriceError,
                                priceErrorText = when {
                                    priceSuspicious -> "待确认"
                                    fromShareOrEdit && !validPrice -> "未识别"
                                    else -> null
                                },
                                priceFocusRequester = priceFocusRequester,
                                forcePriceFocusedVisual = isQaMode && showPriceError,
                                layersText = layersText,
                                onLayersChange = { layersText = digitsOnly(it); userEdited = true },
                                layersError = fromShareOrEdit && SpecField.LAYERS in missingFields,
                                pullsText = pullsText,
                                onPullsChange = { pullsText = digitsOnly(it); userEdited = true },
                                pullsError = fromShareOrEdit && SpecField.PULLS in missingFields,
                                packsText = packsText,
                                onPacksChange = {
                                    packsText = digitsOnly(it)
                                    if (packsText.isNotEmpty()) bundleSuspicious = false
                                    userEdited = true
                                },
                                packsError = fromShareOrEdit && SpecField.PACKS in missingFields,
                                gramsText = gramsText,
                                onGramsChange = { gramsText = digitsOnly(it); userEdited = true },
                                gramsError = fromShareOrEdit && SpecField.GRAMS in missingFields,
                                mlText = mlText,
                                onMlChange = { mlText = digitsOnly(it); userEdited = true },
                                mlError = fromShareOrEdit && SpecField.MILLILITERS in missingFields,
                                piecesText = piecesText,
                                onPiecesChange = { piecesText = digitsOnly(it); userEdited = true },
                                piecesError = fromShareOrEdit && SpecField.PIECES in missingFields,
                            )

                            if (item.basis == CompareBasis.PER_SQUARE_METER_SINGLE_LAYER) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    PaperLabeledInput(
                                        label = "长(mm)",
                                        value = lengthMmText,
                                        onValueChange = { lengthMmText = digitsOnly(it); userEdited = true },
                                        isError = fromShareOrEdit && SpecField.LENGTH_MM in missingFields,
                                        errorText = if (fromShareOrEdit && SpecField.LENGTH_MM in missingFields) "未识别" else null,
                                        tabularNums = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                    )
                                    PaperLabeledInput(
                                        label = "宽(mm)",
                                        value = widthMmText,
                                        onValueChange = { widthMmText = digitsOnly(it); userEdited = true },
                                        isError = fromShareOrEdit && SpecField.WIDTH_MM in missingFields,
                                        errorText = if (fromShareOrEdit && SpecField.WIDTH_MM in missingFields) "未识别" else null,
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
                                            packsPerUnitText = digitsOnly(it)
                                            if (packsPerUnitText.isNotEmpty()) bundleSuspicious = false
                                            userEdited = true
                                        },
                                        isError = showBundlePerUnitError || (fromShareOrEdit && SpecField.PACKS_PER_UNIT in missingFields),
                                        errorText = if (showBundlePerUnitError) "缺每提包数" else null,
                                        tabularNums = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                    )
                                    PaperLabeledInput(
                                        label = "${item.purchaseUnit}数",
                                        value = quantityText,
                                        onValueChange = {
                                            quantityText = digitsOnly(it)
                                            userEdited = true
                                        },
                                        placeholder = "1",
                                        tabularNums = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    // 商店标签 + 时间 + 总量行
                    val metaParts = buildList {
                        add(formatQuoteTime(quote?.quotedAt ?: Instant.now()))
                        if (okUnitPrice != null) {
                            add(formatTotalAmount(okUnitPrice.totalAmount, item.basis))
                        }
                    }.joinToString(" · ")

                    Row(
                        modifier = Modifier.padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        quote?.store?.takeIf { it.isNotBlank() }?.let { store ->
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
    pullsText: String,
    onPullsChange: (String) -> Unit,
    pullsError: Boolean,
    packsText: String,
    onPacksChange: (String) -> Unit,
    packsError: Boolean,
    gramsText: String,
    onGramsChange: (String) -> Unit,
    gramsError: Boolean,
    mlText: String,
    onMlChange: (String) -> Unit,
    mlError: Boolean,
    piecesText: String,
    onPiecesChange: (String) -> Unit,
    piecesError: Boolean,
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
                    errorText = if (layersError) "未识别" else null,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                PaperLabeledInput(
                    label = "抽",
                    value = pullsText,
                    onValueChange = onPullsChange,
                    isError = pullsError,
                    errorText = if (pullsError) "未识别" else null,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                PaperLabeledInput(
                    label = "包",
                    value = packsText,
                    onValueChange = onPacksChange,
                    isError = packsError,
                    errorText = if (packsError) "未识别" else null,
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
                    errorText = if (gramsError) "未识别" else null,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1.2f),
                )
                PaperLabeledInput(
                    label = "包",
                    value = packsText,
                    onValueChange = onPacksChange,
                    placeholder = "1",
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
                    errorText = if (mlError) "未识别" else null,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1.2f),
                )
                PaperLabeledInput(
                    label = "瓶",
                    value = packsText,
                    onValueChange = onPacksChange,
                    placeholder = "1",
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
                    errorText = if (piecesError) "未识别" else null,
                    tabularNums = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1.2f),
                )
                PaperLabeledInput(
                    label = "包",
                    value = packsText,
                    onValueChange = onPacksChange,
                    placeholder = "1",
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

private fun buildDetailAlertMessage(
    showPriceMissing: Boolean,
    priceSuspicious: Boolean,
    priceSuspiciousReason: String?,
    missingFields: Set<SpecField>,
    bundleSuspicious: Boolean,
): String? {
    val missingNames = buildList {
        if (showPriceMissing) add("价格")
        missingFields.forEach { add(it.label()) }
    }
    return when {
        missingNames.isNotEmpty() -> "未识别到${missingNames.joinToString("、")}"
        priceSuspicious -> priceSuspiciousReason?.let { "价格待确认 · $it" } ?: "价格待确认，请核对单品实付"
        bundleSuspicious -> "缺每提或每箱包数，请补充"
        else -> null
    }
}

private fun digitsOnly(raw: String): String = raw.filter { it.isDigit() }
