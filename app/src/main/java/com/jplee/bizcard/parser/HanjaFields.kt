package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.parser.ParserDictionaries as Dict

/**
 * 한자로 인쇄한 이름·회사·부서·직함을 한국 한자음으로 읽어요(v1.1). 예: 金佳藍 → 김가람, 代表理事 → 대표이사,
 * 株式會社假想商事 → 주식회사가상상사.
 *
 * 한국어 인식기는 한자를 읽지 못해서, 한자뿐인 줄은 통째로 빠뜨리거나 엉뚱한 글자로 읽어요. 여기서는 다른 인식기의 읽기
 * ([OcrLine.alternatives]의 첫 후보)만 보고, 한국어 결과에서 찾은 값은 절대 바꾸지 않아요. 파서가 비어 있는 칸만 채워요.
 *
 * 목록으로 확인할 수 있는 낱말(직함, 주식회사 같은 법인 표시, 부서·회사 끝말)은 그대로 믿고, 확인할 수 없는 글자(이름,
 * 상호의 나머지)는 모두 [MIN_CONFIDENCE] 이상으로 읽었을 때만 써요. 인식기가 한글을 한자로 잘못 읽은 글자는 대부분 이보다
 * 낮아서(실측 93%) 한글 줄을 한자로 착각하지 않아요.
 */
internal object HanjaFields {

    /** 목록으로 확인할 수 없는 글자의 최소 신뢰도 */
    const val MIN_CONFIDENCE = 0.5f

    /**
     * 한자 줄을 한글로 읽어 다른 줄과 함께 이름·회사 후보로 비교할 때, 낱말마다 한자 글자의 평균 신뢰도가 넘어야 하는 값(v1.3).
     * 붓글씨 글꼴은 맞게 읽은 글자도 신뢰도가 낮아서 글자마다 보지 않고 평균을 봐요. 실제 명함 216장에서 진짜 한자 이름·회사
     * 묶음은 9개 중 7개가 이 값 이상이었고, 한글을 한자로 잘못 읽은 묶음은 760개 중 11개였어요.
     */
    const val MIN_ROW_CONFIDENCE = 0.4f

    /**
     * 회사로 읽히는 낱말(업종 끝말·법인 표시)은 평균 신뢰도가 이만큼만 넘어도 써요(v1.3). 이름은 확인할 목록이 없어서
     * [MIN_ROW_CONFIDENCE]를 넘어야 해요(낮은 신뢰도로 읽은 이름은 빈칸보다 틀린 값이 되기 쉬워요).
     */
    const val MIN_SHAPED_CONFIDENCE = 0.25f

    /** 한국어 인식기가 이보다 자신 없게 읽은 줄은, 다른 인식기가 한자로 읽었으면 한자 줄로 봐요(v1.3). */
    const val GARBLED_KOREAN = 0.6f

    /** 한자 줄로 볼 때 한자가 차지해야 하는 비율(괄호 법인 표시는 빼고 셈) */
    private const val HANJA_SHARE = 0.6

    /** 한국어 인식기가 이보다 많이 한글로 읽은 줄은 한자 줄로 보지 않아요. */
    private const val MAX_HANGUL_SHARE = 0.3

    /** 같은 말인지 비교할 때 빼는 법인 표시 */
    private val markerWords = Regex("""주식회사|유한회사|[(（]\s*[주유]\s*[)）]|㈜|㈱""")

    /** 한자 성씨(자주 쓰는 순). 뒷부분은 중국 글꼴에서 코드가 다른 같은 글자예요. */
    private const val SURNAMES =
        "金李朴崔鄭姜趙尹張林韓吳徐申權黃安宋柳全洪高文梁孫裵白曺許南沈劉盧河田丁郭成車兪具禹朱羅任辛閔陳池嚴元蔡千方楊孔玄康咸" +
            "卞魯廉邊呂秋都愼石蘇薛宣周吉延馬魏表明奇房潘王琴玉陸印孟諸牟卓鞠余殷片龍芮丘奉慶程史夫皮葛甘太賓景杜左" +
            "呉黄裴俞曹慎"

    /** 대표 독음과 다르게 읽는 성씨 */
    private val SURNAME_READINGS = mapOf('金' to '김', '沈' to '심', '車' to '차')

    private val COMPOUND_SURNAMES = listOf("皇甫", "南宮", "鮮于", "獨孤", "諸葛", "司空", "西門", "東方")

    /** 법인 표시(한자) */
    private val COMPANY_MARKERS = listOf("株式會社", "有限會社", "財團法人", "社團法人", "(株)", "㈱")

    class Fields(val name: String = "", val company: String = "", val department: String = "", val title: String = "")

    /** 글자와 글자마다의 신뢰도(모르면 null) */
    private class Word(val text: String, val confidence: List<Float?>)

    /**
     * 한국어 글자가 있지만 실제로는 한자만 인쇄된 줄인지: 첫 후보가 두 글자 이상의 한자뿐이고 모두 [MIN_CONFIDENCE] 이상이에요.
     * 이런 줄의 한국어 글자는 엉뚱한 글자라서 이름·회사로 쓰지 않아요.
     */
    fun isHanjaOnly(line: OcrLine): Boolean {
        val words = words(line)
        return words.isNotEmpty() && words.sumOf { it.text.length } >= 2 &&
            words.all { w -> w.text.indices.all { HanjaHangul.isHanja(w.text[it]) && (w.confidence[it] ?: 0f) >= MIN_CONFIDENCE } }
    }

    /**
     * 한자 주소처럼 보이지만 공식 지명과 맞지 않아 주소로 쓰지 못한 줄인지: 한국어 글자와 후보에 모두 번지 숫자가 있고,
     * 후보가 행정 단위 두 가지 이상을 포함한 한자 네 글자 이상이에요. 이런 줄의 한국어 글자는 부서·회사로 쓰지 않아요.
     * 숫자는 한국어 인식기도 잘 읽어서, 한국어 글자에 숫자가 없는 이름·회사 줄은 후보가 어떻든 그대로 써요.
     */
    fun isUnreadAddress(line: OcrLine): Boolean = line.text.any { it in '0'..'9' } && line.alternatives.any { text ->
        text.any { it in '0'..'9' } && text.count(HanjaHangul::isHanja) >= 4 &&
            text.filter { it in HanjaHangul.ADMIN_UNITS }.toSet().size >= 2
    }

    /**
     * 한자로 인쇄한 줄인지(v1.3): [isHanjaOnly]이거나, 한국어 인식기가 한글을 거의 읽지 못한(한글 [MAX_HANGUL_SHARE] 이하,
     * 신뢰도 [GARBLED_KOREAN] 미만) 줄인데 첫 후보의 글자 대부분([HANJA_SHARE])이 한자예요.
     * 한글을 읽어 낸 줄은 그대로 둬요. 한국어 인식기는 한글을 더 정확하게 읽어요.
     */
    fun isHanjaLine(line: OcrLine): Boolean {
        if (isHanjaOnly(line)) return true
        val korean = line.text.count { !it.isWhitespace() }
        if (korean > 0 && ((line.confidence ?: 1f) >= GARBLED_KOREAN || line.text.count(Dict::isHangul) > korean * MAX_HANGUL_SHARE)) {
            return false
        }
        val words = words(line)
        // 법인 표시의 괄호((株), ㈱)는 세지 않고, 그 밖의 글자도 한자가 대부분이면 함께 있어도 돼요.
        val letters = words.sumOf { w -> w.text.count { it !in "()㈱" } }
        val confidence = words.flatMap { w -> w.text.indices.filter { HanjaHangul.isHanja(w.text[it]) }.map { w.confidence[it] ?: 0f } }
        return confidence.size >= 2 && confidence.size >= letters * HANJA_SHARE && confidence.average() >= MIN_SHAPED_CONFIDENCE
    }

    /** 한국 한자음으로 읽은 줄과, 읽는 데 쓴 한자 글자의 평균 신뢰도 */
    class Row(val text: String, val confidence: Float)

    /**
     * 한자로 인쇄한 줄을 한국 한자음으로 읽어요(v1.3). 이름·회사를 고를 때 다른 줄과 같은 기준으로 비교해요.
     * 낱말마다 직함 사전에 있으면 직함으로(代表理事 → 대표이사), 법인 표시는 주식회사·(주)로, 회사·부서 끝말로 끝나면 독음으로,
     * 성씨와 이름 글자면 이름으로(金佳藍 → 김가람), 그 밖의 한자는 독음으로 읽어요. 숫자·영문은 그대로 둬요.
     * 한자 글자의 평균 신뢰도가 [minConfidence]보다 낮은 낱말은 빼요. 쓸 수 있는 한자가 두 글자도 안 되면 null이에요.
     */
    fun hangulRow(line: OcrLine, minConfidence: Float = MIN_ROW_CONFIDENCE): Row? {
        val out = mutableListOf<String>()
        val used = mutableListOf<Float>()
        for (word in words(line)) {
            val hanja = word.text.indices.filter { HanjaHangul.isHanja(word.text[it]) }
            if (hanja.isEmpty()) {
                out += word.text
                continue
            }
            val confidence = hanja.map { word.confidence[it] ?: 0f }
            val mean = confidence.average()
            val read = readWord(word.text)
            if (mean < minConfidence && !(mean >= MIN_SHAPED_CONFIDENCE && isShaped(word.text, read))) continue
            used += confidence
            out += read
        }
        if (used.size < 2) return null
        return Row(out.joinToString(" "), used.average().toFloat())
    }

    /** 회사로 읽히는 낱말인지: 법인 표시가 있거나 업종 끝말로 끝나요. */
    private fun isShaped(hanja: String, read: String): Boolean =
        COMPANY_MARKERS.any { hanja.startsWith(it) || hanja.endsWith(it) } ||
            Dict.BUSINESS_SUFFIXES.any { read.endsWith(it) && read.length > it.length }

    /**
     * 한자 줄을 읽은 글([reading])이 한글로 읽은 줄([hangul])과 같은 말인지(v1.3). 법인 표시를 뺀 한글로 비교해요.
     * 같은 이름·회사를 한글과 한자로 함께 적은 명함에서는 붓글씨 한자를 잘못 읽기 쉬워서, 한글 줄을 믿어요.
     * - 세 글자 이상: 길이가 같거나 세 글자까지 긴 한글 줄과 같은 자리에 절반 이상 같은 글자가 있어요.
     * - 두 글자: 두 글자인 한글 줄과 한 글자 이상 같아요(직함·부서 낱말은 빼요).
     */
    fun echoes(reading: String, hangul: String): Boolean {
        val r = reading.replace(markerWords, "").filter(Dict::isHangul)
        val h = hangul.replace(markerWords, "").filter(Dict::isHangul)
        if (r.length < 2 || h.length < r.length || h.length > r.length + if (r.length == 2) 0 else 3) return false
        if (r.length == 2 && (Dict.isTitleToken(h) || Dict.isDeptToken(h))) return false
        val best = (0..h.length - r.length).maxOf { shift -> r.indices.count { r[it] == h[shift + it] } }
        return best * 2 >= r.length
    }

    /** 낱말 하나를 읽어요(신뢰도는 보지 않아요). */
    private fun readWord(text: String): String {
        val plain = text.all(HanjaHangul::isHanja)
        if (plain) titleReading(text)?.let { return it }
        val marker = COMPANY_MARKERS.firstOrNull { text.startsWith(it) || text.endsWith(it) }
        if (marker != null) {
            val atStart = text.startsWith(marker)
            val body = if (atStart) text.substring(marker.length) else text.substring(0, text.length - marker.length)
            val markerText = if (marker == "㈱" || marker == "(株)") "(주)" else HanjaHangul.toHangul(marker)
            val read = HanjaHangul.toHangul(body)
            return if (atStart) markerText + read else read + markerText
        }
        val read = HanjaHangul.toHangul(text)
        if (!plain || Dict.BUSINESS_SUFFIXES.any { read.endsWith(it) && read.length > it.length } || Dict.isDeptToken(read)) return read
        return nameReading(text) ?: read
    }

    /** 한자 줄들에서 찾은 값. 같은 칸은 글자가 큰 줄(이름)·앞 줄(그 밖)이 먼저예요. 못 찾은 칸은 ""예요. */
    fun read(lines: List<OcrLine>): Fields {
        var name = ""
        var nameHeight = -1
        var company = ""
        var department = ""
        var title = ""
        for (line in lines) {
            for (word in words(line)) {
                val asTitle = title(word)
                val asCompany = company(word)
                val asDepartment = department(word)
                val asName = name(word)
                when {
                    asTitle != null -> if (title.isEmpty()) title = asTitle
                    asCompany != null -> if (company.isEmpty()) company = asCompany
                    asDepartment != null -> if (department.isEmpty()) department = asDepartment
                    asName != null && line.height > nameHeight -> {
                        name = asName
                        nameHeight = line.height
                    }
                }
            }
        }
        return Fields(name, company, department, title)
    }

    /** 첫 후보를 낱말로 나눠요. 장식 기호는 떼고, 띄어 쓴 한 글자들(金 佳 藍)은 한 낱말로 이어요. */
    private fun words(line: OcrLine): List<Word> {
        val text = line.alternatives.firstOrNull() ?: return emptyList()
        val known = line.alternativeConfidences.firstOrNull()?.takeIf { it.size == text.length } ?: List(text.length) { null }
        val words = mutableListOf<Word>()
        var i = 0
        while (i < text.length) {
            if (!isWordChar(text[i])) {
                i++
                continue
            }
            var j = i
            while (j < text.length && isWordChar(text[j])) j++
            words += Word(text.substring(i, j), known.subList(i, j))
            i = j
        }
        if (words.size in 2..4 && words.all { it.text.length == 1 && HanjaHangul.isHanja(it.text[0]) }) {
            return listOf(Word(words.joinToString("") { it.text }, words.flatMap { it.confidence }))
        }
        return words
    }

    private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c in "()㈱"

    /**
     * 직함 사전에 있는 낱말이면 직함이에요(사전으로 확인하므로 신뢰도는 보지 않아요).
     * 대표이사·전무이사는 두 낱말이 합쳐진 말이라 理事를 새 낱말로 읽어요(代表理事 → 대표이사, 대표리사 X).
     */
    private fun title(word: Word): String? {
        if (!word.text.all(HanjaHangul::isHanja)) return null
        return titleReading(word.text)
    }

    private fun titleReading(hanja: String): String? =
        HanjaHangul.toHangul(hanja.replace("理事", " 理事")).replace(" ", "").takeIf(Dict::isTitleToken)

    /** 법인 표시가 있거나 회사 끝말(상사, 물산 …)로 끝나면 회사예요. 표시·끝말이 아닌 글자는 자신 있게 읽었어야 해요. */
    private fun company(word: Word): String? {
        val marker = COMPANY_MARKERS.firstOrNull { word.text.startsWith(it) || word.text.endsWith(it) }
        val body = if (marker == null) word.text.indices else {
            if (word.text.startsWith(marker)) marker.length until word.text.length else 0 until word.text.length - marker.length
        }
        val bodyText = word.text.substring(body)
        if (bodyText.isEmpty() || !bodyText.all(HanjaHangul::isHanja)) return null
        val read = HanjaHangul.toHangul(bodyText)
        val suffix = Dict.COMPANY_NAME_SUFFIXES.filter { read.endsWith(it) && read.length > it.length }.maxByOrNull { it.length }
        if (marker == null && suffix == null) return null
        if (!isSure(word, body.first until body.last + 1 - (suffix?.length ?: 0))) return null
        // 법인 표시 뒤에서 새 낱말이 시작되므로 따로 읽어요(株式會社龍山商事 → 주식회사용산상사).
        val markerText = marker?.let { if (it == "㈱" || it == "(株)") "(주)" else HanjaHangul.toHangul(it) }.orEmpty()
        return if (marker != null && word.text.startsWith(marker)) markerText + read else read + markerText
    }

    /** 부서 끝말(부, 팀, 실 …)로 끝나는 낱말이면 부서예요. 끝 글자가 아닌 글자는 자신 있게 읽었어야 해요. */
    private fun department(word: Word): String? {
        if (word.text.length < 3 || !word.text.all(HanjaHangul::isHanja)) return null
        val read = HanjaHangul.toHangul(word.text)
        return read.takeIf { Dict.isDeptToken(it) && name(word) == null && isSure(word, 0 until word.text.length - 1) }
    }

    /** 성씨와 두 글자 이름이면 이름이에요. 이름은 확인할 목록이 없어서 모든 글자를 자신 있게 읽었어야 해요. */
    private fun name(word: Word): String? {
        if (!isSure(word, word.text.indices)) return null
        return nameReading(word.text)
    }

    /** 성씨(金 → 김)와 두 글자 이름이면 한글 이름이에요(신뢰도는 보지 않아요). */
    private fun nameReading(hanja: String): String? {
        val compound = COMPOUND_SURNAMES.firstOrNull(hanja::startsWith)
        val surname = compound?.length ?: 1
        if (hanja.length != surname + 2 || !hanja.all(HanjaHangul::isHanja)) return null
        val family = when {
            compound != null -> HanjaHangul.toHangul(compound)
            hanja[0] in SURNAMES -> (SURNAME_READINGS[hanja[0]] ?: HanjaHangul.reading(hanja[0])?.let(HanjaHangul::initialSound))?.toString()
            else -> null
        } ?: return null
        val full = family + HanjaHangul.toHangul(hanja.substring(surname))
        return full.takeIf { Dict.koreanNameScore(it) >= 3 }
    }

    private fun isSure(word: Word, range: IntRange): Boolean = range.all { (word.confidence[it] ?: 0f) >= MIN_CONFIDENCE }
}
