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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shengxin.core.EvidenceSummary
import app.shengxin.core.Verdict
import app.shengxin.shopping.data.ItemSummary
import app.shengxin.shopping.data.PendingSyncInfo
import app.shengxin.shopping.reminder.ReminderPermissionState
import app.shengxin.shopping.sync.SyncStatusState
import app.shengxin.shopping.ui.components.PaperAlertBanner
import app.shengxin.shopping.ui.components.PaperButton
import app.shengxin.shopping.ui.components.PaperIconButton
import app.shengxin.shopping.ui.components.PaperSectionHeader
import app.shengxin.shopping.ui.components.ProductThumbnail
import app.shengxin.shopping.ui.formatDaysUntilShort
import app.shengxin.shopping.ui.formatMonthDay
import app.shengxin.shopping.ui.formatTimeHm
import app.shengxin.shopping.ui.formatUnitPrice
import app.shengxin.shopping.ui.label
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIcon
import app.shengxin.shopping.ui.theme.PcIconName
import app.shengxin.shopping.ui.unitSuffix

private const val RUNNING_LOW_DAYS_THRESHOLD = 7L

@Composable
fun ItemListScreen(
    summaries: List<ItemSummary>,
    onAddItem: () -> Unit,
    onSelectItem: (String) -> Unit,
    modifier: Modifier = Modifier,
    syncStatus: SyncStatusState? = null,
    pendingSyncInfo: PendingSyncInfo = PendingSyncInfo(),
    isAuthenticatedFamily: Boolean = false,
    reminderPermissionState: ReminderPermissionState = ReminderPermissionState(),
    isXiaomiDevice: Boolean = false,
    onRetrySync: () -> Unit = {},
    onOpenEvidenceCards: () -> Unit = {},
    onOpenNewProductVerify: () -> Unit = {},
    onOpenFamilyInvite: () -> Unit = {},
    onOpenServerConfig: () -> Unit = {},
    onOpenReminderSettings: () -> Unit = {},
    onOpenXiaomiGuide: () -> Unit = {},
    onLogout: () -> Unit = {},
) {
    var addMenuExpanded by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    val showOfflineBanner = isAuthenticatedFamily && syncStatus?.showOfflineBanner == true
    val showReminderUnavailableBanner = !reminderPermissionState.isAvailable
    val runningLow = remember(summaries) {
        summaries
            .filter { it.restockEstimate != null && it.restockEstimate.daysUntil <= RUNNING_LOW_DAYS_THRESHOLD }
            .sortedBy { it.restockEstimate!!.daysUntil }
    }
    val runningLowIds = remember(runningLow) { runningLow.map { it.item.id }.toSet() }
    val restItems = remember(summaries, runningLowIds) {
        summaries.filter { it.item.id !in runningLowIds }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(PaperTokens.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // 顶栏（对齐设计稿 U1-list & U11-list-offline）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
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
            if (isAuthenticatedFamily && syncStatus != null) {
                PaperIconButton(
                    icon = PcIconName.CLOUD,
                    contentDescription = if (syncStatus.showOfflineBanner) "同步失败" else "同步状态",
                    tint = if (syncStatus.showOfflineBanner) PaperTokens.Destructive else PaperTokens.MutedForeground,
                    onClick = onRetrySync,
                )
            }
            Box {
                PaperIconButton(
                    icon = PcIconName.PLUS,
                    contentDescription = "添加商品",
                    onClick = { addMenuExpanded = true },
                )
                DropdownMenu(
                    expanded = addMenuExpanded,
                    onDismissRequest = { addMenuExpanded = false },
                    modifier = Modifier.background(PaperTokens.Popover),
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "从证据卡添加",
                                fontFamily = PaperTokens.UiFont,
                                fontSize = 14.sp,
                                color = PaperTokens.Foreground,
                            )
                        },
                        leadingIcon = {
                            PcIcon(name = PcIconName.STACK, size = 16.dp, tint = PaperTokens.Foreground)
                        },
                        onClick = {
                            addMenuExpanded = false
                            onOpenEvidenceCards()
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "拍包装新建",
                                fontFamily = PaperTokens.UiFont,
                                fontSize = 14.sp,
                                color = PaperTokens.Foreground,
                            )
                        },
                        leadingIcon = {
                            PcIcon(name = PcIconName.IMAGE, size = 16.dp, tint = PaperTokens.Foreground)
                        },
                        onClick = {
                            addMenuExpanded = false
                            onOpenNewProductVerify()
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "手动新建清单项",
                                fontFamily = PaperTokens.UiFont,
                                fontSize = 14.sp,
                                color = PaperTokens.Foreground,
                            )
                        },
                        leadingIcon = {
                            PcIcon(name = PcIconName.PLUS, size = 16.dp, tint = PaperTokens.Foreground)
                        },
                        onClick = {
                            addMenuExpanded = false
                            onAddItem()
                        },
                    )
                }
            }
            if (isAuthenticatedFamily) {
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
                                    text = "预置证据卡",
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
                                onOpenEvidenceCards()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "家庭与邀请码",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Foreground,
                                )
                            },
                            leadingIcon = {
                                PcIcon(name = PcIconName.USERS, size = 16.dp, tint = PaperTokens.Foreground)
                            },
                            onClick = {
                                menuExpanded = false
                                onOpenFamilyInvite()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "立即同步",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Foreground,
                                )
                            },
                            leadingIcon = {
                                PcIcon(name = PcIconName.REFRESH, size = 16.dp, tint = PaperTokens.Foreground)
                            },
                            onClick = {
                                menuExpanded = false
                                onRetrySync()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "服务器地址",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Foreground,
                                )
                            },
                            leadingIcon = {
                                PcIcon(name = PcIconName.SERVER, size = 16.dp, tint = PaperTokens.Foreground)
                            },
                            onClick = {
                                menuExpanded = false
                                onOpenServerConfig()
                            },
                        )
                        if (isXiaomiDevice) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "小米提醒设置",
                                        fontFamily = PaperTokens.UiFont,
                                        fontSize = 14.sp,
                                        color = PaperTokens.Foreground,
                                    )
                                },
                                leadingIcon = {
                                    PcIcon(name = PcIconName.CLOCK, size = 16.dp, tint = PaperTokens.Foreground)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onOpenXiaomiGuide()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "退出登录",
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 14.sp,
                                    color = PaperTokens.Destructive,
                                )
                            },
                            leadingIcon = {
                                PcIcon(name = PcIconName.CLOSE, size = 16.dp, tint = PaperTokens.Destructive)
                            },
                            onClick = {
                                menuExpanded = false
                                onLogout()
                            },
                        )
                    }
                }
            }
        }

        if (showReminderUnavailableBanner) {
            PaperAlertBanner(
                message = reminderPermissionState.unavailableMessage(),
                actionLabel = "去授权",
                onAction = onOpenReminderSettings,
                modifier = Modifier.padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = if (showOfflineBanner) 8.dp else 12.dp,
                ),
            )
        }

        if (showOfflineBanner && syncStatus != null) {
            OfflineSyncBanner(
                reason = syncStatus.errorReason ?: "网络已断开",
                pendingSyncInfo = pendingSyncInfo,
                errorSinceMs = syncStatus.errorSinceMs,
                isSyncing = syncStatus.isSyncing,
                onRetry = onRetrySync,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            )
        }

        if (summaries.isEmpty()) {
            EmptyListBody(
                onOpenEvidenceCards = onOpenEvidenceCards,
                onOpenNewProductVerify = onOpenNewProductVerify,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            ) {
                if (runningLow.isNotEmpty()) {
                    item(key = "section_running_low") {
                        PaperSectionHeader(
                            icon = PcIconName.CLOCK,
                            title = "快用完",
                        )
                    }
                    itemsIndexed(
                        items = runningLow,
                        key = { _, row -> "low_${row.item.id}" },
                    ) { index, summary ->
                        ItemSummaryRow(
                            summary = summary,
                            isLast = index == runningLow.lastIndex,
                            emphasizeRestockDays = true,
                            onClick = { onSelectItem(summary.item.id) },
                        )
                    }
                    if (restItems.isNotEmpty()) {
                        item(key = "section_gap") {
                            Spacer(Modifier.height(22.dp))
                        }
                    }
                }

                if (restItems.isNotEmpty()) {
                    item(key = "section_rest") {
                        PaperSectionHeader(
                            icon = PcIconName.STACK,
                            title = "其余",
                        )
                    }
                    itemsIndexed(
                        items = restItems,
                        key = { _, row -> row.item.id },
                    ) { index, summary ->
                        ItemSummaryRow(
                            summary = summary,
                            isLast = index == restItems.lastIndex,
                            emphasizeRestockDays = false,
                            onClick = { onSelectItem(summary.item.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineSyncBanner(
    reason: String,
    pendingSyncInfo: PendingSyncInfo,
    errorSinceMs: Long?,
    isSyncing: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subLine = if (pendingSyncInfo.pendingItemCount > 0) {
        val sinceMs = pendingSyncInfo.oldestQueuedAtMs ?: errorSinceMs
        val sinceSuffix = sinceMs?.let { " · ${formatTimeHm(it)} 起" }.orEmpty()
        "${pendingSyncInfo.pendingItemCount} 项待同步$sinceSuffix"
    } else {
        "本地照常增删改 · 恢复后自动同步"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
            .background(PaperTokens.Destructive.copy(alpha = 0.08f))
            .border(
                width = 1.dp,
                color = PaperTokens.Destructive.copy(alpha = 0.24f),
                shape = RoundedCornerShape(PaperTokens.RadiusMd),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PcIcon(
            name = PcIconName.WARNING,
            size = 18.dp,
            tint = PaperTokens.Destructive,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "同步失败 · $reason",
                fontFamily = PaperTokens.UiFont,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                color = PaperTokens.Destructive,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                text = subLine,
                fontFamily = PaperTokens.UiFont,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = PaperTokens.Destructive.copy(alpha = 0.80f),
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
        Row(
            modifier = Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                .clickable(enabled = !isSyncing, role = Role.Button, onClick = onRetry)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            PcIcon(
                name = PcIconName.REFRESH,
                size = 15.dp,
                tint = PaperTokens.Foreground,
            )
            Text(
                text = if (isSyncing) "重试中" else "重试",
                fontFamily = PaperTokens.UiFont,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = PaperTokens.Foreground,
            )
        }
    }
}

@Composable
private fun EmptyListBody(
    onOpenEvidenceCards: () -> Unit,
    onOpenNewProductVerify: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        PcIcon(
            name = PcIconName.COPY,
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
            onClick = onOpenEvidenceCards,
            primary = true,
            height = 48.dp,
            horizontalPadding = 24.dp,
        ) {
            PcIcon(name = PcIconName.STACK, size = 16.dp, tint = PaperTokens.PrimaryForeground)
            Text(
                text = "从证据卡添加",
                fontFamily = PaperTokens.UiFont,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
                color = PaperTokens.PrimaryForeground,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .height(42.dp)
                .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                .clickable(role = Role.Button, onClick = onOpenNewProductVerify)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PcIcon(name = PcIconName.IMAGE, size = 16.dp, tint = PaperTokens.Foreground)
            Text(
                text = "拍包装新建",
                fontFamily = PaperTokens.UiFont,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = PaperTokens.Foreground,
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
    emphasizeRestockDays: Boolean = false,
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
                brandIcon = summary.preferredProduct?.brandIcon,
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

            val restock = summary.restockEstimate
            if (restock == null) {
                Text(
                    text = "—",
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 13.sp,
                    color = PaperTokens.MutedForeground,
                )
            } else if (emphasizeRestockDays) {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    val primaryColor = if (restock.daysUntil < 0L) PaperTokens.Destructive else PaperTokens.Foreground
                    if (restock.daysUntil > 0L) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = restock.daysUntil.toString(),
                                fontFamily = PaperTokens.DisplayFont,
                                fontWeight = FontWeight.Normal,
                                fontSize = 26.sp,
                                lineHeight = 26.sp,
                                color = primaryColor,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                            Text(
                                text = "天",
                                fontFamily = PaperTokens.UiFont,
                                fontSize = 12.sp,
                                color = PaperTokens.MutedForeground,
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                    } else {
                        Text(
                            text = formatDaysUntilShort(restock.daysUntil),
                            fontFamily = PaperTokens.UiFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp,
                            color = primaryColor,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                    Text(
                        text = formatMonthDay(restock.restockDate),
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        color = PaperTokens.MutedForeground,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = formatMonthDay(restock.restockDate),
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        lineHeight = 18.sp,
                        color = PaperTokens.Foreground,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Text(
                        text = formatDaysUntilShort(restock.daysUntil),
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        color = PaperTokens.MutedForeground,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            }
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
                category = summary.item.category,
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
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
            if (summary.hasPendingSync) {
                PcIcon(
                    name = PcIconName.UPLOAD,
                    size = 13.dp,
                    tint = PaperTokens.MutedForeground,
                    contentDescription = "待同步",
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
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
private fun SummarySubline(summary: ItemSummary) {
    val unitPrice = summary.unitPrice
    val goodLine = summary.priceLines.goodLine
    val suffix = summary.item.basis.unitSuffix(summary.item.category)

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

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = subText,
            fontFamily = PaperTokens.UiFont,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.weight(1f, fill = false),
        )
        if (summary.hasPendingSync) {
            PcIcon(
                name = PcIconName.UPLOAD,
                size = 13.dp,
                tint = PaperTokens.MutedForeground,
                contentDescription = "待同步",
            )
        }
    }
}
