package app.shengxin.core

import java.net.URI
import java.time.LocalDate

internal const val DISINFECTION = "消毒产品卫生许可证（或备案）"

fun evidenceTypesFor(category: Category): List<String> = when (category) {
    Category.TISSUE, Category.TOILET_PAPER, Category.KITCHEN_PAPER ->
        listOf("执行标准", "卫生标准", "生产许可证", "抽检·召回")
    Category.WIPES, Category.MOIST_TOILET_PAPER ->
        listOf("执行标准", "卫生标准", DISINFECTION, "抽检·召回")
    Category.TOOTHPASTE -> listOf("备案号", "执行标准", "生产许可证", "抽检·召回")
    Category.LAUNDRY, Category.DISH_SOAP -> listOf("执行标准", "生产许可证", "抽检·召回")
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

fun Evidence.markVerified(checkedBy: String, checkedOn: LocalDate = LocalDate.now()): Evidence {
    require(officialOpenedAt != null) { "请先打开官方查询页" }
    require(source != EvidenceSource.AI) { "AI 线索只能待核" }
    require(checkedBy.isNotBlank())
    return copy(status = EvidenceStatus.VERIFIED, checkedBy = checkedBy, checkedOn = checkedOn)
}

fun Evidence.changeNumber(number: String?): Evidence {
    if (this.number == number) return this
    return copy(number = number, status = EvidenceStatus.PENDING, checkedBy = null, checkedOn = null,
        officialOpenedAt = null, excerpt = null, sourceLink = null, notes = notes?.takeUnless { it == "与官方不符" })
}

fun Evidence.markMismatch(): Evidence {
    require(source != EvidenceSource.AI) { "AI 线索只能待核" }
    require(officialOpenedAt != null) { "请先打开官方查询页" }
    return copy(status = EvidenceStatus.UNKNOWN, notes = "与官方不符", checkedBy = null, checkedOn = null,
        officialOpenedAt = null)
}

fun validateVerifiedSeed(excerpt: String?, sourceLink: String?, checkedOn: String?) {
    require(!excerpt.isNullOrBlank() && !sourceLink.isNullOrBlank() && !checkedOn.isNullOrBlank())
    val uri = URI.create(sourceLink)
    require(uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank())
    require(runCatching { LocalDate.parse(checkedOn) }.isSuccess)
}
