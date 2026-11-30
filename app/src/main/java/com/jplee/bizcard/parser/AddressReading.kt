package com.jplee.bizcard.parser

import com.jplee.bizcard.parser.ParserDictionaries as Dict

/*
 * 정규식 작성 규칙은 KoreanCardParser.kt 머리말과 같아요(ICU·OpenJDK 공통 문법만, RegexPortabilityTest가 검사).
 * 입력은 normalizeSpaces()로 모든 유니코드 공백을 ' '로 바꾼 뒤 써요.
 */

/** 도로 이름(○○로, 한강대로, 가산디지털1로, 중앙로12번길) */
private val roadName = Regex("""[가-힣0-9○·]*[가-힣○][가-힣0-9○·]*(?:로|길)""")

/** 동·읍·면·리·가 이름(논현동, 역삼1동, 가평읍, 종로1가) */
private val areaName = Regex("""[가-힣][가-힣0-9]*(?:동|읍|면|리|가)""")

/** 번지·건물번호(23, 123-45, 산12, 12번지) */
private val lotNumber = Regex("""(?:산)?[0-9]{1,4}(?:-[0-9]{1,4})?(?:번지)?""")

/** 도로·동 이름 뒤에 띄어 쓴 번호(테헤란로 8길, 을지로 2가, 중앙로 123번길, 한강대로 5가길) */
private val streetBranch = Regex("""[0-9]{1,4}(?:번|[가나다라마바사아자차카타파하])?길|[0-9]{1,2}가""")

/** 줄 첫머리 우편번호((12345), 우)12345, 옛 여섯 자리 135-080) */
private val postalCode = Regex("""\(?(?:우\)?)?(?:[0-9]{5}|[0-9]{3}-[0-9]{3})\)?""")

/** 도로·동 이름에 붙은 번지(한강대로23 → 한강대로 | 23, 역삼동123-45 → 역삼동 | 123-45) */
private val streetThenNumber = Regex("""([가-힣0-9○·]*[가-힣○](?:로|길|동|리|가))([0-9]+(?:-[0-9]+)?[,.]?)""")

/** 영문과 숫자가 섞인 잡음 토큰(2WE4S) */
private val latinDigitMix = Regex("""(?=[A-Za-z0-9]*[A-Za-z])(?=[A-Za-z0-9]*[0-9])[A-Za-z0-9]{3,}""")

/**
 * 주소 줄 후보 검증(v1.1, 계획서 4절). 한국어 인식기는 한자를 읽지 못해서, scan이 다른 인식기(중국어)의 읽기를
 * 줄마다 후보(OcrLine.alternatives)로 붙여 줘요. 여기서는 후보마다 한자를 한글로 바꾸고 낱말 경계를 살린 뒤,
 * 행정구역 사전([AdminRegions])으로 시도·시군구를 검증해서 점수를 매기고, 기준을 넘는 가장 좋은 후보만 주소로 써요.
 *
 * 원칙: 틀린 시도·시군구를 저장하는 것이 빈칸보다 나빠요. 그래서
 * - 시도·시군구는 사전에 있는 이름으로만 내보내요. 한자로 읽은 이름은 독음이 아니라 공식 한자 표기([RegionHanja])와 비교해요.
 *   독음만 같으면 다른 곳일 수 있어요(九路區는 구로구(九老區)가 아니라 종로구(鍾路區)를 잘못 읽은 것).
 * - 한 글자만 다른 오인식(서량특별시, 경최도, 工寧市 → 보령시)은 끝말이 같고 앞뒤 시도·시군구와 짝이 맞는 사전 이름이
 *   하나뿐일 때만 바로잡아요. 한자로 읽었으면 한자끼리 비교해서 한 글자만 다른 이름을 찾아요. 더 다르면 그 토큰을 버려요.
 *   단, 버린 시도 자리 바로 뒤의 시군구가 사전에 정확히 있고 끝말이 같은 시도가 하나뿐이면 그 시도로 채워요(대로특별시 용산구 → 서울특별시 용산구).
 * - 시도·시군구 짝이 맞지 않으면(부산광역시 강남구, 수원시 분당구) 그 후보를 버려요.
 * - 시도·시군구 앞의 쓰레기 토큰은 버려요. 첫 토큰이 시도 줄임말로 시작하는 쓰레기(서울페라, 서울B과)는 그 시도 정식 이름만 남겨요(D4).
 * - 시군구 뒤에서 도로·동·번지 사이에 쓰레기가 끼면(도로 이름이 깨짐) 후보를 버려요. 시군구 뒤의 모르는 '…도·시·군'이나
 *   일반구가 없는 곳의 '…구'도 쓰레기로 봐요(지명이 잘못 나뉜 것일 수 있어요).
 * - 도로·동 이름과 번지가 있어야 하고, 시군구가 있거나 시도가 사전과 맞아야 해요.
 * 도로·동 이름은 사전이 없어 검증하지 못해요(구조만 봐요).
 */
internal object AddressReading {

    /** 이 점수 이상이고 구조 조건을 채운 후보만 주소로 써요. */
    const val MIN_SCORE = 50

    internal const val EXACT_POINTS = 30
    internal const val FIXED_POINTS = 20
    internal const val PREFIX_POINTS = 20
    internal const val INFERRED_POINTS = 15
    internal const val PAIR_POINTS = 10
    internal const val STREET_POINTS = 20
    internal const val LEAD_PENALTY = 3
    internal const val PENDING_PENALTY = 5
    internal const val DROPPED_PENALTY = 10

    /** 도로·동이나 행정구역 끝말(이 글자로 끝나면 쓰레기로 보지 않아요) */
    private const val PLACE_ENDINGS = "로길동리가읍면시군구도"

    /** 주소 단서로 보지 않는 짧은 한글 낱말 */
    private val HINT_STOPWORDS = setOf("내선", "번호", "층", "호")

    class Reading(val address: String, val score: Int) {
        override fun toString(): String = "$address ($score)"
    }

    /** 후보들([sources]: 한국어 text와 다른 인식기 후보) 가운데 기준을 넘는 가장 좋은 주소. 점수가 같으면 앞의 후보. */
    fun best(sources: List<String>): Reading? {
        var best: Reading? = null
        for (source in sources.map(String::trim).filter(String::isNotEmpty).distinct()) {
            val reading = evaluate(source) ?: continue
            if (best == null || reading.score > best.score) best = reading
        }
        return best
    }

    /** 주소 낱말. [text]는 한글로 읽은 값, [src]는 인식기가 읽은 글자(한자가 섞일 수 있어요). 길이가 같아요. */
    private class Token(val text: String, val src: String) {

        val hasHanja: Boolean get() = HanjaHangul.containsHanja(src)

        fun trimmed(): Token {
            val start = text.length - text.trimStart { it in PUNCTUATION }.length
            val trimmed = trimPunct(text)
            return Token(trimmed, if (src.length == text.length) src.substring(start, start + trimmed.length) else trimmed)
        }

        /** 앞 [n]글자와 나머지로 나눠요. */
        fun splitAt(n: Int): List<Token> = listOf(Token(text.take(n), src.take(n)), Token(text.drop(n), src.drop(n)))
    }

    /** 후보 하나를 검증해요. 주소로 쓸 수 없으면 null. */
    fun evaluate(source: String): Reading? {
        val text = normalizeSpaces(source).trim().replaceFirst(addressLabel, "")
        val tokens = readTokens(text)
        if (tokens.isEmpty()) return null
        return Evaluation(tokens).run()
    }

    /** 저장된 주소의 한자를 한글로 바꾸고 낱말 경계를 살려요(refine). 한자가 없으면 그대로예요. 여러 번 적용해도 같아요. */
    fun toHangulSpaced(address: String): String =
        if (!HanjaHangul.containsHanja(address)) address else tokens(address).joinToString(" ")

    /**
     * 한자를 한글로 바꾸고, 붙어 있는 행정 단위·도로·번지를 띄운 토큰 목록(D3).
     * - 사전 이름(시도·시군구·일반구)이 조각 첫머리에 있으면 그 이름에서 끊어요(서울특별시용산구 → 서울특별시 | 용산구, 九里市 → 구리시).
     *   시도 줄임말 뒤에 사전 이름이 이어지면 거기서도 끊어요. 두음법칙을 적용해야 사전 이름이 되는 경우도 봐요(京畿利川市 → 경기 | 이천시).
     * - 한자 행정 단위(市·區·洞·路 …)가 지명을 끝내고 뒤에 글자·숫자가 붙으면 끊어요(漢江大路23 → 한강대로 | 23).
     *   지명 가운데 있는 단위(新道林洞, 踏十里洞)와 도로 이름에 이어지는 번호(乙支路2街)는 끊지 않아요([HanjaHangul.isUnitBoundary]).
     *   한글 뒤에 한자가 붙은 꼴(서울特別市, 한누리大路)은 한국어·중국어를 섞은 읽기에서 한 낱말인 경우가 많아 사전 이름일 때만 끊어요.
     * - 사전 이름으로 끝나는 조각은 그 앞에서 끊어요(경기광주시 → 경기 | 광주시). 도로·동 뒤 번지는 띄워요(○○로7 → ○○로 | 7).
     * - 조각마다 따로 읽어서, 새 낱말 첫머리가 된 한자에는 두음법칙을 적용해요.
     */
    fun tokens(text: String): List<String> = readTokens(text).map { it.text }

    private fun readTokens(text: String): List<Token> {
        val src = normalizeSpaces(text).trim()
        if (src.isEmpty()) return emptyList()
        val conv = HanjaHangul.toHangul(src)
        // 독음 변환은 글자 하나를 글자 하나로 바꿔요. 길이가 다르면 경계를 맞출 수 없어 띄어쓰기만 따라요.
        if (conv.length != src.length) return conv.split(' ').filter(String::isNotEmpty).map { Token(it, it) }
        val result = mutableListOf<Token>()
        var i = 0
        while (i < src.length) {
            if (src[i] == ' ') {
                i++
                continue
            }
            var j = i
            while (j < src.length && src[j] != ' ') j++
            result += splitChunk(src.substring(i, j), conv.substring(i, j))
            i = j
        }
        return result
    }

    private fun splitChunk(src: String, conv: String): List<Token> {
        val pieces = mutableListOf<String>()
        var start = 0
        var pos = 0
        while (pos < src.length) {
            val name = if (pos == start) leadingName(src, conv, pos) else 0
            pos += maxOf(name, 1)
            if (pos >= src.length) break
            val cut = name > 0 || HanjaHangul.isUnitBoundary(src, pos, start) ||
                src[pos - 1] == ':' && pos - 1 > start && src[pos].isLetterOrDigit()
            if (cut) {
                pieces += src.substring(start, pos)
                start = pos
            }
        }
        pieces += src.substring(start)
        return pieces.map { Token(HanjaHangul.toHangul(it), it) }.flatMap(::splitTrailingName).flatMap(::splitTrailingNumber)
    }

    /** [pos]에서 시작하는 사전 이름, 또는 바로 뒤에 사전 이름이 오는 시도 줄임말의 길이. 없으면 0. */
    private fun leadingName(src: String, conv: String, pos: Int): Int {
        nameLength(src, conv, pos).takeIf { it > 0 }?.let { return it }
        return AdminRegions.shortAliases.firstOrNull { conv.startsWith(it, pos) && nameLength(src, conv, pos + it.length) > 0 }?.length ?: 0
    }

    /**
     * [pos]에서 시작하는 사전 이름의 길이(없으면 0). 낱말 첫머리로 보고 두음법칙을 적용해 찾아요.
     * 두 글자 이름(동구, 중구 …)은 끝 한자가 행정 단위일 때만 받아요(東九陵路 → 동구릉로). 관청 이름(中區廳路)은 이름에서 끊지 않아요.
     */
    private fun nameLength(src: String, conv: String, pos: Int): Int {
        if (pos >= src.length) return 0
        val text = if (HanjaHangul.isHanja(src[pos])) {
            conv.replaceRange(pos, pos + 1, HanjaHangul.initialSound(conv[pos]).toString())
        } else {
            conv
        }
        val n = AdminRegions.fullNameLength(text, pos)
        if (n == 0 || src.getOrNull(pos + n)?.let { it in HanjaHangul.OFFICE } == true) return 0
        val last = src[pos + n - 1]
        return if (n == 2 && HanjaHangul.isHanja(last) && last !in "市郡區区") 0 else n
    }

    /** 앞에 한 글자만 남으면 나누지 않아요. 더 긴 이름의 오인식일 수 있어요(量楊州市는 양주시가 아니라 남양주시). */
    private fun splitTrailingName(piece: Token): List<Token> {
        val n = AdminRegions.trailingNameLength(piece.text)
        return if (n > 0 && piece.text.length - n >= 2) piece.splitAt(piece.text.length - n) else listOf(piece)
    }

    private fun splitTrailingNumber(piece: Token): List<Token> {
        val m = streetThenNumber.matchEntire(piece.text) ?: return listOf(piece)
        return piece.splitAt(m.groupValues[1].length)
    }

    /** 토큰과 꼭 맞는 시도 이름(정식·줄임말·옛 이름). 한자로 읽었으면 한자 표기까지 같아야 해요. */
    private fun sidoName(t: Token): String? =
        exactName(t, RegionHanja.sidoNames, RegionHanja::sidoForms) { AdminRegions.sido(it) != null }

    /** 토큰과 꼭 맞는 시군구·일반구 이름. 한자로 읽었으면 한자 표기까지 같아야 해요. */
    private fun sigunguName(t: Token): String? =
        exactName(t, RegionHanja.sigunguNames, RegionHanja::sigunguForms) { AdminRegions.sigungu(it).isNotEmpty() }

    private fun exactName(t: Token, names: Set<String>, forms: (String) -> List<String>, known: (String) -> Boolean): String? {
        if (!t.hasHanja) return t.text.takeIf(known)
        names.firstOrNull { n -> known(n) && forms(n).any { RegionHanja.difference(t.src, it, n) == 0 } }?.let { return it }
        // 한자 표기를 모르는 이름(만세구)은 독음으로만 비교해요.
        return t.text.takeIf { known(it) && forms(it).isEmpty() }
    }

    /** 토큰과 한 글자만 다른 시도 이름(오인식 바로잡기 후보) */
    private fun nearSidoNames(t: Token): List<String> =
        if (t.hasHanja) {
            RegionHanja.sidoNames.filter { n -> AdminRegions.sido(n) != null && RegionHanja.sidoForms(n).any { isNear(t, it, n) } }
        } else {
            AdminRegions.oneOffNames(t.text).filter { AdminRegions.sido(it) != null }
        }

    /** 토큰과 한 글자만 다른 시군구·일반구 이름(오인식 바로잡기 후보) */
    private fun nearSigunguNames(t: Token): List<String> =
        if (t.hasHanja) {
            RegionHanja.sigunguNames.filter { n ->
                AdminRegions.sigungu(n).isNotEmpty() && RegionHanja.sigunguForms(n).any { isNear(t, it, n) }
            }
        } else {
            AdminRegions.oneOffNames(t.text).filter { AdminRegions.sigungu(it).isNotEmpty() }
        }

    /**
     * 한자로 읽은 토큰이 한자 표기와 꼭 한 자리만 다른지. 앞부분이 두 글자 이상이고, 다른 자리가 앞부분에 있어야 해요
     * (한 글자 앞부분은 한 글자만 달라도 다른 이름이에요: 重區는 중구·남구 어느 쪽인지 몰라요).
     * 특별시·광역시처럼 끝말이 긴 시도 이름은 끝말에서 한 자리가 달라도 받아요(釜山廣城市 → 부산광역시).
     */
    private fun isNear(t: Token, form: String, name: String): Boolean {
        val suffix = AdminRegions.suffixOf(name)?.length ?: return false
        val prefix = name.length - suffix
        val at = RegionHanja.onlyDifference(t.src, form, name) ?: return false
        return prefix >= 2 && (at < prefix || suffix >= 3)
    }

    /**
     * 한국어 결과에서 이 줄이 한자 주소를 놓친 줄로 보이는지(wantsAlternativeReadings).
     * 전화·메일·웹 줄이 아니고, 번지 숫자(1~4자리, 우편번호·날짜·사업자번호 제외)가 있으며, 주소 단서(주소 표지, 시도 줄임말·
     * 행정 단위 끝말, 한글·영문·기호가 섞인 잡음, 영문·숫자 잡음, 사전에 없는 짧은 한글)가 함께 있으면 true예요.
     */
    fun isHintLine(text: String): Boolean {
        val line = normalizeSpaces(text).trim()
        if (line.isEmpty() || ContactReader().read(line)) return false
        val tokens = line.split(' ', ',').map(::trimPunct).filter(String::isNotEmpty)
        if (tokens.none { lotNumber.matches(it) }) return false
        if (line.replaceFirst(addressLabel, "") != line) return true
        return tokens.any { t ->
            !lotNumber.matches(t) && (
                AdminRegions.shortAliases.any(t::startsWith) ||
                    Dict.isAllHangul(t) && t.length >= 2 && t.last() in PLACE_ENDINGS ||
                    AddressCheck.isNoiseToken(t) || latinDigitMix.matches(t) ||
                    Dict.isAllHangul(t) && t.length <= 2 && !Dict.isTitleToken(t) && t !in Dict.NAME_STOPWORDS && t !in HINT_STOPWORDS
                )
        }
    }

    private const val PUNCTUATION = "()[],.:'"

    internal fun trimPunct(token: String): String = token.trim { it in PUNCTUATION }

    private enum class Phase { LEAD, REGION, STREET, EXTRA }

    private sealed class Region {
        class Matched(val output: String) : Region()
        object Dropped : Region()
        object Conflict : Region()

        /** 앞 시도 줄임말에 이어 붙인 끝말(釜山 廣域市) */
        object Joined : Region()
    }

    /** 한 글자 바로잡기 후보: 시군구(refs) 또는 시도(sido, 서울시 같은 '시' 줄임말) */
    private class Choice(val name: String, val sido: AdminRegions.Sido?, val refs: List<AdminRegions.Sigungu>)

    /** 토큰을 앞에서부터 시도 → 시군구(→ 일반구) → 도로·동 → 번지 → 건물·층 순서로 읽어요. */
    private class Evaluation(private val tokens: List<Token>) {
        private val out = mutableListOf<String>()
        private var score = 0
        private var sido: AdminRegions.Sido? = null
        private var sidoVerified = false
        private var cities: List<AdminRegions.Sigungu> = emptyList()
        private var gus: List<AdminRegions.Sigungu> = emptyList()
        private var pending = 0
        private var firstContent = 0

        fun run(): Reading? {
            var phase = Phase.LEAD
            var numbered = false
            // 줄 첫머리의 우편번호 표시(〒, 우)는 버리고 번호는 그대로 둬요.
            while (firstContent < tokens.size) {
                val t = tokens[firstContent].text.removePrefix("〒")
                if (postalCode.matches(t)) out += t else if (t.isNotEmpty() && t != "우") break
                firstContent++
            }
            var k = firstContent
            loop@ while (k < tokens.size) {
                val raw = tokens[k].text
                val token = tokens[k].trimmed()
                val index = k++
                val t = token.text
                if (t.isEmpty()) continue
                when (phase) {
                    Phase.LEAD, Phase.REGION -> {
                        when (val r = region(token, index)) {
                            is Region.Conflict -> return null
                            is Region.Joined -> continue@loop
                            is Region.Matched -> {
                                // 시도·시군구 사이에 낀 쓰레기(서울 B과 용산구)는 버려요.
                                score -= PENDING_PENALTY * pending
                                pending = 0
                                out += r.output
                                phase = Phase.REGION
                                continue@loop
                            }
                            Region.Dropped -> {
                                score -= DROPPED_PENALTY
                                continue@loop
                            }
                            null -> Unit
                        }
                        when {
                            // 번지가 시도·시군구·도로보다 먼저 나오면 주소 구조가 아니에요.
                            lotNumber.matches(t) -> return null
                            // 시도·시군구 앞의 토큰은 도로·동처럼 보여도 쓰레기로 버려요(子仝: → 자동:).
                            phase == Phase.LEAD -> score -= LEAD_PENALTY
                            isStreet(t) -> {
                                if (pending > 0) return null
                                out += raw
                                phase = Phase.STREET
                            }
                            else -> pending++
                        }
                    }
                    Phase.STREET -> when {
                        isStreet(t) || streetBranch.matches(t) -> out += raw
                        // 띄어 쓴 산 번지(山 24)
                        t == "산" && tokens.getOrNull(k)?.let { lotNumber.matches(trimPunct(it.text)) } == true -> out += raw
                        lotNumber.matches(t) -> {
                            out += raw
                            numbered = true
                            phase = Phase.EXTRA
                        }
                        else -> return null
                    }
                    Phase.EXTRA -> if (isExtra(t)) out += raw else break@loop
                }
            }
            if (!numbered) return null
            if (cities.isEmpty() && !sidoVerified) return null
            score += STREET_POINTS
            if (score < MIN_SCORE) return null
            return Reading(out.joinToString(" ").trimEnd(',', '.', ' '), score)
        }

        private fun region(t: Token, index: Int): Region? {
            if (!Dict.containsHangul(t.text)) return null
            if (t.text in AdminRegions.SIDO_SUFFIXES) return joinSuffix(t.text)
            if (sido == null && cities.isEmpty()) matchSido(t, index)?.let { return it }
            if (gus.isEmpty()) matchSigungu(t, index)?.let { return it }
            return null
        }

        /** 띄어 쓴 시도 끝말(釜山 廣域市)은 앞 줄임말에 이어요. 그 밖의 끝말만 있는 낱말은 지역 이름으로 보지 않아요(廣域市 → 광주시 X). */
        private fun joinSuffix(suffix: String): Region {
            val joined = out.lastOrNull().orEmpty() + suffix
            if (cities.isNotEmpty() || sido?.names?.contains(joined) != true) return Region.Dropped
            out[out.lastIndex] = joined
            return Region.Joined
        }

        private fun matchSido(t: Token, index: Int): Region? {
            val next = exactSigunguAt(index + 1)
            val isSigungu = sigunguName(t) != null
            sidoName(t)?.let { name ->
                val s = AdminRegions.sido(name) ?: return null
                // 광주시처럼 시군구 이름이기도 한데 다음 시군구와 짝이 안 맞으면 시군구로 봐요(경기도 광주시는 아래에서).
                if (isSigungu && next.isNotEmpty() && next.none { it.sido === s }) return null
                setSido(s, EXACT_POINTS, verified = true)
                return Region.Matched(name)
            }
            // 廣州市는 광주광역시(光州)와 독음이 같지만 한자가 경기도 광주시예요.
            if (isSigungu) return null
            if (index == firstContent) {
                prefixSido(t.text)?.let { s ->
                    setSido(s, PREFIX_POINTS, verified = false)
                    return Region.Matched(s.official)
                }
            }
            val suffix = AdminRegions.sidoSuffix(t.text)
            val near = nearSidoNames(t).filter { AdminRegions.sidoSuffix(it) != null }
                .mapNotNull { n -> AdminRegions.sido(n)?.let { n to it } }
            if (suffix == null && near.isEmpty()) return null
            val fitting = if (next.isEmpty()) near else near.filter { (_, s) -> next.any { it.sido === s } }
            if (fitting.isNotEmpty() && fitting.map { it.second }.distinct().size == 1) {
                setSido(fitting[0].second, FIXED_POINTS, verified = true)
                return Region.Matched(fitting[0].first)
            }
            if (suffix != null && near.isEmpty() && next.isNotEmpty()) {
                val owners = next.map { it.sido }.distinct().filter { s -> s.names.any { AdminRegions.sidoSuffix(it) == suffix } }
                if (owners.size == 1) {
                    setSido(owners[0], INFERRED_POINTS, verified = false)
                    return Region.Matched(owners[0].names.first { AdminRegions.sidoSuffix(it) == suffix })
                }
            }
            return Region.Dropped
        }

        /** 첫 토큰이 시도 줄임말 + 쓰레기(서울페라, 서울B과, 서울#케라)면 그 시도 */
        private fun prefixSido(t: String): AdminRegions.Sido? {
            val alias = AdminRegions.shortAliases.firstOrNull { t.startsWith(it) } ?: return null
            val rest = t.substring(alias.length)
            if (rest.isEmpty() || rest.length > 4 || AdminRegions.isName(t)) return null
            if (AdminRegions.leadingNameLength(rest, 0) > 0) return null
            val junk = rest.any { !Dict.isHangul(it) } || rest.last() !in PLACE_ENDINGS
            return if (junk) AdminRegions.sido(alias) else null
        }

        private fun matchSigungu(t: Token, index: Int): Region? {
            sigunguName(t)?.let { name ->
                val fit = AdminRegions.sigungu(name).filter(::fits)
                if (fit.isEmpty()) return Region.Conflict
                take(fit, EXACT_POINTS)
                return Region.Matched(name)
            }
            if (!Dict.isAllHangul(t.text) || AdminRegions.suffixOf(t.text)?.length != 1) return null
            // 시군구를 읽은 뒤에는 일반구가 있는 시의 '…구'만 남았어요. 그 밖의 낱말은 동·도로 이름의 일부일 수 있어서
            // 버리지 않아요(버리면 구로구 신도 | 임동 → 구로구 임동처럼 다른 곳이 돼요).
            if (cities.isNotEmpty() && !(t.text.endsWith('구') && cities.any(AdminRegions::hasGu))) return null
            val next = exactSigunguAt(index + 1)
            val choices = mutableListOf<Choice>()
            for (n in nearSigunguNames(t)) {
                // 일반구는 소속 시를 읽었을 때만 바로잡아요(始興九 → 기흥구 X).
                val refs = AdminRegions.sigungu(n).filter { ref ->
                    fits(ref) && (ref.city == null || cities.isNotEmpty()) && (next.isEmpty() || next.any { follows(ref, it) })
                }
                if (refs.isNotEmpty()) choices += Choice(n, null, refs)
            }
            if (sido == null && cities.isEmpty()) {
                for (n in nearSidoNames(t)) {
                    if (AdminRegions.sidoSuffix(n) != null) continue
                    AdminRegions.sido(n)?.takeIf { s -> next.isEmpty() || next.any { it.sido === s } }?.let { choices += Choice(n, it, emptyList()) }
                }
            }
            if (choices.map { it.name }.distinct().size != 1) return Region.Dropped
            val choice = choices.first()
            if (choice.sido != null) setSido(choice.sido, FIXED_POINTS, verified = true) else take(choice.refs, FIXED_POINTS)
            return Region.Matched(choice.name)
        }

        private fun setSido(s: AdminRegions.Sido, points: Int, verified: Boolean) {
            sido = s
            sidoVerified = verified
            score += points
        }

        private fun take(refs: List<AdminRegions.Sigungu>, points: Int) {
            score += points
            if (sido != null || cities.isNotEmpty()) score += PAIR_POINTS
            if (cities.isEmpty()) cities = refs else gus = refs
        }

        /** 지금까지 읽은 시도·시군구 다음에 [ref]가 올 수 있는지 */
        private fun fits(ref: AdminRegions.Sigungu): Boolean = when {
            cities.isNotEmpty() -> ref.city != null && cities.any { c -> c.city == null && c.name == ref.city && c.sido === ref.sido }
            sido != null -> ref.sido === sido
            else -> true
        }

        /** [ref] 다음에 [next](일반구)가 올 수 있는지 */
        private fun follows(ref: AdminRegions.Sigungu, next: AdminRegions.Sigungu): Boolean =
            ref.city == null && next.city == ref.name && next.sido === ref.sido

        private fun exactSigunguAt(index: Int): List<AdminRegions.Sigungu> =
            tokens.getOrNull(index)?.let { sigunguName(it.trimmed()) }?.let(AdminRegions::sigungu).orEmpty()

        private fun isStreet(t: String): Boolean =
            (roadName.matches(t) || areaName.matches(t)) && !AddressCheck.isNoiseToken(t) && !AdminRegions.isName(t)

        /** 번지 뒤 건물·층·호(가상빌딩, 3층, B1층). 사전에 없는 시도·시군구 꼴 낱말(가공시)은 받지 않아요. */
        private fun isExtra(t: String): Boolean =
            !AddressCheck.isNoiseToken(t) && !latinDigitMix.matches(t) && (t.any { it in '0'..'9' } || t.count(Dict::isHangul) >= 2) &&
                !(Dict.isAllHangul(t) && t.last() in "시군구도" && !AdminRegions.isName(t))
    }
}
