package app.shengxin.shopping.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shengxin.core.Category
import app.shengxin.core.EvidenceStatus
import app.shengxin.core.EvidenceSummary
import app.shengxin.shopping.data.EVIDENCE_CARD_STORE_FILTERS
import app.shengxin.shopping.data.EvidenceCardSeed
import app.shengxin.shopping.data.EvidenceCardSeedPack
import app.shengxin.shopping.ui.PRESET_UNKNOWN_EVIDENCE_LABEL
import app.shengxin.shopping.ui.components.PaperButton
import app.shengxin.shopping.ui.components.PaperIconButton
import app.shengxin.shopping.ui.components.PaperSectionHeader
import app.shengxin.shopping.ui.components.PaperStoreTag
import app.shengxin.shopping.ui.components.ProductThumbnail
import app.shengxin.shopping.ui.formatCardSpecSummary
import app.shengxin.shopping.ui.label
import app.shengxin.shopping.ui.placeholderIcon
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIcon
import app.shengxin.shopping.ui.theme.PcIconName

private val PAPER_CATEGORIES = setOf(
    Category.TISSUE,
    Category.TOILET_PAPER,
    Category.KITCHEN_PAPER,
    Category.WIPES,
    Category.MOIST_TOILET_PAPER,
)

@Composable
fun EvidenceCardsScreen(
    seedPack: EvidenceCardSeedPack,
    addedCardIds: Set<String>,
    fromOnboarding: Boolean,
    isSubmitting: Boolean,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    onAddSelected: (List<EvidenceCardSeed>) -> Unit,
    onTakePackaging: (EvidenceCardSeed) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectedStore by remember { mutableStateOf(EVIDENCE_CARD_STORE_FILTERS.first()) }
    var selectedIds by remember(seedPack.cards) { mutableStateOf<Set<String>>(emptySet()) }
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    val effectiveSelectedIds = remember(selectedIds, addedCardIds) {
        selectedIds - addedCardIds
    }
    val selectedCards = remember(seedPack.cards, effectiveSelectedIds) {
        seedPack.cards.filter { it.id in effectiveSelectedIds }
    }

    val filteredCards = remember(seedPack.cards, selectedStore) {
        if (selectedStore == "全部") {
            seedPack.cards
        } else {
            seedPack.cards.filter { selectedStore in it.stores }
        }
    }

    val groupedCards = remember(filteredCards) {
        Category.entries.mapNotNull { cat ->
            val list = filteredCards.filter { it.category == cat }
            if (list.isEmpty()) null else cat to list
        }
    }

    val pageTitle = remember(seedPack.cards) {
        if (seedPack.cards.isNotEmpty() && seedPack.cards.all { it.category in PAPER_CATEGORIES }) {
            "纸品"
        } else {
            "证据卡"
        }
    }

    val bottomClearance = if (bottomBarHeightPx > 0) {
        with(density) { bottomBarHeightPx.toDp() } + 16.dp
    } else {
        104.dp
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PaperTokens.Background)
            .statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部栏（对齐 U1-cards.png）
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
                if (fromOnboarding || seedPack.isEmpty) {
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                            .clickable(role = Role.Button, onClick = onSkip)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "跳过",
                            fontFamily = PaperTokens.UiFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            color = PaperTokens.Foreground,
                        )
                    }
                }
            }

            if (seedPack.isEmpty) {
                // 无预置卡数据时显示「预置卡整理中」并只保留「跳过」
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .navigationBarsPadding()
                        .padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    PcIcon(
                        name = PcIconName.STACK,
                        size = 44.dp,
                        tint = PaperTokens.Foreground,
                        showBlob = true,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "预置卡整理中",
                        fontFamily = PaperTokens.DisplayFont,
                        fontWeight = FontWeight.Normal,
                        fontSize = 22.sp,
                        color = PaperTokens.Foreground,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "证据卡核实完成后会随版本提供，现在可先跳过。",
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = PaperTokens.MutedForeground,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(22.dp))
                    PaperButton(
                        onClick = onSkip,
                        primary = false,
                        height = 46.dp,
                        horizontalPadding = 28.dp,
                    ) {
                        Text(
                            text = "跳过",
                            fontFamily = PaperTokens.UiFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            color = PaperTokens.Foreground,
                        )
                    }
                }
            } else {
                // 标题 + 证据汇总状态（绝不把未核预置卡标成已核）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = pageTitle,
                        fontFamily = PaperTokens.DisplayFont,
                        fontWeight = FontWeight.Normal,
                        fontSize = 34.sp,
                        lineHeight = 38.sp,
                        color = PaperTokens.Foreground,
                    )
                    val (statusIcon, statusTint, statusLabel) = when (seedPack.overallSummary) {
                        EvidenceSummary.VERIFIED -> Triple(PcIconName.OK, PaperTokens.Success, "已核")
                        EvidenceSummary.PARTIAL -> Triple(PcIconName.WARNING, PaperTokens.Warning, "部分已核")
                        EvidenceSummary.UNKNOWN -> Triple(
                            PcIconName.WARNING,
                            PaperTokens.Warning,
                            PRESET_UNKNOWN_EVIDENCE_LABEL,
                        )
                    }
                    Row(
                        modifier = Modifier.padding(bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        PcIcon(name = statusIcon, size = 15.dp, tint = statusTint)
                        Text(
                            text = statusLabel,
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 13.sp,
                            color = statusTint,
                        )
                    }
                }

                // 分店筛选胶囊（全部 / 京东 / 山姆 / 盒马 / 快乐猴）
                StoreFilterCapsule(
                    stores = EVIDENCE_CARD_STORE_FILTERS,
                    selectedStore = selectedStore,
                    onSelect = { selectedStore = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
                )

                if (groupedCards.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "「$selectedStore」暂无预置证据卡",
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 14.sp,
                            color = PaperTokens.MutedForeground,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = bottomClearance,
                        ),
                    ) {
                        groupedCards.forEachIndexed { groupIndex, (category, cards) ->
                            item(key = "cat_${category.name}") {
                                PaperSectionHeader(
                                    icon = category.placeholderIcon(),
                                    title = category.label(),
                                    modifier = Modifier.padding(top = if (groupIndex == 0) 0.dp else 22.dp),
                                )
                            }
                            itemsIndexed(
                                items = cards,
                                key = { _, card -> card.id },
                            ) { index, card ->
                                val alreadyAdded = card.id in addedCardIds
                                val isSelected = card.id in effectiveSelectedIds
                                EvidenceCardRow(
                                    card = card,
                                    alreadyAdded = alreadyAdded,
                                    selected = isSelected,
                                    isSubmitting = isSubmitting,
                                    isLast = index == cards.lastIndex,
                                    onToggle = {
                                        if (!alreadyAdded) {
                                            selectedIds = if (card.id in selectedIds) {
                                                selectedIds - card.id
                                            } else {
                                                selectedIds + card.id
                                            }
                                        }
                                    },
                                    onTakePackaging = { onTakePackaging(card) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 底部悬浮玻璃操作条（仅在有预置卡时显示）
        if (!seedPack.isEmpty) {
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
                        onClick = { onAddSelected(selectedCards) },
                        primary = true,
                        enabled = selectedCards.isNotEmpty() && !isSubmitting,
                        height = 48.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = when {
                                isSubmitting -> "加入中…"
                                selectedCards.isNotEmpty() -> "加入清单 · ${selectedCards.size}"
                                else -> "选择商品加入清单"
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
    }
}

@Composable
private fun StoreFilterCapsule(
    stores: List<String>,
    selectedStore: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(PaperTokens.Muted)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        stores.forEach { store ->
            val selected = store == selectedStore
            val shape = RoundedCornerShape(PaperTokens.RadiusMd)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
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
                    .clickable(role = Role.Tab) { onSelect(store) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = store,
                    fontFamily = PaperTokens.UiFont,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    fontSize = 13.sp,
                    color = if (selected) PaperTokens.Foreground else PaperTokens.SubtleForeground,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun EvidenceCardRow(
    card: EvidenceCardSeed,
    alreadyAdded: Boolean,
    selected: Boolean,
    isSubmitting: Boolean,
    isLast: Boolean,
    onToggle: () -> Unit,
    onTakePackaging: () -> Unit,
) {
    val hasUnknownEvidence = remember(card.evidence) {
        card.evidence.any { it.status == EvidenceStatus.UNKNOWN }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !alreadyAdded, onClick = onToggle)
                    .defaultMinSize(minHeight = 46.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ProductThumbnail(
                    imagePath = null,
                    brandIcon = card.brandIcon,
                    category = card.category,
                    size = 44.dp,
                    cornerRadius = PaperTokens.RadiusMd,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = card.displayName,
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Normal,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        color = PaperTokens.Foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        card.stores.take(2).forEach { store ->
                            PaperStoreTag(name = store)
                        }
                        Text(
                            text = formatCardSpecSummary(card.spec, card.category),
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = PaperTokens.MutedForeground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                val (boxBg, iconName, iconTint, desc) = when {
                    alreadyAdded -> Quadruple(
                        PaperTokens.Success.copy(alpha = 0.14f),
                        PcIconName.CHECK,
                        PaperTokens.Success,
                        "已加入清单",
                    )
                    selected -> Quadruple(
                        PaperTokens.Brand.copy(alpha = 0.18f),
                        PcIconName.CHECK,
                        PaperTokens.Primary,
                        "取消选择 ${card.displayName}",
                    )
                    else -> Quadruple(
                        PaperTokens.Secondary,
                        PcIconName.PLUS,
                        PaperTokens.Foreground,
                        "选择 ${card.displayName}",
                    )
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                        .background(boxBg)
                        .semantics { contentDescription = desc },
                    contentAlignment = Alignment.Center,
                ) {
                    PcIcon(name = iconName, size = 17.dp, tint = iconTint)
                }
            }

            // R7：预置卡包含 UNKNOWN 证据时，显式提示「未知 · 买到后拍包装核」并给「拍包装」入口
            if (hasUnknownEvidence) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        PcIcon(name = PcIconName.WARNING, size = 13.dp, tint = PaperTokens.Warning)
                        Text(
                            text = PRESET_UNKNOWN_EVIDENCE_LABEL,
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = PaperTokens.Warning,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PaperButton(
                        onClick = onTakePackaging,
                        primary = false,
                        enabled = !isSubmitting,
                        height = 30.dp,
                        horizontalPadding = 10.dp,
                    ) {
                        PcIcon(name = PcIconName.IMAGE, size = 13.dp, tint = PaperTokens.Foreground)
                        Text(
                            text = "拍包装",
                            fontFamily = PaperTokens.UiFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            color = PaperTokens.Foreground,
                        )
                    }
                }
            }
        }
        if (isLast) {
            HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
        }
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
