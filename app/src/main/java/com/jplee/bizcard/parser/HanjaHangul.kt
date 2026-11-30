package com.jplee.bizcard.parser

/**
 * 한자 → 한글 독음 변환 (국내 주소용). 순수 Kotlin이에요: 독음표를 Java 리소스로 읽어서 JVM 단위 테스트와 기기에서 같게 동작해요.
 *
 * 한자의 글자 모양은 중국어 인식기가 알아보지만, 읽는 방법은 늘 한국식이에요. 인식기가 간체자나 일본 신자체로 내놓아도
 * 한국 한자음으로 읽어요(广州市 → 광주시, 蚕室洞 → 잠실동). 간체자가 한국에서 드물게 쓰는 다른 한자와 모양이 같은 경우는
 * 독음표를 만들 때 한국에서 쓰는 글자의 독음을 앞에 둬요(GenerateHanjaTable).
 *
 * - 독음표: `com/jplee/bizcard/parser/hanja_hangul.tsv` (Unicode Unihan에서 생성, 출처·라이선스는 같은 폴더의
 *   hanja_hangul_LICENSE.txt). 범위는 U+4E00–U+9FFF, U+F900–U+FAFF예요. 표에 없는 글자는 바꾸지 않아요.
 * - 두음법칙: 낱말 첫머리의 ㄹ·ㄴ을 바꿔요(論峴洞 → 논현동, 龍山區 → 용산구, 麗水市 → 여수시, 女 → 여).
 *   낱말 첫머리는 줄 처음, 공백·문장부호 뒤, 시도 줄임말 뒤(서울龍山區), 그리고 지명을 끝내는 행정 단위 다음이에요([isUnitBoundary]).
 *   단, 지명 끝에 붙은 행정 단위 글자 자체(… 路, … 里)에는 적용하지 않아요.
 * - 모음이나 ㄴ 받침 뒤의 렬·률은 열·율로 써요(한글 맞춤법 제11항 붙임 1).
 * - 지명에서 독음이 갈리는 다음자는 [WORD_READINGS]로 먼저 바꿔요(金浦 → 김포, 그 밖의 金 → 금).
 * - 한자 숫자 + 街·層은 숫자로 바꿔요(乙支路二街 → 을지로2가, 三層 → 3층).
 */
internal object HanjaHangul {

    private const val RESOURCE = "/com/jplee/bizcard/parser/hanja_hangul.tsv"
    private const val MAIN_START = 0x4E00
    private const val MAIN_END = 0x9FFF
    private const val COMPAT_START = 0xF900
    private const val COMPAT_END = 0xFAFF
    private const val MAIN_SIZE = MAIN_END - MAIN_START + 1

    /**
     * 지명에서 대표 독음과 다르게 읽는 낱말. 길이가 긴 것부터 맞춰요. 간체로 들어온 꼴도 함께 둬요(保宁, 郁陵).
     * - 金은 대표 독음이 '금'이고, 김으로 읽는 지명만 여기에 둬요.
     * - 寧은 대표 독음 '녕'(창녕)이지만 보령·의령·회령은 '령'이에요.
     * - 串은 대표 독음 '곶'(월곶, 호미곶)이지만 서울 석관동은 '관', 磻은 대표 독음 '반'이지만 서울 녹번동은 '번'이에요.
     * - 郁(욱)은 한국에서도 쓰는 글자라 독음표를 바꾸지 않고, 鬱(울)의 간체자로 쓰인 울릉만 여기에 둬요.
     */
    val WORD_READINGS: Map<String, String> = linkedMapOf(
        "金良場" to "김량장", "金良场" to "김량장",
        "金浦" to "김포", "金泉" to "김천", "金海" to "김해", "金堤" to "김제", "金化" to "김화", "金寧" to "김녕", "金宁" to "김녕",
        "保寧" to "보령", "保宁" to "보령", "宜寧" to "의령", "宜宁" to "의령", "會寧" to "회령", "会宁" to "회령",
        "智異" to "지리", "智异" to "지리", "郁陵" to "울릉",
        "陜川" to "합천", "陝川" to "합천", "陕川" to "합천",
        "石串" to "석관", "碌磻" to "녹번", "車岩" to "차암", "车岩" to "차암",
    )

    /** 지명 끝에 붙는 행정 단위 한자. 낱말이 여기서 끝나는지는 [isUnitBoundary]가 정해요. */
    const val ADMIN_UNITS = "道市郡區区邑面洞里路街"

    /** 지명 끝에 붙는 행정 단위 한글 (한글 지명 바로 뒤에 한자가 붙어 와도 새 낱말로 봐요: 강남구論峴洞). */
    const val HANGUL_ADMIN_UNITS = "시도군구읍면동리로길"

    /** 청(廳)이 붙으면 관청 이름이라 앞의 행정 단위에서 낱말이 끝나지 않아요(中區廳路 → 중구청로). */
    const val OFFICE = "廳厅庁"

    /** 街·層 앞에서 숫자로 바꾸는 한자 숫자(자리 = 값) */
    private const val NUMERALS = "〇一二三四五六七八九"

    /** 도로 이름에 이어지는 갈림길 글자(5가길, 12나길) */
    private const val BRANCH_LETTERS = "가나다라마바사아자차카타파하"

    private class Table(val primary: CharArray, val alternates: Map<Char, String>, val count: Int, val source: String)

    private val table: Table by lazy(::load)

    /** 독음표에 든 글자 수 (리소스를 읽지 못하면 0). */
    val entryCount: Int get() = table.count

    /** 독음표 원본 설명 (예: "Unicode Unihan 18.0.0 (2026-07-31 …)"). 리소스를 읽지 못하면 "". */
    val source: String get() = table.source

    fun isHanja(c: Char): Boolean = c.code in MAIN_START..MAIN_END || c.code in COMPAT_START..COMPAT_END

    fun containsHanja(text: String): Boolean = text.any(::isHanja)

    /** 대표 독음(두음법칙 적용 전 본음). 표에 없으면 null. */
    fun reading(c: Char): Char? {
        val i = index(c)
        if (i < 0) return null
        return table.primary[i].takeIf { it != '\u0000' }
    }

    /** 대표 독음을 앞에 둔 모든 독음. */
    fun readings(c: Char): List<Char> {
        val first = reading(c) ?: return emptyList()
        return listOf(first) + table.alternates[c].orEmpty().toList()
    }

    /** 글 속의 한자를 한글로 바꿔요. 한자가 없으면 그대로 돌려줘요. 여러 번 적용해도 결과가 같아요. */
    fun toHangul(text: String): String {
        if (!containsHanja(text)) return text
        val starts = wordStarts(text)
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (!isHanja(c)) {
                out.append(c)
                i++
                continue
            }
            val word = WORD_READINGS.entries.firstOrNull { text.startsWith(it.key, i) }
            if (word != null) {
                out.append(word.value)
                i += word.key.length
                continue
            }
            val r = if (isCounted(text, i)) '0' + NUMERALS.indexOf(c) else reading(c)
            if (r == null) {
                out.append(c)
                i++
                continue
            }
            val endsRun = i + 1 >= text.length || !isHanja(text[i + 1])
            out.append(
                when {
                    starts[i] -> if (c in ADMIN_UNITS && endsRun) r else initialSound(r)
                    else -> afterVowelOrNieun(r, out.lastOrNull())
                },
            )
            i++
        }
        return out.toString()
    }

    /** 街·層 앞에 혼자 있는 한자 숫자인지(二街 → 2가, 三層 → 3층). 十三層처럼 두 자리 이상이면 그대로 읽어요. */
    private fun isCounted(text: String, i: Int): Boolean =
        text[i] in NUMERALS && text.getOrNull(i + 1)?.let { it in "街層层" } == true &&
            text.getOrNull(i - 1)?.let { it in NUMERALS || it in "十百千" || it in '0'..'9' } != true

    /** 두음법칙: ㄹ → ㄴ(ㅏ·ㅗ·ㅜ·ㅡ·ㅐ·ㅔ·ㅚ 앞) 또는 ㅇ(ㅑ·ㅕ·ㅖ·ㅛ·ㅠ·ㅣ 앞), ㄴ → ㅇ(ㅑ·ㅕ·ㅖ·ㅛ·ㅠ·ㅣ 앞). */
    fun initialSound(syllable: Char): Char {
        if (syllable !in '가'..'힣') return syllable
        val code = syllable.code - 0xAC00
        val lead = code / 588
        val vowel = (code % 588) / 28
        val tail = code % 28
        val iotized = vowel in IOTIZED_VOWELS
        val newLead = when {
            lead == LEAD_RIEUL -> if (iotized) LEAD_IEUNG else LEAD_NIEUN
            lead == LEAD_NIEUN && iotized -> LEAD_IEUNG
            else -> return syllable
        }
        return (0xAC00 + (newLead * 21 + vowel) * 28 + tail).toChar()
    }

    /** 모음이나 ㄴ 받침 뒤의 렬·률 → 열·율 (나열, 비율, 선율). */
    private fun afterVowelOrNieun(syllable: Char, previous: Char?): Char {
        if (syllable != '렬' && syllable != '률') return syllable
        if (previous == null || previous !in '가'..'힣') return syllable
        val tail = (previous.code - 0xAC00) % 28
        if (tail != 0 && tail != TAIL_NIEUN) return syllable
        return if (syllable == '렬') '열' else '율'
    }

    /** 글자마다 낱말 첫머리인지 알려줘요(두음법칙을 적용할 자리). */
    private fun wordStarts(text: String): BooleanArray {
        val starts = BooleanArray(text.length)
        var word = 0
        for (i in text.indices) {
            starts[i] = i == 0 || startsWord(text, i, word)
            if (starts[i]) word = i
        }
        return starts
    }

    /** @param word [i] 앞 낱말이 시작된 자리 */
    private fun startsWord(text: String, i: Int, word: Int): Boolean {
        val prev = text[i - 1]
        return when {
            isHanja(prev) -> isUnitBoundary(text, i, word)
            prev in '가'..'힣' ->
                prev in HANGUL_ADMIN_UNITS && i - 2 >= word && text[i - 2] in '가'..'힣' && (prev != '도' || i - 3 >= word) ||
                    text.substring(word, i) in AdminRegions.shortAliases
            else -> !prev.isLetterOrDigit()
        }
    }

    /**
     * [i]가 지명을 끝내는 행정 단위 한자 바로 뒤라서 새 낱말이 시작되는 자리인지(江南區|論峴洞, 驛三洞|823).
     * 행정 단위 글자는 지명 가운데에도 나와서 아래는 한 낱말로 봐요.
     * - 단위가 낱말 첫 글자: 道林洞(도림동), 里門洞(이문동)
     * - 뒤에 남은 한자가 끝말뿐: 踏十里|洞(답십리동), 上道|洞(상도동), 和道|邑(화도읍), 西面|路, 南洞|大路
     * - 洞·里·路·街 뒤의 다른 단위: 鶴洞|路, 南洞|區, 九里|市, 鍾路|區. 邑·面 뒤의 市·郡·區: 井邑|市
     *   (단, 郡內里(군내리)처럼 뒤에 內가 오면 새 지명이에요: 莞島邑|郡內里)
     * - 道 앞이 한 글자: 新道林洞(신도림동). 시도 이름은 道 앞이 두 글자 이상이에요(京畿道, 慶尙北道).
     * - 도로 이름에 이어지는 길·숫자: 明洞|길, 乙支路|2街, 乙支路|二街, 彦州路|30길, 中央路|123番길
     * - 관청 이름: 中區|廳路(중구청로)
     * @param word 단위가 든 낱말이 시작된 자리
     */
    fun isUnitBoundary(text: String, i: Int, word: Int): Boolean {
        val unit = text[i - 1]
        val before = i - 1 - word
        if (unit !in ADMIN_UNITS || before < 1 || unit == '道' && before < 2) return false
        val c = text[i]
        if (!c.isLetterOrDigit() || c == '길' || c in OFFICE || continuesStreet(text, i)) return false
        if (!isHanja(c)) return true
        if (isTail(text, i)) return false
        return when (unit) {
            '洞', '里', '路', '街' -> c !in ADMIN_UNITS
            '邑', '面' -> c !in "市郡區区" || text.getOrNull(i + 1)?.let { it in "內内" } == true
            else -> true
        }
    }

    /** [i]부터 한자가 끝날 때까지가 앞 낱말의 끝말(洞·邑·路 같은 한 글자나 大路)뿐인지 */
    private fun isTail(text: String, i: Int): Boolean {
        var end = i
        while (end < text.length && isHanja(text[end])) end++
        return end - i == 1 && text[i] in ADMIN_UNITS || end - i == 2 && text.startsWith("大路", i)
    }

    /** [i]부터 도로·동 이름에 이어지는 번호인지: 2街, 二街, 2가, 30길, 123番길, 5가길 */
    private fun continuesStreet(text: String, i: Int): Boolean {
        if (text[i] in NUMERALS && text.getOrNull(i + 1) == '街') return true
        var j = i
        while (j < text.length && text[j] in '0'..'9') j++
        if (j == i) return false
        val next = text.getOrNull(j) ?: return false
        val after = text.getOrNull(j + 1)
        return next == '街' || next == '길' ||
            after == '길' && (next == '番' || next == '번' || next in BRANCH_LETTERS) ||
            next == '가' && (after == null || after !in '가'..'힣')
    }

    private fun index(c: Char): Int = when (c.code) {
        in MAIN_START..MAIN_END -> c.code - MAIN_START
        in COMPAT_START..COMPAT_END -> MAIN_SIZE + c.code - COMPAT_START
        else -> -1
    }

    private fun load(): Table {
        val primary = CharArray(MAIN_SIZE + COMPAT_END - COMPAT_START + 1)
        val alternates = HashMap<Char, String>()
        var count = 0
        var source = ""
        val stream = try {
            HanjaHangul::class.java.getResourceAsStream(RESOURCE)
        } catch (e: Exception) {
            null
        } ?: return Table(primary, alternates, 0, "")
        try {
            stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (line.startsWith("#")) {
                        if (source.isEmpty() && line.startsWith("# 원본: ")) source = line.removePrefix("# 원본: ").substringBefore(", http")
                        continue
                    }
                    val tab = line.indexOf('\t')
                    if (tab <= 0) continue
                    val cp = line.substring(0, tab).toIntOrNull(16) ?: continue
                    if (cp > 0xFFFF) continue
                    val i = index(cp.toChar())
                    val values = line.substring(tab + 1).split(' ').filter { it.length == 1 && it[0] in '가'..'힣' }
                    if (i < 0 || values.isEmpty()) continue
                    primary[i] = values[0][0]
                    if (values.size > 1) alternates[cp.toChar()] = values.drop(1).joinToString("")
                    count++
                }
            }
        } catch (e: Exception) {
            return Table(CharArray(primary.size), emptyMap(), 0, "")
        }
        return Table(primary, alternates, count, source)
    }

    private const val LEAD_NIEUN = 2
    private const val LEAD_RIEUL = 5
    private const val LEAD_IEUNG = 11
    private const val TAIL_NIEUN = 4

    /** ㅑ ㅕ ㅖ ㅛ ㅠ ㅣ */
    private val IOTIZED_VOWELS = setOf(2, 6, 7, 12, 17, 20)
}
