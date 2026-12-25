package app.shengxin.core

import java.net.URI
import java.time.Instant
import java.time.LocalDate

internal const val DISINFECTION = "消毒产品卫生许可证（或备案）"
const val MISMATCH_EVIDENCE_NOTE = "与官方不符"
const val INCOMPLETE_EVIDENCE_NOTE = "核对信息不完整"

fun evidenceTypesFor(category: Category): List<String> = when (category) {
    Category.TISSUE, Category.TOILET_PAPER, Category.KITCHEN_PAPER ->
        listOf("执行标准", "卫生标准", "生产许可证", "抽检·召回")
    Category.WIPES, Category.MOIST_TOILET_PAPER ->
        listOf("执行标准", "卫生标准", DISINFECTION, "抽检·召回")
    Category.TOOTHPASTE -> listOf("备案号", "执行标准", "生产许可证", "抽检·召回")
    Category.LAUNDRY, Category.DISH_SOAP -> listOf("执行标准", "生产许可证", "抽检·召回")
    Category.APPLIANCE -> listOf("3C证书号", "抽检·召回")
    Category.OTHER -> listOf("抽检·召回")
}

val officialQueryUrls = mapOf(
    "执行标准" to "https://openstd.samr.gov.cn/bzgk/gb/",
    "卫生标准" to "https://openstd.samr.gov.cn/bzgk/gb/",
    "生产许可证" to "https://psp.e-cqs.cn/aeaPP/pp/query/certificateQuery/publicityInfo.jsp",
    DISINFECTION to "https://credit.jdzx.net.cn/xdcp/",
    "备案号" to "https://www.nmpa.gov.cn/datasearch/home-index.html",
    "抽检·召回" to "https://www.samrdprc.org.cn/qxzh/",
    "3C证书号" to "https://cx.cnca.cn/",
)

fun officialQueryUrl(type: String, number: String? = null): String? =
    if (type == "执行标准" && number?.trim()?.startsWith("Q/", ignoreCase = true) == true) {
        "https://www.qybz.org.cn/user/toSearch"
    } else officialQueryUrls[type]

fun isValidSourceLink(url: String?): Boolean {
    val trimmed = url?.trim()?.takeIf { it.isNotEmpty() } ?: return false
    val uri = runCatching { URI.create(trimmed) }.getOrNull() ?: return false
    return uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()
}

fun isValidVerifiedEvidence(
    number: String?,
    excerpt: String?,
    sourceLink: String?,
    officialOpenedAt: Instant?,
    checkedBy: String?,
    checkedOn: LocalDate?,
): Boolean =
    !number.isNullOrBlank() &&
        !excerpt.isNullOrBlank() &&
        isValidSourceLink(sourceLink) &&
        officialOpenedAt != null &&
        !checkedBy.isNullOrBlank() &&
        checkedOn != null

fun Evidence.validateVerified() {
    if (status != EvidenceStatus.VERIFIED) return
    require(!number.isNullOrBlank()) { "已核证据必须有编号" }
    require(!excerpt.isNullOrBlank()) { "已核证据必须有原文摘录" }
    require(isValidSourceLink(sourceLink)) { "已核证据必须有有效的官方来源链接" }
    require(officialOpenedAt != null) { "请先打开官方查询页" }
    require(!checkedBy.isNullOrBlank()) { "已核证据必须有核对人" }
    require(checkedOn != null) { "已核证据必须有核对日期" }
}

fun Evidence.isVerifiedValid(): Boolean =
    status != EvidenceStatus.VERIFIED || isValidVerifiedEvidence(
        number = number,
        excerpt = excerpt,
        sourceLink = sourceLink,
        officialOpenedAt = officialOpenedAt,
        checkedBy = checkedBy,
        checkedOn = checkedOn,
    )

fun Evidence.applyAiClue(
    number: String?,
    excerpt: String?,
    sourceLink: String?,
): Evidence {
    val cleanNumber = number?.trim()?.takeIf { it.isNotEmpty() }
    val cleanExcerpt = excerpt?.trim()?.takeIf { it.isNotEmpty() }
    val cleanLink = sourceLink?.trim()?.takeIf { isValidSourceLink(it) }
    require(cleanNumber != null || cleanExcerpt != null || cleanLink != null) { "AI 补查结果为空" }
    return copy(
        source = EvidenceSource.AI,
        status = EvidenceStatus.PENDING,
        number = cleanNumber,
        excerpt = cleanExcerpt,
        sourceLink = cleanLink,
        officialOpenedAt = null,
        checkedBy = null,
        checkedOn = null,
        notes = null,
    )
}

fun Evidence.markVerified(
    checkedBy: String,
    excerpt: String,
    sourceLink: String = this.sourceLink.orEmpty(),
    checkedOn: LocalDate = LocalDate.now(),
): Evidence {
    val candidate = copy(
        status = EvidenceStatus.VERIFIED,
        excerpt = excerpt.trim(),
        sourceLink = sourceLink.trim(),
        checkedBy = checkedBy.trim(),
        checkedOn = checkedOn,
        notes = notes?.takeUnless { it == MISMATCH_EVIDENCE_NOTE || it == INCOMPLETE_EVIDENCE_NOTE },
    )
    candidate.validateVerified()
    return candidate
}

fun Evidence.changeNumber(number: String?): Evidence {
    val cleaned = number?.trim()?.takeIf { it.isNotEmpty() }
    if (this.number == cleaned) return this
    return copy(
        number = cleaned,
        status = if (cleaned == null) EvidenceStatus.UNKNOWN else EvidenceStatus.PENDING,
        checkedBy = null,
        checkedOn = null,
        officialOpenedAt = null,
        excerpt = null,
        sourceLink = null,
        notes = notes?.takeUnless { it == MISMATCH_EVIDENCE_NOTE || it == INCOMPLETE_EVIDENCE_NOTE },
    )
}

fun Evidence.markMismatch(): Evidence {
    require(officialOpenedAt != null) { "请先打开官方查询页" }
    return copy(
        status = EvidenceStatus.UNKNOWN,
        notes = MISMATCH_EVIDENCE_NOTE,
        checkedBy = null,
        checkedOn = null,
        officialOpenedAt = null,
    )
}

fun validateVerifiedSeed(number: String?, excerpt: String?, sourceLink: String?, checkedOn: String?) {
    require(!number.isNullOrBlank() && !excerpt.isNullOrBlank() && !checkedOn.isNullOrBlank())
    require(isValidSourceLink(sourceLink))
    require(runCatching { LocalDate.parse(checkedOn.trim()) }.isSuccess)
}
