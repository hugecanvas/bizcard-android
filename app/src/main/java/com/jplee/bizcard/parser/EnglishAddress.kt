package com.jplee.bizcard.parser

/*
 * 정규식 작성 규칙은 KoreanCardParser.kt 머리말과 같아요(ICU·OpenJDK 공통 문법만, RegexPortabilityTest가 검사).
 */

/**
 * 로마자로 적은 한국 주소를 찾아요(v1.2). 예: "12, Teheran-ro 5-gil, Gangnam-gu, Seoul, Korea"
 * 주소가 한국이면 영문 이름을 한글로 바꾸는 근거로도 써요. 외국 주소는 건드리지 않아요.
 */
internal object EnglishAddress {

    /** 시·도 이름(새 표기와 옛 표기) */
    private const val PROVINCES = "seoul|busan|pusan|daegu|taegu|incheon|inchon|gwangju|kwangju|daejeon|taejon|ulsan|sejong|" +
        "(?:gyeonggi|kyunggi|kyonggi|gangwon|kangwon|jeju|cheju|chungcheong(?:buk|nam)|chung(?:buk|nam)|" +
        "(?:jeolla|cholla)(?:buk|nam)|(?:jeon|chon)(?:buk|nam)|(?:gyeongsang|kyungsang|kyongsang)(?:buk|nam)|" +
        "(?:gyeong|kyung|kyong)(?:buk|nam))(?:\\s?-?\\s?do)?"

    private val province = Regex("(?i)(?<![a-z])(?:$PROVINCES)(?![a-z])")

    /** 행정 단위와 도로명 끝말("Gangnam-gu", "Teheran-ro") */
    private val unit = Regex("""(?i)[a-z]{2,}[0-9]*\s?-\s?(?:si|gu|gun|dong|eup|myeon|myun|ri|ro|gil|daero|ga)(?![a-z])""")

    private val korea = Regex("""(?i)(?<![a-z])(?:korea|r\.?\s?o\.?\s?k)(?![a-z])""")

    /** 다른 나라 주소가 함께 적힌 줄(해외 지사 등) */
    private val abroad = Regex(
        """(?i)(?<![a-z])(?:u\.?s\.?a|japan|china|taiwan|hong\s?kong|singapore|vietnam|thailand|indonesia|malaysia|india|germany|""" +
            """italy|france|spain|netherlands|sweden|switzerland|austria|poland|turkey|uk|united\s(?:kingdom|states)|canada|""" +
            """australia|mexico|brazil)(?![a-z])""",
    )

    /** 주소가 이어지는 줄: 숫자나 쉼표가 있거나 건물 이름·나라 이름이 있어요. */
    private val continuation = Regex("""(?i)[0-9,#]|(?<![a-z])(?:bldg|building|tower|floor|f|room|rm|ho|complex|korea|republic)(?![a-z])""")

    private val label = Regex("""(?i)^(?:(?:head\s?)?office|factory|address|add|h\.?q|a)\s*[.:]\s*""")

    private const val MAX_LINES = 3

    /** 한국 주소가 들어 있는 줄인지: 행정 단위가 두 개 이상이거나, 한 개와 시·도 이름(또는 Korea)이 함께 있어요. */
    fun isKorean(text: String): Boolean {
        if (text.any { it in '가'..'힣' } || abroad.containsMatchIn(text)) return false
        val units = unit.findAll(text).take(2).count()
        val place = province.containsMatchIn(text) || korea.containsMatchIn(text)
        return units >= 2 || units == 1 && (place || text.any { it in '0'..'9' }) ||
            province.containsMatchIn(text) && korea.containsMatchIn(text)
    }

    /**
     * 읽는 순서의 줄에서 첫 한국 주소를 찾아 이어진 줄과 합쳐요.
     * @return 주소와 줄 번호 범위. 없으면 null
     */
    fun find(lines: List<String>): Pair<String, IntRange>? {
        val first = lines.indexOfFirst(::isKorean)
        if (first < 0) return null
        var start = first
        var end = first
        // "101-dong 1203-ho," 처럼 앞 줄이 쉼표로 끝나거나 번지로 시작하면 같은 주소예요.
        if (first > 0 && isFirstHalf(lines[first - 1])) start--
        while (end + 1 < lines.size && end - start + 1 < MAX_LINES && isSecondHalf(lines[end], lines[end + 1])) end++
        val address = (start..end).joinToString(" ") { lines[it].trim() }.replaceFirst(label, "").trim().trimEnd(',')
        return address to start..end
    }

    private fun isFirstHalf(text: String): Boolean = isLatin(text) && text.trimEnd().endsWith(',') && text.any { it in '0'..'9' }

    private fun isSecondHalf(previous: String, text: String): Boolean = isLatin(text) && !abroad.containsMatchIn(text) &&
        (isKorean(text) || province.containsMatchIn(text) || korea.containsMatchIn(text) ||
            previous.trimEnd().endsWith(',') && continuation.containsMatchIn(text))

    private fun isLatin(text: String): Boolean = text.none { it in '가'..'힣' } && '@' !in text && text.any(Char::isLetterOrDigit)
}
