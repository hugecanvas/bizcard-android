package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.PhoneNumbers
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.parser.ParserDictionaries as Dict

/*
 * 정규식 작성 규칙 (Android의 java.util.regex는 ICU 기반이라 OpenJDK와 해석이 달라요):
 * - 문자 클래스를 "[:"나 "[^:"로 시작하지 않아요. ICU는 이를 POSIX 속성식([:alpha:])으로 읽어
 *   PatternSyntaxException을 내요. 콜론은 "[.:]"처럼 뒤에 둬요.
 * - \w \d \b 와 \p{...} 는 쓰지 않아요. ICU에서는 유니코드 기준(한글도 \w), OpenJDK에서는 ASCII 기준이에요.
 *   대신 [0-9], [A-Za-z0-9_], (?<![a-z0-9_]) / (?![a-z0-9_]) 처럼 명시해요.
 * - \s 는 ICU에서 NBSP·전각 공백까지 포함하므로, parse()에서 모든 공백 문자를 ' '로 바꾼 뒤 매칭해요.
 * - (?x) 같은 플래그는 쓰지 않아요. 재발 방지 검사: RegexPortabilityTest
 */
private val emailPattern = Regex("""(?i)(?:e-?mail[.:]\s*)?([a-z0-9_%+-]+(?:\.[a-z0-9_%+-]+)*\s*@\s*[a-z0-9-]+(?:\.[a-z0-9-]+)+)""")
private val sitePattern = Regex("""(?i)(?<![a-z0-9_])(?:(?:https?://|www\.)[a-z0-9-]+(?:\.[a-z0-9-]+)+|[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:com|net|org|kr|io|edu|biz|co))(?![a-z0-9_])(?:/[^\s,;]*)?""")
private val phonePattern = Regex(
    """(?i)(?<![a-z0-9])(?:(mobile|mob|h\.?p|c\.?p|휴대전화|휴대폰|핸드폰|m|telephone|tel|phone|office|대표전화|대표|전화|direct|t|d|fax|팩스|f)\s*[.:]?\s*)?""" +
        """((?:(?:\+?82[\s.-]*\(?|[0O]\s*\(?|\([0O])[1-7Il][0-9OIl]?\)?[\s.-]*[0-9OIl]{3,4}|[1Il][568][0-9OIl]{2})[\s.-]*[0-9OIl]{4})(?![a-z0-9])"""
)
private val addressLabel = Regex("""(?i)^(?:주소\s*[.:]?|address(?![a-z0-9_])\s*[.:]?|add(?![a-z0-9_])\s*[.:]?|a[.:])\s*""")
private val addressPattern = Regex("""(?:서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충북|충남|경북|경남|전북|전남|제주|[가-힣]+[시군구])\S*\s+.*(?:로|길|동|리|읍|면)\s*[0-9]""")
private val addressExtra = Regex("""^(?:[A-Za-z0-9_가-힣 -]*(?:빌딩|타워|센터)\s*)?(?:지하\s*)?[0-9]+(?:층|호|동|F).*|^[가-힣A-Za-z]+(?:빌딩|타워)$""")
private val words = Regex("""[\s|,/]+""")
private val englishName = Regex("""[A-Z][a-z]+(?:[-'][A-Za-z]+)?\s+[A-Z][a-z]+(?:[-'][A-Za-z]+)?""")
private val mobilePrefix = Regex("""01[016789].*""")
private val logoPattern = Regex("""[A-Z][A-Z0-9 &-]{2,}""")
private val whitespaceRun = Regex("""\s+""")

/** 모든 유니코드 공백(NBSP, 전각 공백, 줄 구분자 등)을 ' '로 바꿔 ICU와 OpenJDK의 \s·\S·. 해석 차이를 없애요. */
private fun normalizeSpaces(text: String): String =
    if (text.none { it != ' ' && (it.isWhitespace() || it == '\u0085') }) {
        text
    } else {
        buildString(text.length) { for (c in text) append(if (c.isWhitespace() || c == '\u0085') ' ' else c) }
    }

class KoreanCardParser : CardParser {
    override fun parse(result: OcrResult): ParsedCardFields {
        val lines = result.lines.map { it.copy(text = normalizeSpaces(it.text)) }.filter { it.text.isNotBlank() }
            .ifEmpty {
                result.text.lineSequence().map(::normalizeSpaces).filter(String::isNotBlank).map { OcrLine(it) }.toList()
            }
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
                    line.height > 0 || remainder.matches(logoPattern))) {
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
            if (email.isEmpty()) email = it.groupValues[1].replace(whitespaceRun, "").lowercase()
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
