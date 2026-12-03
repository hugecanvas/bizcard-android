package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.PhoneNumbers
import com.jplee.bizcard.domain.model.CardAnalysis
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ReviewField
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
internal val addressLabel = Regex("""(?i)^(?:주소\s*[.:]?|address(?![a-z0-9_])\s*[.:]?|add(?![a-z0-9_])\s*[.:]?|a[.:])\s*""")
private val addressPattern = Regex("""(?:서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충북|충남|경북|경남|전북|전남|제주|[가-힣]+[시군구])\S*\s+.*(?:로|길|동|리|읍|면)\s*[0-9]""")
private val addressExtra = Regex("""^(?:[A-Za-z0-9_가-힣 -]*(?:빌딩|타워|센터)\s*)?(?:지하\s*)?[0-9]+(?:층|호|동|F).*|^[가-힣A-Za-z]+(?:빌딩|타워)$""")
private val words = Regex("""[\s|,/]+""")
private val englishName = Regex("""[A-Z][a-z]+(?:[-'][A-Za-z]+)?\s+[A-Z][a-z]+(?:[-'][A-Za-z]+)?""")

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

    override fun parse(result: OcrResult): ParsedCardFields = analyze(result).fields

    override fun analyze(result: OcrResult): CardAnalysis {
        val reading = read(result)
        return NameReview.review(reading.fields, reading.picked, reading.fromHanja)
    }

    /**
     * 이름·회사의 다른 후보까지 담은 결과
     * @param fromHanja 한자로 인쇄한 줄에서 읽은 칸(v1.3)
     */
    internal class Reading(
        val fields: ParsedCardFields,
        val picked: NameCompanyPicker.Picked,
        val fromHanja: Set<ReviewField> = emptySet(),
    )

    internal fun read(result: OcrResult): Reading {
        val lines = readLines(result)
        val contacts = ContactReader()
        // 이름·회사를 고를 때는 연락처·주소 줄도 글자 크기와 자리의 기준으로 써요.
        val kept = mutableListOf<Pair<OcrLine, LineKind>>()
        val hanjaLines = mutableListOf<OcrLine>()
        // 한자로 인쇄한 줄은 한국 한자음으로 읽어 다른 줄과 함께 이름·회사 후보로 비교해요(v1.3).
        // 조각과 그 조각을 행으로 넣을 자리(kept 순번)를 모았다가, 같은 높이의 조각을 이어서 읽어요(v1.3.1).
        val hanjaTexts = mutableSetOf<String>()
        val fragments = mutableListOf<Pair<OcrLine, Int>>()
        fun keepHanja(line: OcrLine) {
            if (HANJA_ROWS) fragments += line to kept.size
        }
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
                    keepHanja(line)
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
                kept += line to LineKind.ADDRESS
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
                    kept += line to LineKind.ADDRESS
                }
                // 주소답지 않은 후보(OCR이 한자를 엉뚱한 글자로 읽은 줄)는 저장하지 않고 버려요.
                addressLike -> {
                    inAddress = false
                    kept += line to LineKind.ADDRESS
                }
                inAddress && addressExtra.matches(probe) -> {
                    address += " " + probe
                    kept += line to LineKind.ADDRESS
                }
                // 한자뿐인 줄이나 읽지 못한 한자 주소 줄의 한국어 글자는 엉뚱한 글자라서 이름·회사로 쓰지 않아요.
                (if (HANJA_ROWS) HanjaFields.isHanjaLine(line) else HanjaFields.isHanjaOnly(line)) && !ContactReader().read(text) -> {
                    inAddress = false
                    hanjaLines += line
                    keepHanja(line)
                }
                HanjaFields.isUnreadAddress(line) && !ContactReader().read(text) -> inAddress = false
                else -> {
                    inAddress = false
                    if (contacts.read(text)) {
                        kept += line to LineKind.CONTACT
                    } else {
                        val value = removeEmptyParens(text)
                        // 한자와 한글이 섞인 줄(西面가상 누리(株))은 두 인식기의 읽기를 합친 줄로 이 줄을 대신해요(v1.3.1).
                        // 합친 줄에는 한국어가 읽은 한글이 차례대로 모두 들어 있어요. 한글로 읽지 못하면 한국어 줄 그대로예요.
                        val mixed = if (HANJA_ROWS) HanjaFields.mixedReading(line)?.let { m -> HanjaFields.hangulRow(m)?.let { m to it } } else null
                        if (mixed != null) {
                            val (merged, row) = mixed
                            kept += merged.copy(text = row.text, confidence = row.confidence, tokens = emptyList()) to LineKind.TEXT
                            hanjaTexts += row.text
                        } else if (value.isNotBlank()) {
                            kept += line.copy(text = value) to LineKind.TEXT
                        }
                    }
                }
            }
        }
        // 같은 높이에 나뉘어 읽힌 한자 조각(假想 … 物産, 代表李 度 允)을 이어 한국 한자음으로 읽고, 첫 조각의 자리에 넣어요.
        // 메일 아이디로 한자 이름을 확인해요(v1.3.2).
        val emailIds = contacts.emailIds()
        val hanjaRows = HanjaFields.joinFragments(fragments.map { it.first }).mapNotNull { (members, line) ->
            HanjaFields.hangulRow(line, emailIds = emailIds)?.let { row -> Triple(members.minOf { fragments[it].second }, line, row) }
        }
        for ((at, line, row) in hanjaRows.sortedByDescending { it.first }) {
            kept.add(at, line.copy(text = row.text, confidence = row.confidence, tokens = emptyList()) to LineKind.TEXT)
            hanjaTexts += row.text
        }
        // 한자 줄의 독음이 다른 한글 줄과 같은 말이면, 한글로 읽은 줄이 더 정확해서 한자 줄은 후보에서 빼요.
        if (hanjaTexts.isNotEmpty()) {
            val hangulRows = kept.filter { (line, kind) -> kind == LineKind.TEXT && line.text !in hanjaTexts }.map { it.first.text }
            kept.removeAll { (line, kind) ->
                kind == LineKind.TEXT && line.text in hanjaTexts && hangulRows.any { HanjaFields.echoes(line.text, it) }
            }
        }
        val english = markEnglishAddress(kept)
        if (address.isEmpty()) address = english

        val c = contacts.finish()
        val layout = CardLayout.of(kept, result.imageWidth, result.imageHeight)
        val picked = NameCompanyPicker(layout, c.emails, c.sites, hanjaTexts).pick()
        val (department, title) = departmentAndTitle(layout.rows, picked)
        // 한국어 결과로 채우지 못한 칸만 한자 줄에서 채워요.
        val hanja = HanjaFields.read(hanjaLines)
        val fields = ParsedCardFields(
            name = compactHangulSpaces(picked.name?.value.orEmpty()).ifEmpty { hanja.name },
            company = normalizeCompany(picked.company?.value.orEmpty()).ifEmpty { hanja.company },
            department = department.ifEmpty { hanja.department }, jobTitle = title.ifEmpty { hanja.title }, mobile = c.mobile,
            phone = c.phone, fax = c.fax,
            email = c.email, website = c.website, address = address,
        )
        val fromHanja = buildSet {
            if (picked.name != null && picked.name.row.text in hanjaTexts) add(ReviewField.NAME)
            if (picked.company != null && picked.company.row.text in hanjaTexts) add(ReviewField.COMPANY)
        }
        return Reading(fields, picked, fromHanja)
    }

    /** 로마자로 적은 한국 주소 줄을 주소로 표시하고 그 주소를 돌려줘요. 없으면 빈 값 */
    private fun markEnglishAddress(kept: MutableList<Pair<OcrLine, LineKind>>): String {
        val textLines = kept.indices.filter { kept[it].second == LineKind.TEXT }
        val (address, range) = EnglishAddress.find(textLines.map { kept[it].first.text }) ?: return ""
        for (i in range) kept[textLines[i]] = kept[textLines[i]].first to LineKind.ADDRESS
        return address
    }

    /** 부서와 직함. 이름으로 쓴 낱말과 회사로 쓴 행은 빼고, 직함은 이름과 같은 행에 있는 것을 먼저 써요. */
    private fun departmentAndTitle(rows: List<CardRow>, picked: NameCompanyPicker.Picked): Pair<String, String> {
        val name = picked.name
        var department = ""
        var title = ""
        // v1.3.2: 한 글자씩 띄어 쓴 직함("부 장")은 붙여 쓴 한글 직함이 없을 때만 써요(두 줄로 쌓은 직함은 예전처럼 붙여 쓴 쪽).
        var spacedTitle = ""
        for (row in rows) {
            val isNameRow = name != null && row === name.row
            if (row === picked.company?.row || row.kind != LineKind.TEXT && !isNameRow || row.exploded && row.joined == 0) continue
            // 한글 이름은 낱말 단위로, 영문·한자 이름은 글자로 빼요.
            val inName = isNameRow && name.words.isNotEmpty()
            val text = if (isNameRow && !inName) row.text.replace(name.value, " ").trim() else row.text
            val split = text.split(words).filter(String::isNotBlank)
            val tokens = if (inName) wordsBesideName(name) else joinSpacedWords(split)
            val job = tokens.filter(Dict::isTitleToken)
            val others = tokens.filterNot(Dict::isTitleToken)
            val dept = others.firstOrNull { Dict.isDeptToken(it) || it.trimEnd('.').lowercase() in Dict.ENGLISH_DEPT_WORDS }
            val rest = if (dept == null) others else others.filterNot { it == dept }
            val deptWords = when {
                dept == null -> emptyList()
                isNameRow || englishName.matches(rest.joinToString(" ")) || rest.any(Dict::looksLikeKoreanName) ||
                    nameInTokens(rest) != null -> listOf(dept)
                else -> others
            }
            if (department.isEmpty() && row.kind == LineKind.TEXT) department = deptWords.joinToString(" ")
            val spacedOnly = !inName && job.isNotEmpty() && job.none { it in split }
            if (spacedOnly) {
                if (spacedTitle.isEmpty()) spacedTitle = job.joinToString(" ")
            } else if (job.isNotEmpty() && (title.isEmpty() || inName)) {
                val remainder = (others - deptWords.toSet()).joinToString(" ")
                // "Senior Engineer"처럼 직함 낱말 앞뒤의 영문까지가 직함이에요.
                val isWhole = !inName && dept == null && remainder.any(Char::isLetter) && remainder.none(Dict::isHangul) &&
                    !englishName.matches(remainder)
                title = if (isWhole) text else job.joinToString(" ")
            }
        }
        // 띄어 쓴 한글 직함은 영문 직함보다는 앞서요.
        val useSpaced = spacedTitle.isNotEmpty() && (title.isEmpty() || !Dict.containsHangul(title))
        return department to if (useSpaced) spacedTitle else title
    }

    /** 이름이 있는 행에서 이름을 뺀 낱말. 이름에 붙지 않은 낱말은 직함을 떼지 않은 그대로 써요("괴과장"에서 "과장"을 꺼내지 않아요). */
    private fun wordsBesideName(name: NameCompanyPicker.Name): List<String> {
        val nameParts = name.range.map { name.words[it].part }.toSet()
        return name.words.withIndex().filter { (index, _) -> index !in name.range }
            .map { (_, word) -> if (word.part in nameParts) word.text else word.whole to word.part }
            .distinct()
            .map { if (it is Pair<*, *>) it.first as String else it as String }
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
        // v1.3: 이름이나 회사를 확실히 읽지 못했으면, 한자로 인쇄한 줄을 한국어 인식기가 빠뜨렸을 수 있어요.
        if (HANJA_WHEN_UNSURE && analyze(result).rereadFields.isNotEmpty()) return true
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

        /** 이름이나 회사가 확실하지 않으면 다른 인식기 후보를 요청할지(v1.3). */
        const val HANJA_WHEN_UNSURE = true

        /** 한자 줄을 한글로 읽어 이름·회사 후보로 비교할지(v1.3). false면 1.2처럼 빈칸만 채워요. */
        const val HANJA_ROWS = true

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

/**
 * 한 글자씩 띄어 쓴 직함·부서("부 장", "기 술 연 구 소")를 이어요(v1.3.2). 한 글자 낱말이 이어진 구간을 통째로 이은 말이
 * 직함이나 부서일 때만이에요(구간의 일부만 잇지 않아요).
 */
private fun joinSpacedWords(tokens: List<String>): List<String> {
    val out = mutableListOf<String>()
    var i = 0
    while (i < tokens.size) {
        var j = i
        while (j < tokens.size && tokens[j].length == 1 && Dict.isHangul(tokens[j][0])) j++
        if (j == i) {
            out += tokens[i++]
            continue
        }
        val joined = tokens.subList(i, j).joinToString("")
        if (j - i >= 2 && (Dict.isTitleToken(joined) || Dict.isDeptToken(joined))) out += joined else out += tokens.subList(i, j)
        i = j
    }
    return out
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
