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

    /** 섞인 줄에서 진짜 한자로 볼 다른 인식기 읽기의 최소 신뢰도(v1.3.1, 실측: 西 0.91, 面 0.52, 株 0.50) */
    const val MIXED_HANJA = 0.45f

    /** 한자 옆에 붙은 이 신뢰도 미만의 숫자·기호·영문은 로고·무늬를 잘못 읽은 것으로 보고 빼요(v1.3.1, 실측: 로고 → "0" 0.03). */
    private const val JUNK = 0.2f

    /** 같은 행으로 볼 세로 겹침(낮은 쪽 높이 대비)과 높이 비(v1.3.1) */
    private const val ROW_OVERLAP = 0.6
    private const val ROW_HEIGHT_RATIO = 1.5

    /** 이어 읽을 조각 사이의 최대 간격(글자 높이 배수). 한 글자 조각(넓게 띄운 이름)은 [MAX_LETTER_GAP]까지 이어요. */
    private const val MAX_GAP = 3.0
    private const val MAX_LETTER_GAP = 8.0

    /** 나란히 놓인 조각으로 볼 만큼만 겹쳐도 돼요(글자 높이 배수, 두 인식기의 상자가 조금 어긋나요). */
    private const val SIDE_OVERLAP = 0.3

    /** 줄표·괄호·네모를 잘못 읽었을 수 있는, 획이 단순한 한자(scan의 HanjaText.STROKE_LIKE와 같아요) */
    private const val STROKE_LIKE = "一丨丶丿乀乁乙乚亅二三十口囗冂凵匚厂卜工人入八丁七亠冖"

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

    /**
     * 글자와 글자마다의 신뢰도(모르면 null).
     * [breaks]는 띄어 쓴 조각을 이은 낱말에서 원래 띄어쓰기가 있던 자리예요(李 度 允 → 1, 2). 읽은 글에도 그 자리를 띄워요.
     */
    private class Word(val text: String, val confidence: List<Float?>, val breaks: List<Int> = emptyList())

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
    fun hangulRow(line: OcrLine, minConfidence: Float = MIN_ROW_CONFIDENCE, emailIds: List<String> = emptyList()): Row? {
        val out = mutableListOf<String>()
        val used = mutableListOf<Float>()
        var afterTitle = false
        for (word in rowWords(line)) {
            val hanja = word.text.indices.filter { HanjaHangul.isHanja(word.text[it]) }
            if (hanja.isEmpty()) {
                out += word.text
                afterTitle = false
                continue
            }
            // 메일 아이디로 확인되는 한자 이름은 신뢰도가 조금 낮아도 쓰고, 뒤에 붙은 서명·무늬 글자는 빼요(v1.3.2).
            val confirmed = confirmedName(word, emailIds)
            if (confirmed != null) {
                used += confirmed.second
                out += confirmed.first
                afterTitle = false
                continue
            }
            val confidence = hanja.map { word.confidence[it] ?: 0f }
            val mean = confidence.average()
            val read = readWord(word.text)
            // 직함 바로 뒤의 이름(代表理事 金佳藍)은 자리가 근거라서, 회사 모양 낱말처럼 조금 낮은 신뢰도도 받아요(v1.3.1).
            val shaped = isShaped(word.text, read) || afterTitle && nameReading(word.text) != null
            afterTitle = word.text.all(HanjaHangul::isHanja) && titleReading(word.text) != null && mean >= minConfidence
            if (mean < minConfidence && !(mean >= MIN_SHAPED_CONFIDENCE && shaped)) continue
            used += confidence
            out += spaced(read, word)
        }
        if (used.size < 2) return null
        return Row(out.joinToString(" "), used.average().toFloat())
    }

    /**
     * 이은 낱말을 읽은 글에 원래 띄어쓰기를 되살려요(이도윤 → 이 도 윤). 성씨 독음(金 → 김)은 이은 낱말로 정하고, 띄어 쓴 이름이라는
     * 단서는 이름을 고를 때 쓰도록 남겨요. 글자 수가 달라지는 읽기(㈱ → (주))에는 되살리지 않아요.
     */
    private fun spaced(read: String, word: Word): String {
        if (word.breaks.isEmpty() || read.length != word.text.length) return read
        val out = StringBuilder(read.length + word.breaks.size)
        for (i in read.indices) {
            if (i in word.breaks) out.append(' ')
            out.append(read[i])
        }
        return out.toString()
    }

    /**
     * 줄을 읽을 낱말로 나눠요(v1.3.1).
     * 1. 한자 옆의 자신 없는 숫자·기호·영문(로고를 읽은 "0")을 빼요.
     * 2. 직함과 이름이 붙어 읽힌 낱말을 나눠요(代表李 → 代表, 李).
     * 3. 띄어 쓴 한자 한 글자들을 이어요(李 度 允 → 李度允). 한 글자(성씨) 뒤에 직함이 아닌 짧은 한자 낱말이 오면 그것도
     *    이어요(金 佳藍 → 金佳藍, 직함을 떼고 남은 성씨 포함).
     */
    private fun rowWords(line: OcrLine): List<Word> {
        val split = words(line).map(::withoutJunk).filter { it.text.isNotEmpty() }.flatMap(::splitTitle)
        val joined = mutableListOf<Word>()
        var i = 0
        while (i < split.size) {
            var j = i
            while (j < split.size && isSingleHanja(split[j])) j++
            val next = split.getOrNull(i + 1)
            when {
                j - i >= 2 -> {
                    val run = split.subList(i, j)
                    joined += Word(run.joinToString("") { it.text }, run.flatMap { it.confidence }, (1 until run.size).toList())
                    i = j
                }
                isSingleHanja(split[i]) && next != null && next.text.length in 1..3 && next.text.all(HanjaHangul::isHanja) &&
                    titleReading(next.text) == null -> {
                    joined += Word(split[i].text + next.text, split[i].confidence + next.confidence, listOf(1))
                    i += 2
                }
                else -> {
                    joined += split[i]
                    i++
                }
            }
        }
        return joined
    }

    private fun isSingleHanja(word: Word): Boolean = word.text.length == 1 && HanjaHangul.isHanja(word.text[0])

    private fun withoutJunk(word: Word): Word {
        if (word.text.none(HanjaHangul::isHanja)) return word
        val keep = word.text.indices.filter { i ->
            HanjaHangul.isHanja(word.text[i]) || word.text[i] in "()㈱" || (word.confidence[i] ?: 1f) >= JUNK
        }
        if (keep.size == word.text.length) return word
        return Word(keep.map { word.text[it] }.joinToString(""), keep.map { word.confidence[it] })
    }

    /** 직함으로 시작하는 한자 낱말을 직함과 나머지로 나눠요(代表李 → 代表, 李). 낱말 전체가 직함이면 그대로예요. */
    private fun splitTitle(word: Word): List<Word> {
        val text = word.text
        if (text.length < 3 || !text.all(HanjaHangul::isHanja) || titleReading(text) != null) return listOf(word)
        for (end in text.length - 1 downTo 2) {
            if (titleReading(text.substring(0, end)) == null) continue
            return listOf(
                Word(text.substring(0, end), word.confidence.subList(0, end)),
                Word(text.substring(end), word.confidence.subList(end, text.length)),
            )
        }
        return listOf(word)
    }

    /**
     * 한자와 한글이 섞인 줄(西面가상 누리(株))을 두 인식기의 읽기로 합쳐요(v1.3.1). 합칠 수 없으면 null이에요.
     * 한국어 인식기는 한글만 읽고 한자는 빠뜨리며, 글자 상자가 빠뜨린 한자 자리까지 늘어나서 위치로는 짝지을 수 없어요.
     * 다른 인식기는 글자를 빠짐없이 차례대로 읽지만 한글은 엉뚱한 글자로 읽어요. 그래서 다른 인식기 읽기에서 자신 있게 읽은
     * 한자([MIXED_HANJA] 이상)와 그 법인 표시 괄호는 그대로 두고, 남은 자리에 한국어가 읽은 글자를 차례로 넣어요.
     * 남은 자리 수와 한국어 글자 수(괄호 제외)가 꼭 같을 때만 합쳐요. 돌려주는 줄의 첫 후보가 합친 읽기이고, 한국어 글자의
     * 신뢰도는 null이에요.
     */
    fun mixedReading(line: OcrLine): OcrLine? {
        val chinese = line.alternatives.firstOrNull() ?: return null
        val confidences = line.alternativeConfidences.firstOrNull()?.takeIf { it.size == chinese.length } ?: return null
        val korean = line.text
        if (korean.count(Dict::isHangul) < 2) return null
        val keep = BooleanArray(chinese.length) { i ->
            HanjaHangul.isHanja(chinese[i]) && chinese[i] !in STROKE_LIKE && (confidences[i] ?: 0f) >= MIXED_HANJA
        }
        if (keep.none { it }) return null
        for (i in chinese.indices) {
            if (!keep[i] || chinese[i] != '株') continue
            if (chinese.getOrNull(i - 1) == '(') keep[i - 1] = true
            if (chinese.getOrNull(i + 1) == ')') keep[i + 1] = true
        }
        val slots = chinese.indices.filter { !keep[it] && !chinese[it].isWhitespace() }
        val letters = korean.indices.filter { !korean[it].isWhitespace() && korean[it] !in "()（）" }
        if (slots.size != letters.size) return null
        val text = StringBuilder()
        val merged = mutableListOf<Float?>()
        var next = 0
        for (i in chinese.indices) {
            if (keep[i]) {
                text.append(chinese[i])
                merged += confidences[i]
            } else if (!chinese[i].isWhitespace()) {
                val k = letters[next++]
                // 한국어에서 앞에 띄어쓰기가 있던 글자는 띄어 써요.
                if (k > 0 && korean[k - 1].isWhitespace() && text.isNotEmpty() && text.last() != ' ') {
                    text.append(' ')
                    merged += null
                }
                text.append(korean[k])
                merged += null
            }
        }
        return line.copy(alternatives = listOf(text.toString()), alternativeConfidences = listOf(merged))
    }

    /**
     * 같은 높이에 나란히 있는 한자 조각을 왼쪽부터 이어요(v1.3.1). 넓게 띄운 이름(代表李 度 允)이나 가운데 작은 글자가 낀
     * 회사(假想 가운데 작은 글자 物産)는 인식기가 여러 조각으로 읽어요. 세로로 [ROW_OVERLAP] 이상 겹치고 높이가 비슷하며, 사이 간격이
     * 글자 높이의 [MAX_GAP]배(한 글자 조각은 [MAX_LETTER_GAP]배) 이내인 조각만 잇고, 이은 조각 사이는 한 칸 띄워요.
     * @return 이은 조각들의 순번(왼쪽부터)과 이은 줄. 위치를 모르는 조각은 혼자예요.
     */
    fun joinFragments(lines: List<OcrLine>): List<Pair<List<Int>, OcrLine>> {
        val groups = mutableListOf<MutableList<Int>>()
        for (i in lines.indices.sortedBy { lines[it].left }) {
            val line = lines[i]
            val group = if (line.height <= 0) null else groups.firstOrNull { group -> canJoin(lines[group.last()], line) }
            if (group != null) group += i else groups += mutableListOf(i)
        }
        return groups.map { group -> group.toList() to joined(group.map(lines::get)) }
    }

    /**
     * 두 조각을 이을지. 나란히 놓여야 하고(겹치거나 위아래로 놓인 조각은 잇지 않아요), 직함 조각은 잇지 않아요.
     * 두 글자 이상인 조각끼리는 회사 이름이 업종 끝말과 나뉜 경우(假想 … 物産)만 이어요. 회사와 이름·직함이 한 줄에
     * 나란히 있어도 따로 두려고요.
     */
    private fun canJoin(left: OcrLine, right: OcrLine): Boolean {
        if (left.height <= 0 || right.height <= 0) return false
        val low = minOf(left.height, right.height)
        if (right.left < left.right - SIDE_OVERLAP * low) return false
        val overlap = minOf(left.bottom, right.bottom) - maxOf(left.top, right.top)
        if (overlap < ROW_OVERLAP * low || maxOf(left.height, right.height) > ROW_HEIGHT_RATIO * low) return false
        val leftText = left.alternatives.firstOrNull().orEmpty()
        val rightText = right.alternatives.firstOrNull().orEmpty()
        if (isTitleText(leftText) || isTitleText(rightText)) return false
        val gap = right.left - left.right
        if (isSingleLetter(leftText) || isSingleLetter(rightText)) return gap <= MAX_LETTER_GAP * low
        return gap <= MAX_GAP * low && endsWithBusinessWord(rightText) && !endsWithBusinessWord(leftText)
    }

    private fun isSingleLetter(text: String): Boolean = text.count { it.isLetterOrDigit() } == 1

    private fun isTitleText(text: String): Boolean {
        val hanja = text.filter(HanjaHangul::isHanja)
        return hanja.isNotEmpty() && hanja.length == text.count { it.isLetterOrDigit() } && titleReading(hanja) != null
    }

    /** 한자 독음이 업종 끝말(공업사, 상사 …)로 끝나는지. 끝말 하나뿐인 조각(物産)도 돼요. */
    private fun endsWithBusinessWord(text: String): Boolean {
        val read = HanjaHangul.toHangul(text.filter(HanjaHangul::isHanja))
        return read.isNotEmpty() && Dict.BUSINESS_SUFFIXES.any(read::endsWith)
    }

    private fun joined(parts: List<OcrLine>): OcrLine {
        if (parts.size == 1) return parts[0]
        val text = StringBuilder()
        val confidences = mutableListOf<Float?>()
        for ((n, part) in parts.withIndex()) {
            val alternative = part.alternatives.firstOrNull().orEmpty()
            if (n > 0) {
                text.append(' ')
                confidences += null
            }
            text.append(alternative)
            confidences += part.alternativeConfidences.firstOrNull()?.takeIf { it.size == alternative.length } ?: List(alternative.length) { null }
        }
        return OcrLine(
            text = "", left = parts.minOf { it.left }, top = parts.minOf { it.top }, right = parts.maxOf { it.right },
            bottom = parts.maxOf { it.bottom }, alternatives = listOf(text.toString()), alternativeConfidences = listOf(confidences),
        )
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
        val family = familyReading(hanja, compound) ?: return null
        val full = family + HanjaHangul.toHangul(hanja.substring(surname))
        return full.takeIf { Dict.koreanNameScore(it) >= 3 }
    }

    /** 성씨 독음(金 → 김, 李 → 이, 南宮 → 남궁). 성씨가 아니면 null이에요. */
    private fun familyReading(hanja: String, compound: String?): String? = when {
        compound != null -> HanjaHangul.toHangul(compound)
        hanja[0] in SURNAMES -> (SURNAME_READINGS[hanja[0]] ?: HanjaHangul.reading(hanja[0])?.let(HanjaHangul::initialSound))?.toString()
        else -> null
    }

    /**
     * 메일 아이디에 이름 글자의 로마자가 있으면(韓勳 + hoon7@ → 훈 hoon) 그 길이까지를 이름으로 읽어요(v1.3.2).
     * 두 글자 이름(성 + 한 글자)도 돼요. 성씨는 자신 있게([MIN_CONFIDENCE]) 읽었어야 하고, 이름까지의 평균은
     * [MIN_SHAPED_CONFIDENCE] 이상이어야 해요. 뒤에 남은 글자(서명·무늬)는 버려요.
     * @return 한글 이름과 쓴 글자의 신뢰도
     */
    private fun confirmedName(word: Word, emailIds: List<String>): Pair<String, List<Float>>? {
        val text = word.text
        if (emailIds.isEmpty() || text.length !in 2..4 || !text.all(HanjaHangul::isHanja)) return null
        val compound = COMPOUND_SURNAMES.firstOrNull(text::startsWith)
        val surname = compound?.length ?: 1
        if (text.length <= surname || (0 until surname).any { (word.confidence[it] ?: 0f) < MIN_CONFIDENCE }) return null
        val family = familyReading(text, compound) ?: return null
        val ids = emailIds.map { id -> id.lowercase().filter { it in 'a'..'z' } }.filter { it.length >= 3 }
        for (end in minOf(text.length, surname + 2) downTo surname + 1) {
            val given = HanjaHangul.toHangul(text.substring(surname, end))
            if (given.length != end - surname || !Dict.isAllHangul(given) || ids.none { romanIn(it, given, family) }) continue
            val confidence = (0 until end).map { word.confidence[it] ?: 0f }
            if (confidence.average() < MIN_SHAPED_CONFIDENCE) continue
            return family + given to confidence
        }
        return null
    }

    /**
     * 메일 아이디(영문자만)에 이름 글자의 로마자가 있는지. 한 글자 이름은 세 글자 이상 로마자이고, 그 뒤에 남은 글자가 한 글자 이하이거나
     * 성씨 로마자일 때만이에요("hoon7", "hoon.han"의 훈은 되고, "hoonmin"의 훈은 뒤에 다른 음절이 있어 세 글자 이름일 수 있으니 안 돼요).
     */
    private fun romanIn(id: String, given: String, family: String): Boolean = when (given.length) {
        1 -> RomanNames.variants(given[0]).keys.filter { it.length >= 3 }.any { roman ->
            generateSequence(id.indexOf(roman)) { at -> id.indexOf(roman, at + 1).takeIf { it >= 0 } }
                .takeWhile { it >= 0 }
                .any { at -> id.substring(at + roman.length).let { rest -> rest.length <= 1 || rest in RomanNames.surnameForms(family) } }
        }
        2 -> RomanNames.containsRomanOf(id, given)
        else -> false
    }

    private fun isSure(word: Word, range: IntRange): Boolean = range.all { (word.confidence[it] ?: 0f) >= MIN_CONFIDENCE }
}
