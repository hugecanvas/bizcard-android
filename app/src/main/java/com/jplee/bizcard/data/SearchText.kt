package com.jplee.bizcard.data

import com.jplee.bizcard.domain.PhoneNumbers
import java.text.Normalizer

/**
 * 검색에 쓰는 순수 텍스트 로직 (Android 의존성 없음, JVM 단위 테스트 대상).
 *
 * - 한글 초성 추출: "김가상" → "ㄱㄱㅅ"
 * - SQL LIKE 이스케이프: `%`, `_`, `\` 를 문자 그대로 찾도록 바꿔요. (ESCAPE 문자는 [LIKE_ESCAPE])
 * - 검색 쿼리 분류: 일반 텍스트 / 숫자(전화번호) / 초성
 */
object SearchText {

    /** DAO 쿼리의 `ESCAPE '\'` 와 같은 문자여야 해요. */
    const val LIKE_ESCAPE: Char = '\\'

    /** 쿼리에 숫자가 이 개수 이상 있으면 전화번호(숫자만) 검색도 함께 해요. */
    const val MIN_SEARCH_DIGITS: Int = 2

    private const val SYLLABLE_FIRST = 0xAC00 // '가'
    private const val SYLLABLE_LAST = 0xD7A3 // '힣'
    private const val SYLLABLES_PER_CHOSEONG = 21 * 28 // 중성 21 × 종성 28

    private const val CONJOINING_CHOSEONG_FIRST = 0x1100 // 조합형 초성 ᄀ
    private const val CONJOINING_CHOSEONG_LAST = 0x1112 // 조합형 초성 ᄒ

    /** 초성 19자 (호환용 자모, 유니코드 초성 순서) */
    private val CHOSEONG = charArrayOf(
        'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ', 'ㅅ',
        'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ',
    )

    /** 호환용 한글 자음(ㄱ U+3131 ~ ㅎ U+314E)인지 */
    fun isHangulConsonant(c: Char): Boolean = c in 'ㄱ'..'ㅎ'

    /** 한글 음절이면 초성, 자음 자모면 그대로(호환용으로), 그 밖의 글자는 null */
    fun choseongOf(c: Char): Char? {
        val code = c.code
        return when {
            code in SYLLABLE_FIRST..SYLLABLE_LAST -> CHOSEONG[(code - SYLLABLE_FIRST) / SYLLABLES_PER_CHOSEONG]
            code in CONJOINING_CHOSEONG_FIRST..CONJOINING_CHOSEONG_LAST -> CHOSEONG[code - CONJOINING_CHOSEONG_FIRST]
            isHangulConsonant(c) -> c
            else -> null
        }
    }

    /**
     * 한글 초성 문자열. 한글 음절과 자음만 남기고 나머지(영문, 숫자, 공백, 기호)는 버려요.
     * "김가상" → "ㄱㄱㅅ", "(주)샘플 테크" → "ㅈㅅㅍㅌㅋ"
     */
    fun initials(text: String): String {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
        val sb = StringBuilder(normalized.length)
        for (c in normalized) {
            choseongOf(c)?.let(sb::append)
        }
        return sb.toString()
    }

    /** `searchInitials` 컬럼 값: 이름과 회사의 초성을 공백으로 구분해 이어 붙여요 (필드를 넘나드는 일치 방지). */
    fun searchInitials(name: String, company: String): String =
        listOf(name, company).map(::initials).filter { it.isNotEmpty() }.joinToString(" ")

    /** `searchDigits` 컬럼 값: 휴대폰/유선/팩스 번호의 숫자만 공백으로 구분해 이어 붙여요. */
    fun searchDigits(vararg phones: String): String =
        phones.map(PhoneNumbers::digitsOnly).filter { it.isNotEmpty() }.joinToString(" ")

    /** LIKE 패턴 안에서 `\`, `%`, `_` 가 문자 그대로 비교되도록 이스케이프해요. */
    fun escapeLike(text: String): String {
        val sb = StringBuilder(text.length + 4)
        for (c in text) {
            if (c == LIKE_ESCAPE || c == '%' || c == '_') sb.append(LIKE_ESCAPE)
            sb.append(c)
        }
        return sb.toString()
    }

    /** 부분 일치 LIKE 패턴 (`%이스케이프된값%`) */
    fun containsPattern(text: String): String = "%" + escapeLike(text) + "%"

    /**
     * 검색어를 분류해요. 비어 있거나 공백뿐이면 null(전체 목록).
     * - 항상: 일반 텍스트 부분 일치
     * - 숫자가 [MIN_SEARCH_DIGITS]자리 이상: 숫자만 뽑아 전화번호 부분 일치도 함께(OR)
     * - 공백을 뺀 나머지가 모두 한글 자음: 초성 부분 일치도 함께(OR)
     */
    fun classify(query: String): SearchQuery? {
        val text = Normalizer.normalize(query, Normalizer.Form.NFC).trim()
        if (text.isEmpty()) return null

        val digits = PhoneNumbers.digitsOnly(text).takeIf { it.length >= MIN_SEARCH_DIGITS }

        val compact = text.filterNot { it.isWhitespace() }
            .map { c -> if (c.code in CONJOINING_CHOSEONG_FIRST..CONJOINING_CHOSEONG_LAST) choseongOf(c)!! else c }
            .joinToString("")
        val initials = compact.takeIf { s -> s.isNotEmpty() && s.all(::isHangulConsonant) }

        return SearchQuery(text = text, digits = digits, initials = initials)
    }
}

/**
 * 분류된 검색어.
 * @property text 앞뒤 공백을 뗀 원래 검색어 (일반 텍스트 부분 일치)
 * @property digits 전화번호 검색용 숫자열, 해당 없으면 null
 * @property initials 초성 검색어(공백 제거), 해당 없으면 null
 */
data class SearchQuery(
    val text: String,
    val digits: String?,
    val initials: String?,
) {
    val isDigitSearch: Boolean get() = digits != null
    val isInitialSearch: Boolean get() = initials != null

    val textPattern: String get() = SearchText.containsPattern(text)
    val digitsPattern: String? get() = digits?.let(SearchText::containsPattern)
    val initialsPattern: String? get() = initials?.let(SearchText::containsPattern)
}
