package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.CompanyNames
import com.jplee.bizcard.domain.model.OcrRect
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.parser.ParserDictionaries as Dict
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * 정규식 작성 규칙은 KoreanCardParser.kt 머리말과 같아요(ICU·OpenJDK 공통 문법만, RegexPortabilityTest가 검사).
 */

/** (주)를 OCR이 "|주|", "[주]", "I주I", "주)"처럼 읽은 꼴. 정상인 "(주)"와 "| 주식회사", "1주 1회"는 아니에요. */
private val brokenMarker = Regex("""[|\[ㅣ]\s*주\s*[|\]ㅣ)]|[Il1]주[Il1)]|[|\[ㅣ]\s*주$|(?<![(（가-힣 ])주\s*\)""")

/** 법인 표시 가운데 다른 말(로고, 인증 마크, 슬로건)에도 흔한 영어 낱말 */
private val weakMarker = Regex("""(?i)(?<![a-z])(?:group|company|holdings)(?![a-z])""")

/**
 * 거래처를 적은 줄("가상전자(주) 대리점", "가상(주) 전자저울 부산점"). 지역 이름 + 점은 법인 표시 뒤에 올 때만 봐요(v1.3.1).
 * 회사 이름 자체가 "…총판", "… 부산점"인 명함도 있어서 그 말만으로는 거래처로 보지 않아요.
 */
private val partnerLine =
    Regex("""대리점|협력업체|협력사|특약점|지정점|취급점|고객센터|상담센터|(?:[(（]주[)）]|㈜|주식회사).*(?:$PROVINCES)점(?![가-힣])""")

/** 취급 품목, 인증, 안내 줄 */
private val serviceLine = Regex(
    """전문|제작|시공|판매|취급|수리|설계|일체|인증|상장|면허|허가|등록번호|영업종목|품목|배달|환영|영업시간|대표번호|대표전화|""" +
        """주문|구축|유지보수|보유|참여기업|정식|업체|제조원|사업분야|사업영역""",
)
private val bankLine = Regex("""은행|농협|계좌|예금주|신협|수협|우체국|비번|웹하드""")
private val sentenceLine = Regex("""(?:습니다|합니다|하세요|입니다|드립니다|세요|겠습니다|에서|으로|함께)[.!]*$|[!"“”]""")

/** 회사 이름이 아닌 로고·인증·표지 줄 */
private val logoLine = Regex(
    """(?i)^(?:korea|group|group[^a-z]*korea|kospi|kosdaq|iso[0-9: ]*|kab|iaf|ks[a-z]?|inno-?biz|main-?biz|venture.*|since.*|qa|net|""" +
        """international|the best partner|home ?page|e-?mail|mobile|tel|fax|hp|h\.p)$""",
)

private const val PROVINCES = "서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충북|충남|경북|경남|전북|전남|제주|경상|전라|충청"

/**
 * 주소로 쓰지 않았지만 주소 모양인 줄(공장·지사 주소, 나뉜 주소의 일부).
 * "대구공구"처럼 지역 이름으로 시작하는 회사와 헷갈리지 않게, 지역과 시군구 사이에 행정 단위나 띄어쓰기가 있어야 해요.
 */
private val addressLike = Regex(
    """(?:$PROVINCES)(?:특별시|광역시|특별자치시|특별자치도|북도|남도|도|시)\s*\S{1,4}[시군구]|""" +
        """(?:$PROVINCES)\s+\S{1,4}[시군구](?=[\s,]|$)|""" +
        """[로길]\s*[0-9]+|[0-9]+번[길지]|[가-힣]{1,4}[읍면동리]\s+[0-9]""",
)

/** 무늬나 로고에서 나온 영문·숫자 뒤에 회사 이름이 붙은 줄("S 가상전기") */
private val leadingLogo = Regex("""([A-Za-z0-9]{1,8})\s*([가-힣(（].+)""")

/** 이름 앞에 오는 법인 표시 */
private val frontMarker = Regex("""[(（]\s*주\s*[)）]|㈜|㈱|주식회사|유한회사""")

private val capitalLogo = Regex("""[A-Z][A-Z0-9 &-]{2,}""")

private val looseDomain = Regex("""(?i)@([a-z0-9-]{2,})|www[.,]([a-z0-9-]{2,})""")

/**
 * 이름과 회사를 함께 골라요(v1.2).
 *
 * 1.1까지는 글자 크기(픽셀)로 따로 골라서 이름과 회사가 바뀌거나, 거래처·인증 마크·슬로건을 회사로 고르는 일이 있었어요.
 * 여기서는 후보마다 여러 근거로 점수를 매기고, 같은 줄을 이름과 회사로 동시에 쓰지 않는 짝 가운데 합이 가장 큰 것을 골라요.
 * - 이름: 성씨, 이름에 쓰는 글자, 직함과의 거리, 자간, 본문과 비교한 글자 크기, 메일 아이디
 * - 회사: 법인 표시, 업종 끝말, 본문과 비교한 글자 크기, 위치, 웹·메일 도메인, 거래처·품목·계좌·슬로건 줄 감점
 *
 * 한글 이름이 없을 때만 영문 이름을, 그것도 없을 때만 한자 이름을 봐요.
 */
internal class NameCompanyPicker(
    private val layout: CardLayout,
    emails: List<String> = emptyList(),
    sites: List<String> = emptyList(),
    /** 한자로 인쇄한 줄을 한국 한자음으로 읽은 행의 글(v1.3). 한국어로 확실하게 읽은 이름·회사는 이 행으로 바꾸지 않아요. */
    private val hanjaTexts: Set<String> = emptySet(),
) {
    /**
     * @param words 이름이 들어 있는 행의 낱말. 한자·영문 이름이면 비어 있어요.
     * @param range [words]에서 이름으로 쓴 낱말
     */
    class Name(
        val value: String,
        val score: Double,
        val row: CardRow,
        val box: OcrRect,
        val words: List<NameWords.Word> = emptyList(),
        val range: IntRange = IntRange.EMPTY,
        val hasTitle: Boolean = false,
    )

    class Company(val value: String, val score: Double, val row: CardRow)

    /**
     * @param names 점수가 높은 순서의 이름 후보(값이 같은 것은 하나만)
     * @param companies 점수가 높은 순서의 회사 후보
     * @param english 영문 이름으로 보이는 글
     * @param sure 한자 행을 빼고 골라도 확실한 칸(v1.3). 한자 행은 붓글씨를 잘못 읽은 것일 때가 많아서 경쟁 후보로 보지 않아요.
     */
    class Picked(
        val name: Name?,
        val company: Company?,
        val names: List<Name>,
        val companies: List<Company>,
        val english: List<EnglishNames.Found>,
        val sure: Set<ReviewField> = emptySet(),
    )

    private val rows = layout.rows
    private val emailIds = emails.map { it.substringBefore('@') }
    private val domains = (emails.map { it.substringAfter('@', "") } + sites.map(::hostOf) + looseDomains())
        .filterNot(CompanyNames::isFreeMailHost)
        .map { host -> host.lowercase().removePrefix("www.").substringBefore('.') }
        .map { name -> name.filter { it in 'a'..'z' } }
        .filter { it.length >= 2 }
        .distinct()
    private val titleRows = rows.filter(::hasTitleWord)

    fun pick(): Picked {
        val hangul = hangulNames()
        val english = EnglishNames.find(rows)
        val names = if (hangul.any { it.score >= MIN_NAME_SCORE }) hangul else hangul + englishNames(english)
        val companies = companies()
        val (name, company, sure) = choose(names, companies, english)
        return Picked(name ?: hanjaName(), company, names.sortedByDescending { it.score }, companies, english, sure)
    }

    /**
     * 이름과 회사. 한자 행이 있으면(v1.3) 먼저 한국어 행만으로 고르고, 확실하게 읽은 칸은 그대로 둬요([NameReview]의 기준).
     * 비었거나 확실하지 않은 칸만 한자 행까지 넣어 다시 골라요. 같은 행을 이름과 회사로 함께 쓰지 않아요.
     */
    private fun choose(names: List<Name>, companies: List<Company>, english: List<EnglishNames.Found>): Triple<Name?, Company?, Set<ReviewField>> {
        val all = bestPair(names, companies)
        if (hanjaTexts.isEmpty()) return Triple(all.first, all.second, emptySet())
        val koreanNames = names.filter { it.row.text !in hanjaTexts }.sortedByDescending { it.score }
        val koreanCompanies = companies.filter { it.row.text !in hanjaTexts }
        val (name, company) = bestPair(koreanNames, koreanCompanies)
        val korean = Picked(name, company, koreanNames, koreanCompanies, english)
        val sureName = name?.takeIf { !NameReview.isUnsureName(it, koreanNames) }
        val sureCompany = company?.takeIf { !NameReview.isUnsureCompany(it, korean) }
        val sure = setOfNotNull(sureName?.let { ReviewField.NAME }, sureCompany?.let { ReviewField.COMPANY })
        val (pickedName, pickedCompany) = when {
            sureName != null && sureCompany != null -> sureName to sureCompany
            sureName != null -> sureName to (
                all.second?.takeIf { it.row !== sureName.row }
                    ?: companies.firstOrNull { it.row !== sureName.row && it.score > MIN_COMPANY_SCORE }
                )
            sureCompany != null -> (
                all.first?.takeIf { it.row !== sureCompany.row }
                    ?: names.sortedByDescending { it.score }.firstOrNull { it.row !== sureCompany.row && it.score >= MIN_NAME_SCORE }
                ) to sureCompany
            else -> all
        }
        return Triple(pickedName, pickedCompany, sure)
    }

    /** 같은 줄을 동시에 쓰지 않는 짝 가운데 점수의 합이 가장 큰 것. 점수가 낮은 후보를 고르느니 비워 둬요. */
    private fun bestPair(names: List<Name>, companies: List<Company>): Pair<Name?, Company?> {
        var best: Pair<Name?, Company?> = null to null
        var bestScore = 0.0
        for (name in names.sortedByDescending { it.score }.take(MAX_PAIRED).filter { it.score >= MIN_NAME_SCORE } + null) {
            for (company in companies.take(MAX_PAIRED).filter { it.score > MIN_COMPANY_SCORE } + null) {
                if (name != null && company != null && name.row === company.row) continue
                var score = (name?.score ?: 0.0) + (company?.score ?: 0.0)
                // 회사 이름은 보통 사람 이름보다 크거나 위에 있어요.
                if (name != null && company != null && name.box.height > 1.15 * company.row.height &&
                    name.box.centerY < company.row.box.centerY && !hasMarker(company.row.text)
                ) {
                    score -= 0.8
                }
                if (score > bestScore) {
                    bestScore = score
                    best = name to company
                }
            }
        }
        return best
    }

    // ── 이름 ──────────────────────────────────────────────

    private fun hangulNames(): List<Name> {
        val best = LinkedHashMap<String, Name>()
        for (row in rows) {
            if (row.joined == 0 && (row.exploded || row.kind == LineKind.ADDRESS || addressLike.containsMatchIn(row.text))) continue
            for (words in NameWords.variations(row)) {
                for (name in hangulNames(row, words)) {
                    if (name.score > (best[name.value]?.score ?: Double.NEGATIVE_INFINITY)) best[name.value] = name
                }
            }
        }
        return best.values.sortedByDescending { it.score }
    }

    private fun hangulNames(row: CardRow, words: List<NameWords.Word>): List<Name> {
        val found = mutableListOf<Name>()
        val titles = words.count { it.isTitle }
        for (start in words.indices) {
            var value = ""
            var box: OcrRect? = null
            for (end in start until words.size) {
                val word = words[end]
                if (!Dict.isAllHangul(word.text) || word.isTitle) break
                if (box != null && word.box.left - box.right > MAX_LETTER_GAP * box.height) break
                value += word.text
                box = box?.union(word.box) ?: word.box
                if (value.length > MAX_NAME_LENGTH) break
                if (!isNameShaped(value)) continue
                val parts = words.subList(start, end + 1)
                val score = nameShapeScore(value) + nameRowScore(row, words, parts, titles) +
                    namePlaceScore(row, parts, box, titles > 0) + emailScore(value)
                found += Name(value, score, row, box, words, start..end, hasTitle = titles > 0)
            }
        }
        return found
    }

    /** 이름이 될 수 있는 글자인지: 성씨로 시작하는 2~4글자이고, 부서나 자주 쓰는 낱말이 아니에요. */
    private fun isNameShaped(value: String): Boolean {
        if (value.length !in 2..MAX_NAME_LENGTH || value in Dict.NAME_STOPWORDS || value in Dict.COMMON_NOUNS) return false
        val surname = RomanNames.surnameOf(value)
        if (surname.isEmpty() || value.length == surname.length) return false
        if (Dict.isDeptToken(value)) return false
        if (Dict.DEPT_WORD_PREFIXES.none(value::startsWith)) return true
        // "정보영", "홍보라"는 부서 낱말로 시작하지만 사람 이름이에요("정보팀", "홍보"는 아니에요).
        return value.length == 3 && RomanNames.surnameWeight(surname) >= COMMON_SURNAME && RomanNames.isLastSyllable(value[2])
    }

    private fun nameShapeScore(value: String): Double {
        val surname = RomanNames.surnameOf(value)
        val given = value.substring(surname.length)
        val weight = RomanNames.surnameWeight(surname)
        val family = when {
            surname.length > 1 -> 1.5
            weight >= 1000 -> 2.5
            weight >= 400 -> 2.0
            weight >= COMMON_SURNAME -> 1.2
            else -> 0.2
        }
        return family + when (given.length) {
            2 -> 2.0 + (if (RomanNames.isFirstSyllable(given[0])) 0.6 else -1.2) +
                (if (RomanNames.isLastSyllable(given[1])) 0.6 else -1.2)
            // 두 글자 성씨는 외자 이름이 흔해요(남궁민, 황보윤).
            1 -> (if (surname.length > 1) 1.5 else -0.5) +
                if (RomanNames.isFirstSyllable(given[0]) || RomanNames.isLastSyllable(given[0])) 0.0 else -1.5
            else -> -3.5
        }
    }

    private fun nameRowScore(row: CardRow, words: List<NameWords.Word>, parts: List<NameWords.Word>, titles: Int): Double {
        var score = 0.0
        val isSpaced = parts.size >= 2 && parts.any { it.text.length == 1 }
        if (isSpaced) score += 2.0 else if (parts.size == 1 && words.size > 1 && titles == 0) score -= 1.0
        score -= min(2.0, 0.7 * max(0, words.size - parts.size - titles))
        val value = parts.joinToString("") { it.text }
        if (Dict.BUSINESS_SUFFIXES.any(value::endsWith)) score -= 4.0
        if (serviceLine.containsMatchIn(row.text) || hasMarker(row.text) || bankLine.containsMatchIn(row.text)) score -= 4.0
        if (row.kind == LineKind.CONTACT) score -= 0.5
        return score
    }

    /** 직함과의 거리와 글자 크기 */
    private fun namePlaceScore(row: CardRow, parts: List<NameWords.Word>, box: OcrRect, hasTitle: Boolean): Double {
        var score = 0.0
        if (hasTitle) {
            score += 3.0
        } else if (isNearTitle(row, box)) {
            score += 2.0
        }
        if (layout.hasSizes) {
            val height = parts.map { it.box.height }.filter { it > 0 }.minOrNull() ?: box.height
            val ratio = layout.ratio(height)
            if (ratio in 1.0..2.8) score += 1.0 else if (ratio > 3.2) score -= 1.0
        }
        return score
    }

    private fun isNearTitle(row: CardRow, box: OcrRect): Boolean {
        val size = max(box.height.toDouble(), layout.textHeight)
        return titleRows.any { title ->
            title !== row && abs(title.box.centerY - box.centerY) < 2.6 * size &&
                title.box.left < box.right + 2 * size && title.box.right > box.left - 4 * layout.textHeight
        }
    }

    /** 메일 아이디에 성씨나 이름이 들어 있으면 가산해요(hong.gildong, gdhong). */
    private fun emailScore(value: String): Double {
        val surname = RomanNames.surnameOf(value)
        val forms = RomanNames.surnameForms(surname).filter { it.length >= 2 }
        val hasSurname = emailIds.any { id ->
            val letters = id.dropLastWhile { it in '0'..'9' }
            forms.any { letters.startsWith(it) || letters.endsWith(it) }
        }
        return if (hasSurname) 1.0 else 0.0
    }

    /** 영문 이름. 한국 이름으로 읽히거나 직함·메일 아이디 같은 근거가 있을수록 높아요. */
    private fun englishNames(found: List<EnglishNames.Found>): List<Name> = found.map { name ->
        val words = name.text.lowercase().split(' ', '-', '.', ',').filter { it.length >= 3 }
        val latin = name.text.lowercase().filter { it in 'a'..'z' }
        var score = if (name.usual) 3.0 else 1.5
        if (RomanNames.toHangul(name.text).isNotEmpty()) score += 1.5
        if (name.hasTitle) score += 2.0 else if (isNearTitle(name.row, name.row.box)) score += 1.5
        if (emailIds.any { id -> words.any { it in id } }) score += 2.0
        if (domains.any { it.length >= 3 && (it in latin || latin in it) }) score -= 3.0
        if (hasMarker(name.row.text)) score -= 4.0
        if (layout.hasSizes) {
            val ratio = layout.ratio(name.row.height)
            if (ratio in 0.9..2.8) score += 0.5 else if (ratio > 3.2) score -= 1.0
        }
        Name(name.text, score, name.row, name.row.box, hasTitle = name.hasTitle)
    }

    /** 한자 이름(金佳藍)은 한글·영문 이름이 없을 때만 써요. */
    private fun hanjaName(): Name? = rows.filter { it.kind == LineKind.TEXT && isHanjaName(it.compact) }
        .maxByOrNull { it.height }?.let { Name(it.compact, 0.0, it, it.box) }

    private fun isHanjaName(compact: String): Boolean =
        compact.length in 2..4 && compact.all(HanjaHangul::isHanja) && Dict.looksLikeKoreanName(HanjaHangul.toHangul(compact))

    // ── 회사 ──────────────────────────────────────────────

    private fun companies(): List<Company> = rows.mapNotNull(::company).sortedByDescending { it.score }

    private fun company(row: CardRow): Company? {
        val text = row.text.trim()
        val compact = row.compact
        if (row.kind != LineKind.TEXT || row.exploded || compact.count(Char::isLetterOrDigit) < 2) return null
        if (compact.none(Char::isLetter) || isHanjaName(compact)) return null
        val marker = hasMarker(text)
        if (!marker && addressLike.containsMatchIn(text)) return null
        val name = Dict.COMPANY_MARKER.replace(compact, "")
        val bare = name.filter(Dict::isHangul)
        val hasSuffix = Dict.BUSINESS_SUFFIXES.any { bare.endsWith(it) && bare.length > it.length }
        // 글자 크기를 모르면 회사라는 근거가 있는 줄만 봐요.
        if (!layout.hasSizes && !marker && !hasSuffix && !weakMarker.containsMatchIn(text) && !capitalLogo.matches(text)) return null

        var score = ((layout.ratio(row.height) - 1) * 1.6).coerceIn(-1.0, 3.2)
        if (marker) score += 4.0 else if (weakMarker.containsMatchIn(text)) score += 1.5
        if (hasSuffix) score += 2.5
        if (row.box.centerY / layout.pageHeight < 0.45) score += 0.8
        score += if (bare.length >= 2) 1.0 else -0.3
        score += domainScore(compact, bare)
        if (partnerLine.containsMatchIn(text)) score -= 5.0
        if (bankLine.containsMatchIn(text)) score -= 6.0
        if (compact.count { it in '0'..'9' } >= 4) score -= 5.0
        if (!marker) {
            // 한 줄에 사람 이름만 있으면 회사가 아니에요. 자간이 넓은 로고("가 상 누 리")를 이어 붙인 줄은 이름처럼 보여도 남겨요.
            if (row.joined == 0 && isNameShaped(compact) && nameShapeScore(compact) >= LIKELY_NAME) score -= 3.0
            if (serviceLine.containsMatchIn(text) && !hasSuffix) score -= 3.5
            // 직함이나 자격이 다른 말에 붙은 줄("시공기술사")도 깎되, 업종 끝말로 끝나는 회사("포장이사")는 낱말 전체가 직함일 때만 깎아요.
            if (if (hasSuffix) hasTitleWord(row) else NameWords.of(row).any { it.isTitle }) score -= 3.0
            if (Dict.isDeptToken(bare)) score -= 2.5
        }
        // 낱말이 여럿인 줄은 회사 이름보다 하는 일을 적은 문구일 때가 많아요(한 글자씩 띄운 이름은 세지 않아요).
        if (!marker && text.split(' ').count { it.length >= 2 } >= 3) score -= 1.5
        if (text.count { it in "·,/" } >= 2) score -= 3.0
        if (sentenceLine.containsMatchIn(text)) score -= 4.0
        if (logoLine.containsMatchIn(text.replace('|', ' ').trim())) score -= 5.0
        if ((row.confidence ?: 1f) < LOW_CONFIDENCE) score -= 1.5
        if (compact.length > LONG_TEXT) score -= 2.0
        return Company(tidyCompany(row), score, row)
    }

    /** 웹·메일 도메인과 같은 영문이거나, 한글 이름을 로마자로 적은 것이 도메인에 있으면 가산해요(한빛 ↔ hanbit). */
    private fun domainScore(compact: String, bare: String): Double {
        val latin = compact.lowercase().filter { it in 'a'..'z' }
        return when {
            latin.length >= 3 && domains.any { it.length >= 3 && (latin in it || it in latin) } -> 2.5
            bare.length >= 2 && domains.any { RomanNames.containsRomanOf(it, bare.take(2)) } -> 2.0
            else -> 0.0
        }
    }

    /** 앞에 붙은 로고 글자를 떼고, 깨진 (주)를 바로잡아요. */
    private fun tidyCompany(row: CardRow): String {
        val value = row.text.trim().dropWhile { !it.isLetterOrDigit() && it !in "(（[|ㅣ㈜㈱" }
        val marked = value.replace(brokenMarker, "(주)")
        val marker = frontMarker.find(marked)
        if (marker != null) {
            // 로고 뒤에 법인 표시로 시작하는 이름이 오면("AB (주)가상전기", "ㅁ (주)가상전기") 앞은 회사 이름이 아니에요.
            val logo = marked.substring(0, marker.range.first).trim()
            val name = marked.substring(marker.range.last + 1)
            if (logo.isNotEmpty() && name.count(Dict::isHangul) >= 2 && (logo.length == 1 || logo.none(Dict::isHangul))) {
                return marked.substring(marker.range.first)
            }
        }
        val match = leadingLogo.matchEntire(value) ?: return marked.trim()
        val (logo, name) = match.destructured
        val isLogo = name.count(Dict::isHangul) >= 2 && logo.uppercase() !in KNOWN_INITIALS && isDetachedLogo(row, logo)
        return if (isLogo) name.replace(brokenMarker, "(주)").trim() else marked.trim()
    }

    /** 로고 글자인지: 한 글자이거나, 뒤 글자와 눈에 띄게 떨어져 있어요. 글자 자리를 모르면 떼지 않아요. */
    private fun isDetachedLogo(row: CardRow, logo: String): Boolean {
        val glyphs = row.tokens.flatMap { it.glyphs }
        val end = row.compact.indexOf(logo) + logo.length
        if (glyphs.size != row.compact.length || end !in 1 until glyphs.size) return false
        if (logo.length == 1) return true
        val gap = (glyphs[end].left - glyphs[end - 1].right).toDouble() / max(1, row.tokens.first().box.height)
        return gap > if (logo.length <= 3) 0.28 else 0.5
    }

    /** 직함만으로 된 낱말이 있는지. "포장이사"처럼 직함과 같은 글자로 끝나는 말은 직함이 아니에요. */
    private fun hasTitleWord(row: CardRow): Boolean = NameWords.plain(row).any { it.isTitle }

    private fun hasMarker(text: String): Boolean = brokenMarker.containsMatchIn(text) ||
        Dict.COMPANY_MARKER.findAll(text).any { !weakMarker.matches(it.value) }

    private fun hostOf(url: String): String = url.substringAfter("://").substringBefore('/')

    /** 일부만 읽혀 메일·웹 주소로 쓰지 못한 줄의 도메인("@example.", "www.example") */
    private fun looseDomains(): List<String> =
        rows.flatMap { row -> looseDomain.findAll(row.compact).map { it.groupValues[1] + it.groupValues[2] } }

    private companion object {
        const val MIN_NAME_SCORE = 3.0
        const val MIN_COMPANY_SCORE = -1.0
        const val MAX_PAIRED = 12
        const val MAX_NAME_LENGTH = 4

        /** 이름 글자 사이의 가장 넓은 간격(글자 높이의 배수) */
        const val MAX_LETTER_GAP = 10

        /** 흔한 성씨의 어림 인구(천 명) */
        const val COMMON_SURNAME = 100

        /** 성씨와 이름 글자가 모두 흔한 이름의 글자 점수([nameShapeScore]) */
        const val LIKELY_NAME = 4.0
        const val LOW_CONFIDENCE = 0.42f
        const val LONG_TEXT = 22

        /** 회사 이름 앞에 실제로 쓰는 머리글자(로고로 보고 떼지 않아요) */
        val KNOWN_INITIALS = setOf(
            "LG", "SK", "KT", "GS", "CJ", "LS", "LX", "HD", "DB", "DL", "KB", "NH", "HL", "HS", "KG", "BC", "IBK", "BNK", "DGB", "JB",
            "KCC", "OCI", "STX", "SPC", "BGF", "KTX", "SBS", "KBS", "MBC", "YTN", "JW", "JYP", "AK", "BMW", "IBM", "3M",
        )
    }
}
