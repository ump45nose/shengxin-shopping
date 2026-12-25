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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.shengxin.shopping.sync.InvitePreview
import app.shengxin.shopping.ui.components.PaperButton
import app.shengxin.shopping.ui.components.PaperIconButton
import app.shengxin.shopping.ui.components.PaperLabeledInput
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIcon
import app.shengxin.shopping.ui.theme.PcIconName

data class JoinFamilyUiState(
    val code: String = "",
    val isLookingUp: Boolean = false,
    val preview: InvitePreview? = null,
    val inviteError: String? = null,
    val isSubmitting: Boolean = false,
    val createError: String? = null,
)

@Composable
fun JoinFamilyScreen(
    state: JoinFamilyUiState,
    defaultFamilyNameHint: String,
    onBack: () -> Unit,
    onCodeChange: (String) -> Unit,
    onJoin: () -> Unit,
    onCreateFamily: (String) -> Unit,
    onClearCreateError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }

    val isError = state.inviteError != null
    val shape = RoundedCornerShape(PaperTokens.RadiusMd)
    val borderColor = when {
        isError -> PaperTokens.Destructive
        focused -> PaperTokens.Ring
        else -> PaperTokens.Input
    }
    val haloColor = when {
        isError -> PaperTokens.Destructive.copy(alpha = 0.18f)
        focused -> PaperTokens.Ring.copy(alpha = 0.20f)
        else -> Color.Transparent
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PaperTokens.Background)
            .statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部返回栏（对齐 U2-join.png）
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
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 120.dp),
            ) {
                Text(
                    text = "加入家庭",
                    fontFamily = PaperTokens.DisplayFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 28.sp,
                    lineHeight = 34.sp,
                    color = PaperTokens.Foreground,
                )

                // 邀请码大输入框
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 34.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "邀请码",
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 13.sp,
                        color = PaperTokens.MutedForeground,
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(72.dp)
                            .drawBehind {
                                if (isError || focused) {
                                    val spread = 3.dp.toPx()
                                    val radius = (PaperTokens.RadiusMd + 2.dp).toPx()
                                    drawRoundRect(
                                        color = haloColor,
                                        topLeft = Offset(-spread, -spread),
                                        size = Size(size.width + spread * 2, size.height + spread * 2),
                                        cornerRadius = CornerRadius(radius, radius),
                                    )
                                }
                            }
                            .clip(shape)
                            .background(PaperTokens.Card)
                            .border(
                                width = if (isError || focused) 1.5.dp else 1.dp,
                                color = borderColor,
                                shape = shape,
                            )
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (state.code.isEmpty()) {
                            Text(
                                text = "6 位邀请码",
                                fontFamily = PaperTokens.DisplayFont,
                                fontSize = 28.sp,
                                color = PaperTokens.Faint,
                            )
                        }
                        BasicTextField(
                            value = state.code,
                            onValueChange = { raw ->
                                val cleaned = raw.uppercase()
                                    .filter { it.isLetterOrDigit() }
                                    .take(6)
                                onCodeChange(cleaned)
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = PaperTokens.DisplayFont,
                                fontWeight = FontWeight.Normal,
                                fontSize = 40.sp,
                                letterSpacing = 4.8.sp,
                                color = PaperTokens.Foreground,
                                fontFeatureSettings = "tnum",
                            ),
                            cursorBrush = SolidColor(PaperTokens.Ring),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                keyboardType = KeyboardType.Ascii,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focused = it.isFocused },
                        )
                    }

                    if (state.inviteError != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            PcIcon(
                                name = PcIconName.WARNING,
                                size = 14.dp,
                                tint = PaperTokens.Destructive,
                            )
                            Text(
                                text = state.inviteError,
                                fontFamily = PaperTokens.UiFont,
                                fontSize = 13.sp,
                                color = PaperTokens.Destructive,
                            )
                        }
                    } else if (state.isLookingUp) {
                        Text(
                            text = "正在查询邀请码…",
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 13.sp,
                            color = PaperTokens.MutedForeground,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }

                    // 邀请码有效预览行（对齐 U2-join.png）
                    if (state.preview != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp),
                        ) {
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
                                    name = PcIconName.USERS,
                                    size = 20.dp,
                                    tint = PaperTokens.Foreground,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = state.preview.familyName,
                                        fontFamily = PaperTokens.UiFont,
                                        fontSize = 15.sp,
                                        color = PaperTokens.Foreground,
                                    )
                                    val subtitle = if (state.preview.memberCount > 1) {
                                        "${state.preview.ownerNickname} · ${state.preview.memberCount} 位成员"
                                    } else {
                                        state.preview.ownerNickname
                                    }
                                    Text(
                                        text = subtitle,
                                        fontFamily = PaperTokens.UiFont,
                                        fontSize = 12.sp,
                                        color = PaperTokens.MutedForeground,
                                    )
                                }
                                PcIcon(
                                    name = PcIconName.OK,
                                    size = 20.dp,
                                    tint = PaperTokens.Success,
                                    contentDescription = "邀请码有效",
                                )
                            }
                            HorizontalDivider(thickness = 1.dp, color = PaperTokens.Border)
                        }
                    }
                }

                // 居中「+ 创建新家庭」（对齐 U2-join.png）
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 38.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .height(44.dp)
                            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                            .clickable(role = Role.Button) {
                                onClearCreateError()
                                showCreateDialog = true
                            }
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PcIcon(
                            name = PcIconName.PLUS,
                            size = 16.dp,
                            tint = PaperTokens.Foreground,
                        )
                        Text(
                            text = "创建新家庭",
                            fontFamily = PaperTokens.UiFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            color = PaperTokens.Foreground,
                        )
                    }
                }
            }
        }

        // 底部悬浮玻璃操作条（对齐 U2-join.png）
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
                    onClick = onJoin,
                    primary = true,
                    enabled = state.preview != null && !state.isSubmitting,
                    height = 48.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (state.isSubmitting) "加入中…" else "加入",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        color = PaperTokens.PrimaryForeground,
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateFamilyDialog(
            placeholder = defaultFamilyNameHint,
            isSubmitting = state.isSubmitting,
            serverError = state.createError,
            onDismiss = { if (!state.isSubmitting) showCreateDialog = false },
            onCreate = { name -> onCreateFamily(name) },
        )
    }
}

@Composable
private fun CreateFamilyDialog(
    placeholder: String,
    isSubmitting: Boolean,
    serverError: String?,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var familyName by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    val shownError = localError ?: serverError

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PaperTokens.RadiusXl))
                .background(PaperTokens.Background)
                .border(1.dp, PaperTokens.Border, RoundedCornerShape(PaperTokens.RadiusXl))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "创建新家庭",
                fontFamily = PaperTokens.DisplayFont,
                fontSize = 22.sp,
                color = PaperTokens.Foreground,
            )
            PaperLabeledInput(
                label = "家庭名称",
                value = familyName,
                onValueChange = {
                    familyName = it
                    localError = null
                },
                placeholder = placeholder,
                isError = shownError != null,
                errorText = shownError,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PaperButton(
                    onClick = onDismiss,
                    primary = false,
                    enabled = !isSubmitting,
                    height = 44.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "取消",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = PaperTokens.Foreground,
                    )
                }
                PaperButton(
                    onClick = {
                        val trimmed = familyName.trim()
                        if (trimmed.isEmpty()) {
                            localError = "请填写家庭名称"
                        } else if (trimmed.codePointCount(0, trimmed.length) > 24) {
                            localError = "家庭名称不超过 24 字"
                        } else {
                            onCreate(trimmed)
                        }
                    },
                    primary = true,
                    enabled = !isSubmitting,
                    height = 44.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = if (isSubmitting) "创建中…" else "创建",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = PaperTokens.PrimaryForeground,
                    )
                }
            }
        }
    }
}
