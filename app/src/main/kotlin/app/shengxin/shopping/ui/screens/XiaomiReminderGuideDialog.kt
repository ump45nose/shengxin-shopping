package app.shengxin.shopping.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.shengxin.shopping.ui.components.PaperButton
import app.shengxin.shopping.ui.theme.PaperTokens
import app.shengxin.shopping.ui.theme.PcIcon
import app.shengxin.shopping.ui.theme.PcIconName

/**
 * 小米 / 红米手机首次开启补货提醒时的系统设置说明与直达入口（只说明与跳转，不代用户操作）。
 */
@Composable
fun XiaomiReminderGuideDialog(
    onOpenAutoStart: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PaperTokens.RadiusXl))
                .background(PaperTokens.Card)
                .border(1.dp, PaperTokens.Border, RoundedCornerShape(PaperTokens.RadiusXl))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PcIcon(
                    name = PcIconName.CLOCK,
                    size = 20.dp,
                    tint = PaperTokens.Foreground,
                    showBlob = true,
                )
                Text(
                    text = "小米手机保持提醒畅通",
                    fontFamily = PaperTokens.DisplayFont,
                    fontWeight = FontWeight.Normal,
                    fontSize = 20.sp,
                    color = PaperTokens.Foreground,
                )
            }

            Text(
                text = "划掉省心购物后，小米系统可能拦截补货闹钟。请手动放行以下两项设置：",
                fontFamily = PaperTokens.UiFont,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = PaperTokens.SubtleForeground,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(PaperTokens.RadiusMd))
                    .background(PaperTokens.Secondary)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "1. 自启动管理：允许「省心购物」自启动",
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = PaperTokens.Foreground,
                )
                Text(
                    text = "2. 省电策略：选择「无限制」",
                    fontFamily = PaperTokens.UiFont,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = PaperTokens.Foreground,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PaperButton(
                    onClick = onOpenAutoStart,
                    primary = false,
                    height = 42.dp,
                    horizontalPadding = 12.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "去自启动",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        color = PaperTokens.Foreground,
                    )
                    PcIcon(name = PcIconName.EXTERNAL, size = 14.dp, tint = PaperTokens.Foreground)
                }
                PaperButton(
                    onClick = onOpenBatterySettings,
                    primary = false,
                    height = 42.dp,
                    horizontalPadding = 12.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "去省电策略",
                        fontFamily = PaperTokens.UiFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        color = PaperTokens.Foreground,
                    )
                    PcIcon(name = PcIconName.EXTERNAL, size = 14.dp, tint = PaperTokens.Foreground)
                }
            }

            Spacer(Modifier.height(2.dp))

            PaperButton(
                onClick = onDismiss,
                primary = true,
                height = 44.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "知道了",
                    fontFamily = PaperTokens.UiFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = PaperTokens.PrimaryForeground,
                )
            }
        }
    }
}
