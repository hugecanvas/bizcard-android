package com.jplee.bizcard.parser

/**
 * 한자 → 한글 독음 변환 (국내 주소용). 순수 Kotlin이에요: 독음표를 Java 리소스로 읽어서 JVM 단위 테스트와 기기에서 같게 동작해요.
 *
 * - 독음표: `com/jplee/bizcard/parser/hanja_hangul.tsv` (Unicode Unihan에서 생성, 출처·라이선스는 같은 폴더의
 *   hanja_hangul_LICENSE.txt). 범위는 U+4E00–U+9FFF, U+F900–U+FAFF예요. 표에 없는 글자는 바꾸지 않아요.
 * - 두음법칙: 낱말 첫머리의 ㄹ·ㄴ을 바꿔요(論峴洞 → 논현동, 龍山區 → 용산구, 麗水市 → 여수시, 女 → 여).
 *   낱말 첫머리는 줄 처음, 공백·문장부호 뒤, 그리고 두 글자 이상 지명 뒤의 행정 단위(道·市·區·洞·路 …) 다음이에요.
 *   단, 지명 끝에 붙은 행정 단위 글자 자체(… 路, … 里)에는 적용하지 않아요.
 * - 모음이나 ㄴ 받침 뒤의 렬·률은 열·율로 써요(한글 맞춤법 제11항 붙임 1).
 * - 지명에서 독음이 갈리는 다음자는 [WORD_READINGS]로 먼저 바꿔요(金浦 → 김포, 그 밖의 金 → 금).
 */
internal object HanjaHangul {

    private const val RESOURCE = "/com/jplee/bizcard/parser/hanja_hangul.tsv"
    private const val MAIN_START = 0x4E00
    private const val MAIN_END = 0x9FFF
    private const val COMPAT_START = 0xF900
    private const val COMPAT_END = 0xFAFF
    private const val MAIN_SIZE = MAIN_END - MAIN_START + 1

    /**
     * 지명에서 대표 독음과 다르게 읽는 낱말. 길이가 긴 것부터 맞춰요.
     * 金은 대표 독음이 '금'이고, 김으로 읽는 지명만 여기에 둬요. 寧은 대표 독음 '녕'(창녕)이지만 보령·의령·회령은 '령'이에요.
     * 간체로 들어온 경우(广域, 海云台)도 행정 단위가 틀리지 않게 넣어 둬요.
     */
    val WORD_READINGS: Map<String, String> = linkedMapOf(
        "金浦" to "김포", "金泉" to "김천", "金海" to "김해", "金堤" to "김제", "金化" to "김화", "金寧" to "김녕",
        "保寧" to "보령", "宜寧" to "의령", "會寧" to "회령", "智異" to "지리",
        "陜川" to "합천", "陝川" to "합천", "陕川" to "합천",
        "广域" to "광역", "海云台" to "해운대", "海雲台" to "해운대", "海云臺" to "해운대",
    )

    /** 지명 끝에 붙는 행정 단위 한자 (이 글자 다음은 새 낱말로 봐요). 주소 띄어쓰기(AddressReading)도 써요. */
    const val ADMIN_UNITS = "道市郡區区邑面洞里路街"

    /** 지명 끝에 붙는 행정 단위 한글 (한글 지명 바로 뒤에 한자가 붙어 와도 새 낱말로 봐요: 강남구論峴洞). */
    const val HANGUL_ADMIN_UNITS = "시도군구읍면동리로길"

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
            val r = reading(c)
            if (r == null) {
                out.append(c)
                i++
                continue
            }
            val endsRun = i + 1 >= text.length || !isHanja(text[i + 1])
            out.append(
                when {
                    isWordStart(text, i) -> if (c in ADMIN_UNITS && endsRun) r else initialSound(r)
                    else -> afterVowelOrNieun(r, out.lastOrNull())
                },
            )
            i++
        }
        return out.toString()
    }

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

    private fun isWordStart(text: String, i: Int): Boolean {
        if (i == 0) return true
        val prev = text[i - 1]
        return when {
            // 행정 단위가 지명 끝에 붙은 경우만 경계예요: 江南區|論峴洞은 경계, 道林洞(도림동)의 道는 지명 첫 글자라 경계가 아니에요.
            isHanja(prev) -> prev in ADMIN_UNITS && i >= 2 && isHanja(text[i - 2]) && !isWordStart(text, i - 1)
            prev in '가'..'힣' -> prev in HANGUL_ADMIN_UNITS && i >= 2 && text[i - 2] in '가'..'힣'
            else -> !prev.isLetterOrDigit()
        }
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
