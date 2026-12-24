package app.shengxin.shopping.share

import android.graphics.Rect
import app.shengxin.core.SpecField
import app.shengxin.core.parseScreenshot
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OcrMapperTest {

    @Test
    fun mapsBoundingBoxesAndSkipsBlankLines() {
        val raw = listOf(
            OcrRawLine("  ", Rect(0, 0, 50, 20)),
            OcrRawLine(" 维达抽纸 3层 130抽×24包 ", Rect(12, 100, 320, 130)),
            OcrRawLine("券后价 ¥45.90", Rect(12, 150, 200, 185)),
        )

        val mapped = mapRawLinesToOcrLines(raw)

        assertEquals(2, mapped.size)
        assertEquals("维达抽纸 3层 130抽×24包", mapped[0].text)
        assertEquals(12, mapped[0].left)
        assertEquals(100, mapped[0].top)
        assertEquals(320, mapped[0].right)
        assertEquals(130, mapped[0].bottom)

        val parsed = parseScreenshot(mapped)
        assertEquals(4590L, parsed.price?.value)
        assertEquals(3, parsed.spec[SpecField.LAYERS]?.value)
        assertEquals(130, parsed.spec[SpecField.PULLS]?.value)
        assertEquals(24, parsed.spec[SpecField.PACKS]?.value)
    }

    @Test
    fun fallsBackToSyntheticVerticalCoordinatesWhenBoundingBoxIsNull() {
        val raw = listOf(
            OcrRawLine("实付¥19.90", null),
            OcrRawLine("100抽 20包", null),
        )

        val mapped = mapRawLinesToOcrLines(raw)

        assertEquals(2, mapped.size)
        assertTrue(mapped[1].top > mapped[0].bottom)
        val parsed = parseScreenshot(mapped)
        assertEquals(1990L, parsed.price?.value)
        assertEquals(100, parsed.spec[SpecField.PULLS]?.value)
        assertEquals(20, parsed.spec[SpecField.PACKS]?.value)
    }
}
