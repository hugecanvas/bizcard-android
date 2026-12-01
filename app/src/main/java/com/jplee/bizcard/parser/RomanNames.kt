package com.jplee.bizcard.parser

import com.jplee.bizcard.parser.ParserDictionaries as Dict
import kotlin.math.ln

/**
 * 로마자로 적은 한국 이름을 한글로 바꿔요(v1.2). 예: "Hong Gil-dong" → 홍길동, "PARK, Seoyeon" → 박서연.
 *
 * 국어의 로마자 표기법은 성씨 표기를 따로 정하지 않아서, 성씨는 실제로 쓰는 표기(Kim, Lee, Park, Choi …)를 목록으로 둬요.
 * 이름은 표기법 표기(Gil-dong, Seo-yeon)와 흔한 관용 표기(Young, Hyun, Soo …)를 함께 봐요.
 * 같은 로마자로 적는 이름이 여럿이면(Jung → 정/중) 자주 쓰는 성씨·글자일수록 점수가 높아요.
 *
 * 빈도([SURNAMES], [FIRST], [SECOND])는 순서를 정하기 위한 어림값이에요. 통계 자료를 옮긴 값이 아니에요.
 */
internal object RomanNames {

    /** @param score 로그 확률. 값 자체보다 후보끼리의 차이를 봐요([isClear]). */
    class Candidate(val hangul: String, val score: Double)

    /** 영문 이름과 한글 이름이 같은 사람으로 보이는 정도 */
    enum class Match {
        NONE,

        /** 성씨만 맞음 */
        SURNAME,

        /** 성씨가 맞고 이름은 머리글자("G. D. Hong") */
        INITIALS,

        /** 성씨와 이름이 모두 맞음 */
        FULL,
    }

    private class Surname(val weight: Int, val forms: Map<String, Double>)

    /** 성씨, 어림 인구(천 명), 실제로 쓰는 표기와 비율 */
    private val SURNAMES: Map<String, Surname> = """
        김 10690 kim 1 gim .02
        이 7307 lee 1 yi .08 rhee .03 li .02 i .01 yee .01 rhie .005
        박 4192 park 1 pak .05 bak .02 bark .01
        최 2334 choi 1 choe .05 choy .01
        정 2395 jung .5 jeong .37 chung .09 joung .02 cheong .01 chong .01
        강 1287 kang 1 gang .08
        조 1453 cho .75 jo .25 joe .02
        윤 1021 yoon .6 yun .35 youn .05
        장 993 jang .8 chang .2
        임 1014 lim .75 im .18 yim .05 rim .02
        한 773 han 1
        오 763 oh .95 o .03
        서 752 seo .8 suh .17 su .01
        신 933 shin .85 sin .14
        권 706 kwon .92 gwon .04 kweon .03
        황 697 hwang .97 whang .02
        안 686 ahn .5 an .49
        송 683 song 1
        전 745 jeon .7 jun .2 chun .05 chon .01 cheon .02
        홍 558 hong 1
        유 820 yoo .5 yu .3 you .08 ryu .08
        류 300 ryu .8 ryoo .1 lyu .05
        고 472 ko .7 go .2 koh .1
        문 464 moon .8 mun .2
        양 550 yang 1
        손 457 son .8 sohn .15 shon .03
        배 401 bae .95 bai .01 pae .02
        백 382 baek .6 back .12 paik .1 baik .08 paek .04
        허 326 heo .5 hur .25 huh .2 her .04
        남 275 nam 1
        심 272 shim .6 sim .4
        노 314 noh .5 no .2 roh .2 ro .05
        하 230 ha .97 hah .01
        곽 203 kwak .85 gwak .1
        성 199 sung .6 seong .35
        차 195 cha 1
        주 233 joo .5 ju .4 chu .05
        우 195 woo .9 u .03 wu .03
        구 193 koo .55 ku .15 gu .15 goo .08
        나 172 na .9 ra .06 rha .02
        민 172 min 1
        진 186 jin .9 chin .06
        지 160 ji .85 chi .06 jee .06
        엄 144 eom .4 um .35 uhm .1 om .05
        채 132 chae .97
        원 129 won 1
        천 121 cheon .55 chun .35 chon .05
        방 95 bang .95 pang .03
        공 92 kong .55 gong .4
        현 89 hyun .6 hyeon .35
        함 81 ham 1
        변 84 byun .5 byeon .35 byon .05
        염 69 yeom .6 yum .2 youm .1
        여 80 yeo .8 yuh .05
        추 60 choo .5 chu .4
        도 57 do .7 doh .15 toh .02
        소 52 so .8 soh .1
        석 56 seok .5 suk .35 sok .02
        선 43 sun .5 seon .45
        설 42 seol .7 sul .2
        마 39 ma 1
        길 38 gil .5 kil .4
        연 34 yeon .8 youn .1
        위 31 wi .7 wee .2
        표 30 pyo 1
        명 29 myung .5 myeong .4
        기 29 ki .7 gi .2 kee .05
        반 28 ban .95
        왕 25 wang 1
        금 25 keum .5 geum .3 kum .1
        옥 25 ok .8 oak .05
        육 23 yuk .5 yook .4
        인 22 in .9
        맹 22 maeng 1
        제 21 je .8 jae .1
        모 21 mo 1
        탁 21 tak .9
        국 20 kook .6 guk .2 kuk .1
        남궁 21 namgung .5 namkung .2 namgoong .2
        황보 10 hwangbo 1
        제갈 6 jegal .8 jaegal .1
        선우 4 sunwoo .6 seonwoo .3
    """.trimIndent().lines().associate { line ->
        val parts = line.split(' ')
        val forms = parts.drop(2).chunked(2).associate { (form, share) -> form to share.toDouble() }
        parts[0] to Surname(parts[1].toInt(), forms)
    }

    /** 이름 첫 글자의 어림 빈도 */
    private val FIRST = weights(
        "영10 정8 성8 재8 상7 동6 종6 승6 현7 경6 태6 준5 지7 민7 수6 은5 미4 진6 창5 용5 병5 광4 기5 대4 인4 윤3 희3 선4 순3 유3 " +
            "홍3 형4 원4 효3 규3 도3 서2 하2 주3 우3 철4 덕3 문3 봉3 석3 세3 시2 신2 연3 예2 옥2 완1 익1 일2 찬2 춘2 치2 필1 한3 해3 " +
            "호3 화2 훈2 혜4 보2 복1 범2 배1 명4 만2 두2 남2 금1 근1 건3 강2 갑1 계1 관1 구1 권1 귀1 길1 나1 다2 달1 래1 리1 무1 빈1 " +
            "삼1 소2 솔1 숙1 슬1 안1 애1 양1 언1 여1 열1 오2 웅1 율1 의2 이2 임1 자1 장1 제2 중2 채1 천1 청1 초1 충1 택1 학1 향1 헌1 " +
            "혁1 후1 휘1 흥2 돈1 판1 부1 반1 가2 라1 루1",
    )

    /** 이름 끝 글자의 어림 빈도 */
    private val SECOND = weights(
        "수8 호9 훈7 영7 희8 현6 진7 준6 민6 숙5 철6 석6 식5 환5 용5 우6 원6 규5 성5 태3 재3 경4 정5 은4 미4 자4 순4 선4 연4 주5 " +
            "기5 구4 근4 곤3 건2 권3 국3 길3 남3 란2 래2 렬1 령1 림2 만3 명4 모2 문2 배3 범4 복2 봉2 빈3 상4 섭4 솔1 승3 시1 신2 실1 " +
            "아4 안1 애2 열3 엽2 예1 옥3 완3 욱5 웅3 율1 윤4 이2 익2 인5 일5 임2 지5 찬4 창3 채1 천2 춘1 택3 표2 필3 하3 학3 한3 해2 " +
            "향2 헌3 혁4 형4 혜2 홍3 화3 후2 휘1 흠1 중3 종3 덕3 대3 동4 두1 득1 락1 록2 룡1 린2 목1 묵1 산2 서4 탁2 평1 균4 관3 광3 " +
            "강3 도2 돈1 걸1 직1 황1 묘1 람2 라2 나2 늘1 별1 슬1 온1 월1 을1 담1 봄1 오1",
    )

    /** 흔한 순우리말 이름. 글자마다 따로 보면 다른 이름이 앞서거나("Haneul" → 한을) 이름 글자 목록에 없어요. */
    private val NATIVE_NAMES = (
        "하늘 가람 나래 다온 슬기 보람 아름 한솔 한별 은별 새롬 이슬 누리 사랑 나리 우리 바다 단비 가온 다솜 은솔 예솔 가을 보라 " +
            "진솔 한결 한울 새별 초롱 아라 나라 미르 해솔 다빈 소담 하람 하나 두리 두나 빛나 별하 윤슬 푸름 시내 송이 아람 여울 은비"
        ).split(' ')

    private fun weights(text: String): Map<Char, Int> = text.split(' ').associate { it[0] to it.drop(1).toInt() }

    /** 성씨의 어림 인구(천 명). 성씨 목록에 없으면 0 */
    fun surnameWeight(surname: String): Int = SURNAMES[surname]?.weight ?: 0

    /** 성씨의 로마자 표기들 */
    fun surnameForms(surname: String): Set<String> = SURNAMES[surname]?.forms?.keys.orEmpty()

    /** 이름 첫 글자로 쓰는 글자인지 */
    fun isFirstSyllable(c: Char): Boolean = c in FIRST

    /** 이름 끝 글자로 쓰는 글자인지 */
    fun isLastSyllable(c: Char): Boolean = c in SECOND

    /** 이름의 성씨("홍", "남궁"). 성씨 목록에 없으면 빈 값 */
    fun surnameOf(hangul: String): String {
        val compound = Dict.COMPOUND_SURNAMES.firstOrNull { hangul.length > it.length && hangul.startsWith(it) }
        if (compound != null) return compound
        return hangul.take(1).takeIf { it in SURNAMES }.orEmpty()
    }

    /** 1순위를 그대로 믿어도 되는지: 2순위보다 [CLEAR_RATIO]배 이상 유력해요. */
    fun isClear(candidates: List<Candidate>): Boolean =
        candidates.size == 1 || candidates.size > 1 && candidates[0].score - candidates[1].score >= ln(CLEAR_RATIO)

    /**
     * 로마자 이름 → 한글 후보(유력한 순). 한국 이름으로 읽을 수 없으면 비어 있어요(외국인 이름은 바꾸지 않아요).
     * 쉼표가 있으면 쉼표 앞뒤가 성과 이름이고, 없으면 첫 낱말과 끝 낱말을 모두 성으로 읽어 봐요.
     */
    fun toHangul(text: String): List<Candidate> {
        val best = HashMap<String, Double>()
        for ((surname, given) in splits(text)) {
            if (given.any { it.length < 2 && it !in SINGLE_LETTERS }) continue
            for ((family, familyScore) in surnameIndex[surname].orEmpty()) {
                for ((name, nameScore) in givenNames(given)) {
                    val key = family + name
                    val score = familyScore + nameScore
                    if (score > (best[key] ?: Double.NEGATIVE_INFINITY)) best[key] = score
                }
            }
        }
        return best.map { (hangul, score) -> Candidate(hangul, score) }
            .sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.hangul })
    }

    /** [english]가 [hangul]을 로마자로 적은 이름인지 */
    fun match(english: String, hangul: String): Match {
        val surname = surnameOf(hangul)
        if (surname.isEmpty()) return Match.NONE
        val given = hangul.removePrefix(surname)
        var best = Match.NONE
        for ((family, rest) in splits(english)) {
            if (family !in surnameForms(surname)) continue
            val joined = rest.joinToString("")
            val match = when {
                isRomanOf(joined, given) -> Match.FULL
                rest.all { it.length == 1 } || joined.length == given.length && given.length <= 2 ->
                    if (hasInitials(joined, given)) Match.INITIALS else Match.SURNAME
                else -> Match.SURNAME
            }
            if (match > best) best = match
        }
        return best
    }

    /** [roman](소문자)이 한글 이름 [given](성을 뺀 1~2글자)을 읽은 표기인지. 메일 아이디를 확인할 때도 써요. */
    fun isRomanOf(roman: String, given: String): Boolean = when (given.length) {
        1 -> roman in variants(given[0])
        2 -> {
            val last = variants(given[1])
            variants(given[0]).keys.any { roman.startsWith(it) && roman.substring(it.length) in last }
        }
        else -> false
    }

    /** 한글 이름 [given](성을 뺀 1~2글자)을 읽은 표기가 [text](소문자)에 들어 있는지. 짧은 표기는 우연히 겹치기 쉬워 보지 않아요. */
    fun containsRomanOf(text: String, given: String): Boolean {
        if (given.length != 2) return false
        for (first in variants(given[0]).keys) {
            var from = text.indexOf(first)
            while (from >= 0) {
                val rest = text.substring(from + first.length)
                if (variants(given[1]).keys.any { rest.startsWith(it) && first.length + it.length >= MIN_ROMAN_LENGTH }) return true
                from = text.indexOf(first, from + 1)
            }
        }
        return false
    }

    /** 성과 이름으로 나눌 수 있는 모든 방법 (성, 이름 낱말 1~2개). 모두 소문자예요. */
    private fun splits(text: String): List<Pair<String, List<String>>> {
        val groups = separateCamelCase(text).split(',').map { group ->
            group.lowercase().split(' ', '-', '.', '\'', '’').filter { word -> word.isNotEmpty() && word.all { it in 'a'..'z' } }
        }.filter { it.isNotEmpty() }
        val tries = when (groups.size) {
            1 -> {
                val words = groups[0]
                if (words.size !in 2..3) return emptyList()
                listOf(words.take(1) to words.drop(1), words.takeLast(1) to words.dropLast(1))
            }
            2 -> listOf(groups[0] to groups[1], groups[1] to groups[0])
            else -> return emptyList()
        }
        return tries.filter { (family, given) -> family.size == 1 && given.size in 1..2 }.map { (family, given) -> family[0] to given }
    }

    /** "GilDong" → "Gil Dong" */
    private fun separateCamelCase(text: String): String = buildString {
        text.forEachIndexed { i, c ->
            if (i > 0 && c in 'A'..'Z' && text[i - 1] in 'a'..'z') append(' ')
            append(c)
        }
    }

    /** 이름 낱말의 한글 후보. 두 낱말이면 한 글자씩, 한 낱말이면 나눌 수 있는 모든 곳에서 나눠 봐요. 외자 이름은 드물어요. */
    private fun givenNames(words: List<String>): Map<String, Double> {
        val found = HashMap<String, Double>()
        fun put(name: String, score: Double) {
            if (score > (found[name] ?: Double.NEGATIVE_INFINITY)) found[name] = score
        }

        fun pair(first: String, second: String) {
            for ((a, scoreA) in firstIndex[first].orEmpty()) {
                for ((b, scoreB) in secondIndex[second].orEmpty()) put("$a$b", scoreA + scoreB)
            }
        }
        if (words.size == 2) {
            pair(words[0], words[1])
        } else {
            val word = words[0]
            for (i in 1 until word.length) pair(word.substring(0, i), word.substring(i))
            for ((a, score) in firstIndex[word].orEmpty()) put("$a", score - SINGLE_SYLLABLE_PENALTY)
        }
        for ((name, score) in nativeIndex[words.joinToString("")].orEmpty()) put(name, score)
        return found
    }

    private fun hasInitials(initials: String, given: String): Boolean =
        initials.length == given.length && given.indices.all { i -> variants(given[i]).keys.any { it.startsWith(initials[i]) } }

    /** 글자 하나의 로마자 표기와 비율(합은 1). 표기법 표기가 가장 높아요. */
    fun variants(syllable: Char): Map<String, Double> {
        if (!Dict.isHangul(syllable)) return emptyMap()
        return variantCache.getOrPut(syllable) { buildVariants(syllable) }
    }

    private fun buildVariants(syllable: Char): Map<String, Double> {
        val code = syllable - '가'
        val initial = code / 588
        val vowel = code % 588 / 28
        val final = code % 28
        val initials = if (initial == SIOT) {
            if (vowel in PALATALIZING_VOWELS) mapOf("s" to 1.0, "sh" to .5) else mapOf("s" to 1.0)
        } else {
            INITIALS[initial]
        }
        val vowels = when {
            initial == HIEUT && vowel == VOWEL_UI -> mapOf("ee" to 1.0, "ui" to .4, "i" to .08, "eui" to .1)
            initial == IEUNG && vowel == VOWEL_U -> mapOf("woo" to 1.0, "u" to .35, "wu" to .03)
            // 받침이 있는 ㅓ는 u로도 많이 적어요(정 Jung, 성 Sung, 철 Chul). 받침이 없으면 드물어요(서 Seo).
            vowel == VOWEL_EO && final != 0 -> mapOf("eo" to 1.0, "u" to .95, "o" to .1, "ou" to .06)
            else -> VOWELS[vowel]
        }
        val result = HashMap<String, Double>()
        for ((a, p) in initials) for ((b, q) in vowels) for ((c, r) in FINALS[final]) {
            if (c.isNotEmpty() && b.endsWith('h')) continue // ah·oh·uh는 받침이 없을 때만 써요.
            val key = a + b + c
            result[key] = maxOf(result[key] ?: 0.0, p * q * r)
        }
        val total = result.values.sum()
        return result.mapValues { it.value / total }
    }

    private val surnameIndex: Map<String, List<Pair<String, Double>>> by lazy {
        val total = SURNAMES.values.sumOf { it.weight }.toDouble()
        val index = HashMap<String, MutableList<Pair<String, Double>>>()
        for ((hangul, surname) in SURNAMES) {
            for ((form, share) in surname.forms) {
                index.getOrPut(form) { mutableListOf() } += hangul to ln(surname.weight / total * share)
            }
        }
        index
    }

    private val nativeIndex: Map<String, List<Pair<String, Double>>> by lazy {
        val index = HashMap<String, MutableList<Pair<String, Double>>>()
        for (name in NATIVE_NAMES) for ((a, p) in variants(name[0])) for ((b, q) in variants(name[1])) {
            index.getOrPut(a + b) { mutableListOf() } += name to ln(NATIVE_NAME_SHARE * p * q)
        }
        index
    }

    private val firstIndex by lazy { syllableIndex(FIRST) }
    private val secondIndex by lazy { syllableIndex(SECOND) }

    private fun syllableIndex(weights: Map<Char, Int>): Map<String, List<Pair<Char, Double>>> {
        val total = weights.values.sum().toDouble()
        val index = HashMap<String, MutableList<Pair<Char, Double>>>()
        for ((syllable, weight) in weights) {
            for ((form, share) in variants(syllable)) {
                index.getOrPut(form) { mutableListOf() } += syllable to ln(weight / total * share)
            }
        }
        return index
    }

    private val variantCache = java.util.concurrent.ConcurrentHashMap<Char, Map<String, Double>>()

    /** 순우리말 이름 하나의 어림 비율 */
    private const val NATIVE_NAME_SHARE = 0.0005
    private const val CLEAR_RATIO = 3.0
    private const val SINGLE_SYLLABLE_PENALTY = 4.0
    private const val MIN_ROMAN_LENGTH = 5
    private val SINGLE_LETTERS = setOf("i", "o", "u")

    private const val SIOT = 9
    private const val IEUNG = 11
    private const val HIEUT = 18
    private const val VOWEL_EO = 4
    private const val VOWEL_U = 13
    private const val VOWEL_UI = 19

    /** 시·쉬·셔·슈처럼 sh로도 적는 홀소리(ㅕ ㅟ ㅠ ㅣ) */
    private val PALATALIZING_VOWELS = setOf(6, 16, 17, 20)

    private val INITIALS: List<Map<String, Double>> = listOf(
        mapOf("g" to 1.0, "k" to .9), mapOf("kk" to 1.0), mapOf("n" to 1.0), mapOf("d" to 1.0, "t" to .1), mapOf("tt" to 1.0),
        mapOf("r" to .6, "l" to .4, "n" to .1), mapOf("m" to 1.0), mapOf("b" to 1.0, "p" to .12), mapOf("pp" to 1.0),
        mapOf("s" to 1.0), mapOf("ss" to 1.0), mapOf("" to 1.0), mapOf("j" to 1.0, "ch" to .12), mapOf("jj" to 1.0),
        mapOf("ch" to 1.0), mapOf("k" to 1.0), mapOf("t" to 1.0), mapOf("p" to 1.0, "ph" to .03), mapOf("h" to 1.0),
    )

    /** ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ */
    private val VOWELS: List<Map<String, Double>> = listOf(
        mapOf("a" to 1.0, "ah" to .05), mapOf("ae" to 1.0, "ai" to .05, "e" to .05, "ea" to .04), mapOf("ya" to 1.0),
        mapOf("yae" to 1.0), mapOf("eo" to 1.0, "u" to .15, "o" to .05, "uh" to .1),
        mapOf("e" to 1.0, "ae" to .15), mapOf("yeo" to 1.0, "you" to .6, "yu" to .5, "yo" to .15),
        mapOf("ye" to 1.0, "yae" to .03), mapOf("o" to 1.0, "oh" to .05), mapOf("wa" to 1.0), mapOf("wae" to 1.0),
        mapOf("oe" to 1.0, "oi" to .3), mapOf("yo" to 1.0), mapOf("u" to 1.0, "oo" to .8), mapOf("wo" to 1.0, "weo" to .1),
        mapOf("we" to 1.0), mapOf("wi" to 1.0, "wee" to .05), mapOf("yu" to 1.0, "yoo" to .5, "you" to .15),
        mapOf("eu" to 1.0, "u" to .25), mapOf("ui" to 1.0, "eui" to .4, "ee" to .1), mapOf("i" to 1.0, "ee" to .25, "yi" to .02),
    )

    /** 받침 28가지(없음, ㄱ ㄲ ㄳ ㄴ ㄵ ㄶ ㄷ ㄹ ㄺ ㄻ ㄼ ㄽ ㄾ ㄿ ㅀ ㅁ ㅂ ㅄ ㅅ ㅆ ㅇ ㅈ ㅊ ㅋ ㅌ ㅍ ㅎ) */
    private val FINALS: List<Map<String, Double>> = listOf(
        "", "k", "t", "t", "n", "t", "t", "t", "l", "t", "t", "t", "t", "t", "t", "t", "m", "p", "t", "t", "t", "ng", "t", "t",
        "t", "t", "p", "t",
    ).mapIndexed { i, form ->
        when (i) {
            1 -> mapOf("k" to 1.0, "g" to .1)
            17 -> mapOf("p" to 1.0, "b" to .15)
            else -> mapOf(form to 1.0)
        }
    }
}
