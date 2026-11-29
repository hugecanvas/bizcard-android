package com.jplee.bizcard.parser

import com.jplee.bizcard.parser.ParserDictionaries as Dict

/**
 * 주소 후보가 주소다운지 봐요. OCR이 한자를 엉뚱한 한글·영문으로 읽어 만든 글자(예: "주소: 귀 R가즘튜 235")를
 * 주소로 저장하지 않으려고 써요. 정상 주소를 잃지 않는 쪽을 우선해서, 아래 경우만 걸러요.
 * - 한 토큰 안에 한글 음절과 영문·기호가 어색하게 섞였어요(R가즘튜, H좌E, #케라, OOF을, t관금).
 *   단 건물·동 표기처럼 흔한 꼴(SK빌딩, IT캐슬, B1층, A동, 가상빌딩B동, KT&G타워)은 받아요.
 * - 한 음절 + 숫자 + 로/길 꼴의 도로명(습4로7)은 실제 도로명에 없어서 걸러요.
 * - 한글 주소인데 시도·시군구 단어가 하나도 없고, "OO로 12"처럼 도로명+번호도 없어요.
 * - 한글이 없는 주소는 영문 주소 단어(-gu, -ro, Seoul, Korea, Street …)와 숫자가 있어야 해요.
 */
internal object AddressCheck {

    private val SIDO: Set<String> = setOf(
        "서울", "서울시", "서울특별시", "부산", "부산시", "부산광역시", "대구", "대구시", "대구광역시",
        "인천", "인천시", "인천광역시", "광주", "광주시", "광주광역시", "대전", "대전시", "대전광역시",
        "울산", "울산시", "울산광역시", "세종", "세종시", "세종특별자치시", "경기", "경기도",
        "강원", "강원도", "강원특별자치도", "충북", "충청북도", "충남", "충청남도", "전북", "전라북도", "전북특별자치도",
        "전남", "전라남도", "경북", "경상북도", "경남", "경상남도", "제주", "제주도", "제주특별자치도",
    )

    private val SIDO_PREFIXES: List<String> = listOf(
        "서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종", "경기", "강원", "충북", "충남", "충청",
        "전북", "전남", "전라", "경북", "경남", "경상", "제주",
    )

    /** 영문 한 글자(+숫자) 뒤에 와도 되는 건물·동 단위 (A동, B1층, V1타워). */
    private val UNITS_AFTER_LETTER: List<String> = listOf(
        "동", "층", "호", "관", "호실", "블록", "블럭", "차", "단지", "빌딩", "타워", "센터", "상가", "홀", "구역", "지구", "열", "라인",
    )

    /** 주소 토큰 안에 한글과 같이 나오면 OCR 잡음으로 보는 기호 */
    private const val NOISE_SYMBOLS = "#@$%^*=+<>|\\`!?;\"{}_"

    private val oneSyllableNumberedRoad = Regex("""[가-힣][0-9]+(?:로|길)[0-9]*""")
    private val hangulThenBlock = Regex("""[가-힣0-9]+[A-Z][0-9]*(?:동|층|호|관)[0-9]*""")
    private val roadToken = Regex("""[가-힣]{2,}(?:[0-9]+번?)?(?:대로|로|길|동|리|가)""")
    private val roadTokenWithNumber = Regex("""[가-힣]{2,}(?:대로|로|길)[0-9]+(?:-[0-9]+)?""")
    private val englishAddressWord = Regex(
        """(?i)-(?:gu|si|do|ro|gil|dong|eup|myeon|ri|gun)(?![a-z])|(?<![a-z])(?:seoul|busan|daegu|incheon|gwangju|""" +
            """daejeon|ulsan|sejong|gyeonggi|gangwon|chungcheong|jeolla|gyeongsang|jeju|korea|street|st|road|rd|""" +
            """avenue|ave|blvd|floor|fl|suite|ste|bldg|building|tower|center|centre)(?![a-z])""",
    )

    fun isPlausible(candidate: String): Boolean {
        val tokens = candidate.split(' ', ',').filter(String::isNotBlank)
        if (tokens.isEmpty()) return false
        if (tokens.any(::isNoiseToken)) return false
        if (candidate.none(Dict::isHangul)) {
            return candidate.any { it in '0'..'9' } && englishAddressWord.containsMatchIn(candidate)
        }
        if (tokens.any(::isRegionToken)) return true
        val trimmed = tokens.map(::trimPunct)
        return trimmed.indices.any { i ->
            roadTokenWithNumber.matches(trimmed[i]) ||
                roadToken.matches(trimmed[i]) && trimmed.getOrNull(i + 1)?.firstOrNull()?.let { it in '0'..'9' } == true
        }
    }

    /** 한글과 영문·기호가 어색하게 섞인 토큰(OCR 잡음)인지 */
    fun isNoiseToken(raw: String): Boolean {
        val t = trimPunct(raw)
        if (t.none(Dict::isHangul)) return false
        if (t.any { it in NOISE_SYMBOLS }) return true
        if (oneSyllableNumberedRoad.matches(t)) return true
        val lastLatin = t.indexOfLast(::isLatin)
        if (lastLatin < 0) return false
        val firstHangul = t.indexOfFirst(Dict::isHangul)
        if (lastLatin > firstHangul) return !hangulThenBlock.matches(t)
        val latin = t.substring(0, firstHangul).filter(::isLatin)
        if (latin.any { it in 'a'..'z' }) return true
        val hangul = t.substring(firstHangul).filter(Dict::isHangul)
        val unit = UNITS_AFTER_LETTER.any(hangul::endsWith)
        return if (latin.length == 1) !unit else hangul.length < 2 && !unit
    }

    /** 시도(서울, 경기도 …)나 시군구(성남시, 강남구, 가평군 …) 단어인지. 붙여 쓴 "서울특별시강남구"도 받아요. */
    fun isRegionToken(raw: String): Boolean {
        val t = trimPunct(raw)
        if (t in SIDO) return true
        if (!Dict.isAllHangul(t)) return false
        if (t.length >= 2 && t.last() in "시군구") return true
        val prefix = SIDO_PREFIXES.firstOrNull { t.startsWith(it) } ?: return false
        return t.length > prefix.length + 1 && t.last() in "시군구도"
    }

    private fun trimPunct(token: String): String = token.trim { it in "()[],.:'" }

    private fun isLatin(c: Char): Boolean = c in 'A'..'Z' || c in 'a'..'z'
}
