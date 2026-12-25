package app.shengxin.core

import java.text.Normalizer

data class EvidenceNumber(val type: String, val number: String, val line: OcrLine)

private val standard = Regex(
    """(?<![A-Z])((?:GB|QB|WS|HG|FZ|YY|GBZ|DB\d{2})(?:/[TZ])?|[QT]/[A-Z][A-Z0-9]{0,25}?)""" +
        """(\d{1,6}(?:\.\d+)*(?:-\d{4})?)(?![\d.-])"""
)
private val hygieneLabel = Regex("""卫生标准(?:号|编号)?[:为]?$""")
private val province = "[京津冀晋蒙辽吉黑沪苏浙皖闽赣鲁豫鄂湘粤桂琼渝川蜀贵黔云滇藏陕秦甘陇青宁新]"
private val production = Regex("""(?<![A-Z])(?:SC\d{14}|QS\d{12}|$province?XK\d{2}-\d{3}-\d{4,6})(?!\d)""")
private val disinfection = Regex(
    """(?:\([\u4e00-\u9fa5]{1,6}\)|$province)卫消证字?[\[(〔【]?\d{4}[\])〕】]?第?[A-Z0-9-]{3,12}号?"""
)
private val filing = Regex("""(?:$province?G?妆网备(?:进)?字|$province?牙膏网备(?:进)?字|国妆网备进字)$province?\d{8,12}(?!\d)""")
private val certification = Regex("""(?:CCC|3C|强制性产品)(?:认证)?(?:证书)?(?:编号|号|号码)?:?([12]\d{15})(?!\d)""")
private val ocrHyphen = Regex("""(?<=\d)一(?=\d{4}(?!\d))""")
private val blanks = Regex("""\s+""")

fun recognizeNumbers(lines: List<OcrLine>): List<EvidenceNumber> = lines.flatMap { line ->
    val text = Normalizer.normalize(line.text, Normalizer.Form.NFKC).uppercase()
        .replace(blanks, "").replace('—', '-').replace('–', '-').replace(ocrHyphen, "-")
    val found = mutableListOf<Pair<Int, EvidenceNumber>>()
    fun record(match: MatchResult, type: String, number: String = match.value) {
        found += match.range.first to EvidenceNumber(type, number, line)
    }
    for (match in standard.findAll(text)) {
        val (code, serial) = match.destructured
        val hygiene = code == "GB" && serial.substringBefore('-') == "15979" ||
            hygieneLabel.containsMatchIn(text.take(match.range.first))
        record(match, if (hygiene) "卫生标准" else "执行标准", "$code $serial")
    }
    production.findAll(text).forEach { record(it, "生产许可证") }
    disinfection.findAll(text).forEach { record(it, DISINFECTION) }
    filing.findAll(text).forEach { record(it, "备案号") }
    certification.findAll(text).forEach { record(it, "3C证书号", it.groupValues[1]) }
    found.sortedBy { it.first }.map { it.second }
}
