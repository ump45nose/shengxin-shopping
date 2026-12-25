package app.shengxin.shopping.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.Verdict
import app.shengxin.shopping.data.ItemSummary
import app.shengxin.shopping.ui.components.PaperButton
import app.shengxin.shopping.ui.components.PaperIconButton
import app.shengxin.shopping.ui.components.PaperSectionHeader
import app.shengxin.shopping.ui.components.ProductThumbnail
import app.shengxin.shopping.ui.formatUnitPrice
import app.shengxin.shopping.ui.label
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIcon
import app.shengxin.shopping.ui.theme.PcIconName
import app.shengxin.shopping.ui.unitSuffix

@Composable
fun ItemListScreen(
    summaries: List<ItemSummary>,
    onAddItem: () -> Unit,
    onSelectItem: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(PaperTokens.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // 顶栏（对齐设计稿 U1-list）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "清单",
                fontFamily = PaperTokens.DisplayFont,
                fontWeight = FontWeight.Normal,
                fontSize = 28.sp,
                lineHeight = 34.sp,
                color = PaperTokens.Foreground,
            )
            Spacer(Modifier.weight(1f))
            PaperIconButton(
                icon = PcIconName.PLUS,
                contentDescription = "新建清单项",
                onClick = onAddItem,
            )
        }

        if (summaries.isEmpty()) {
            EmptyListBody(
                onAddItem = onAddItem,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            ) {
                item(key = "section_rest") {
                    PaperSectionHeader(
                        icon = PcIconName.STACK,
                        title = "其余",
                    )
                }
                itemsIndexed(
                    items = summaries,
                    key = { _, row -> row.item.id },
                ) { index, summary ->
                    ItemSummaryRow(
                        summary = summary,
                        isLast = index == summaries.lastIndex,
                        onClick = { onSelectItem(summary.item.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyListBody(
    onAddItem: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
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
            text = "清单是空的",
            fontFamily = PaperTokens.DisplayFont,
            fontWeight = FontWeight.Normal,
            fontSize = 20.sp,
            color = PaperTokens.Foreground,
        )
        Spacer(Modifier.height(20.dp))
        PaperButton(
            onClick = onAddItem,
            primary = true,
            height = 48.dp,
            horizontalPadding = 24.dp,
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

@Composable
fun ItemSummaryRow(
    summary: ItemSummary,
    isLast: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val display = resolveSummaryRowDisplay(summary)
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .defaultMinSize(minHeight = 64.dp)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ProductThumbnail(
                imagePath = summary.preferredProduct?.image,
                category = summary.item.category,
                size = 44.dp,
                cornerRadius = PaperTokens.RadiusMd,
                evidenceBadge = summary.evidenceSummary,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = summary.item.name,
                    fontFamily = PaperTokens.UiFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    color = PaperTokens.Foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (display.isPendingDraft) {
                    PendingSummarySubline(
                        summary = summary,
                        previousQuoteLine = display.previousQuoteLine,
                    )
                } else {
                    SummarySubline(summary = summary)
                }
            }

            Text(
                text = "—",
                fontFamily = PaperTokens.UiFont,
                fontSize = 13.sp,
                color = PaperTokens.MutedForeground,
            )
        }
        if (isLast) {
            HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
        }
    }
}

internal data class SummaryRowDisplayState(
    val isPendingDraft: Boolean,
    val previousQuoteLine: String?,
)

internal fun resolveSummaryRowDisplay(summary: ItemSummary): SummaryRowDisplayState {
    return if (summary.hasPendingDraft) {
        SummaryRowDisplayState(
            isPendingDraft = true,
            previousQuoteLine = formatPreviousQuoteLine(
                formalUnitPrice = summary.unitPrice,
                formalVerdict = summary.verdict,
                basis = summary.item.basis,
            ),
        )
    } else {
        SummaryRowDisplayState(
            isPendingDraft = false,
            previousQuoteLine = null,
        )
    }
}

@Composable
private fun PendingSummarySubline(
    summary: ItemSummary,
    previousQuoteLine: String?,
) {
    val goodLine = summary.priceLines.goodLine
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "?",
                fontFamily = PaperTokens.UiFont,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = PaperTokens.MutedForeground,
            )
            Box(
                modifier = Modifier
                    .height(18.dp)
                    .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                    .background(PaperTokens.Warning.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp),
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
            if (previousQuoteLine == null && goodLine != null) {
                Text(
                    text = "· 线 ¥${formatUnitPrice(goodLine)}",
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = PaperTokens.MutedForeground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
        if (previousQuoteLine != null) {
            Text(
                text = previousQuoteLine,
                fontFamily = PaperTokens.UiFont,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = PaperTokens.MutedForeground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
private fun SummarySubline(summary: ItemSummary) {
    val unitPrice = summary.unitPrice
    val goodLine = summary.priceLines.goodLine
    val suffix = summary.item.basis.unitSuffix()

    val subText = buildAnnotatedString {
        if (unitPrice != null) {
            val v = summary.verdict
            if (v != null) {
                val verdictColor = when (v) {
                    Verdict.STOCK_UP -> PaperTokens.Success
                    Verdict.BUY -> PaperTokens.Info
                    Verdict.WAIT -> PaperTokens.Warning
                }
                withStyle(SpanStyle(color = verdictColor, fontWeight = FontWeight.Medium)) {
                    append(v.label())
                }
                append("　")
            }
            withStyle(SpanStyle(color = PaperTokens.MutedForeground)) {
                append("¥${formatUnitPrice(unitPrice)}$suffix")
                if (goodLine != null) {
                    append(" · 线 ¥${formatUnitPrice(goodLine)}")
                } else {
                    append(" · 设好价线")
                }
            }
        } else {
            if (summary.evidenceSummary == EvidenceSummary.UNKNOWN) {
                withStyle(SpanStyle(color = PaperTokens.Warning)) {
                    append("未知")
                }
                append("　")
            }
            withStyle(SpanStyle(color = PaperTokens.MutedForeground)) {
                append("未记价")
                if (goodLine != null) {
                    append(" · 线 ¥${formatUnitPrice(goodLine)}")
                }
            }
        }
    }

    Text(
        text = subText,
        fontFamily = PaperTokens.UiFont,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
    )
}
