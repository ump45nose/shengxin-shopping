package app.shengxin.shopping.ui.screens

import android.app.DatePickerDialog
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Purchase
import app.shengxin.core.Spec
import app.shengxin.core.SpecField
import app.shengxin.core.UnitPriceResult
import app.shengxin.core.Verdict
import app.shengxin.core.priceLines
import app.shengxin.core.restockEstimate
import app.shengxin.core.unitPrice
import app.shengxin.core.verdict
import app.shengxin.shopping.data.ItemDetailData
import app.shengxin.shopping.ui.PurchasePrefill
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
import app.shengxin.shopping.ui.formatFenToYuan
import app.shengxin.shopping.ui.formatIntervalDays
import app.shengxin.shopping.ui.formatMonthDay
import app.shengxin.shopping.ui.formatSpecSummary
import app.shengxin.shopping.ui.formatUnitPrice
import app.shengxin.shopping.ui.label
import app.shengxin.shopping.ui.parseYuanToFen
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIcon
import app.shengxin.shopping.ui.theme.PcIconName
import app.shengxin.shopping.ui.unitSuffix
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.roundToInt

private val QUICK_STORES = listOf("京东自营", "京东", "山姆", "盒马", "淘宝", "天猫", "拼多多", "快乐猴")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PurchaseLogScreen(
    detail: ItemDetailData,
    initialUseAlternate: Boolean,
    prefill: PurchasePrefill?,
    actorNickname: String,
    onBack: () -> Unit,
    onSavePurchase: (
        useAlternate: Boolean,
        priceFen: Long,
        quantity: Int,
        date: LocalDate,
        store: String?,
        spec: Spec,
        onSaved: () -> Unit,
    ) -> Unit,
    onDeletePurchase: (String) -> Unit,
    onUpdateManualRestock: (LocalDate?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val item = detail.item
    val formKey = "${item.id}_${prefill?.hashCode() ?: 0}"

    var useAlternate by remember(formKey) { mutableStateOf(initialUseAlternate) }
    var productMenuExpanded by remember { mutableStateOf(false) }

    fun baseSpecForSlot(alt: Boolean): Spec {
        val quoteSpec = if (alt) detail.alternateLatestQuote?.spec else detail.preferredLatestQuote?.spec
        val prodSpec = if (alt) detail.alternateProduct?.spec else detail.preferredProduct?.spec
        val latestPurchaseSpec = detail.purchases.firstOrNull {
            val targetProdId = if (alt) item.alternateProductId else item.preferredProductId
            targetProdId != null && it.productId == targetProdId
        }?.spec ?: detail.purchases.firstOrNull()?.spec
        val chosen = quoteSpec?.takeIf { hasAnySpecValue(it) }
            ?: prodSpec?.takeIf { hasAnySpecValue(it) }
            ?: latestPurchaseSpec
            ?: Spec()
        return chosen.copy(quantity = null)
    }

    fun mergePrefillSpec(prefillSpec: Spec?, fallback: Spec): Spec {
        if (prefillSpec == null) return fallback
        return Spec(
            layers = prefillSpec.layers ?: fallback.layers,
            pulls = prefillSpec.pulls ?: fallback.pulls,
            packs = prefillSpec.packs ?: fallback.packs,
            packsPerUnit = prefillSpec.packsPerUnit ?: fallback.packsPerUnit,
            quantity = null,
            lengthMm = prefillSpec.lengthMm ?: fallback.lengthMm,
            widthMm = prefillSpec.widthMm ?: fallback.widthMm,
            grams = prefillSpec.grams ?: fallback.grams,
            milliliters = prefillSpec.milliliters ?: fallback.milliliters,
            pieces = prefillSpec.pieces ?: fallback.pieces,
        )
    }

    val initialMergedSpec = remember(formKey) {
        mergePrefillSpec(prefill?.spec, baseSpecForSlot(initialUseAlternate))
    }

    var priceText by remember(formKey) {
        mutableStateOf(prefill?.priceFen?.takeIf { it > 0L }?.let(::formatFenToYuan).orEmpty())
    }
    var priceSuspicious by remember(formKey) { mutableStateOf(prefill?.priceSuspicious == true) }
    var priceSuspiciousReason by remember(formKey) { mutableStateOf(prefill?.priceSuspiciousReason) }
    var quantityText by remember(formKey) {
        mutableStateOf((prefill?.quantity?.takeIf { it > 0 } ?: 1).toString())
    }
    var selectedDate by remember(formKey) { mutableStateOf(LocalDate.now()) }
    var storeText by remember(formKey) {
        val initialStore = prefill?.store
            ?: (if (initialUseAlternate) detail.alternateLatestQuote?.store else detail.preferredLatestQuote?.store)
            ?: detail.purchases.firstOrNull()?.store
            ?: ""
        mutableStateOf(initialStore)
    }
    var screenshotPath by remember(formKey) { mutableStateOf(prefill?.screenshotPath) }
    var suspiciousSpecs by remember(formKey) { mutableStateOf(prefill?.suspiciousSpecFields.orEmpty()) }

    var layersText by remember(formKey) { mutableStateOf(initialMergedSpec.layers?.toString().orEmpty()) }
    var pullsText by remember(formKey) { mutableStateOf(initialMergedSpec.pulls?.toString().orEmpty()) }
    var packsText by remember(formKey) {
        mutableStateOf((initialMergedSpec.packsPerUnit ?: initialMergedSpec.packs)?.toString().orEmpty())
    }
    var lengthMmText by remember(formKey) { mutableStateOf(initialMergedSpec.lengthMm?.toString().orEmpty()) }
    var widthMmText by remember(formKey) { mutableStateOf(initialMergedSpec.widthMm?.toString().orEmpty()) }
    var gramsText by remember(formKey) { mutableStateOf(initialMergedSpec.grams?.toString().orEmpty()) }
    var mlText by remember(formKey) { mutableStateOf(initialMergedSpec.milliliters?.toString().orEmpty()) }
    var piecesText by remember(formKey) { mutableStateOf(initialMergedSpec.pieces?.toString().orEmpty()) }

    var showStorePicker by remember { mutableStateOf(false) }
    var showSpecEditor by remember(formKey) {
        val missingInitial = unitPrice(100L, initialMergedSpec.copy(quantity = 1), item.basis) is UnitPriceResult.Missing
        mutableStateOf(missingInitial || prefill?.suspiciousSpecFields?.isNotEmpty() == true)
    }
    var submitAttempted by remember(formKey) { mutableStateOf(false) }
    var pendingDeletePurchase by remember { mutableStateOf<Purchase?>(null) }

    fun applySlotSpec(alt: Boolean) {
        val s = baseSpecForSlot(alt)
        layersText = s.layers?.toString().orEmpty()
        pullsText = s.pulls?.toString().orEmpty()
        packsText = (s.packsPerUnit ?: s.packs)?.toString().orEmpty()
        lengthMmText = s.lengthMm?.toString().orEmpty()
        widthMmText = s.widthMm?.toString().orEmpty()
        gramsText = s.grams?.toString().orEmpty()
        mlText = s.milliliters?.toString().orEmpty()
        piecesText = s.pieces?.toString().orEmpty()
        val slotStore = if (alt) detail.alternateLatestQuote?.store else detail.preferredLatestQuote?.store
        if (storeText.isBlank() && !slotStore.isNullOrBlank()) {
            storeText = slotStore
        }
    }

    val parsedPriceFen = parseYuanToFen(priceText)
    val validPrice = parsedPriceFen != null && parsedPriceFen > 0L
    val parsedQuantity = quantityText.toIntOrNull()
    val validQuantity = parsedQuantity != null && parsedQuantity > 0

    val baseSpec = remember(
        layersText, pullsText, packsText, lengthMmText, widthMmText, gramsText, mlText, piecesText,
    ) {
        Spec(
            layers = layersText.toIntOrNull(),
            pulls = pullsText.toIntOrNull(),
            packs = packsText.toIntOrNull(),
            quantity = null,
            lengthMm = lengthMmText.toIntOrNull(),
            widthMm = widthMmText.toIntOrNull(),
            grams = gramsText.toIntOrNull(),
            milliliters = mlText.toIntOrNull(),
            pieces = piecesText.toIntOrNull(),
        )
    }
    val effectiveSpec = remember(baseSpec, parsedQuantity) {
        baseSpec.copy(quantity = parsedQuantity?.takeIf { it > 0 } ?: 1)
    }
    val calcResult = unitPrice(parsedPriceFen ?: 0L, effectiveSpec, item.basis)
    val missingSpecFields = (calcResult as? UnitPriceResult.Missing)?.fields.orEmpty()
    val previewUnitPrice = if (validPrice && validQuantity) {
        (calcResult as? UnitPriceResult.Ok)?.value
    } else null

    val today = remember { LocalDate.now() }
    val previewPurchase = remember(
        previewUnitPrice, parsedPriceFen, parsedQuantity, selectedDate, effectiveSpec, storeText, useAlternate,
    ) {
        if (previewUnitPrice != null && parsedPriceFen != null && parsedQuantity != null && parsedQuantity > 0) {
            Purchase(
                id = "preview-purchase",
                updatedBy = actorNickname,
                itemId = item.id,
                productId = (if (useAlternate) item.alternateProductId else item.preferredProductId) ?: "preview-prod",
                spec = effectiveSpec,
                priceFen = parsedPriceFen,
                quantity = parsedQuantity,
                unitPrice = previewUnitPrice,
                date = selectedDate,
                store = storeText.trim().takeIf { it.isNotEmpty() },
                recordedBy = actorNickname,
            )
        } else null
    }

    val currentLines = detail.priceLines
    val previewLines = remember(detail.purchases, previewPurchase, item.manualGood, item.manualUsual) {
        if (previewPurchase != null) {
            priceLines(item.manualGood, item.manualUsual, detail.purchases + previewPurchase)
        } else {
            currentLines
        }
    }
    val displayLines = if (previewLines.goodLine != null) previewLines else currentLines
    val currentGoodLine = currentLines.goodLine
    val displayGoodLine = displayLines.goodLine
    val previousGoodLine = if (
        currentGoodLine != null &&
        displayGoodLine != null &&
        currentGoodLine.compareTo(displayGoodLine) != 0
    ) {
        currentGoodLine
    } else null

    val previewRestock = remember(detail.purchases, previewPurchase, item.manualRestock, today) {
        val list = if (previewPurchase != null) detail.purchases + previewPurchase else detail.purchases
        restockEstimate(list, item.manualRestock, today)
    }
    val displayRestock = previewRestock ?: detail.restockEstimate

    val rulerUnitPrice = previewUnitPrice ?: detail.purchases.firstOrNull()?.unitPrice
    val rulerVerdict = rulerUnitPrice?.let { verdict(it, displayLines.goodLine, displayLines.usual) }
    val previewVerdict = previewUnitPrice?.let { verdict(it, displayLines.goodLine, displayLines.usual) }

    val shotBitmap = rememberLocalImageBitmap(screenshotPath, maxDim = 320)

    val showPriceError = priceSuspicious || (submitAttempted && !validPrice)
    val showQuantityError = submitAttempted && !validQuantity
    val alertBannerMessage = buildPurchaseAlertMessage(
        priceSuspicious = priceSuspicious,
        priceSuspiciousReason = priceSuspiciousReason,
        submitAttempted = submitAttempted,
        validPrice = validPrice,
        validQuantity = validQuantity,
        missingSpecFields = missingSpecFields,
        suspiciousSpecs = suspiciousSpecs,
    )

    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val bottomClearance = if (bottomBarHeightPx > 0) {
        with(density) { bottomBarHeightPx.toDp() } + 20.dp
    } else {
        104.dp
    }

    fun openPurchaseDatePicker() {
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                selectedDate = LocalDate.of(year, month + 1, dayOfMonth)
            },
            selectedDate.year,
            selectedDate.monthValue - 1,
            selectedDate.dayOfMonth,
        ).show()
    }

    fun openManualRestockPicker() {
        val initial = item.manualRestock ?: displayRestock?.restockDate ?: LocalDate.now().plusDays(14)
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                onUpdateManualRestock(LocalDate.of(year, month + 1, dayOfMonth))
            },
            initial.year,
            initial.monthValue - 1,
            initial.dayOfMonth,
        ).show()
    }

    fun submit() {
        submitAttempted = true
        if (!validPrice || !validQuantity) return
        if (missingSpecFields.isNotEmpty()) {
            showSpecEditor = true
            return
        }
        onSavePurchase(
            useAlternate,
            parsedPriceFen!!,
            parsedQuantity!!,
            selectedDate,
            storeText.trim().takeIf { it.isNotEmpty() },
            baseSpec,
        ) {
            priceText = ""
            priceSuspicious = false
            priceSuspiciousReason = null
            quantityText = "1"
            selectedDate = LocalDate.now()
            screenshotPath = null
            suspiciousSpecs = emptyMap()
            submitAttempted = false
        }
    }

    val selectedProductTitle = if (useAlternate) {
        detail.alternateProduct?.name?.takeIf { it.isNotBlank() } ?: "${item.name}（备用）"
    } else {
        item.name
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PaperTokens.Background)
            .statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部栏：仅左上关闭按钮（对齐 U6-log）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PaperIconButton(
                    icon = PcIconName.CLOSE,
                    contentDescription = "关闭",
                    onClick = onBack,
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                // 商品头（可选首选/备用）
                Box {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                            .clickable(role = Role.DropdownList) { productMenuExpanded = true }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        ProductThumbnail(
                            imagePath = (if (useAlternate) detail.alternateProduct?.image else detail.preferredProduct?.image)
                                ?: detail.preferredProduct?.image,
                            brandIcon = (if (useAlternate) detail.alternateProduct?.brandIcon else detail.preferredProduct?.brandIcon)
                                ?: detail.preferredProduct?.brandIcon,
                            category = item.category,
                            size = 54.dp,
                            cornerRadius = PaperTokens.RadiusLg,
                        )
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = selectedProductTitle,
                                fontFamily = PaperTokens.DisplayFont,
                                fontWeight = FontWeight.Normal,
                                fontSize = 26.sp,
                                lineHeight = 32.sp,
                                color = PaperTokens.Foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            PcIcon(
                                name = PcIconName.CHEVRON_DOWN,
                                size = 18.dp,
                                tint = PaperTokens.MutedForeground,
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = productMenuExpanded,
                        onDismissRequest = { productMenuExpanded = false },
                        modifier = Modifier.background(PaperTokens.Popover),
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "首选 · ${detail.preferredProduct?.name?.ifBlank { item.name } ?: item.name}",
                                    fontFamily = PaperTokens.UiFont,
                                    fontWeight = if (!useAlternate) FontWeight.Medium else FontWeight.Normal,
                                    fontSize = 14.sp,
                                    color = if (!useAlternate) PaperTokens.Primary else PaperTokens.Foreground,
                                )
                            },
                            leadingIcon = {
                                if (!useAlternate) {
                                    PcIcon(name = PcIconName.CHECK, size = 15.dp, tint = PaperTokens.Primary)
                                }
                            },
                            onClick = {
                                productMenuExpanded = false
                                if (useAlternate) {
                                    useAlternate = false
                                    if (prefill == null) applySlotSpec(alt = false)
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                val altName = detail.alternateProduct?.name?.takeIf { it.isNotBlank() }
                                    ?: "${item.name}（备用）"
                                Text(
                                    text = "备用 · $altName",
                                    fontFamily = PaperTokens.UiFont,
                                    fontWeight = if (useAlternate) FontWeight.Medium else FontWeight.Normal,
                                    fontSize = 14.sp,
                                    color = if (useAlternate) PaperTokens.Primary else PaperTokens.Foreground,
                                )
                            },
                            leadingIcon = {
                                if (useAlternate) {
                                    PcIcon(name = PcIconName.CHECK, size = 15.dp, tint = PaperTokens.Primary)
                                }
                            },
                            onClick = {
                                productMenuExpanded = false
                                if (!useAlternate) {
                                    useAlternate = true
                                    if (prefill == null) applySlotSpec(alt = true)
                                }
                            },
                        )
                    }
                }

                // 补货日大字区（对齐 U6-log）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 20.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PcIcon(
                            name = PcIconName.CALENDAR,
                            size = 16.dp,
                            tint = PaperTokens.MutedForeground,
                        )
                        Text(
                            text = if (item.manualRestock != null) "补货（手动）" else "补货",
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 13.sp,
                            color = PaperTokens.MutedForeground,
                        )
                        Spacer(Modifier.weight(1f))
                        if (item.manualRestock != null) {
                            Text(
                                text = "恢复自动",
                                fontFamily = PaperTokens.UiFont,
                                fontSize = 12.sp,
                                color = PaperTokens.MutedForeground,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                    .clickable { onUpdateManualRestock(null) }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Text(
                            text = "手动改日期",
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 12.sp,
                            color = PaperTokens.MutedForeground,
                            modifier = Modifier
                                .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                .clickable { openManualRestockPicker() }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            text = displayRestock?.let { formatMonthDay(it.restockDate) } ?: "—",
                            fontFamily = PaperTokens.DisplayFont,
                            fontWeight = FontWeight.Normal,
                            fontSize = 68.sp,
                            lineHeight = 72.sp,
                            letterSpacing = (-1.5).sp,
                            color = if (displayRestock != null) PaperTokens.Foreground else PaperTokens.Faint,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )

                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(bottom = 10.dp),
                        ) {
                            if (displayRestock != null) {
                                val daysColor = when {
                                    displayRestock.daysUntil < 0L -> PaperTokens.Destructive
                                    displayRestock.daysUntil <= 3L -> PaperTokens.Warning
                                    else -> PaperTokens.Foreground
                                }
                                Text(
                                    text = formatDaysUntilLabel(displayRestock.daysUntil),
                                    fontFamily = PaperTokens.UiFont,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 16.sp,
                                    color = daysColor,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                                val sub = displayRestock.averageIntervalDays?.let(::formatIntervalDays)
                                    ?: if (displayRestock.isManual) "手动设定" else null
                                if (sub != null) {
                                    Text(
                                        text = sub,
                                        fontFamily = PaperTokens.UiFont,
                                        fontSize = 13.sp,
                                        color = PaperTokens.MutedForeground,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                    )
                                }
                            } else {
                                Text(
                                    text = "记满 2 笔推算",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 13.sp,
                                    color = PaperTokens.MutedForeground,
                                )
                            }
                        }
                    }
                }

                // 好价线 / 常价价尺（对齐 U6-log）
                if (displayGoodLine != null) {
                    PurchasePriceRuler(
                        unitPrice = rulerUnitPrice,
                        verdict = rulerVerdict,
                        goodLine = displayGoodLine,
                        previousGoodLine = previousGoodLine,
                        usual = displayLines.usual,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp),
                    )
                } else {
                    Text(
                        text = "记满 2 笔后自动生成好价线与常价",
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 12.sp,
                        color = PaperTokens.MutedForeground,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                }

                // 「这次」买入输入区（对齐 U6-log）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 28.dp),
                ) {
                    PaperSectionHeader(icon = PcIconName.TAG, title = "这次")

                    if (alertBannerMessage != null) {
                        PaperAlertBanner(
                            message = alertBannerMessage,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        // 左侧订单缩略图框
                        Box(
                            modifier = Modifier
                                .size(width = 52.dp, height = 68.dp)
                                .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                                .background(PaperTokens.Muted),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (shotBitmap != null) {
                                Image(
                                    bitmap = shotBitmap,
                                    contentDescription = "订单截图",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Text(
                                    text = "订单",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 12.sp,
                                    color = PaperTokens.MutedForeground,
                                )
                            }
                        }

                        // 实付、数量、日期三个输入框
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            PaperLabeledInput(
                                label = "实付",
                                value = priceText,
                                onValueChange = {
                                    priceText = it
                                    if (priceSuspicious) {
                                        priceSuspicious = false
                                        priceSuspiciousReason = null
                                    }
                                },
                                placeholder = "¥",
                                prefix = "¥",
                                isError = showPriceError,
                                tabularNums = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1.35f),
                            )
                            PaperLabeledInput(
                                label = "数量",
                                value = quantityText,
                                onValueChange = { quantityText = it.filter(Char::isDigit) },
                                placeholder = "1",
                                suffix = item.purchaseUnit,
                                isError = showQuantityError,
                                tabularNums = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            DatePickerField(
                                label = "日期",
                                displayText = formatMonthDay(selectedDate),
                                onClick = ::openPurchaseDatePicker,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    // 商店标签 + 本次单位价实时预览 + 规格展开开关
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                .clickable { showStorePicker = !showStorePicker },
                        ) {
                            PaperStoreTag(
                                name = storeText.trim().ifEmpty { "+ 商店" },
                            )
                        }

                        if (previewUnitPrice != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = "$actorNickname ·",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 13.sp,
                                    color = PaperTokens.MutedForeground,
                                )
                                if (previewVerdict != null) {
                                    val vColor = when (previewVerdict) {
                                        Verdict.STOCK_UP -> PaperTokens.Success
                                        Verdict.BUY -> PaperTokens.Info
                                        Verdict.WAIT -> PaperTokens.Warning
                                    }
                                    Text(
                                        text = previewVerdict.label(),
                                        fontFamily = PaperTokens.DisplayFont,
                                        fontSize = 14.sp,
                                        color = vColor,
                                    )
                                }
                                Text(
                                    text = "¥${formatUnitPrice(previewUnitPrice)}${item.basis.unitSuffix(item.category)}",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 13.sp,
                                    color = PaperTokens.SubtleForeground,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }

                        val specHint = formatSpecSummary(baseSpec, item.basis, item.category)
                        val specToggleLabel = when {
                            missingSpecFields.isNotEmpty() -> "补规格"
                            specHint.isNotEmpty() -> specHint
                            else -> "填规格"
                        }
                        Text(
                            text = specToggleLabel,
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 12.sp,
                            color = if (missingSpecFields.isNotEmpty()) PaperTokens.Destructive else PaperTokens.MutedForeground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                .clickable { showSpecEditor = !showSpecEditor }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }

                    // 可折叠商店选择器
                    if (showStorePicker) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                                .background(PaperTokens.Secondary)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                QUICK_STORES.forEach { preset ->
                                    val selected = storeText.trim() == preset
                                    Box(
                                        modifier = Modifier
                                            .height(28.dp)
                                            .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                                            .background(if (selected) PaperTokens.Primary else PaperTokens.Card)
                                            .border(
                                                1.dp,
                                                if (selected) PaperTokens.Primary else PaperTokens.Border,
                                                RoundedCornerShape(PaperTokens.RadiusSm),
                                            )
                                            .clickable {
                                                storeText = if (selected) "" else preset
                                                showStorePicker = false
                                            }
                                            .padding(horizontal = 10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = preset,
                                            fontFamily = PaperTokens.UiFont,
                                            fontSize = 12.sp,
                                            color = if (selected) PaperTokens.PrimaryForeground else PaperTokens.Foreground,
                                        )
                                    }
                                }
                            }
                            PaperLabeledInput(
                                label = "其他商店",
                                value = storeText,
                                onValueChange = { storeText = it },
                                placeholder = "输入商店名",
                            )
                        }
                    }

                    // 可折叠买入规格编辑区（缺规格或 OCR 可疑时自动展开）
                    if (showSpecEditor) {
                        PurchaseSpecEditor(
                            category = item.category,
                            basis = item.basis,
                            purchaseUnit = item.purchaseUnit,
                            layersText = layersText,
                            onLayersChange = {
                                layersText = it.filter(Char::isDigit)
                                suspiciousSpecs = suspiciousSpecs - SpecField.LAYERS
                            },
                            pullsText = pullsText,
                            onPullsChange = {
                                pullsText = it.filter(Char::isDigit)
                                suspiciousSpecs = suspiciousSpecs - SpecField.PULLS
                            },
                            packsText = packsText,
                            onPacksChange = {
                                packsText = it.filter(Char::isDigit)
                                suspiciousSpecs = suspiciousSpecs - SpecField.PACKS - SpecField.PACKS_PER_UNIT
                            },
                            lengthMmText = lengthMmText,
                            onLengthMmChange = {
                                lengthMmText = it.filter(Char::isDigit)
                                suspiciousSpecs = suspiciousSpecs - SpecField.LENGTH_MM
                            },
                            widthMmText = widthMmText,
                            onWidthMmChange = {
                                widthMmText = it.filter(Char::isDigit)
                                suspiciousSpecs = suspiciousSpecs - SpecField.WIDTH_MM
                            },
                            gramsText = gramsText,
                            onGramsChange = {
                                gramsText = it.filter(Char::isDigit)
                                suspiciousSpecs = suspiciousSpecs - SpecField.GRAMS
                            },
                            mlText = mlText,
                            onMlChange = {
                                mlText = it.filter(Char::isDigit)
                                suspiciousSpecs = suspiciousSpecs - SpecField.MILLILITERS
                            },
                            piecesText = piecesText,
                            onPiecesChange = {
                                piecesText = it.filter(Char::isDigit)
                                suspiciousSpecs = suspiciousSpecs - SpecField.PIECES
                            },
                            missingFields = if (submitAttempted || prefill != null) missingSpecFields else emptySet(),
                            suspiciousSpecs = suspiciousSpecs,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }

                // 「记录」历史买入区（对齐 U6-log）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 28.dp),
                ) {
                    PaperSectionHeader(icon = PcIconName.USERS, title = "记录")

                    if (detail.purchases.isEmpty()) {
                        HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
                        Text(
                            text = "还没有买入记录，记满 2 笔自动推算补货日和好价线",
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 13.sp,
                            color = PaperTokens.MutedForeground,
                            modifier = Modifier.padding(vertical = 18.dp),
                        )
                        HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
                    } else {
                        detail.purchases.forEachIndexed { idx, purchase ->
                            HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
                            PurchaseRecordRow(
                                purchase = purchase,
                                purchaseUnit = item.purchaseUnit,
                                isAlternateProduct = item.alternateProductId != null &&
                                    purchase.productId == item.alternateProductId,
                                onDeleteClick = { pendingDeletePurchase = purchase },
                            )
                            if (idx == detail.purchases.lastIndex) {
                                HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
                            }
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

        // 底部悬浮保存按钮（对齐 U6-log）
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .onSizeChanged { bottomBarHeightPx = it.height }
                .padding(12.dp),
        ) {
            Box(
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
            ) {
                PaperButton(
                    onClick = ::submit,
                    primary = true,
                    height = 48.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "保存",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        color = PaperTokens.PrimaryForeground,
                    )
                }
            }
        }
    }

    pendingDeletePurchase?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeletePurchase = null },
            containerColor = PaperTokens.Card,
            title = {
                Text(
                    text = "删除买入记录",
                    fontFamily = PaperTokens.DisplayFont,
                    fontSize = 20.sp,
                    color = PaperTokens.Foreground,
                )
            },
            text = {
                Text(
                    text = "删除 ${formatMonthDay(target.date)} 的这笔记录（¥${formatFenToYuan(target.priceFen)}）？删除后会同步并重算好价线与补货日。",
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 14.sp,
                    color = PaperTokens.SubtleForeground,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeletePurchase(target.id)
                        pendingDeletePurchase = null
                    },
                ) {
                    Text(
                        text = "删除",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        color = PaperTokens.Destructive,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePurchase = null }) {
                    Text(
                        text = "取消",
                        fontFamily = PaperTokens.UiFont,
                        color = PaperTokens.MutedForeground,
                    )
                }
            },
        )
    }
}

@Composable
private fun DatePickerField(
    label: String,
    displayText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(PaperTokens.RadiusMd)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = label,
            fontFamily = PaperTokens.UiFont,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            color = PaperTokens.MutedForeground,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(shape)
                .background(PaperTokens.Card)
                .border(1.dp, PaperTokens.Input, shape)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = displayText,
                fontFamily = PaperTokens.UiFont,
                fontSize = 14.sp,
                color = PaperTokens.Foreground,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PurchaseRecordRow(
    purchase: Purchase,
    purchaseUnit: String,
    isAlternateProduct: Boolean,
    onDeleteClick: () -> Unit,
) {
    val who = purchase.recordedBy.trim()
        .ifEmpty { purchase.updatedBy.trim() }
        .ifEmpty { "我" }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 58.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PcIcon(
            name = PcIconName.USER,
            size = 18.dp,
            tint = PaperTokens.MutedForeground,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = who,
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 15.sp,
                    color = PaperTokens.Foreground,
                )
                if (purchase.quantity > 1) {
                    Text(
                        text = "×${purchase.quantity}$purchaseUnit",
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 12.sp,
                        color = PaperTokens.MutedForeground,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
                if (isAlternateProduct) {
                    Text(
                        text = "备用",
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 11.sp,
                        color = PaperTokens.MutedForeground,
                    )
                }
            }
            purchase.store?.takeIf { it.isNotBlank() }?.let { store ->
                PaperStoreTag(name = store)
            }
        }
        Text(
            text = formatMonthDay(purchase.date),
            fontFamily = PaperTokens.UiFont,
            fontSize = 13.sp,
            color = PaperTokens.MutedForeground,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        Text(
            text = "¥${formatUnitPrice(purchase.unitPrice)}",
            fontFamily = PaperTokens.UiFont,
            fontWeight = FontWeight.Medium,
            fontSize = 15.sp,
            color = PaperTokens.Foreground,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        PaperIconButton(
            icon = PcIconName.TRASH,
            contentDescription = "删除记录",
            onClick = onDeleteClick,
            tint = PaperTokens.Faint,
            size = 32.dp,
            iconSize = 16.dp,
        )
    }
}

@Composable
private fun PurchaseSpecEditor(
    category: Category,
    basis: CompareBasis,
    purchaseUnit: String,
    layersText: String,
    onLayersChange: (String) -> Unit,
    pullsText: String,
    onPullsChange: (String) -> Unit,
    packsText: String,
    onPacksChange: (String) -> Unit,
    lengthMmText: String,
    onLengthMmChange: (String) -> Unit,
    widthMmText: String,
    onWidthMmChange: (String) -> Unit,
    gramsText: String,
    onGramsChange: (String) -> Unit,
    mlText: String,
    onMlChange: (String) -> Unit,
    piecesText: String,
    onPiecesChange: (String) -> Unit,
    missingFields: Set<SpecField>,
    suspiciousSpecs: Map<SpecField, String>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
            .background(PaperTokens.Secondary)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "每${purchaseUnit}规格（用于换算单位价）",
            fontFamily = PaperTokens.UiFont,
            fontSize = 12.sp,
            color = PaperTokens.MutedForeground,
        )
        when (basis) {
            CompareBasis.PER_100_PULLS, CompareBasis.PER_SQUARE_METER_SINGLE_LAYER -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PaperLabeledInput(
                        label = "层",
                        value = layersText,
                        onValueChange = onLayersChange,
                        isError = SpecField.LAYERS in missingFields || SpecField.LAYERS in suspiciousSpecs,
                        tabularNums = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    PaperLabeledInput(
                        label = "抽",
                        value = pullsText,
                        onValueChange = onPullsChange,
                        isError = SpecField.PULLS in missingFields || SpecField.PULLS in suspiciousSpecs,
                        tabularNums = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    PaperLabeledInput(
                        label = "每${purchaseUnit}包数",
                        value = packsText,
                        onValueChange = onPacksChange,
                        isError = SpecField.PACKS in missingFields ||
                            SpecField.PACKS_PER_UNIT in missingFields ||
                            SpecField.PACKS in suspiciousSpecs ||
                            SpecField.PACKS_PER_UNIT in suspiciousSpecs,
                        tabularNums = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (basis == CompareBasis.PER_SQUARE_METER_SINGLE_LAYER) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PaperLabeledInput(
                            label = "长(mm)",
                            value = lengthMmText,
                            onValueChange = onLengthMmChange,
                            isError = SpecField.LENGTH_MM in missingFields || SpecField.LENGTH_MM in suspiciousSpecs,
                            tabularNums = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        PaperLabeledInput(
                            label = "宽(mm)",
                            value = widthMmText,
                            onValueChange = onWidthMmChange,
                            isError = SpecField.WIDTH_MM in missingFields || SpecField.WIDTH_MM in suspiciousSpecs,
                            tabularNums = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            CompareBasis.PER_GRAM -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PaperLabeledInput(
                        label = "克",
                        value = gramsText,
                        onValueChange = onGramsChange,
                        isError = SpecField.GRAMS in missingFields || SpecField.GRAMS in suspiciousSpecs,
                        tabularNums = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1.2f),
                    )
                    PaperLabeledInput(
                        label = "包",
                        value = packsText,
                        onValueChange = onPacksChange,
                        placeholder = "1",
                        isError = SpecField.PACKS in suspiciousSpecs,
                        tabularNums = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.8f),
                    )
                }
            }
            CompareBasis.PER_ML -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PaperLabeledInput(
                        label = "毫升",
                        value = mlText,
                        onValueChange = onMlChange,
                        isError = SpecField.MILLILITERS in missingFields || SpecField.MILLILITERS in suspiciousSpecs,
                        tabularNums = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1.2f),
                    )
                    PaperLabeledInput(
                        label = "瓶",
                        value = packsText,
                        onValueChange = onPacksChange,
                        placeholder = "1",
                        isError = SpecField.PACKS in suspiciousSpecs,
                        tabularNums = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.8f),
                    )
                }
            }
            CompareBasis.PER_PIECE -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PaperLabeledInput(
                        label = if (category == Category.APPLIANCE) "件" else "片",
                        value = piecesText,
                        onValueChange = onPiecesChange,
                        isError = SpecField.PIECES in missingFields || SpecField.PIECES in suspiciousSpecs,
                        tabularNums = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1.2f),
                    )
                    PaperLabeledInput(
                        label = "包",
                        value = packsText,
                        onValueChange = onPacksChange,
                        placeholder = "1",
                        isError = SpecField.PACKS in suspiciousSpecs,
                        tabularNums = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.8f),
                    )
                }
            }
        }
    }
}

@Composable
private fun PurchasePriceRuler(
    unitPrice: BigDecimal?,
    verdict: Verdict?,
    goodLine: BigDecimal,
    previousGoodLine: BigDecimal?,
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
        label = "purchaseRulerDot",
    )
    val prevGoodPos = previousGoodLine?.let { computeRulerPosition(it, goodLine, usual) }

    val activeColor = when (verdict) {
        Verdict.STOCK_UP -> PaperTokens.Success
        Verdict.BUY -> PaperTokens.Info
        Verdict.WAIT -> PaperTokens.Warning
        null -> PaperTokens.Accent
    }

    val desc = buildString {
        append("价尺：好价线 ¥${formatUnitPrice(goodLine)}")
        if (hasThreeSegments) append("，常价 ¥${formatUnitPrice(usual!!)}")
        if (unitPrice != null) append("，本次 ¥${formatUnitPrice(unitPrice)}")
    }

    Column(modifier = modifier.semantics { contentDescription = desc }) {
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
            drawPath(
                path = Path().apply {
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
                },
                color = seg1Color,
            )

            if (hasThreeSegments) {
                val seg2Start = size.width * goodSplit + gap / 2f
                val seg2W = (size.width * (usualSplit - goodSplit) - gap).coerceAtLeast(0f)
                val seg2Color = if (verdict == Verdict.BUY) activeColor.copy(alpha = 0.34f) else PaperTokens.Accent
                drawRect(color = seg2Color, topLeft = Offset(seg2Start, trackTop), size = Size(seg2W, trackH))

                val seg3Start = size.width * usualSplit + gap / 2f
                val seg3Color = if (verdict == Verdict.WAIT) activeColor.copy(alpha = 0.34f) else PaperTokens.Accent
                drawPath(
                    path = Path().apply {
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
                    },
                    color = seg3Color,
                )
            } else {
                val seg2Start = size.width * goodSplit + gap / 2f
                val seg2Color = if (verdict == Verdict.BUY) activeColor.copy(alpha = 0.34f) else PaperTokens.Accent
                drawPath(
                    path = Path().apply {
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
                    },
                    color = seg2Color,
                )
            }

            if (prevGoodPos != null) {
                val px = (size.width * prevGoodPos).coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
                drawLine(
                    color = PaperTokens.Faint,
                    start = Offset(px, 1.dp.toPx()),
                    end = Offset(px, size.height - 1.dp.toPx()),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)),
                )
            }

            if (targetDotPos != null && verdict != null) {
                val cx = (size.width * animatedPos).coerceIn(11.dp.toPx(), size.width - 11.dp.toPx())
                val cy = size.height / 2f
                drawCircle(color = PaperTokens.Background, radius = 12.dp.toPx(), center = Offset(cx, cy))
                drawCircle(color = activeColor, radius = 9.dp.toPx(), center = Offset(cx, cy))
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .height(18.dp),
        ) {
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.toPx() }
            val goodLabelX = (widthPx * goodSplit - with(density) { 46.dp.toPx() })
                .coerceIn(0f, (widthPx - with(density) { 120.dp.toPx() }).coerceAtLeast(0f))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.offset { IntOffset(goodLabelX.roundToInt(), 0) },
            ) {
                Text(
                    text = "线 ¥${formatUnitPrice(goodLine)}",
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 12.sp,
                    color = PaperTokens.Foreground,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
                if (previousGoodLine != null) {
                    Text(
                        text = "¥${formatUnitPrice(previousGoodLine)}",
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 12.sp,
                        color = PaperTokens.Faint,
                        style = TextStyle(
                            fontFeatureSettings = "tnum",
                            textDecoration = TextDecoration.LineThrough,
                        ),
                    )
                }
            }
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

private fun hasAnySpecValue(spec: Spec): Boolean =
    spec.layers != null || spec.pulls != null || spec.packs != null || spec.packsPerUnit != null ||
        spec.lengthMm != null || spec.widthMm != null || spec.grams != null ||
        spec.milliliters != null || spec.pieces != null

private fun buildPurchaseAlertMessage(
    priceSuspicious: Boolean,
    priceSuspiciousReason: String?,
    submitAttempted: Boolean,
    validPrice: Boolean,
    validQuantity: Boolean,
    missingSpecFields: Set<SpecField>,
    suspiciousSpecs: Map<SpecField, String>,
): String? {
    val parts = buildList {
        if (submitAttempted && !validPrice) {
            add("请填写大于 0 的实付金额")
        } else if (priceSuspicious) {
            val detail = priceSuspiciousReason?.trim()?.takeIf { it.isNotEmpty() }
            add(if (detail != null) "实付价待确认 · $detail" else "实付价待确认，请核对订单金额")
        }
        if (submitAttempted && !validQuantity) {
            add("请填写大于 0 的数量")
        }
        if (submitAttempted && missingSpecFields.isNotEmpty()) {
            val names = missingSpecFields.sortedBy { it.ordinal }.joinToString("、") { it.label() }
            add("请补全规格：$names")
        } else if (suspiciousSpecs.isNotEmpty()) {
            val names = suspiciousSpecs.keys.sortedBy { it.ordinal }.joinToString("、") { it.label() }
            add("规格待确认：$names")
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString("；")
}
