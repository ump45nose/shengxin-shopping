package app.shengxin.shopping.share

import android.content.Intent
import android.net.Uri
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareIntentParserTest {

    @Test
    fun parsesImageShareWithOptionalLink() {
        val uri = Uri.parse("content://media/external/images/media/42")
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "京东好物 https://item.jd.com/1000123456.html，快看")
        }

        val payload = assertIs<SharePayload.Image>(ShareIntentParser.parseShare(intent))
        assertEquals(uri, payload.uri)
        assertEquals("https://item.jd.com/1000123456.html", payload.link)
        assertEquals("京东", payload.storeHint)
    }

    @Test
    fun parsesTextShareAndCleansTrailingPunctuation() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(
                Intent.EXTRA_TEXT,
                "【维达超韧抽纸 3层130抽24包】https://item.jd.com/10008888.html?utm=share）。券后¥45.90"
            )
        }

        val payload = assertIs<SharePayload.Text>(ShareIntentParser.parseShare(intent))
        assertEquals("https://item.jd.com/10008888.html?utm=share", payload.link)
        assertEquals("京东", payload.storeHint)
    }

    @Test
    fun parsesTextShareWithoutUrl() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "山姆抽纸 3层 110抽 24包 实付39.9")
        }

        val payload = assertIs<SharePayload.Text>(ShareIntentParser.parseShare(intent))
        assertNull(payload.link)
        assertEquals("山姆", payload.storeHint)
    }

    @Test
    fun ignoresMainLauncherIntent() {
        val intent = Intent(Intent.ACTION_MAIN)
        assertNull(ShareIntentParser.parseShare(intent))
        assertNull(ShareIntentParser.parseQaRoute(intent))
    }

    @Test
    fun parsesQaDeepLinks() {
        val listIntent = Intent(Intent.ACTION_VIEW, Uri.parse("shengxin://qa/u1-list"))
        val detailIntent = Intent(Intent.ACTION_VIEW, Uri.parse("shengxin://qa/u3-detail"))
        val manualIntent = Intent(Intent.ACTION_VIEW, Uri.parse("shengxin://qa/u3-manual"))
        val unknownIntent = Intent(Intent.ACTION_VIEW, Uri.parse("shengxin://qa/other"))

        assertEquals(QaScreenRoute.U1_LIST, ShareIntentParser.parseQaRoute(listIntent))
        assertEquals(QaScreenRoute.U3_DETAIL, ShareIntentParser.parseQaRoute(detailIntent))
        assertEquals(QaScreenRoute.U3_MANUAL, ShareIntentParser.parseQaRoute(manualIntent))
        assertNull(ShareIntentParser.parseQaRoute(unknownIntent))
    }
}
