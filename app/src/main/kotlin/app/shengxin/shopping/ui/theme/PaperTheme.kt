package app.shengxin.shopping.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Paper & Cinema 纸面浅色主题令牌（源自 paper-cinema/assets/tokens.css）。
 * 本 App 首版只做纸面浅色主题，不用 chart-1…5，绿/蓝/黄只用于结论与证据状态，红只用于错误。
 */
object PaperTokens {
    // 表面
    val Background = Color(0xFFFAF9F5)
    val Foreground = Color(0xFF141413)
    val SubtleForeground = Color(0xFF3D3D3A)
    val MutedForeground = Color(0xFF66655F)
    val Faint = Color(0xFFA3A29B)
    val Card = Color(0xFFFFFFFF)
    val Popover = Color(0xFFFFFFFF)
    val Secondary = Color(0xFFF0EEE6)
    val Muted = Color(0xFFF0EEE6)
    val Accent = Color(0xFFE8E6DC)

    // 行动与强调
    val Primary = Color(0xFFB5532F)
    val PrimaryHover = Color(0xFF9F4829)
    val PrimaryForeground = Color(0xFFFFFFFF)
    val Brand = Color(0xFFD97757) // 仅用于区块标题/空状态图标套色，不作文字色

    // 状态（全 App 固定）
    val Destructive = Color(0xFFB8363B)
    val DestructiveForeground = Color(0xFFFFFFFF)
    val Success = Color(0xFF5F7346)
    val Warning = Color(0xFF8F621A)
    val Info = Color(0xFF3F6F9E)

    // 线与焦点
    val Border = Color(0xFFE8E6DC)
    val Input = Color(0xFFD1CFC5)
    val Ring = Color(0xFFB5532F)

    // 浮层材质（纸面近乎不透明）
    val Glass = Color(0xD6FFFFFF)
    val GlassEdge = Color(0x14141413)

    // 圆角：sm / md / lg / xl = 6 / 8 / 12 / 16dp
    val RadiusSm = 6.dp
    val RadiusMd = 8.dp
    val RadiusLg = 12.dp
    val RadiusXl = 16.dp

    // 动效：纸面不回弹
    const val DurationFast = 120
    const val DurationBase = 220
    const val DurationSlow = 380
    val EaseStandard = CubicBezierEasing(0.165f, 0.84f, 0.44f, 1f)
    val EaseEmphasized = EaseStandard

    // 字体分工：大字/标题/区块标题用衬线（字重 ≤400），正文/表单/按钮用无衬线
    val DisplayFont: FontFamily = FontFamily.Serif
    val UiFont: FontFamily = FontFamily.SansSerif
    val CodeFont: FontFamily = FontFamily.Monospace
}

private val PaperColorScheme = lightColorScheme(
    primary = PaperTokens.Primary,
    onPrimary = PaperTokens.PrimaryForeground,
    secondary = PaperTokens.Secondary,
    onSecondary = PaperTokens.Foreground,
    background = PaperTokens.Background,
    onBackground = PaperTokens.Foreground,
    surface = PaperTokens.Card,
    onSurface = PaperTokens.Foreground,
    surfaceVariant = PaperTokens.Muted,
    onSurfaceVariant = PaperTokens.MutedForeground,
    outline = PaperTokens.Border,
    error = PaperTokens.Destructive,
    onError = PaperTokens.DestructiveForeground,
)

private val PaperTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = PaperTokens.DisplayFont,
        fontWeight = FontWeight.Normal,
        fontSize = 120.sp,
        lineHeight = 104.sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = PaperTokens.DisplayFont,
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 34.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = PaperTokens.DisplayFont,
        fontWeight = FontWeight.Normal,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = PaperTokens.UiFont,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = PaperTokens.UiFont,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = PaperTokens.UiFont,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = PaperTokens.UiFont,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = PaperTokens.UiFont,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

@Composable
fun PaperTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PaperColorScheme,
        typography = PaperTypography,
        content = content,
    )
}
