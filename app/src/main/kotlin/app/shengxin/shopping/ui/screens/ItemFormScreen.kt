package app.shengxin.shopping.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shengxin.core.Category
import app.shengxin.core.CompareBasis
import app.shengxin.core.Item
import app.shengxin.shopping.ui.components.PaperButton
import app.shengxin.shopping.ui.components.PaperIconButton
import app.shengxin.shopping.ui.components.PaperLabeledInput
import app.shengxin.shopping.ui.defaultBasis
import app.shengxin.shopping.ui.defaultPurchaseUnit
import app.shengxin.shopping.ui.label
import app.shengxin.shopping.ui.parsePositiveDecimal
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIconName
import app.shengxin.shopping.ui.unitSuffix
import java.math.BigDecimal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ItemFormScreen(
    existingItem: Item?,
    forPendingShare: Boolean,
    asPurchase: Boolean = false,
    onBack: () -> Unit,
    onSave: (
        name: String,
        category: Category,
        purchaseUnit: String,
        basis: CompareBasis,
        manualGood: BigDecimal?,
        manualUsual: BigDecimal?,
    ) -> Unit,
    modifier: Modifier = Modifier,
) {
    var name by remember(existingItem?.id) { mutableStateOf(existingItem?.name.orEmpty()) }
    var category by remember(existingItem?.id) { mutableStateOf(existingItem?.category ?: Category.TISSUE) }
    var purchaseUnit by remember(existingItem?.id) {
        mutableStateOf(existingItem?.purchaseUnit ?: Category.TISSUE.defaultPurchaseUnit())
    }
    var basis by remember(existingItem?.id) {
        mutableStateOf(existingItem?.basis ?: Category.TISSUE.defaultBasis())
    }
    var unitEdited by remember(existingItem?.id) { mutableStateOf(existingItem != null) }
    var basisEdited by remember(existingItem?.id) { mutableStateOf(existingItem != null) }

    var goodText by remember(existingItem?.id) {
        mutableStateOf(existingItem?.manualGood?.stripTrailingZeros()?.toPlainString().orEmpty())
    }
    var usualText by remember(existingItem?.id) {
        mutableStateOf(existingItem?.manualUsual?.stripTrailingZeros()?.toPlainString().orEmpty())
    }

    var nameError by remember { mutableStateOf<String?>(null) }
    var unitError by remember { mutableStateOf<String?>(null) }
    var goodError by remember { mutableStateOf<String?>(null) }
    var usualError by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val cleanName = name.trim()
        val cleanUnit = purchaseUnit.trim()
        nameError = if (cleanName.isEmpty()) "请填写名称" else null
        unitError = if (cleanUnit.isEmpty()) "请填写购买单位" else null

        val parsedGood = if (goodText.isBlank()) {
            goodError = null
            null
        } else {
            val v = parsePositiveDecimal(goodText)
            goodError = if (v == null) "请输入大于 0 的数字" else null
            v
        }

        val parsedUsual = if (usualText.isBlank()) {
            usualError = null
            null
        } else {
            val v = parsePositiveDecimal(usualText)
            usualError = when {
                v == null -> "请输入大于 0 的数字"
                parsedGood != null && v < parsedGood -> "常价不能低于好价线"
                else -> null
            }
            v
        }

        if (nameError == null && unitError == null && goodError == null && usualError == null) {
            onSave(cleanName, category, cleanUnit, basis, parsedGood, parsedUsual)
        }
    }

    val unitSuffixLabel = "元${basis.unitSuffix(category)}"

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PaperTokens.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PaperIconButton(
                    icon = PcIconName.CHEVRON_LEFT,
                    contentDescription = "返回",
                    onClick = onBack,
                )
                Text(
                    text = if (existingItem == null) "新建清单项" else "编辑清单项",
                    fontFamily = PaperTokens.DisplayFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 24.sp,
                    color = PaperTokens.Foreground,
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                PaperLabeledInput(
                    label = "名称",
                    value = name,
                    onValueChange = {
                        name = it
                        if (nameError != null) nameError = null
                    },
                    placeholder = "例：维达超韧抽纸",
                    isError = nameError != null,
                    errorText = nameError,
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "品类",
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 13.sp,
                        color = PaperTokens.MutedForeground,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Category.entries.forEach { entry ->
                            OptionChip(
                                text = entry.label(),
                                selected = category == entry,
                                onClick = {
                                    category = entry
                                    if (!unitEdited) purchaseUnit = entry.defaultPurchaseUnit()
                                    if (!basisEdited) basis = entry.defaultBasis()
                                },
                            )
                        }
                    }
                }

                PaperLabeledInput(
                    label = "购买单位",
                    value = purchaseUnit,
                    onValueChange = {
                        purchaseUnit = it
                        unitEdited = true
                        if (unitError != null) unitError = null
                    },
                    placeholder = "提 / 包 / 瓶",
                    isError = unitError != null,
                    errorText = unitError,
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "比较基准",
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 13.sp,
                        color = PaperTokens.MutedForeground,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CompareBasis.entries.forEach { entry ->
                            OptionChip(
                                text = entry.label(category),
                                selected = basis == entry,
                                onClick = {
                                    basis = entry
                                    basisEdited = true
                                },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PaperLabeledInput(
                        label = "手动好价线（选填）",
                        value = goodText,
                        onValueChange = {
                            goodText = it
                            if (goodError != null) goodError = null
                        },
                        placeholder = "留空只看单位价",
                        suffix = unitSuffixLabel,
                        isError = goodError != null,
                        errorText = goodError,
                        tabularNums = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    PaperLabeledInput(
                        label = "手动常价（选填）",
                        value = usualText,
                        onValueChange = {
                            usualText = it
                            if (usualError != null) usualError = null
                        },
                        placeholder = "可选",
                        suffix = unitSuffixLabel,
                        isError = usualError != null,
                        errorText = usualError,
                        tabularNums = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 底部操作条
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(12.dp)
                .shadow(
                    elevation = 8.dp,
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
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = when {
                        forPendingShare && asPurchase -> "保存并记一笔"
                        forPendingShare -> "保存并算价"
                        else -> "保存"
                    },
                    fontFamily = PaperTokens.UiFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    color = PaperTokens.PrimaryForeground,
                )
            }
        }
    }
}

@Composable
private fun OptionChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(PaperTokens.RadiusMd)
    val bg = if (selected) PaperTokens.Brand.copy(alpha = 0.14f) else PaperTokens.Secondary
    val borderColor = if (selected) PaperTokens.Primary else Color.Transparent
    val textColor = if (selected) PaperTokens.Primary else PaperTokens.SubtleForeground
    Box(
        modifier = Modifier
            .height(36.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontFamily = PaperTokens.UiFont,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            fontSize = 14.sp,
            color = textColor,
        )
    }
}
