package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.PhoneNumbers
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.parser.ParserDictionaries as Dict
import kotlin.math.abs

/*
 * 정규식 작성 규칙 (Android의 java.util.regex는 ICU 기반이라 OpenJDK와 해석이 달라요):
 * - 문자 클래스를 "[:"나 "[^:"로 시작하지 않아요. ICU는 이를 POSIX 속성식([:alpha:])으로 읽어
 *   PatternSyntaxException을 내요. 콜론은 "[.:]"처럼 뒤에 둬요.
 * - \w \d \b 와 \p{...} 는 쓰지 않아요. ICU에서는 유니코드 기준(한글도 \w), OpenJDK에서는 ASCII 기준이에요.
 *   대신 [0-9], [A-Za-z0-9_], (?<![a-z0-9_]) / (?![a-z0-9_]) 처럼 명시해요.
 * - \s 는 ICU에서 NBSP·전각 공백까지 포함하므로, parse()에서 모든 공백 문자를 ' '로 바꾼 뒤 매칭해요.
 * - (?x) 같은 플래그는 쓰지 않아요. 재발 방지 검사: RegexPortabilityTest
 */
internal val addressLabel = Regex("""(?i)^(?:주소\s*[.:]?|address(?![a-z0-9_])\s*[.:]?|add(?![a-z0-9_])\s*[.:]?|a[.:])\s*""")
private val addressPattern = Regex("""(?:서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충북|충남|경북|경남|전북|전남|제주|[가-힣]+[시군구])\S*\s+.*(?:로|길|동|리|읍|면)\s*[0-9]""")
private val addressExtra = Regex("""^(?:[A-Za-z0-9_가-힣 -]*(?:빌딩|타워|센터)\s*)?(?:지하\s*)?[0-9]+(?:층|호|동|F).*|^[가-힣A-Za-z]+(?:빌딩|타워)$""")
private val words = Regex("""[\s|,/]+""")
private val englishName = Regex("""[A-Z][a-z]+(?:[-'][A-Za-z]+)?\s+[A-Z][a-z]+(?:[-'][A-Za-z]+)?""")
private val logoPattern = Regex("""[A-Z][A-Z0-9 &-]{2,}""")

/** 안이 빈 괄호(OCR이 (株)의 株를 빠뜨린 "()가상누리" 등) */
private val emptyParens = Regex("""[(（]\s*[)）]""")

/** 모든 유니코드 공백(NBSP, 전각 공백, 줄 구분자 등)을 ' '로 바꿔 ICU와 OpenJDK의 \s·\S·. 해석 차이를 없애요. */
internal fun normalizeSpaces(text: String): String =
    if (text.none { it != ' ' && (it.isWhitespace() || it == '\u0085') }) {
        text
    } else {
        buildString(text.length) { for (c in text) append(if (c.isWhitespace() || c == '\u0085') ' ' else c) }
    }

/**
 * 이름·회사 표기(v1.1, 계획서 4절): 한글 음절이 닿은 공백은 없애고, 영문·숫자 단어 사이 공백은 한 칸으로 둬요.
 * "주식회사 가상 누리" → "주식회사가상누리", "LG 전자" → "LG전자", "가상누리 Inc." → "가상누리Inc.", "John  Smith" → "John Smith"
 */
internal fun compactHangulSpaces(value: String): String {
    val s = normalizeSpaces(value).trim()
    if (' ' !in s) return s
    val out = StringBuilder(s.length)
    var i = 0
    while (i < s.length) {
        if (s[i] != ' ') {
            out.append(s[i++])
            continue
        }
        var j = i
        while (j < s.length && s[j] == ' ') j++
        val before = out.lastOrNull()
        val after = s.getOrNull(j)
        if (!(before != null && Dict.isHangul(before)) && !(after != null && Dict.isHangul(after))) out.append(' ')
        i = j
    }
    return out.toString()
}

/** 빈 괄호 "()"를 지워요(여러 번 적용해도 같아요). */
internal fun removeEmptyParens(value: String): String {
    var current = value
    while (true) {
        val next = current.replace(emptyParens, "")
        if (next == current) return current.trim()
        current = next
    }
}

/** 회사 값 정리: 빈 괄호 지우기 + 한글이 닿은 공백 없애기 */
internal fun normalizeCompany(value: String): String = compactHangulSpaces(removeEmptyParens(value))

class KoreanCardParser : CardParser {

    /** v2(앱 1.1): 이름·회사 띄어쓰기, 주소 한자→한글, 엉뚱한 주소 거르기, 전화·메일 인식 보강 */
    override val version: Int get() = VERSION

    override fun parse(result: OcrResult): ParsedCardFields {
        val lines = readLines(result)
        val contacts = ContactReader()
        val remaining = mutableListOf<OcrLine>()
        val hanjaLines = mutableListOf<OcrLine>()
        var address = ""
        var inAddress = false
        for (line in lines) {
            val text = line.text.trim()
            if (text.isEmpty()) {
                // 한국어가 통째로 빠뜨린 줄(후보만 있음): 주소이거나, 한자로 인쇄한 이름·회사·부서·직함이에요. 연락처에는 쓰지 않아요.
                val read = if (address.isEmpty()) AddressReading.bestOf(sourcesOf(line)) else null
                if (read != null) {
                    address = read.address
                    inAddress = true
                } else {
                    hanjaLines += line
                }
                continue
            }
            val hasHanja = HanjaHangul.containsHanja(text)
            val probe = HanjaHangul.toHangul(text)
            val clean = probe.replaceFirst(addressLabel, "")
            val addressLike = clean != probe || addressPattern.containsMatchIn(probe)
            // 한글만 있는 줄은 1.0부터의 규칙 그대로예요(한글 주소 명함은 결과가 바뀌지 않아요).
            if (!hasHanja && addressLike && address.isEmpty() && AddressCheck.isPlausible(clean)) {
                address = clean
                inAddress = true
                continue
            }
            // 한자가 있거나 다른 인식기 후보가 붙은 줄은 사전으로 검증한 후보만 주소로 써요.
            // 번지 숫자가 없는 줄(이름·회사·직함)과 연락처 줄은 후보를 보지 않아요.
            val picked = if (address.isEmpty() && (hasHanja || line.alternatives.isNotEmpty()) &&
                text.any { it in '0'..'9' } && !ContactReader().read(text)
            ) {
                AddressReading.bestOf(listOf(AddressReading.Source(text)) + sourcesOf(line))
            } else {
                null
            }
            when {
                picked != null -> {
                    address = picked.address
                    inAddress = true
                }
                // 주소답지 않은 후보(OCR이 한자를 엉뚱한 글자로 읽은 줄)는 저장하지 않고 버려요.
                addressLike -> inAddress = false
                inAddress && addressExtra.matches(probe) -> address += " " + probe
                // 한자뿐인 줄이나 읽지 못한 한자 주소 줄의 한국어 글자는 엉뚱한 글자라서 이름·회사로 쓰지 않아요.
                HanjaFields.isHanjaOnly(line) && !ContactReader().read(text) -> {
                    inAddress = false
                    hanjaLines += line
                }
                HanjaFields.isUnreadAddress(line) && !ContactReader().read(text) -> inAddress = false
                else -> {
                    inAddress = false
                    if (!contacts.read(text)) remaining += line.copy(text = text)
                }
            }
        }

        val rows = mergeSpacedRows(
            remaining.mapNotNull { line -> removeEmptyParens(line.text).takeIf(String::isNotBlank)?.let { line.copy(text = it) } },
        )
        val marked = rows.firstOrNull { Dict.COMPANY_MARKER.containsMatchIn(it.line.text) }
        var department = ""
        var title = ""
        val names = mutableListOf<NameCandidate>()
        val logos = mutableListOf<Row>()
        for (row in rows) {
            if (row === marked) continue
            val text = row.line.text
            val tokens = text.split(words).filter(String::isNotBlank)
            val job = tokens.filter(Dict::isTitleToken)
            val others = tokens.filterNot(Dict::isTitleToken)
            val dept = others.firstOrNull { Dict.isDeptToken(it) || it.trimEnd('.').lowercase() in Dict.ENGLISH_DEPT_WORDS }
            val rest = if (dept == null) others else others.filterNot { it == dept }
            val deptWords = when {
                dept == null -> emptyList()
                englishName.matches(rest.joinToString(" ")) || rest.any(Dict::looksLikeKoreanName) ||
                    nameInTokens(rest) != null -> listOf(dept)
                else -> others
            }
            if (department.isEmpty()) department = deptWords.joinToString(" ")
            val remainderTokens = others - deptWords.toSet()
            val remainder = remainderTokens.joinToString(" ")
            val compact = remainder.replace(" ", "")
            val isEnglishName = englishName.matches(remainder)
            var value = if (isEnglishName) remainder else compact
            var score = Dict.koreanNameScore(compact)
            var split = false
            if (score < 3 && !isEnglishName) {
                // 이름이 부서·직함(q01)이나 영문 이름(q02)과 한 줄에 있는 경우
                val found = if (dept != null || job.isNotEmpty()) nameInTokens(remainderTokens) else koreanBesideEnglish(remainderTokens)
                if (found != null) {
                    value = found
                    score = Dict.koreanNameScore(found)
                    split = true
                }
            }
            if (title.isEmpty() && job.isNotEmpty()) {
                title = if (!split && dept == null && !isEnglishName && !Dict.isAllHangul(compact) &&
                    remainder.isNotEmpty()) text else job.joinToString(" ")
            }
            val height = row.line.height.coerceAtMost(200)
            val jobBonus = if (job.isEmpty()) 0 else 20
            val plain = job.isEmpty() && dept == null
            when {
                score >= 3 || isEnglishName ->
                    names += NameCandidate(value, (if (isEnglishName) 1 else score + 5) + height + jobBonus, row, plain)
                // 한자 이름(金佳藍)은 바꾸지 않고, 한글 이름이 없을 때만 써요. 회사 후보로도 보지 않아요.
                isHanjaName(compact) -> names += NameCandidate(compact, height - 1000, row, logoFallback = false)
                plain && remainder !in Dict.NAME_STOPWORDS && remainder.any(Char::isLetter) &&
                    (Dict.COMPANY_NAME_SUFFIXES.any(remainder::endsWith) || row.line.height > 0 || remainder.matches(logoPattern)) ->
                    logos += row
            }
        }
        val best = names.maxByOrNull { it.rank }
        // 자간이 넓어 갈렸다가 합친 줄(로고 "가 상 누 리")이 이름 후보에서 졌으면 회사 후보로 돌려요. 이름으로 쓴 줄은 빼요.
        names.filter { it !== best && it.row.merged && it.logoFallback }.forEach { logos += it.row }
        val c = contacts.finish()
        // 한국어 결과로 채우지 못한 칸만 한자 줄에서 채워요.
        val hanja = HanjaFields.read(hanjaLines)
        return ParsedCardFields(
            name = compactHangulSpaces(best?.value.orEmpty()).ifEmpty { hanja.name },
            company = normalizeCompany(marked?.line?.text ?: logos.maxByOrNull { it.line.height }?.line?.text.orEmpty())
                .ifEmpty { hanja.company },
            department = department.ifEmpty { hanja.department }, jobTitle = title.ifEmpty { hanja.title }, mobile = c.mobile,
            phone = c.phone, fax = c.fax,
            email = c.email, website = c.website, address = address,
        )
    }

    /**
     * 주소를 못 찾았는데 한자 주소를 놓친 것으로 보이거나, 연락처는 있는데 이름이 없으면 true예요
     * (scan이 중국어 인식기 후보를 붙여 다시 parse해요). 한자로 인쇄한 이름은 한국어 인식기가 읽지 못해요.
     * - 주소와 이름이 모두 있으면 false예요(한글 명함은 한 번만 인식해요, 속도).
     * - 줄에 후보가 이미 붙어 있으면(2차) false예요.
     * - 전화·메일·날짜·우편번호가 아닌 번지 숫자가 있고 주소 단서(주소 표지, 행정 단위 끝말, 쓰레기 한글·영문)가 있는 줄이 있으면 true예요
     *   ([AddressReading.isHintLine]).
     * - 그런 줄이 없어도 연락처는 읽었는데 주소가 없으면 true예요: 한국어 인식기가 한자 주소 줄을 통째로 빠뜨리는 일이 있어요(탐사 p07·p09).
     *   주소가 없는 명함도 한 번 더 읽게 되지만, 한글 주소 명함의 속도에는 영향이 없어요([REQUEST_WHEN_ADDRESS_LINE_MISSING]).
     */
    override fun wantsAlternativeReadings(result: OcrResult, parsed: ParsedCardFields): Boolean {
        if (result.lines.any { line -> line.alternatives.any(String::isNotBlank) }) return false
        val hasContact = listOf(parsed.mobile, parsed.phone, parsed.fax, parsed.email).any(String::isNotBlank)
        if (parsed.address.isNotBlank()) return parsed.name.isBlank() && hasContact
        if (readLines(result).any { AddressReading.isHintLine(it.text) }) return true
        return REQUEST_WHEN_ADDRESS_LINE_MISSING && hasContact
    }

    /**
     * 이미 저장된 명함 값을 v2 규칙으로 정리해요(앱 업데이트 후 한 번).
     * - 이름·회사: 한글이 닿은 띄어쓰기 제거(회사는 빈 괄호도 지워요). 주소: 한자를 한글로 바꾸고 낱말 경계를 띄워요.
     * - 비어 있는 휴대폰·유선·팩스·이메일·웹사이트만 [rawText]를 다시 파싱해 채워요. 이미 다른 칸에 있는 번호는 넣지 않아요.
     * - 그 밖의 필드와 값이 있는 연락처는 그대로예요. 주소가 엉뚱해 보여도 지우지 않아요(사용자가 본 값일 수 있어요).
     * 같은 입력에 두 번 적용해도 결과가 같아요.
     */
    override fun refine(existing: ParsedCardFields, rawText: String): ParsedCardFields {
        val contacts = listOf(existing.mobile, existing.phone, existing.fax, existing.email, existing.website)
        val found = if (contacts.any(String::isBlank) && rawText.isNotBlank()) parse(OcrResult(rawText, emptyList())) else null
        val numbers = listOf(existing.mobile, existing.phone, existing.fax).filter(String::isNotBlank)
            .map { PhoneNumbers.toDomesticDigits(it) }.toMutableSet()

        fun fillNumber(current: String, candidate: String?): String {
            if (current.isNotBlank() || candidate.isNullOrBlank()) return current
            if (!numbers.add(PhoneNumbers.toDomesticDigits(candidate))) return current
            return candidate
        }
        return existing.copy(
            name = compactHangulSpaces(existing.name),
            company = normalizeCompany(existing.company),
            address = AddressReading.toHangulSpaced(existing.address),
            mobile = fillNumber(existing.mobile, found?.mobile),
            phone = fillNumber(existing.phone, found?.phone),
            fax = fillNumber(existing.fax, found?.fax),
            email = existing.email.ifBlank { found?.email.orEmpty() },
            website = existing.website.ifBlank { found?.website.orEmpty() },
        )
    }

    companion object {
        /** 파서 규칙 버전. 저장된 명함을 다시 정리해야 하는 규칙 변경 때 올려요. */
        const val VERSION = 2

        /** 주소 줄이 아예 없는(한국어가 빠뜨린) 명함도 다른 인식기 후보를 요청할지. false면 주소 단서가 있는 줄이 있을 때만 요청해요. */
        const val REQUEST_WHEN_ADDRESS_LINE_MISSING = true

        /**
         * 줄 목록: 글자가 있는 줄과, 글자는 없지만 다른 인식기 후보가 있는 줄(한국어가 빠뜨린 줄)을 읽는 순서 그대로.
         * 글자가 있는 줄이 하나도 없으면 [OcrResult.text]를 줄로 나눠 써요.
         */
        private fun readLines(result: OcrResult): List<OcrLine> {
            val lines = result.lines.map { line ->
                val blank = line.alternatives.all(String::isBlank)
                line.copy(text = normalizeSpaces(line.text), alternatives = if (blank) emptyList() else line.alternatives)
            }
            if (lines.any { it.text.isNotBlank() }) return lines.filter { it.text.isNotBlank() || it.alternatives.isNotEmpty() }
            return result.text.lineSequence().map(::normalizeSpaces).filter(String::isNotBlank).map { OcrLine(it) }.toList() +
                lines.filter { it.alternatives.isNotEmpty() }
        }

        /** 줄의 후보와 글자별 신뢰도 */
        private fun sourcesOf(line: OcrLine): List<AddressReading.Source> =
            line.alternatives.mapIndexed { i, text -> AddressReading.Source(text, line.alternativeConfidences.getOrNull(i).orEmpty()) }
    }
}

/** 이름·회사 후보 줄. merged는 자간이 넓어 ML Kit가 나눈 같은 행의 조각을 합친 줄이에요. */
private class Row(val line: OcrLine, val merged: Boolean)

private class NameCandidate(val value: String, val rank: Int, val row: Row, val logoFallback: Boolean)

/**
 * 같은 행에 놓인 한글 1~2음절 조각 줄을 왼쪽부터 이어 붙여요(p05 "최" / "하 들" → "최하들", p07 "가" / "상" / "리" → "가상리").
 * 같은 행 판정은 scan의 ScanRules.sortReadingOrder와 같아요(세로 중심 차이 ≤ 낮은 줄 높이의 절반). 줄 좌표가 없으면 합치지 않아요.
 */
private fun mergeSpacedRows(lines: List<OcrLine>): List<Row> {
    val rows = mutableListOf<Row>()
    var i = 0
    while (i < lines.size) {
        var j = i + 1
        if (isFragment(lines[i])) {
            while (j < lines.size && isFragment(lines[j]) && isSameRow(lines[j - 1], lines[j])) j++
        }
        if (j - i >= 2) {
            val group = lines.subList(i, j)
            val merged = OcrLine(
                text = group.joinToString("") { it.text.replace(" ", "") },
                left = group.minOf { it.left }, top = group.minOf { it.top },
                right = group.maxOf { it.right }, bottom = group.maxOf { it.bottom },
            )
            rows += Row(merged, merged = true)
        } else {
            rows += Row(lines[i], merged = false)
        }
        i = j
    }
    return rows
}

private fun isFragment(line: OcrLine): Boolean {
    val compact = line.text.replace(" ", "")
    return line.height > 0 && compact.length in 1..2 && Dict.isAllHangul(compact) &&
        !Dict.isTitleToken(compact) && compact !in Dict.NAME_STOPWORDS
}

private fun isSameRow(a: OcrLine, b: OcrLine): Boolean {
    val low = minOf(a.height, b.height)
    val high = maxOf(a.height, b.height)
    if (low <= 0 || high * 2 > low * 3) return false
    return abs((a.top + a.bottom) - (b.top + b.bottom)) <= low && b.left >= a.left
}

/**
 * 한글 토큰이 이어진 구간에서 이름 모양(성씨로 시작하는 2~4자)을 찾아요. "기획팀 김 가람 과장"의 "김 가람" → "김가람".
 * 이름으로 보기 어려운 구간("디지털")은 고르지 않아요.
 */
private fun nameInTokens(tokens: List<String>): String? {
    var best: String? = null
    var bestScore = 2
    for (start in tokens.indices) {
        var joined = ""
        for (end in start until tokens.size) {
            if (!Dict.isAllHangul(tokens[end])) break
            joined += tokens[end]
            if (joined.length > 4) break
            val score = Dict.koreanNameScore(joined)
            if (Dict.looksLikeKoreanName(joined) && (score > bestScore || score == bestScore && joined.length > best.orEmpty().length)) {
                best = joined
                bestScore = score
            }
        }
    }
    return best
}

/** 한글 이름과 영문 이름이 한 줄인 경우("김가람 Kim Ga-ram")의 한글 이름 */
private fun koreanBesideEnglish(tokens: List<String>): String? {
    val hangul = tokens.filter(Dict::isAllHangul)
    val latin = tokens.filterNot(Dict::isAllHangul)
    if (hangul.isEmpty() || latin.isEmpty() || latin.any(Dict::containsHangul)) return null
    if (!englishName.matches(latin.joinToString(" "))) return null
    return hangul.joinToString("").takeIf { Dict.koreanNameScore(it) >= 3 }
}

private fun isHanjaName(compact: String): Boolean =
    compact.length in 2..4 && compact.all(HanjaHangul::isHanja) && Dict.looksLikeKoreanName(HanjaHangul.toHangul(compact))
