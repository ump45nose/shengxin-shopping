package app.shengxin.core

import java.time.Instant
import java.time.LocalDate
import kotlin.test.*

class EvidenceTest {
    @Test fun categoryChecklistIsOrdered() {
        assertEquals("https://www.qybz.org.cn/user/toSearch", officialQueryUrl("执行标准", "Q/VD 001-2023"))
        assertEquals(officialQueryUrls["执行标准"], officialQueryUrl("执行标准", "QB/T 5290-2018"))
        val paper = listOf("执行标准", "卫生标准", "生产许可证", "抽检·召回")
        val wipes = listOf("执行标准", "卫生标准", "消毒产品卫生许可证（或备案）", "抽检·召回")
        val cleaner = listOf("执行标准", "生产许可证", "抽检·召回")
        assertEquals(listOf(paper, paper, paper, wipes, wipes, listOf("备案号") + cleaner,
            cleaner, cleaner, listOf("抽检·召回")), Category.entries.map(::evidenceTypesFor))
        (Category.entries.flatMap(::evidenceTypesFor) + "3C证书号").forEach {
            assertTrue(officialQueryUrls.getValue(it).startsWith("https://"))
        }
    }

    @Test fun packageLinesKeepOriginalCoordinatesAndNumberOrder() {
        val lines = listOf(
            OcrLine("执行标准：ＧＢ／Ｔ ２０８０８—２０２２  卫生标准 GB 15979-2024", 18, 12, 880, 54),
            OcrLine("产品标准 Q/VD 001-2023", 22, 62, 478, 96),
            OcrLine("GB15979-2002", 22, 102, 478, 136),
            OcrLine("生产许可证 SC 101 440106 00001", 22, 142, 478, 176),
            OcrLine("QS 4401 1001 1234", 22, 182, 478, 216),
            OcrLine("（粤）卫消证字〔2023〕第 0123 号", 22, 222, 478, 256),
            OcrLine("粤G妆网备字2023012345", 22, 262, 478, 296),
            OcrLine("CCC认证证书编号：2023010707123456", 22, 302, 478, 336),
            OcrLine("条码6901234567890  订单2023010707123456  SC1234", 22, 342, 788, 376),
        )
        val numbers = recognizeNumbers(lines)
        assertEquals(listOf("执行标准", "卫生标准", "执行标准", "卫生标准", "生产许可证", "生产许可证",
            "消毒产品卫生许可证（或备案）", "备案号", "3C证书号"), numbers.map { it.type })
        assertEquals(listOf("GB/T 20808-2022", "GB 15979-2024", "Q/VD 001-2023", "GB 15979-2002",
            "SC10144010600001", "QS440110011234", "(粤)卫消证字〔2023〕第0123号",
            "粤G妆网备字2023012345", "2023010707123456"), numbers.map { it.number })
        assertEquals(listOf(lines.first()) + lines.dropLast(1), numbers.map { it.line })
    }

    @Test fun alternateSpellings() {
        fun parse(text: String) = recognizeNumbers(listOf(OcrLine(text, 0, 0, 360, 48))).single()
        assertEquals("执行标准", parse("QB / T 5290-2018").type)
        assertEquals("卫生标准", parse("卫生标准号: GB 12345.1-2022").type)
        assertEquals("备案号", parse("粤牙膏网备字2024000123").type)
        assertEquals("生产许可证", parse("粤XK16-114-01234").type)
        assertEquals("消毒产品卫生许可证（或备案）", parse("浙卫消证字[2020]第0012号").type)
        assertEquals("3C证书号", parse("3C证书号 2024012345678901").type)
    }

    @Test fun reviewRequiresFreshOfficialVisit() {
        val initial = Evidence(updatedBy = "甲", productId = "a", type = "执行标准", number = "旧",
            status = EvidenceStatus.PENDING, source = EvidenceSource.PACKAGING)
        assertFailsWith<IllegalArgumentException> { initial.markVerified("甲") }
        val opened = initial.copy(officialOpenedAt = Instant.EPOCH)
        assertFailsWith<IllegalArgumentException> { opened.copy(source = EvidenceSource.AI).markVerified("甲") }
        assertFailsWith<IllegalArgumentException> { opened.copy(source = EvidenceSource.AI).markMismatch() }
        val date = LocalDate.of(2026, 12, 25)
        val verified = opened.markVerified("甲", date)
        assertEquals(EvidenceStatus.VERIFIED, verified.status)
        assertEquals("甲", verified.checkedBy)
        assertEquals(date, verified.checkedOn)
        assertEquals(verified, verified.changeNumber("旧"))
        val edited = verified.changeNumber("新")
        assertEquals(EvidenceStatus.PENDING, edited.status)
        assertNull(edited.checkedBy)
        assertNull(edited.checkedOn)
        assertNull(edited.officialOpenedAt)
        assertFailsWith<IllegalArgumentException> { edited.markVerified("乙") }
        val mismatch = verified.markMismatch()
        assertEquals(EvidenceStatus.UNKNOWN, mismatch.status)
        assertEquals("与官方不符", mismatch.notes)
        assertNull(mismatch.checkedBy)
    }
}
