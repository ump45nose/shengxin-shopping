package app.shengxin.shopping.share

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

sealed interface SharePayload {
    data class Image(
        val uri: Uri,
        val link: String?,
        val storeHint: String?,
    ) : SharePayload

    data class Text(
        val rawText: String,
        val link: String?,
        val storeHint: String?,
    ) : SharePayload
}

enum class QaScreenRoute {
    U1_LIST,
    U3_DETAIL,
    U3_MANUAL,
}

object ShareIntentParser {
    private val urlRegex = Regex("""https?://[^\s，。；！？】）)"'<>]+""", RegexOption.IGNORE_CASE)
    private val trailingPunct = charArrayOf('.', ',', ';', '!', '?', ')', ']', '}', '"', '\'', '，', '。', '；', '！', '？', '】', '）', '”')

    fun parseShare(intent: Intent?): SharePayload? {
        if (intent == null || intent.action != Intent.ACTION_SEND) return null
        val mime = intent.type.orEmpty()
        val extraText = intent.getStringExtra(Intent.EXTRA_TEXT)
        val extraUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri

        val link = extractFirstUrl(extraText)
        val store = detectStore(extraText, link)

        return when {
            mime.startsWith("image/") && extraUri != null -> SharePayload.Image(
                uri = extraUri,
                link = link,
                storeHint = store,
            )
            extraUri != null && mime.isEmpty() -> SharePayload.Image(
                uri = extraUri,
                link = link,
                storeHint = store,
            )
            extraText != null -> SharePayload.Text(
                rawText = extraText,
                link = link,
                storeHint = store,
            )
            else -> null
        }
    }

    fun parseQaRoute(intent: Intent?): QaScreenRoute? {
        if (intent == null || intent.action != Intent.ACTION_VIEW) return null
        val data = intent.data ?: return null
        if (data.scheme != "shengxin" || data.host != "qa") return null
        return when (data.path?.trim('/')) {
            "u1-list" -> QaScreenRoute.U1_LIST
            "u3-detail" -> QaScreenRoute.U3_DETAIL
            "u3-manual" -> QaScreenRoute.U3_MANUAL
            else -> null
        }
    }

    fun extractFirstUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val raw = urlRegex.find(text)?.value ?: return null
        return raw.trimEnd(*trailingPunct).takeIf { it.startsWith("http", ignoreCase = true) }
    }

    fun detectStore(text: String?, link: String?): String? {
        val combined = "${text.orEmpty()} ${link.orEmpty()}".lowercase()
        return when {
            "京东自营" in combined -> "京东自营"
            "jd.com" in combined || "3.cn" in combined || "京东" in combined -> "京东"
            "samsclub" in combined || "山姆" in combined -> "山姆"
            "盒马" in combined || "freshhema" in combined -> "盒马"
            "快乐猴" in combined -> "快乐猴"
            "tmall.com" in combined || "天猫" in combined -> "天猫"
            "taobao.com" in combined || "tb.cn" in combined || "淘宝" in combined -> "淘宝"
            "yangkeduo" in combined || "pinduoduo" in combined || "拼多多" in combined -> "拼多多"
            else -> null
        }
    }
}
