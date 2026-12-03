package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.PhoneNumbers
import com.jplee.bizcard.parser.ParserDictionaries as Dict

/*
 * 정규식 작성 규칙은 KoreanCardParser.kt 머리말과 같아요(ICU·OpenJDK 공통 문법만, RegexPortabilityTest가 검사).
 * 입력 줄은 parse()에서 모든 유니코드 공백을 ' '로 바꾼 뒤 들어와요.
 */

/** 전화 표지. 긴 것을 앞에 둬요(팩스 → 팩, tel → t). 백스·패스·펙스는 OCR이 '팩스'를 잘못 읽은 꼴이에요. */
private const val PHONE_LABELS = "mobile|mob|h\\.?p|c\\.?p|cellphone|cell|휴대전화|휴대폰|핸드폰|휴대|m|h|telephone|tel|phone|" +
    "office|대표전화|대표|전화|직통|direct|t|d|fax|팩스|펙스|백스|패스|팩|f"

private val FAX_LABELS = setOf("fax", "f", "팩스", "펙스", "백스", "패스", "팩")
private val MOBILE_LABELS = setOf("mobile", "mob", "hp", "cp", "cellphone", "cell", "m", "휴대전화", "휴대폰", "핸드폰", "휴대")

private val emailPattern = Regex("""(?i)(?:e-?mail[.:]\s*)?([a-z0-9_%+-]+(?:\.[a-z0-9_%+-]+)*\s*@\s*[a-z0-9-]+(?:\.[a-z0-9-]+)+)""")
/**
 * 줄 앞의 메일 표지("E.", "Email:", "메일 "). 표지 뒤에 구분 기호나 공백이 있어야 하고, 한 글자 표지 e는 구분 기호가 있어야 해요
 * (eunji@…나 자간이 넓은 "e u n j i @…"의 e를 떼지 않게).
 */
private val emailLabel = Regex("""(?i)^(?:(?:e-?mail|메일|이메일)(?:\s*[.:)]\s*|\s+)|e\s*[.:)]\s*)""")

/** 도메인 안의 쉼표(OCR이 '.'을 ','로 읽음): "@example,com" → "@example.com" */
private val domainComma = Regex("""(?i)(@\s*[a-z0-9-]+(?:\.[a-z0-9-]+)*),(?=(?:com|net|org|kr|io|biz|edu|co|ac|go|or|ne|re)(?![a-z0-9-]))""")

/**
 * 메일 아이디 안의 쉼표(OCR이 '.'을 ','로 읽음): "gil,dong@example.com" → "gil.dong@…"(v1.3.2). 조각마다 영문자로 시작해야 하고,
 * 아이디 앞이 다른 메일·번호에 붙어 있으면("a@x.com,b@y.com", "010-0000-1234,gil@…") 건드리지 않아요.
 */
private val localComma = Regex("""(?i)(?<![a-z0-9._%+,@-])([a-z][a-z0-9_%+-]*(?:[.,][a-z][a-z0-9_%+-]*)+)(?=\s*@)""")

/** 도메인 끝말로 끝나는 조각("www.example.com"): 쉼표 앞이 이러면 웹 주소와 메일이 쉼표로 붙은 줄이에요. */
private val domainEnd = Regex("""(?i)\.(?:com|net|org|kr|io|biz|edu|co)$""")

/** 웹 주소 끝의 쉼표(OCR이 '.'을 ','로 읽음): "www.example.co,kr" → "www.example.co.kr"(v1.3.2) */
private val siteComma = Regex(
    """(?i)((?:https?://|www\.)[a-z0-9-]+(?:\.[a-z0-9-]+)*|(?<![a-z0-9@.-])[a-z0-9-]+(?:\.[a-z0-9-]+)+),""" +
        """(?=(?:com|net|org|kr|io|biz|edu|co|ac|go|or|ne|re)(?![a-z0-9-]))""",
)

/** 도메인 가운데가 띄어 읽힌 메일(하이픈을 공백으로 읽음): "abc@sample site.co.kr"(v1.3.2). 웹 주소와 맞춰 바로잡아요. */
private val splitDomainEmail =
    Regex("""(?i)([a-z0-9][a-z0-9._%+-]*)\s*@\s*([a-z0-9-]+)\s([a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:com|net|org|kr|io|biz|edu|co))(?![a-z0-9])""")

/** '@'를 'C'로 읽은 메일(궁서체 등): "naraeCexample.com". 대문자는 C 하나뿐이고 한 줄에 이것만 있을 때만 봐요. */
private val atAsC = Regex("""([a-z0-9][a-z0-9._-]+)C([a-z0-9][a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:com|net|org|kr|io|biz|edu|co))""")

private val sitePattern = Regex("""(?i)(?<![a-z0-9_])(?:(?:https?://|www\.)[a-z0-9-]+(?:\.[a-z0-9-]+)+|[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:com|net|org|kr|io|edu|biz|co))(?![a-z0-9_])(?:/[^\s,;]*)?""")
private val siteLabel = Regex("""(?i)(?:homepage|website|web|url|홈페이지|홈|웹)\s*[.:)]?""")

/** 표준 꼴 번호(묶음 사이에만 공백·점·하이픈). O/I/l은 0/1로 읽어요. */
private val phonePattern = Regex(
    """(?i)(?<![a-z0-9])(?:($PHONE_LABELS)\s*[.:)]?\s*)?""" +
        """((?:(?:(?:\+\s?)?82[\s.-]*\(?|[0O]\s*\(?|\([0O])[1-7Il][0-9OIl]?\)?[\s.-]*[0-9OIl]{3,4}|[1Il][568][0-9OIl]{2})[\s.-]*[0-9OIl]{4})(?![a-z0-9])""",
)

/** 표준 꼴로 못 읽은 나머지에서 숫자 묶음 안에 공백이 낀 번호("010-0000-91 01", "0 2 -0 000 -930 2")를 찾아요. */
private val spacedPhonePattern = Regex("""(?i)(?<![a-z0-9])(?:($PHONE_LABELS)\s*[.:)]?\s*)?(\+?\(?[0-9][0-9 ().-]*[0-9])(?![a-z0-9])""")
private val digitGroup = Regex("""[0-9]+""")

/** 번호 묶음 사이의 점이나 하이픈을 쉼표·밑줄로 읽은 꼴: "010,0000,1234", "02.000, 1234", "031_000_1234" */
private val misreadSeparators = Regex("""(?<![0-9])(0[0-9]{1,2})(\)\s*|\s*[.,_-]\s*|\s+)([0-9]{3,4})(\s*[.,_-]\s*|\s+)([0-9]{4})(?![0-9])""")

/** 아이콘을 글자로 읽어 휴대폰 번호 앞에 붙은 꼴: "G010 0000 1234". 전화 표지로 쓰는 글자(d, f, h, m, t)는 빼요. */
private val letterBeforeMobile =
    Regex("""(?i)(?<![a-z0-9])[abcegi-ln-su-z](?=01[016789][ .-]?[0-9]{3,4}[ .-]?[0-9]{4}(?![a-z0-9]))""")

/** 휴대폰 표지 뒤에서 맨 앞 0을 빠뜨린 번호: "휴대폰 10-0000-1234" */
private val lostZero = Regex(
    """(?i)(?<![a-z0-9])((?:mobile|mob|h\.?p|c\.?p|cellphone|cell|휴대전화|휴대폰|핸드폰|휴대|m|h)\s*[.:)]?\s*)""" +
        """(10[ .-]{1,3}[0-9]{4}[ .-]{1,3}[0-9]{4})(?![a-z0-9])""",
)

/** 표지만 있는 줄("M", "Tel.", "팩스"): 번호는 다음 줄에 있어요(자간이 넓으면 ML Kit가 줄을 나눠요). */
private val labelOnlyLine = Regex("""(?i)(?:($PHONE_LABELS)|e-?mail|메일|이메일|e)\s*[.:)]?""")

/** 한 장의 OCR 줄에서 전화·팩스·메일·웹사이트를 모아요. 줄마다 [read]를 부르고 끝나면 [finish]로 결과를 받아요. */
internal class ContactReader {

    class Result(
        val mobile: String,
        val phone: String,
        val fax: String,
        val email: String,
        val website: String,
        /** 찾은 메일 주소 모두. 이름·회사를 고를 때 아이디와 도메인을 참고해요(v1.2). */
        val emails: List<String>,
        /** 찾은 웹 주소 모두(v1.2) */
        val sites: List<String>,
    )

    private class Site(val value: String, val explicit: Boolean, val alone: Boolean)

    /** 도메인 가운데가 띄어 읽힌 메일의 아이디와 도메인 두 조각(v1.3.2) */
    private class SplitEmail(val local: String, val first: String, val second: String)

    private val emails = mutableListOf<String>()
    private val splitEmails = mutableListOf<SplitEmail>()
    private val atGuesses = mutableListOf<Pair<String, String>>()
    private val sites = mutableListOf<Site>()
    private var mobile = ""
    private var phone = ""
    private var fax = ""
    private var spare = ""
    private var pendingLabel: String? = null

    /** 연락처를 찾았으면(또는 표지만 있는 줄이면) true. 그 줄은 이름·회사 후보에서 빠져요. */
    fun read(line: String): Boolean {
        val label = pendingLabel
        pendingLabel = null
        val match = labelOnlyLine.matchEntire(line.trim())
        // "대표"처럼 직함과 같은 표지는 직함으로 남겨요.
        if (match != null && !Dict.isTitleToken(line.trim())) {
            pendingLabel = match.groupValues[1].ifEmpty { null }
            return true
        }
        val text = if (label != null && line.trimStart().firstOrNull()?.let { it in '0'..'9' || it == '+' || it == '(' } == true) {
            "$label $line"
        } else {
            line
        }

        var found = false
        val fixed = fixLocalComma(fixDomainComma(text))
        val normalLocal = emailPattern.find(fixed)?.groupValues?.get(1)?.substringBefore('@')?.trim()
        val spaced = spacedEmail(fixed, normalLocal)
        if (spaced != null) {
            emails += spaced
            return true
        }
        val withoutEmail = emailPattern.replace(fixed) {
            found = true
            emails += it.groupValues[1].filterNot(Char::isWhitespace).lowercase()
            " "
        }
        if (!found && readAtAsC(fixed)) return true
        // 도메인 가운데가 띄어 읽힌 메일은 웹 주소와 맞춰 보려고 따로 둬요([finish]).
        val withoutSplit = if (found) withoutEmail else splitDomainEmail.replace(withoutEmail) {
            found = true
            splitEmails += SplitEmail(it.groupValues[1].lowercase(), it.groupValues[2].lowercase(), it.groupValues[3].lowercase())
            " "
        }

        val siteText = fixSiteComma(withoutSplit)
        val withoutSite = sitePattern.replace(siteText) {
            found = true
            val rest = siteText.removeRange(it.range).replace(siteLabel, "")
            sites += Site(
                value = lowercaseHost(it.value.trimEnd('.', ')')),
                explicit = it.value.startsWith("www.", ignoreCase = true) || it.value.startsWith("http", ignoreCase = true),
                alone = rest.none(Char::isLetterOrDigit),
            )
            " "
        }

        val leftover = phonePattern.replace(fixNumbers(withoutSite)) { m ->
            val candidate = m.groupValues[2]
            if (candidate.none(Char::isDigit)) return@replace m.value
            val raw = candidate.uppercase().replace('O', '0').replace('I', '1').replace('L', '1')
            val number = PhoneNumbers.format(PhoneNumbers.toDomesticDigits(raw))
            if ('-' !in number) return@replace m.value
            assign(m.groupValues[1], number)
            found = true
            " "
        }
        for (m in spacedPhonePattern.findAll(leftover)) {
            val numbers = splitNumbers(m.groupValues[2]) ?: continue
            for (number in numbers) assign(m.groupValues[1], number)
            found = true
        }
        return found
    }

    fun finish(): Result {
        // 휴대폰 칸이 비어 있으면 "TEL 010-…"처럼 다른 표지가 붙은 휴대폰 번호를 옮겨요.
        if (mobile.isEmpty()) {
            if (isMobileNumber(phone)) {
                mobile = phone
                phone = ""
            } else if (isMobileNumber(spare)) {
                mobile = spare
                spare = ""
            }
        }
        val guess = if (emails.isEmpty()) atGuesses.firstOrNull() else null
        // 도메인이 띄어 읽힌 메일: 같은 명함의 웹 주소와 거의 같으면 그 도메인으로 바로잡아요(v1.3.2).
        if (emails.isEmpty() && guess == null) repairedSplitEmail()?.let { emails += it }
        val email = emails.firstOrNull() ?: guess?.let { "${it.first}@${it.second}" }.orEmpty()
        // 메일로 쓰지 않은 '@→C' 후보는 보통 웹 주소예요(myCompany.com 같은 경우).
        if (guess == null) atGuesses.forEach { sites += Site(lowercaseHost("${it.first}C${it.second}"), explicit = false, alone = true) }
        val emailDomain = email.substringAfter('@', "")
        val site = sites.firstOrNull { s ->
            val host = s.value.substringBefore('/')
            s.explicit || host == emailDomain || s.alone && host.substringBefore('.').length >= 3
        }
        return Result(
            mobile = mobile,
            phone = phone.ifEmpty { spare },
            fax = fax,
            email = email,
            website = site?.value.orEmpty(),
            emails = emails.ifEmpty { listOf(email).filter(String::isNotEmpty) },
            sites = sites.map { it.value },
        )
    }

    /** 지금까지 찾은 메일 아이디('@' 앞, v1.3.2). 한자 이름을 메일 아이디로 확인할 때 써요. */
    fun emailIds(): List<String> = emails.map { it.substringBefore('@') } + splitEmails.map { it.local } + atGuesses.map { it.first }

    /** 띄어 읽힌 도메인을 하이픈으로 잇거나 붙인 것과 오타 [MAX_DOMAIN_TYPOS]자 이내인 웹 주소 도메인으로 메일을 만들어요. */
    private fun repairedSplitEmail(): String? {
        val hosts = sites.map { it.value.substringAfter("://").substringBefore('/').removePrefix("www.") }.filter { '.' in it && it.length >= 5 }
        for (split in splitEmails) {
            for (domain in listOf("${split.first}-${split.second}", split.first + split.second)) {
                val host = hosts.minByOrNull { editDistance(it, domain) } ?: continue
                if (editDistance(host, domain) <= MAX_DOMAIN_TYPOS) return "${split.local}@$host"
            }
        }
        return null
    }

    private fun assign(rawLabel: String, number: String) {
        val label = rawLabel.lowercase().replace(".", "")
        when {
            label in FAX_LABELS -> if (fax.isEmpty()) fax = number else remember(number)
            label in MOBILE_LABELS || (label.isEmpty() || label == "h") && isMobileNumber(number) ->
                if (mobile.isEmpty()) mobile = number else remember(number)
            phone.isEmpty() -> phone = number
            else -> remember(number)
        }
    }

    private fun remember(number: String) {
        if (spare.isEmpty() && number != mobile && number != fax && number != phone) spare = number
    }

    /** OCR이 구분 기호나 맨 앞 글자를 잘못 읽은 번호를 바로잡아요. 번호 모양이 분명할 때만 바꿔요. */
    private fun fixNumbers(text: String): String {
        if (text.none { it in '0'..'9' }) return text
        val separated = misreadSeparators.replace(text) { m ->
            val (area, first, middle, second, last) = m.destructured
            val isMisread = (first + second).any { it == ',' || it == '_' }
            if (isMisread && isDomesticNumber(area + middle + last)) "$area-$middle-$last" else m.value
        }
        return lostZero.replace(letterBeforeMobile.replace(separated, " ")) { m -> m.groupValues[1] + "0" + m.groupValues[2] }
    }

    /**
     * 자간이 넓어 공백이 낀 메일("ta e o @exa mple.co m" → taeo@example.com): 한글이 없고 '@'가 하나인 줄만 공백을 빼고 다시 봐요.
     * 보통 방법으로 못 읽었거나 '@' 앞이 두 글자 이하 조각만 잡혔을 때("ta e o @example.com"의 o@…)만 써요.
     * 글자가 잘게 갈린 줄(두 글자 이하 조각이 둘 이상, '@' 앞 조각이 모두 네 글자 이하)만 보므로
     * "M. 010-0000-1234 E. a@example.com"처럼 다른 내용이 붙은 줄은 건드리지 않아요.
     */
    private fun spacedEmail(text: String, normalLocal: String?): String? {
        if (normalLocal != null && normalLocal.length > 2) return null
        if (text.count { it == '@' } != 1 || Dict.containsHangul(text)) return null
        val body = text.trim().replaceFirst(emailLabel, "")
        val chunks = body.split(' ').filter(String::isNotEmpty)
        if (chunks.size < 3 || chunks.count { it.length <= 2 } < 2) return null
        if (body.substringBefore('@').split(' ').any { it.length > 4 }) return null
        val m = emailPattern.matchEntire(body.filterNot(Char::isWhitespace)) ?: return null
        return m.groupValues[1].lowercase()
    }

    private fun readAtAsC(text: String): Boolean {
        if ('@' in text || Dict.containsHangul(text)) return false
        val token = text.trim().replaceFirst(emailLabel, "").trim().trimEnd('.')
        if (token.startsWith("www", ignoreCase = true) || token.startsWith("http", ignoreCase = true)) return false
        val m = atAsC.matchEntire(token) ?: return false
        atGuesses += m.groupValues[1] to m.groupValues[2]
        return true
    }

    private fun fixLocalComma(text: String): String {
        if ('@' !in text || ',' !in text) return text
        return localComma.replace(text) { m ->
            val pieces = m.value.split(',')
            if (pieces.dropLast(1).any { domainEnd.containsMatchIn(it) }) m.value else m.value.replace(',', '.')
        }
    }

    private fun fixSiteComma(text: String): String {
        if (',' !in text) return text
        var current = text
        while (true) {
            val next = siteComma.replace(current) { it.groupValues[1] + "." }
            if (next == current) return current
            current = next
        }
    }

    private fun fixDomainComma(text: String): String {
        if ('@' !in text || ',' !in text) return text
        var current = text
        while (true) {
            val next = domainComma.replace(current) { it.groupValues[1] + "." }
            if (next == current) return current
            current = next
        }
    }

    private fun lowercaseHost(url: String): String {
        val start = url.indexOf("://").let { if (it < 0) 0 else it + 3 }
        val slash = url.indexOf('/', start).let { if (it < 0) url.length else it }
        return url.substring(0, slash).lowercase() + url.substring(slash)
    }

    private companion object {
        val MOBILE_THIRD = setOf('0', '1', '6', '7', '8', '9')

        /** 띄어 읽힌 메일 도메인과 웹 주소 도메인 사이에 받아 주는 오타 수(v1.3.2, 예: exanple ↔ example 1자. 실측도 1자) */
        const val MAX_DOMAIN_TYPOS = 2

        /** 두 글의 편집 거리(글자 넣기·빼기·바꾸기 횟수) */
        fun editDistance(a: String, b: String): Int {
            var previous = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val current = IntArray(b.length + 1)
                current[0] = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
                }
                previous = current
            }
            return previous[b.length]
        }

        /** 010·011·016~019 번호인지 */
        fun isMobileNumber(number: String): Boolean {
            val digits = PhoneNumbers.digitsOnly(number)
            return digits.startsWith("01") && digits.getOrNull(2) in MOBILE_THIRD
        }

        /**
         * 숫자 묶음을 왼쪽부터 이어 붙여 국내 번호 길이에 맞는 가장 긴 번호를 잘라내요. 남는 숫자가 있으면 번호로 보지 않아요
         * (우편번호·사업자번호·날짜·번지가 번호로 잡히지 않게).
         */
        fun splitNumbers(span: String): List<String>? {
            val groups = digitGroup.findAll(span).map { it.value }.toMutableList()
            if (groups.isEmpty()) return null
            val international = span.trimStart().startsWith("+82") ||
                span.trimStart().startsWith("+") && groups[0].startsWith("82")
            if (international && groups[0].startsWith("82")) groups[0] = "0" + groups[0].substring(2)
            val result = mutableListOf<String>()
            var i = 0
            while (i < groups.size) {
                var acc = ""
                var best = -1
                var bestDigits = ""
                for (j in i until groups.size) {
                    acc += groups[j]
                    if (acc.length > 11) break
                    if (isDomesticNumber(acc)) {
                        best = j
                        bestDigits = acc
                    }
                }
                if (best < 0) return null
                result += PhoneNumbers.format(bestDigits)
                i = best + 1
            }
            return result
        }

        /** 국내 번호 길이 규칙: 010+8, 011·016~019+7~8, 02+7~8, 0xx 지역+7~8, 070+8, 080+7~8, 15xx·16xx·18xx+4 */
        fun isDomesticNumber(d: String): Boolean {
            if (d.length == 8) return d.startsWith("15") || d.startsWith("16") || d.startsWith("18")
            if (d.length !in 9..11 || d[0] != '0') return false
            return when {
                d.startsWith("02") -> d.length <= 10
                d.startsWith("010") || d.startsWith("070") -> d.length == 11
                d.startsWith("01") -> d[2] in "16789" && d.length >= 10
                d.startsWith("080") -> d.length >= 10
                else -> d[1] in '3'..'6' && d[2] in '1'..'5' && d.length >= 10
            }
        }
    }
}
