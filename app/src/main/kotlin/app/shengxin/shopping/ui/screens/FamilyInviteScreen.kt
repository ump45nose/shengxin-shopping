package app.shengxin.shopping.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shengxin.shopping.sync.FamilyInfo
import app.shengxin.shopping.sync.InviteInfo
import app.shengxin.shopping.ui.components.PaperAlertBanner
import app.shengxin.shopping.ui.components.PaperButton
import app.shengxin.shopping.ui.components.PaperIconButton
import app.shengxin.shopping.ui.components.PaperSectionHeader
import app.shengxin.shopping.ui.formatQuoteTime
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIcon
import app.shengxin.shopping.ui.theme.PcIconName
import java.time.Instant

data class FamilyInviteUiState(
    val isLoadingInvite: Boolean = false,
    val errorMessage: String? = null,
)

@Composable
fun FamilyInviteScreen(
    family: FamilyInfo,
    currentUserId: String,
    invite: InviteInfo?,
    uiState: FamilyInviteUiState,
    fromCreation: Boolean,
    onBack: () -> Unit,
    onEnsureInviteLoaded: () -> Unit,
    onRegenerateInvite: () -> Unit,
    onCopyCode: (String) -> Unit,
    onShareCode: (familyName: String, code: String) -> Unit,
    onProceedToList: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(family.id) {
        onEnsureInviteLoaded()
    }

    val code = invite?.code?.uppercase()
    val part1 = code?.take(3)
    val part2 = code?.drop(3)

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
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        bottom = if (fromCreation) 120.dp else 36.dp,
                    ),
            ) {
                Text(
                    text = family.name,
                    fontFamily = PaperTokens.DisplayFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 28.sp,
                    lineHeight = 34.sp,
                    color = PaperTokens.Foreground,
                )

                // 邀请码区（对齐 U2-invite.png）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 34.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PcIcon(
                            name = PcIconName.KEY,
                            size = 16.dp,
                            tint = PaperTokens.MutedForeground,
                        )
                        Text(
                            text = "邀请码",
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 13.sp,
                            color = PaperTokens.MutedForeground,
                        )
                    }

                    if (part1 != null && part2 != null) {
                        Row(
                            modifier = Modifier
                                .padding(top = 10.dp)
                                .semantics { contentDescription = "邀请码 $code" },
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = part1,
                                fontFamily = PaperTokens.DisplayFont,
                                fontWeight = FontWeight.Normal,
                                fontSize = 56.sp,
                                lineHeight = 60.sp,
                                letterSpacing = 3.sp,
                                color = PaperTokens.Foreground,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                            Text(
                                text = part2,
                                fontFamily = PaperTokens.DisplayFont,
                                fontWeight = FontWeight.Normal,
                                fontSize = 56.sp,
                                lineHeight = 60.sp,
                                letterSpacing = 3.sp,
                                color = PaperTokens.Foreground,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                    } else {
                        Text(
                            text = if (uiState.isLoadingInvite) "生成中…" else "— —",
                            fontFamily = PaperTokens.DisplayFont,
                            fontWeight = FontWeight.Normal,
                            fontSize = 44.sp,
                            lineHeight = 52.sp,
                            color = PaperTokens.Faint,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }

                    // 过期时间 + 换一个
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (invite != null && invite.expiresAt > 0L) {
                            PcIcon(
                                name = PcIconName.CLOCK,
                                size = 14.dp,
                                tint = PaperTokens.MutedForeground,
                            )
                            Spacer(Modifier.padding(horizontal = 3.dp))
                            Text(
                                text = "有效至 ${formatQuoteTime(Instant.ofEpochMilli(invite.expiresAt))}",
                                fontFamily = PaperTokens.UiFont,
                                fontSize = 13.sp,
                                color = PaperTokens.MutedForeground,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                                .clickable(enabled = !uiState.isLoadingInvite, role = Role.Button) {
                                    onRegenerateInvite()
                                }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PcIcon(
                                name = PcIconName.REFRESH,
                                size = 16.dp,
                                tint = PaperTokens.Foreground,
                            )
                            Text(
                                text = "换一个",
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = PaperTokens.Foreground,
                            )
                        }
                    }

                    if (uiState.errorMessage != null) {
                        PaperAlertBanner(
                            message = uiState.errorMessage,
                            actionLabel = "重试",
                            onAction = onRegenerateInvite,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }

                    // 复制 + 分享
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PaperButton(
                            onClick = { code?.let(onCopyCode) },
                            primary = false,
                            enabled = code != null,
                            height = 48.dp,
                            modifier = Modifier.weight(1f),
                        ) {
                            PcIcon(
                                name = PcIconName.COPY,
                                size = 16.dp,
                                tint = PaperTokens.Foreground,
                            )
                            Text(
                                text = "复制",
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = PaperTokens.Foreground,
                            )
                        }
                        PaperButton(
                            onClick = { code?.let { onShareCode(family.name, it) } },
                            primary = false,
                            enabled = code != null,
                            height = 48.dp,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = "分享",
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = PaperTokens.Foreground,
                            )
                        }
                    }
                }

                // 家人成员列表（对齐 U2-invite.png）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 38.dp),
                ) {
                    PaperSectionHeader(icon = PcIconName.USERS, title = "家人")
                    family.members.forEachIndexed { index, member ->
                        HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 60.dp)
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            PcIcon(
                                name = PcIconName.USER,
                                size = 18.dp,
                                tint = PaperTokens.Foreground,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = member.nickname,
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 15.sp,
                                    color = PaperTokens.Foreground,
                                )
                                val sub = when {
                                    member.userId == currentUserId && index == 0 -> "我 · 创建"
                                    member.userId == currentUserId -> "我"
                                    index == 0 -> "创建"
                                    else -> "成员"
                                }
                                Text(
                                    text = sub,
                                    fontFamily = PaperTokens.UiFont,
                                    fontSize = 12.sp,
                                    color = PaperTokens.MutedForeground,
                                )
                            }
                        }
                        if (index == family.members.lastIndex) {
                            HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
                        }
                    }
                }
            }
        }

        // 创建家庭后首次进入时显示底部「下一步」（对齐 U2-invite.png）
        if (fromCreation) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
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
                        onClick = onProceedToList,
                        primary = true,
                        height = 48.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "下一步",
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
