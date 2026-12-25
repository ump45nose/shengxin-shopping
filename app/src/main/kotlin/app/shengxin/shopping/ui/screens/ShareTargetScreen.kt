package app.shengxin.shopping.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shengxin.core.SpecField
import app.shengxin.shopping.data.ItemSummary
import app.shengxin.shopping.ui.PendingShareState
import app.shengxin.shopping.ui.components.PaperAlertBanner
import app.shengxin.shopping.ui.components.PaperButton
import app.shengxin.shopping.ui.components.PaperIconButton
import app.shengxin.shopping.ui.components.PaperSectionHeader
import app.shengxin.shopping.ui.components.PaperStoreTag
import app.shengxin.shopping.ui.components.ProductThumbnail
import app.shengxin.shopping.ui.components.rememberLocalImageBitmap
import app.shengxin.shopping.ui.formatFenToYuan
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIcon
import app.shengxin.shopping.ui.theme.PcIconName

@Composable
fun ShareTargetScreen(
    pending: PendingShareState,
    summaries: List<ItemSummary>,
    onBack: () -> Unit,
    onSelectItem: (String) -> Unit,
    onCreateNewItem: () -> Unit,
    onTogglePurchaseMode: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val shotBitmap = rememberLocalImageBitmap(pending.screenshotPath, maxDim = 360)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PaperTokens.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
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
                    contentDescription = "取消",
                    onClick = onBack,
                )
                Text(
                    text = "选清单项",
                    fontFamily = PaperTokens.DisplayFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 24.sp,
                    color = PaperTokens.Foreground,
                )
            }

            // 分享预览摘要块
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(PaperTokens.RadiusLg))
                    .background(PaperTokens.Muted)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (shotBitmap != null) {
                    Image(
                        bitmap = shotBitmap,
                        contentDescription = "分享截图",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 48.dp, height = 64.dp)
                            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                            .border(1.dp, PaperTokens.Border, RoundedCornerShape(PaperTokens.RadiusMd)),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(width = 48.dp, height = 64.dp)
                            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                            .background(PaperTokens.Card),
                        contentAlignment = Alignment.Center,
                    ) {
                        PcIcon(
                            name = if (pending.screenshotPath != null) PcIconName.IMAGE else PcIconName.EXTERNAL,
                            size = 20.dp,
                            tint = PaperTokens.MutedForeground,
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (pending.isRecognizing) {
                        Text(
                            text = "离线识别中…",
                            fontFamily = PaperTokens.UiFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            color = PaperTokens.Foreground,
                        )
                        Text(
                            text = "本地模型识别价格与规格",
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 12.sp,
                            color = PaperTokens.MutedForeground,
                        )
                    } else {
                        val headline = buildSharePreviewHeadline(pending)
                        Text(
                            text = headline,
                            fontFamily = PaperTokens.UiFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            color = PaperTokens.Foreground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            pending.storeHint?.let { PaperStoreTag(name = it) }
                            val sub = pending.link ?: buildShareSpecHint(pending)
                            if (sub.isNotEmpty()) {
                                Text(
                                    text = sub,
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 12.sp,
                                    color = PaperTokens.MutedForeground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (pending.errorMessage != null) {
                PaperAlertBanner(
                    message = pending.errorMessage,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            // 报价 / 买入（记一笔）模式切换，默认报价（不回退阶段 1 路径）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(PaperTokens.Muted)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ShareModeTab(
                    text = "算价（报价）",
                    selected = !pending.isPurchaseMode,
                    onClick = { onTogglePurchaseMode(false) },
                    modifier = Modifier.weight(1f),
                )
                ShareModeTab(
                    text = "这是买入（记一笔）",
                    selected = pending.isPurchaseMode,
                    onClick = { onTogglePurchaseMode(true) },
                    modifier = Modifier.weight(1f),
                )
            }

            if (summaries.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    PcIcon(
                        name = PcIconName.STACK,
                        size = 44.dp,
                        tint = PaperTokens.Foreground,
                        showBlob = true,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "还没有清单项",
                        fontFamily = PaperTokens.DisplayFont,
                        fontSize = 20.sp,
                        color = PaperTokens.Foreground,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .alpha(if (pending.isRecognizing) 0.5f else 1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 104.dp),
                ) {
                    item(key = "pick_header") {
                        PaperSectionHeader(icon = PcIconName.STACK, title = "已有清单项")
                    }
                    itemsIndexed(summaries, key = { _, row -> row.item.id }) { idx, summary ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !pending.isRecognizing) {
                                        onSelectItem(summary.item.id)
                                    }
                                    .defaultMinSize(minHeight = 60.dp)
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ProductThumbnail(
                                    imagePath = summary.preferredProduct?.image,
                                    category = summary.item.category,
                                    size = 40.dp,
                                    cornerRadius = PaperTokens.RadiusMd,
                                )
                                Text(
                                    text = summary.item.name,
                                    modifier = Modifier.weight(1f),
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 15.sp,
                                    color = PaperTokens.Foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                PcIcon(
                                    name = PcIconName.CHEVRON_RIGHT,
                                    size = 16.dp,
                                    tint = PaperTokens.MutedForeground,
                                )
                            }
                            if (idx == summaries.lastIndex) {
                                HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
                            }
                        }
                    }
                }
            }
        }

        // 底部新建清单项按钮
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
                onClick = onCreateNewItem,
                primary = true,
                enabled = !pending.isRecognizing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PcIcon(name = PcIconName.PLUS, size = 16.dp, tint = PaperTokens.PrimaryForeground)
                Text(
                    text = "新建清单项",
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
private fun ShareModeTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(PaperTokens.RadiusMd)
    Box(
        modifier = modifier
            .height(32.dp)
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
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontFamily = PaperTokens.UiFont,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            fontSize = 13.sp,
            color = if (selected) PaperTokens.Foreground else PaperTokens.SubtleForeground,
            maxLines = 1,
        )
    }
}

private fun buildSharePreviewHeadline(pending: PendingShareState): String {
    val parsed = pending.parsed
    val price = parsed?.price
    return when {
        price != null && price.suspicious -> "识别到 ¥${formatFenToYuan(price.value)}（待确认）"
        price != null -> "识别到 ¥${formatFenToYuan(price.value)}"
        pending.link != null -> "已提取商品链接"
        else -> "未识别到价格，选好清单项后手填"
    }
}

private fun buildShareSpecHint(pending: PendingShareState): String {
    val spec = pending.parsed?.spec ?: return ""
    val parts = buildList {
        spec[SpecField.LAYERS]?.value?.let { add("${it}层") }
        spec[SpecField.PULLS]?.value?.let { add("${it}抽") }
        spec[SpecField.PACKS]?.value?.let { add("${it}包") }
        spec[SpecField.PACKS_PER_UNIT]?.value?.let { add("每提${it}包") }
        spec[SpecField.QUANTITY]?.value?.let { add("${it}件") }
        spec[SpecField.GRAMS]?.value?.let { add("${it}克") }
        spec[SpecField.MILLILITERS]?.value?.let { add("${it}毫升") }
        spec[SpecField.PIECES]?.value?.let { add("${it}片") }
    }
    return parts.joinToString(" · ")
}
