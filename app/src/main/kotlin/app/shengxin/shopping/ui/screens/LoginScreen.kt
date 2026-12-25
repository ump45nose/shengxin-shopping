package app.shengxin.shopping.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.shengxin.shopping.sync.DEFAULT_SERVER_URL
import app.shengxin.shopping.sync.normalizeServerUrl
import app.shengxin.shopping.ui.ServerCheckState
import app.shengxin.shopping.ui.components.PaperAlertBanner
import app.shengxin.shopping.ui.components.PaperButton
import app.shengxin.shopping.ui.components.PaperIconButton
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIcon
import app.shengxin.shopping.ui.theme.PcIconName

enum class AuthErrorTarget { ACCOUNT, NICKNAME, PASSWORD }

data class AuthFormState(
    val isRegisterMode: Boolean = false,
    val isSubmitting: Boolean = false,
    val errorTarget: AuthErrorTarget? = null,
    val errorMessage: String? = null,
)

private val ACCOUNT_REGEX = Regex("^[a-z0-9_]{3,32}$")

@Composable
fun LoginScreen(
    formState: AuthFormState,
    serverUrl: String,
    serverCheck: ServerCheckState,
    onSwitchMode: (Boolean) -> Unit,
    onSubmitLogin: (account: String, password: String) -> Unit,
    onSubmitRegister: (account: String, password: String, nickname: String) -> Unit,
    onClearError: () -> Unit,
    onCheckServer: (String?) -> Unit,
    onSaveServerUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    reauthAccount: String? = null,
    pendingUploadCount: Int = 0,
    onSwitchAccount: () -> Unit = {},
) {
    val isReauthMode = !reauthAccount.isNullOrBlank()
    var account by remember { mutableStateOf(reauthAccount.orEmpty()) }
    var wasReauth by remember { mutableStateOf(isReauthMode) }
    var nickname by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var localErrorTarget by remember { mutableStateOf<AuthErrorTarget?>(null) }
    var localErrorMessage by remember { mutableStateOf<String?>(null) }
    var showServerDialog by remember { mutableStateOf(false) }
    var showSwitchAccountDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onCheckServer(null)
    }

    val effectiveTarget = localErrorTarget ?: formState.errorTarget
    val effectiveError = localErrorMessage ?: formState.errorMessage

    fun clearAllErrors() {
        localErrorTarget = null
        localErrorMessage = null
        onClearError()
    }

    LaunchedEffect(reauthAccount) {
        if (!reauthAccount.isNullOrBlank()) {
            account = reauthAccount
            password = ""
            clearAllErrors()
            wasReauth = true
        } else if (wasReauth) {
            account = ""
            password = ""
            clearAllErrors()
            wasReauth = false
        }
    }

    fun submit() {
        clearAllErrors()
        val cleanAccount = (reauthAccount ?: account).trim()
        val cleanNickname = nickname.trim()
        if (!isReauthMode && formState.isRegisterMode) {
            if (!cleanAccount.matches(ACCOUNT_REGEX)) {
                localErrorTarget = AuthErrorTarget.ACCOUNT
                localErrorMessage = "账号需 3–32 位小写字母、数字或下划线"
                return
            }
            val nickLen = cleanNickname.codePointCount(0, cleanNickname.length)
            if (nickLen !in 1..16) {
                localErrorTarget = AuthErrorTarget.NICKNAME
                localErrorMessage = "昵称需 1–16 字"
                return
            }
            val passLen = password.codePointCount(0, password.length)
            if (passLen < 8) {
                localErrorTarget = AuthErrorTarget.PASSWORD
                localErrorMessage = "密码至少 8 位"
                return
            }
            onSubmitRegister(cleanAccount, password, cleanNickname)
        } else {
            if (cleanAccount.isEmpty()) {
                localErrorTarget = AuthErrorTarget.ACCOUNT
                localErrorMessage = "请输入账号"
                return
            }
            if (password.isEmpty()) {
                localErrorTarget = AuthErrorTarget.PASSWORD
                localErrorMessage = "请输入密码"
                return
            }
            onSubmitLogin(cleanAccount, password)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PaperTokens.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(84.dp))

            Text(
                text = "省心购物",
                fontFamily = PaperTokens.DisplayFont,
                fontWeight = FontWeight.Normal,
                fontSize = 44.sp,
                lineHeight = 48.sp,
                color = PaperTokens.Foreground,
            )

            if (isReauthMode) {
                PaperAlertBanner(
                    message = "登录已失效，请重新登录",
                    modifier = Modifier.padding(top = 28.dp),
                )
            } else {
                // 登录 / 注册切换胶囊（对齐 U1-login.png）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(PaperTokens.Muted)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    AuthModeTab(
                        label = "登录",
                        selected = !formState.isRegisterMode,
                        onClick = {
                            clearAllErrors()
                            onSwitchMode(false)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    AuthModeTab(
                        label = "注册",
                        selected = formState.isRegisterMode,
                        onClick = {
                            clearAllErrors()
                            onSwitchMode(true)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                AuthInputField(
                    label = "账号",
                    value = reauthAccount ?: account,
                    onValueChange = {
                        if (!isReauthMode) {
                            account = it
                            clearAllErrors()
                        }
                    },
                    placeholder = if (!isReauthMode && formState.isRegisterMode) "小写字母、数字或下划线" else "",
                    readOnly = isReauthMode,
                    isError = effectiveTarget == AuthErrorTarget.ACCOUNT && effectiveError != null,
                    errorMessage = if (effectiveTarget == AuthErrorTarget.ACCOUNT) effectiveError else null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Next,
                    ),
                )

                if (!isReauthMode && formState.isRegisterMode) {
                    AuthInputField(
                        label = "昵称",
                        value = nickname,
                        onValueChange = {
                            nickname = it
                            clearAllErrors()
                        },
                        placeholder = "例：小林",
                        isError = effectiveTarget == AuthErrorTarget.NICKNAME && effectiveError != null,
                        errorMessage = if (effectiveTarget == AuthErrorTarget.NICKNAME) effectiveError else null,
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Next,
                        ),
                    )
                }

                AuthInputField(
                    label = "密码",
                    value = password,
                    onValueChange = {
                        password = it
                        clearAllErrors()
                    },
                    placeholder = if (!isReauthMode && formState.isRegisterMode) "至少 8 位" else "",
                    isPassword = true,
                    showPassword = showPassword,
                    onTogglePassword = { showPassword = !showPassword },
                    isError = effectiveTarget == AuthErrorTarget.PASSWORD && effectiveError != null,
                    errorMessage = if (effectiveTarget == AuthErrorTarget.PASSWORD) effectiveError else null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { if (!formState.isSubmitting) submit() }),
                )

                PaperButton(
                    onClick = ::submit,
                    primary = true,
                    enabled = !formState.isSubmitting,
                    height = 48.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                ) {
                    Text(
                        text = when {
                            formState.isSubmitting && !isReauthMode && formState.isRegisterMode -> "注册中…"
                            formState.isSubmitting -> "登录中…"
                            !isReauthMode && formState.isRegisterMode -> "注册"
                            else -> "登录"
                        },
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        color = PaperTokens.PrimaryForeground,
                    )
                }

                if (isReauthMode) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .height(44.dp)
                                .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                                .clickable(enabled = !formState.isSubmitting, role = Role.Button) {
                                    if (pendingUploadCount > 0) {
                                        showSwitchAccountDialog = true
                                    } else {
                                        onSwitchAccount()
                                    }
                                }
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "换账号",
                                fontFamily = PaperTokens.UiFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = PaperTokens.MutedForeground,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f, fill = true))
            Spacer(Modifier.height(28.dp))

            // 底部「服务器」小字入口（显示连通状态，点击改地址）
            ServerFooterEntry(
                serverUrl = serverUrl,
                serverCheck = serverCheck,
                onClick = { showServerDialog = true },
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 18.dp),
            )
        }
    }

    if (showSwitchAccountDialog) {
        SwitchAccountConfirmDialog(
            pendingUploadCount = pendingUploadCount,
            onDismiss = { showSwitchAccountDialog = false },
            onConfirm = {
                showSwitchAccountDialog = false
                onSwitchAccount()
            },
        )
    }

    if (showServerDialog) {
        ServerConfigDialog(
            currentUrl = serverUrl,
            checkState = serverCheck,
            onDismiss = { showServerDialog = false },
            onTest = { url -> onCheckServer(url) },
            onSave = { url ->
                onSaveServerUrl(url)
                showServerDialog = false
            },
        )
    }
}

@Composable
private fun SwitchAccountConfirmDialog(
    pendingUploadCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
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
                text = "确认换账号",
                fontFamily = PaperTokens.DisplayFont,
                fontSize = 22.sp,
                color = PaperTokens.Foreground,
            )
            Text(
                text = "还有 ${pendingUploadCount} 项没上传，换账号会删除",
                fontFamily = PaperTokens.UiFont,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = PaperTokens.Foreground,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PaperButton(
                    onClick = onDismiss,
                    primary = false,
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
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                        .background(PaperTokens.Destructive)
                        .clickable(role = Role.Button, onClick = onConfirm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "换账号",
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

@Composable
private fun AuthModeTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(PaperTokens.RadiusMd)
    Box(
        modifier = modifier
            .height(40.dp)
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
            .clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontFamily = PaperTokens.UiFont,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            fontSize = 14.sp,
            color = if (selected) PaperTokens.Foreground else PaperTokens.MutedForeground,
        )
    }
}

@Composable
private fun AuthInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    readOnly: Boolean = false,
    isPassword: Boolean = false,
    showPassword: Boolean = false,
    onTogglePassword: (() -> Unit)? = null,
    isError: Boolean = false,
    errorMessage: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var focused by remember { mutableStateOf(false) }
    val showFocused = focused && !readOnly
    val shape = RoundedCornerShape(PaperTokens.RadiusMd)
    val borderColor = when {
        isError -> PaperTokens.Destructive
        showFocused -> PaperTokens.Ring
        else -> PaperTokens.Input
    }
    val haloColor = when {
        isError -> PaperTokens.Destructive.copy(alpha = 0.18f)
        showFocused -> PaperTokens.Ring.copy(alpha = 0.20f)
        else -> Color.Transparent
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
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
                .height(48.dp)
                .drawBehind {
                    if (isError || showFocused) {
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
                .background(if (readOnly) PaperTokens.Muted else PaperTokens.Card)
                .border(
                    width = if (isError || showFocused) 1.5.dp else 1.dp,
                    color = borderColor,
                    shape = shape,
                )
                .padding(start = 12.dp, end = if (isPassword) 2.dp else 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 15.sp,
                            color = PaperTokens.Faint,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        enabled = !readOnly,
                        readOnly = readOnly,
                        singleLine = true,
                        visualTransformation = if (isPassword && !showPassword) {
                            PasswordVisualTransformation()
                        } else {
                            VisualTransformation.None
                        },
                        textStyle = TextStyle(
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 15.sp,
                            color = if (readOnly) PaperTokens.MutedForeground else PaperTokens.Foreground,
                        ),
                        cursorBrush = SolidColor(PaperTokens.Ring),
                        keyboardOptions = keyboardOptions,
                        keyboardActions = keyboardActions,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focused = it.isFocused },
                    )
                }
                if (readOnly) {
                    Text(
                        text = "已锁定",
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 12.sp,
                        color = PaperTokens.Faint,
                    )
                }
                if (isPassword && onTogglePassword != null) {
                    PaperIconButton(
                        icon = PcIconName.EYE,
                        contentDescription = if (showPassword) "隐藏密码" else "显示密码",
                        onClick = onTogglePassword,
                        tint = if (showPassword) PaperTokens.Primary else PaperTokens.Foreground,
                        size = 44.dp,
                        iconSize = 18.dp,
                    )
                }
            }
        }
        if (errorMessage != null) {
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
                    text = errorMessage,
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = PaperTokens.Destructive,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

@Composable
private fun ServerFooterEntry(
    serverUrl: String,
    serverCheck: ServerCheckState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotColor = when (serverCheck) {
        is ServerCheckState.Ok -> PaperTokens.Success
        is ServerCheckState.Failed -> PaperTokens.Destructive
        ServerCheckState.Checking, ServerCheckState.Idle -> PaperTokens.Faint
    }
    val statusText = when (serverCheck) {
        is ServerCheckState.Ok -> "已连通"
        is ServerCheckState.Failed -> "未连通"
        ServerCheckState.Checking -> "检测中…"
        ServerCheckState.Idle -> "点击设置"
    }
    val shortHost = serverUrl
        .removePrefix("http://")
        .removePrefix("https://")
        .trimEnd('/')

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { contentDescription = "服务器设置 $shortHost $statusText" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = "服务器 · $shortHost · $statusText",
            fontFamily = PaperTokens.UiFont,
            fontSize = 12.sp,
            color = PaperTokens.MutedForeground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
fun ServerConfigDialog(
    currentUrl: String,
    checkState: ServerCheckState,
    onDismiss: () -> Unit,
    onTest: (String) -> Unit,
    onSave: (String) -> Unit,
) {
    var inputUrl by remember(currentUrl) { mutableStateOf(currentUrl) }
    var formatError by remember { mutableStateOf<String?>(null) }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "服务器地址",
                    fontFamily = PaperTokens.DisplayFont,
                    fontSize = 22.sp,
                    color = PaperTokens.Foreground,
                )
                Text(
                    text = "恢复默认",
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 13.sp,
                    color = PaperTokens.Primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                        .clickable {
                            inputUrl = DEFAULT_SERVER_URL
                            formatError = null
                            onTest(DEFAULT_SERVER_URL)
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }

            AuthInputField(
                label = "地址",
                value = inputUrl,
                onValueChange = {
                    inputUrl = it
                    formatError = null
                },
                placeholder = DEFAULT_SERVER_URL,
                isError = formatError != null,
                errorMessage = formatError,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
            )

            // 连通状态反馈
            val statusRow: Pair<Color, String>? = when (checkState) {
                is ServerCheckState.Ok -> PaperTokens.Success to
                    if (checkState.version.isNotBlank()) "已连通 · 版本 ${checkState.version}" else "已连通"
                is ServerCheckState.Failed -> PaperTokens.Destructive to "未连通 · ${checkState.reason}"
                ServerCheckState.Checking -> PaperTokens.MutedForeground to "正在检测连通性…"
                ServerCheckState.Idle -> null
            }
            if (statusRow != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusRow.first),
                    )
                    Text(
                        text = statusRow.second,
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 13.sp,
                        color = statusRow.first,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PaperButton(
                    onClick = {
                        val normalized = normalizeServerUrl(inputUrl)
                        if (normalized == null) {
                            formatError = "请输入以 http:// 或 https:// 开头的地址"
                        } else {
                            formatError = null
                            onTest(normalized)
                        }
                    },
                    primary = false,
                    height = 44.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "测试连接",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = PaperTokens.Foreground,
                    )
                }
                PaperButton(
                    onClick = {
                        val normalized = normalizeServerUrl(inputUrl)
                        if (normalized == null) {
                            formatError = "请输入以 http:// 或 https:// 开头的地址"
                        } else {
                            onSave(normalized)
                        }
                    },
                    primary = true,
                    height = 44.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "保存",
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
