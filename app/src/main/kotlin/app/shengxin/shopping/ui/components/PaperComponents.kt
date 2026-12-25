package app.shengxin.shopping.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import app.shengxin.shopping.sync.BrandIconCache
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shengxin.core.Category
import app.shengxin.core.EvidenceSummary
import app.shengxin.shopping.data.ImageStorage
import app.shengxin.shopping.ui.placeholderIcon
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIcon
import app.shengxin.shopping.ui.theme.PcIconName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun PaperIconButton(
    icon: PcIconName,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = PaperTokens.Foreground,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(PaperTokens.DurationFast, easing = PaperTokens.EaseEmphasized),
        label = "iconBtnScale",
    )
    Box(
        modifier = modifier
            .size(size)
            .scale(scale)
            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        PcIcon(name = icon, size = iconSize, tint = tint)
    }
}

@Composable
fun PaperSectionHeader(
    icon: PcIconName,
    title: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PcIcon(
            name = icon,
            size = 22.dp,
            tint = PaperTokens.Foreground,
            showBlob = true,
        )
        Text(
            text = title,
            fontFamily = PaperTokens.DisplayFont,
            fontWeight = FontWeight.Normal,
            fontSize = 20.sp,
            lineHeight = 24.sp,
            color = PaperTokens.Foreground,
        )
    }
}

@Composable
fun PaperButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    height: Dp = 48.dp,
    horizontalPadding: Dp = 18.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = tween(PaperTokens.DurationFast, easing = PaperTokens.EaseEmphasized),
        label = "btnScale",
    )
    val bg = when {
        primary && pressed -> PaperTokens.PrimaryHover
        primary -> PaperTokens.Primary
        pressed -> PaperTokens.Accent
        else -> PaperTokens.Secondary
    }
    Row(
        modifier = modifier
            .height(height)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
            .background(bg)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun PaperAlertBanner(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    val hasButtons = (actionLabel != null && onAction != null) ||
        (secondaryActionLabel != null && onSecondaryAction != null)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PaperTokens.RadiusMd))
            .background(PaperTokens.Destructive.copy(alpha = 0.08f))
            .border(
                width = 1.dp,
                color = PaperTokens.Destructive.copy(alpha = 0.24f),
                shape = RoundedCornerShape(PaperTokens.RadiusMd),
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PcIcon(
                name = PcIconName.WARNING,
                size = 18.dp,
                tint = PaperTokens.Destructive,
                modifier = Modifier.padding(top = 1.dp),
            )
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                fontFamily = PaperTokens.UiFont,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                color = PaperTokens.Destructive,
            )
        }
        if (hasButtons) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (secondaryActionLabel != null && onSecondaryAction != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                            .border(
                                width = 1.dp,
                                color = PaperTokens.Destructive.copy(alpha = 0.30f),
                                shape = RoundedCornerShape(PaperTokens.RadiusSm),
                            )
                            .clickable(role = Role.Button, onClick = onSecondaryAction)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = secondaryActionLabel,
                            fontFamily = PaperTokens.UiFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp,
                            color = PaperTokens.Destructive,
                        )
                    }
                }
                if (actionLabel != null && onAction != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(PaperTokens.RadiusSm))
                            .background(PaperTokens.Destructive.copy(alpha = 0.14f))
                            .clickable(role = Role.Button, onClick = onAction)
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = actionLabel,
                            fontFamily = PaperTokens.UiFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp,
                            color = PaperTokens.Destructive,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PaperStoreTag(
    name: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(18.dp)
            .clip(RoundedCornerShape(PaperTokens.RadiusSm))
            .background(PaperTokens.Muted)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name,
            fontFamily = PaperTokens.UiFont,
            fontSize = 11.sp,
            lineHeight = 12.sp,
            color = PaperTokens.SubtleForeground,
        )
    }
}

@Composable
fun PaperLabeledInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    prefix: String? = null,
    suffix: String? = null,
    isError: Boolean = false,
    errorText: String? = null,
    tabularNums: Boolean = false,
    forceFocusedVisual: Boolean = false,
    focusRequester: FocusRequester? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var focused by remember { mutableStateOf(false) }
    val showFocused = focused || forceFocusedVisual
    val borderColor = when {
        showFocused -> PaperTokens.Ring
        isError -> PaperTokens.Destructive
        else -> PaperTokens.Input
    }
    val haloColor = when {
        showFocused -> PaperTokens.Ring.copy(alpha = 0.22f)
        else -> Color.Transparent
    }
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
                .drawBehind {
                    if (showFocused) {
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
                    width = if (showFocused || isError) 1.5.dp else 1.dp,
                    color = borderColor,
                    shape = shape,
                )
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (prefix != null && value.isNotEmpty()) {
                    Text(
                        text = prefix,
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 14.sp,
                        color = PaperTokens.Foreground,
                        maxLines = 1,
                    )
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 14.sp,
                            color = PaperTokens.Faint,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            fontFamily = PaperTokens.UiFont,
                            fontSize = 14.sp,
                            color = PaperTokens.Foreground,
                            fontFeatureSettings = if (tabularNums) "tnum" else null,
                        ),
                        cursorBrush = SolidColor(PaperTokens.Ring),
                        keyboardOptions = keyboardOptions,
                        keyboardActions = keyboardActions,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                            .onFocusChanged { focused = it.isFocused },
                    )
                }
                if (suffix != null) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = suffix,
                        fontFamily = PaperTokens.UiFont,
                        fontSize = 12.sp,
                        color = PaperTokens.MutedForeground,
                        maxLines = 1,
                    )
                }
            }
        }
        if (errorText != null) {
            Text(
                text = errorText,
                fontFamily = PaperTokens.UiFont,
                fontSize = 12.sp,
                lineHeight = 15.sp,
                color = PaperTokens.Destructive,
                maxLines = 1,
            )
        }
    }
}

val LocalBrandIconCache = staticCompositionLocalOf<BrandIconCache?> { null }

@Composable
fun rememberLocalImageBitmap(path: String?, maxDim: Int = 512): ImageBitmap? {
    var bitmap by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(path) {
        bitmap = if (path.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                ImageStorage.decodeUprightBitmap(File(path), maxDim)?.asImageBitmap()
            }
        }
    }
    return bitmap
}

@Composable
fun rememberBrandIconBitmap(fileName: String?, maxDim: Int = 256): ImageBitmap? {
    val cache = LocalBrandIconCache.current
    var resolvedPath by remember(fileName, cache) {
        mutableStateOf(cache?.peekCachedPath(fileName))
    }
    LaunchedEffect(fileName, cache) {
        if (fileName.isNullOrBlank() || cache == null) {
            resolvedPath = null
        } else if (resolvedPath == null) {
            resolvedPath = cache.getOrFetchPath(fileName)
        }
    }
    return rememberLocalImageBitmap(resolvedPath, maxDim = maxDim)
}

@Composable
fun ProductThumbnail(
    imagePath: String?,
    category: Category,
    size: Dp,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    evidenceBadge: EvidenceSummary? = null,
    brandIcon: String? = null,
) {
    val photoBitmap = rememberLocalImageBitmap(imagePath, maxDim = 320)
    val iconBitmap = if (photoBitmap == null) rememberBrandIconBitmap(brandIcon, maxDim = 256) else null
    val shape = RoundedCornerShape(cornerRadius)
    Box(modifier = modifier.size(size)) {
        when {
            photoBitmap != null -> {
                Image(
                    bitmap = photoBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(shape)
                        .background(PaperTokens.Card)
                        .border(1.dp, PaperTokens.Border, shape),
                )
            }
            iconBitmap != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(shape)
                        .background(PaperTokens.Card)
                        .border(1.dp, PaperTokens.Border, shape)
                        .padding(4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap = iconBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(shape)
                        .background(PaperTokens.Muted),
                    contentAlignment = Alignment.Center,
                ) {
                    PcIcon(
                        name = category.placeholderIcon(),
                        size = if (size >= 60.dp) 28.dp else 20.dp,
                        tint = PaperTokens.MutedForeground,
                    )
                }
            }
        }
        if (evidenceBadge != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 5.dp, y = 5.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(PaperTokens.Background),
                contentAlignment = Alignment.Center,
            ) {
                val (icon, tint) = when (evidenceBadge) {
                    EvidenceSummary.VERIFIED -> PcIconName.OK to PaperTokens.Success
                    EvidenceSummary.PARTIAL, EvidenceSummary.UNKNOWN -> PcIconName.WARNING to PaperTokens.Warning
                }
                PcIcon(name = icon, size = 16.dp, tint = tint)
            }
        }
    }
}

@Composable
fun PaperToast(
    message: String?,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(tween(PaperTokens.DurationBase, easing = PaperTokens.EaseStandard)) +
            slideInVertically(tween(PaperTokens.DurationBase, easing = PaperTokens.EaseEmphasized)) { 16 },
        exit = fadeOut(tween(PaperTokens.DurationFast, easing = PaperTokens.EaseStandard)),
        modifier = modifier,
    ) {
        if (message != null) {
            Box(
                modifier = Modifier
                    .shadow(
                        elevation = 8.dp,
                        shape = RoundedCornerShape(PaperTokens.RadiusMd),
                        ambientColor = Color(0x1F141413),
                        spotColor = Color(0x1F141413),
                    )
                    .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                    .background(PaperTokens.Glass)
                    .border(1.dp, PaperTokens.GlassEdge, RoundedCornerShape(PaperTokens.RadiusMd))
                    .defaultMinSize(minHeight = 38.dp)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = message,
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 14.sp,
                    color = PaperTokens.Foreground,
                )
            }
        }
    }
}
