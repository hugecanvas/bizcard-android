package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.PhoneNumbers
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.parser.ParserDictionaries as Dict

private val emailPattern = Regex("""(?i)(?:e-?mail[.:]\s*)?([a-z0-9_%+-]+(?:\.[a-z0-9_%+-]+)*\s*@\s*[a-z0-9-]+(?:\.[a-z0-9-]+)+)""")
private val sitePattern = Regex("""(?i)\b(?:(?:https?://|www\.)[a-z0-9-]+(?:\.[a-z0-9-]+)+|[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:com|net|org|kr|io|edu|biz|co))\b(?:/[^\s,;]*)?""")
private val phonePattern = Regex(
    """(?ix)(?<![a-z0-9])(?:(mobile|mob|h\.?p|c\.?p|휴대전화|휴대폰|핸드폰|m|telephone|tel|phone|office|대표전화|대표|전화|direct|t|d|fax|팩스|f)\s*[.:]?\s*)?""" +
        """((?:(?:\+?82[\s.-]*\(?|[0O]\s*\(?|\([0O])[1-7Il][0-9OIl]?\)?[\s.-]*[0-9OIl]{3,4}|[1Il][568][0-9OIl]{2})[\s.-]*[0-9OIl]{4})(?![a-z0-9])"""
)
private val addressLabel = Regex("""(?i)^(?:주소\s*[:.]?|address\b\s*[:.]?|add\b\s*[.:]?|a[.:])\s*""")
private val addressPattern = Regex("""(?:서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충북|충남|경북|경남|전북|전남|제주|[가-힣]+[시군구])\S*\s+.*(?:로|길|동|리|읍|면)\s*\d""")
private val addressExtra = Regex("""^(?:[\w가-힣 -]*(?:빌딩|타워|센터)\s*)?(?:지하\s*)?\d+(?:층|호|동|F).*|^[가-힣A-Za-z]+(?:빌딩|타워)$""")
private val words = Regex("""[\s|,/]+""")
private val englishName = Regex("""[A-Z][a-z]+(?:[-'][A-Za-z]+)?\s+[A-Z][a-z]+(?:[-'][A-Za-z]+)?""")
private val mobilePrefix = Regex("""01[016789].*""")

class KoreanCardParser : CardParser {
    override fun parse(result: OcrResult): ParsedCardFields {
        val lines = result.lines.filter { it.text.isNotBlank() }
            .ifEmpty { result.text.lineSequence().filter(String::isNotBlank).map { OcrLine(it) }.toList() }
        val contacts = Contacts()
        val remaining = mutableListOf<OcrLine>()
        var address = ""
        var inAddress = false
        for (line in lines) {
            val text = line.text.trim()
            val clean = text.replaceFirst(addressLabel, "")
            when {
                clean != text || addressPattern.containsMatchIn(text) -> {
                    if (address.isEmpty()) address = clean
                    inAddress = true
                }
                inAddress && addressExtra.matches(text) -> address += " " + text
                else -> {
                    inAddress = false
                    if (!contacts.read(text)) remaining += line.copy(text = text)
                }
            }
        }

        val marked = remaining.firstOrNull { Dict.COMPANY_MARKER.containsMatchIn(it.text) }
        remaining.remove(marked)
        var department = ""
        var title = ""
        val names = mutableListOf<Pair<String, Int>>()
        val logos = mutableListOf<OcrLine>()
        for (line in remaining) {
            val tokens = line.text.split(words).filter(String::isNotBlank)
            val job = tokens.filter(Dict::isTitleToken)
            val others = tokens.filterNot(Dict::isTitleToken)
            val dept = others.firstOrNull { Dict.isDeptToken(it) || it.trimEnd('.').lowercase() in Dict.ENGLISH_DEPT_WORDS }
            val deptWords = if (dept == null) emptyList() else if (englishName.matches(others.filterNot { it == dept }.joinToString(" ")) ||
                others.any { Dict.looksLikeKoreanName(it) }) listOf(dept) else others
            if (department.isEmpty()) department = deptWords.joinToString(" ")
            val remainder = (others - deptWords.toSet()).joinToString(" ")
            val compact = remainder.replace(" ", "")
            val isEnglishName = englishName.matches(remainder)
            if (title.isEmpty() && job.isNotEmpty()) {
                title = if (dept == null && !isEnglishName && !Dict.isAllHangul(compact) &&
                    remainder.isNotEmpty()) line.text else job.joinToString(" ")
            }
            val score = Dict.koreanNameScore(compact)
            if (score >= 3 || isEnglishName) {
                val base = if (isEnglishName) 1 else score + 5
                names += (if (isEnglishName) remainder else compact) to
                    (base + line.height.coerceAtMost(200) + if (job.isEmpty()) 0 else 20)
            } else if (job.isEmpty() && dept == null && remainder !in Dict.NAME_STOPWORDS &&
                remainder.any(Char::isLetter) && (Dict.COMPANY_NAME_SUFFIXES.any(remainder::endsWith) ||
                    line.height > 0 || remainder.matches(Regex("[A-Z][A-Z0-9 &-]{2,}")))) {
                logos += line
            }
        }
        return ParsedCardFields(
            name = names.maxByOrNull { it.second }?.first.orEmpty(),
            company = marked?.text ?: logos.maxByOrNull { it.height }?.text.orEmpty(),
            department = department, jobTitle = title, mobile = contacts.mobile,
            phone = contacts.phone.ifEmpty { contacts.spare }, fax = contacts.fax,
            email = contacts.email, website = contacts.site, address = address,
        )
    }
}

private class Contacts {
    var email = ""
    var site = ""
    var mobile = ""
    var phone = ""
    var fax = ""
    var spare = ""

    fun read(text: String): Boolean {
        var found = false
        val withoutEmail = emailPattern.replace(text) {
            found = true
            if (email.isEmpty()) email = it.groupValues[1].replace(Regex("""\s+"""), "").lowercase()
            " "
        }
        val withoutSite = sitePattern.replace(withoutEmail) {
            found = true
            if (site.isEmpty()) site = it.value.trimEnd('.', ')')
            " "
        }
        for (match in phonePattern.findAll(withoutSite)) {
            val candidate = match.groupValues[2]
            if (candidate.none(Char::isDigit)) continue
            val raw = candidate.uppercase().replace('O', '0').replace('I', '1').replace('L', '1')
            val digits = PhoneNumbers.toDomesticDigits(raw)
            val number = PhoneNumbers.format(digits)
            if ('-' !in number) continue
            val label = match.groupValues[1].lowercase().replace(".", "")
            when {
                label in setOf("fax", "f", "팩스") -> if (fax.isEmpty()) fax = number else remember(number)
                label in setOf("mobile", "mob", "hp", "cp", "m", "휴대전화", "휴대폰", "핸드폰") ||
                    label.isEmpty() && mobilePrefix.matches(digits) ->
                    if (mobile.isEmpty()) mobile = number else remember(number)
                phone.isEmpty() -> phone = number
                else -> remember(number)
            }
            found = true
        }
        return found
    }

    private fun remember(number: String) {
        if (spare.isEmpty() && number != mobile && number != fax && number != phone) spare = number
    }
}
