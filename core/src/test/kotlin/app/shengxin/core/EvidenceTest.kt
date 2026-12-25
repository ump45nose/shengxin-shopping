package app.shengxin.core

import java.time.Instant
import java.time.LocalDate
import kotlin.test.*

class EvidenceTest {
    @Test fun categoryChecklistIsOrdered() {
        assertEquals("https://www.qybz.org.cn/user/toSearch", officialQueryUrl("执行标准", "Q/VD 001-2023"))
        assertEquals(officialQueryUrls["执行标准"], officialQueryUrl("执行标准", "QB/T 5290-2018"))
        assertEquals("https://cx.cnca.cn/", officialQueryUrl("3C证书号", "2023010707123456"))
        val paper = listOf("执行标准", "卫生标准", "生产许可证", "抽检·召回")
        val wipes = listOf("执行标准", "卫生标准", "消毒产品卫生许可证（或备案）", "抽检·召回")
        val cleaner = listOf("执行标准", "生产许可证", "抽检·召回")
        val appliance = listOf("3C证书号", "抽检·召回")
        assertEquals(
            listOf(
                paper, paper, paper, wipes, wipes,
                listOf("备案号") + cleaner, cleaner, cleaner,
                appliance, listOf("抽检·召回"),
            ),
            Category.entries.map(::evidenceTypesFor),
        )
        Category.entries.flatMap(::evidenceTypesFor).forEach {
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

    @Test fun reviewRequiresCompleteVerifiedFieldsAndKeepsSource() {
        val officialUrl = "https://openstd.samr.gov.cn/bzgk/gb/"
        val excerpt = "GB/T 20808-2022 纸巾 现行"
        val date = LocalDate.of(2026, 12, 25)
        val complete = Evidence(
            updatedBy = "甲",
            productId = "a",
            type = "执行标准",
            number = "GB/T 20808-2022",
            status = EvidenceStatus.VERIFIED,
            source = EvidenceSource.PACKAGING,
            excerpt = excerpt,
            sourceLink = officialUrl,
            officialOpenedAt = Instant.EPOCH,
            checkedBy = "甲",
            checkedOn = date,
        )
        assertTrue(complete.isVerifiedValid())
        complete.validateVerified()

        // R1 每个缺项都拒绝
        val missingCases = listOf(
            complete.copy(number = null),
            complete.copy(number = "   "),
            complete.copy(excerpt = null),
            complete.copy(excerpt = "  "),
            complete.copy(sourceLink = null),
            complete.copy(sourceLink = "ftp://openstd.samr.gov.cn"),
            complete.copy(sourceLink = "not-a-url"),
            complete.copy(officialOpenedAt = null),
            complete.copy(checkedBy = null),
            complete.copy(checkedBy = " "),
            complete.copy(checkedOn = null),
        )
        for (invalid in missingCases) {
            assertFalse(invalid.isVerifiedValid(), "Expected invalid: $invalid")
            assertFailsWith<IllegalArgumentException>("Expected failure for: $invalid") {
                invalid.validateVerified()
            }
        }

        // markVerified 缺任一项都拒绝
        val initial = Evidence(
            updatedBy = "甲",
            productId = "a",
            type = "执行标准",
            number = "GB/T 20808-2022",
            status = EvidenceStatus.PENDING,
            source = EvidenceSource.PACKAGING,
        )
        assertFailsWith<IllegalArgumentException> { initial.markVerified("甲", excerpt, officialUrl, date) }
        val opened = initial.copy(officialOpenedAt = Instant.EPOCH)
        assertFailsWith<IllegalArgumentException> { opened.copy(number = null).markVerified("甲", excerpt, officialUrl, date) }
        assertFailsWith<IllegalArgumentException> { opened.markVerified("甲", "  ", officialUrl, date) }
        assertFailsWith<IllegalArgumentException> { opened.markVerified("甲", excerpt, "invalid-url", date) }
        assertFailsWith<IllegalArgumentException> { opened.markVerified(" ", excerpt, officialUrl, date) }

        val verified = opened.markVerified("甲", excerpt, officialUrl, date)
        assertEquals(EvidenceStatus.VERIFIED, verified.status)
        assertEquals(EvidenceSource.PACKAGING, verified.source)
        assertEquals(excerpt, verified.excerpt)
        assertEquals(officialUrl, verified.sourceLink)
        assertEquals("甲", verified.checkedBy)
        assertEquals(date, verified.checkedOn)

        // AI 补查这一步只能落 PENDING；人工打开官方页并满足 R1 后可已核，且来源保持 AI 不改写
        val aiPending = initial.copy(status = EvidenceStatus.UNKNOWN, number = null)
            .applyAiClue("GB/T 20808-2022", "AI 摘录", officialUrl)
        assertEquals(EvidenceSource.AI, aiPending.source)
        assertEquals(EvidenceStatus.PENDING, aiPending.status)
        assertNull(aiPending.officialOpenedAt)
        assertNull(aiPending.checkedBy)
        assertFailsWith<IllegalArgumentException> { aiPending.markVerified("甲", excerpt, officialUrl, date) }
        val aiVerified = aiPending.copy(officialOpenedAt = Instant.EPOCH)
            .markVerified("甲", excerpt, officialUrl, date)
        assertEquals(EvidenceStatus.VERIFIED, aiVerified.status)
        assertEquals(EvidenceSource.AI, aiVerified.source)
        assertEquals(excerpt, aiVerified.excerpt)
        assertEquals("甲", aiVerified.checkedBy)
        assertEquals(date, aiVerified.checkedOn)

        // AI 线索打开官方页后标不一致，保留原来源 AI
        val aiMismatch = aiPending.copy(officialOpenedAt = Instant.EPOCH).markMismatch()
        assertEquals(EvidenceStatus.UNKNOWN, aiMismatch.status)
        assertEquals(EvidenceSource.AI, aiMismatch.source)
        assertEquals("与官方不符", aiMismatch.notes)
        assertNull(aiMismatch.checkedBy)
        assertNull(aiMismatch.officialOpenedAt)

        // 改编号回待核且清空核对信息（checkedBy / checkedOn / officialOpenedAt / excerpt / sourceLink）
        assertEquals(verified, verified.changeNumber("GB/T 20808-2022"))
        val edited = verified.changeNumber("GB/T 20808-2011")
        assertEquals(EvidenceStatus.PENDING, edited.status)
        assertEquals("GB/T 20808-2011", edited.number)
        assertNull(edited.checkedBy)
        assertNull(edited.checkedOn)
        assertNull(edited.officialOpenedAt)
        assertNull(edited.excerpt)
        assertNull(edited.sourceLink)
        assertFailsWith<IllegalArgumentException> { edited.markVerified("乙", excerpt, officialUrl, date) }

        val cleared = verified.changeNumber("   ")
        assertEquals(EvidenceStatus.UNKNOWN, cleared.status)
        assertNull(cleared.number)
        assertNull(cleared.checkedBy)
        assertNull(cleared.excerpt)

        val mismatch = verified.markMismatch()
        assertEquals(EvidenceStatus.UNKNOWN, mismatch.status)
        assertEquals("与官方不符", mismatch.notes)
        assertNull(mismatch.checkedBy)

        // 预置卡格式校验同样要求 number + excerpt + sourceLink + checkedOn
        validateVerifiedSeed("GB/T 20808-2022", excerpt, officialUrl, "2026-12-25")
        assertFailsWith<IllegalArgumentException> { validateVerifiedSeed(null, excerpt, officialUrl, "2026-12-25") }
        assertFailsWith<IllegalArgumentException> { validateVerifiedSeed("GB/T 20808-2022", "", officialUrl, "2026-12-25") }
        assertFailsWith<IllegalArgumentException> { validateVerifiedSeed("GB/T 20808-2022", excerpt, "bad", "2026-12-25") }
        assertFailsWith<IllegalArgumentException> { validateVerifiedSeed("GB/T 20808-2022", excerpt, officialUrl, "2026-99-99") }
    }
}
