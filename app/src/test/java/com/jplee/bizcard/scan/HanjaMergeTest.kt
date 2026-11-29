package com.jplee.bizcard.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 섞은 읽기(한국어 줄 + 중국어 한자 묶음) 규칙. 결과는 후보일 뿐이고 한국어 줄 글자는 바뀌지 않아요.
 * 글자 상자는 실제처럼 "인쇄된 자리"에 맞춰 만들어요. 기본 배치: 한 글자 40px, 낱말 사이 20px, 줄 높이 100..140.
 * 예: "서울特別市 江南區 論峴洞 45" → 서울 100..180, 特別市 180..300, 江南區 320..440, 論峴洞 460..580, 45 600..640
 */
class HanjaMergeTest {

    /** [left, right] 구간을 글자 수로 똑같이 나눈 낱말 */
    private fun word(text: String, left: Int, right: Int, confidence: Float? = 0.95f, top: Int = 100, bottom: Int = 140) =
        OcrWord(OcrLineBuilder.evenSplit(text, OcrBox(left, top, right, bottom), confidence))

    /** 신뢰도가 다른 조각을 붙인 한 낱말 */
    private fun joined(vararg parts: OcrWord) = OcrWord(parts.flatMap { it.glyphs })

    private fun line(vararg words: OcrWord) = OcrTextLine(
        text = words.joinToString(" ") { it.text },
        box = OcrBox.unionOf(words.mapNotNull { it.box }),
        words = words.toList(),
    )

    private fun readings(korean: List<OcrTextLine>, chinese: List<OcrTextLine>) = HanjaMerge.merge(korean, chinese).readings

    // ── 섞은 읽기 만들기 ──

    @Test
    fun `브리프 예시 - 한국어 쓰레기 자리에 중국어 한자만 끼워 넣어요`() {
        val korean = listOf(line(joined(word("서울", 100, 180), word("쓰뭐뭐", 180, 300, 0.4f)), word("짜과", 320, 440, 0.35f)))
        val chinese = listOf(line(joined(word("AB", 100, 180, 0.3f), word("特別市", 180, 300, 0.9f)), word("江南區", 320, 440, 0.9f)))

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(listOf("서울特別市 江南區"), result.readings)
        assertEquals(2, result.stats.merged)
        assertEquals(1, result.stats.changedLines)
    }

    @Test
    fun `D1 - 한국어가 자신 있게 읽은 한글 위의 중국어 오인식 한자는 빼요`() {
        // Checker#4 p04: 인쇄 "서울特別市" → 한국어 "서울케과", 중국어가 울 자리를 量으로 읽어 "量特別市"
        val korean = listOf(line(joined(word("서울", 100, 180, 0.95f), word("케과", 180, 260, 0.5f))))
        val chinese = listOf(line(word("量特別市", 140, 300, 0.7f)))

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(listOf("서울特別市"), result.readings)
        assertEquals(1, result.stats.trimmedGlyphs)
    }

    @Test
    fun `글자별 신뢰도를 모르면(낱말 신뢰도뿐) 끝 한자를 빼지 못해 오인식이 남아요 - 파서 사전이 걸러요`() {
        val korean = listOf(line(word("서울케과", 100, 260, 0.6f)))
        val chinese = listOf(line(word("量特別市", 140, 300, 0.7f)))

        assertEquals(listOf("서量特別市"), readings(korean, chinese))
    }

    @Test
    fun `한 한국어 쓰레기 낱말이 한자 두 낱말을 덮으면 띄어 써요`() {
        // 인쇄 "京畿道 城南市 235" → 한국어 "짜과 235"
        val korean = listOf(line(word("짜과", 100, 340, 0.4f), word("235", 380, 440, 0.97f)))
        val chinese = listOf(line(word("京畿道", 100, 220, 0.9f), word("城南市", 240, 360, 0.88f), word("235", 380, 440, 0.95f)))

        assertEquals(listOf("京畿道 城南市 235"), readings(korean, chinese))
    }

    @Test
    fun `D2 - 신뢰도가 중간인 진짜 한자도 후보에는 넣고 아주 낮은 것만 버려요`() {
        val korean = listOf(line(word("짜과", 100, 340, 0.4f), word("235", 380, 440, 0.97f)))
        val middle = listOf(line(word("京畿道", 100, 220, 0.45f), word("城南市", 240, 360, 0.5f), word("235", 380, 440)))
        val tooLow = listOf(line(word("京畿道", 100, 220, 0.2f), word("城南市", 240, 360, 0.25f), word("235", 380, 440)))

        assertEquals(listOf("京畿道 城南市 235"), readings(korean, middle))
        val low = HanjaMerge.merge(korean, tooLow)
        assertEquals(listOf<String?>(null), low.readings)
        assertEquals(2, low.stats.skippedLowConfidence)
    }

    @Test
    fun `한국어가 빠뜨린 자리에는 신뢰도가 조금 더 높을 때만 끼워 넣고 앞 낱말에 붙여요`() {
        // 탐사 p13: "서울特別市 강남구" → 한국어 "서울 강남구"(特別市가 통째로 빠짐)
        val korean = listOf(line(word("서울", 100, 180), word("강남구", 320, 440)))
        val strong = listOf(line(joined(word("XY", 100, 180, 0.3f), word("特別市", 180, 300, 0.55f)), word("UV", 320, 440, 0.3f)))
        val weak = listOf(line(joined(word("XY", 100, 180, 0.3f), word("特別市", 180, 300, 0.45f)), word("UV", 320, 440, 0.3f)))

        val strongResult = HanjaMerge.merge(korean, strong)
        assertEquals(listOf("서울特別市 강남구"), strongResult.readings)
        assertEquals(1, strongResult.stats.inserted)
        val weakResult = HanjaMerge.merge(korean, weak)
        assertEquals(listOf<String?>(null), weakResult.readings)
        assertEquals(1, weakResult.stats.skippedLowConfidence)
    }

    @Test
    fun `줄 끝에서 빠진 한자는 가까우면 붙이고 멀면 버려요`() {
        val korean = listOf(line(word("서울", 100, 180)))
        val near = listOf(line(joined(word("XY", 100, 180, 0.3f), word("特別市", 180, 300, 0.9f))))
        // 중국어 줄은 한국어 줄과 겹치지만, 한자 묶음은 한국어 줄 끝에서 600px 떨어져 있어요.
        val far = listOf(line(word("XY", 100, 180, 0.3f), word("江南區", 780, 900, 0.9f)))

        assertEquals(listOf("서울特別市"), readings(korean, near))
        val farResult = HanjaMerge.merge(korean, far)
        assertEquals(listOf<String?>(null), farResult.readings)
        assertEquals(1, farResult.stats.skippedNoPlace)
    }

    @Test
    fun `한글 한자 섞인 줄 - 한자 자리만 바뀌고 자신 있게 읽은 한글 낱말과 숫자는 그대로예요`() {
        // 인쇄 "서울特別市 강남구 論峴洞 45, 가상빌딩 3층" → 한국어 "서울 강남구 습4로7 45, 가상빌딩 3층"
        val korean = listOf(
            line(
                word("서울", 100, 180),
                word("강남구", 320, 440, 0.95f),
                word("습4로7", 460, 580, 0.5f),
                word("45,", 600, 660),
                word("가상빌딩", 680, 840),
                word("3층", 860, 920, 0.9f),
            ),
        )
        val chinese = listOf(
            line(
                joined(word("XY", 100, 180, 0.3f), word("特別市", 180, 300, 0.9f)),
                // 중국어가 한글 "강남구"를 한자로 잘못 읽었지만, 한국어가 자신 있게 읽어 그대로 둬요.
                word("江南口", 320, 440, 0.7f),
                word("論峴洞", 460, 580, 0.9f),
                word("45,", 600, 660),
                word("JIAB", 680, 840, 0.2f),
                // 한 글자짜리 고립 한자는 버려요.
                joined(word("3", 860, 890), word("層", 890, 920, 0.9f)),
            ),
        )

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(listOf("서울特別市 강남구 論峴洞 45, 가상빌딩 3층"), result.readings)
        assertEquals(2, result.stats.merged)
        assertEquals(1, result.stats.skippedKoreanTrusted)
        assertEquals(1, result.stats.skippedSingle)
    }

    // ── 섞은 읽기를 만들지 않는 경우 ──

    @Test
    fun `한자가 없는 정상 한글 줄은 중국어가 한자로 자신 있게 읽어도 섞은 읽기가 없어요`() {
        val korean = listOf(
            line(word("서울특별시", 100, 300), word("강남구", 320, 440, 0.93f), word("테헤란로", 460, 620, 0.92f), word("427", 640, 700)),
            line(word("김가상", 100, 220, top = 20, bottom = 60)),
        )
        val chinese = listOf(
            line(word("什兮特別市", 100, 300, 0.9f), word("江南口", 320, 440, 0.85f), word("大部蘭路", 460, 620, 0.8f), word("427", 640, 700)),
            line(word("金加尙", 100, 220, 0.95f, top = 20, bottom = 60)),
        )

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(listOf<String?>(null, null), result.readings)
        assertEquals(0, result.stats.merged)
        assertEquals(4, result.stats.skippedKoreanTrusted)
    }

    @Test
    fun `영문·숫자 줄 - 줄표를 한자로 읽어도 섞은 읽기가 없어요`() {
        val korean = listOf(
            line(word("M.", 100, 140), word("010-0000-1234", 160, 420, 0.7f)),
            line(word("sample@example.com", 100, 460, 0.9f, top = 200, bottom = 240)),
            line(word("Tel", 100, 160, top = 300, bottom = 340), word("02--0000", 180, 340, 0.7f, top = 300, bottom = 340)),
        )
        val chinese = listOf(
            // 한 글자짜리 一 은 버려요.
            line(word("M.", 100, 140), word("010一0000一1234", 160, 420, 0.9f)),
            line(word("sample@example.com", 100, 460, 0.9f, top = 200, bottom = 240)),
            // 두 글자로 이어진 一一 도 획이 단순한 한자뿐이라 버려요.
            line(word("Tel", 100, 160, top = 300, bottom = 340), word("02一一0000", 180, 340, 0.95f, top = 300, bottom = 340)),
        )

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(listOf<String?>(null, null, null), result.readings)
        assertEquals(2, result.stats.skippedSingle)
        assertEquals(1, result.stats.skippedStrokeLike)
    }

    @Test
    fun `글자 위치를 모르는 한국어 줄에는 섞은 읽기를 만들지 않아요`() {
        val korean = listOf(OcrTextLine("서울쓰뭐뭐 짜과", OcrBox(100, 100, 440, 140), emptyList()))
        val chinese = listOf(line(joined(word("AB", 100, 180, 0.3f), word("特別市", 180, 300, 0.9f)), word("江南區", 320, 440, 0.9f)))

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(listOf<String?>(null), result.readings)
        assertEquals(2, result.stats.skippedNoPlace)
    }

    @Test
    fun `다른 행의 중국어 줄로는 섞은 읽기를 만들지 않아요`() {
        val korean = listOf(line(joined(word("서울", 100, 180), word("쓰뭐뭐", 180, 300, 0.4f))))
        // 세로로 10px만 겹쳐요(낮은 쪽 높이 40px의 절반 이상 겹쳐야 같은 행).
        val otherRow = listOf(line(word("江南", 100, 180, 0.9f, top = 130, bottom = 170)))

        assertEquals(listOf<String?>(null), readings(korean, otherRow))
    }

    @Test
    fun `중국어 결과가 없으면 섞은 읽기가 없어요`() {
        val korean = listOf(line(word("서울쓰뭐뭐", 100, 300, 0.4f)), line(word("김가상", 100, 220, top = 20, bottom = 60)))

        val result = HanjaMerge.merge(korean, emptyList())

        assertEquals(listOf<String?>(null, null), result.readings)
        assertEquals(HanjaMerge.Stats(), result.stats)
    }

    // ── 상자 어긋남·겹침 ──

    @Test
    fun `두 인식기 상자가 조금 어긋나도 같은 자리로 봐요`() {
        val korean = listOf(line(joined(word("서울", 100, 180), word("쓰뭐뭐", 180, 300, 0.4f)), word("짜과", 320, 440, 0.35f)))
        val chinese = listOf(
            line(
                joined(word("AB", 106, 186, 0.3f, top = 105, bottom = 146), word("特別市", 186, 306, 0.9f, top = 105, bottom = 146)),
                word("江南區", 326, 446, 0.9f, top = 105, bottom = 146),
            ),
        )

        assertEquals(listOf("서울特別市 江南區"), readings(korean, chinese))
    }

    @Test
    fun `같은 자리를 두 중국어 줄이 읽으면 먼저 받은 것만 써요`() {
        val korean = listOf(line(joined(word("서울", 100, 180), word("쓰뭐뭐", 180, 300, 0.4f))))
        val chinese = listOf(
            line(joined(word("XY", 100, 180, 0.3f), word("特別市", 180, 300, 0.9f))),
            line(word("特别市", 180, 300, 0.85f)),
        )

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(listOf("서울特別市"), result.readings)
        assertEquals(1, result.stats.skippedNoPlace)
    }

    // ── 신뢰도 ──

    @Test
    fun `중국어 인식기가 신뢰도를 주지 않아도 후보에는 넣고 분포의 없음에 세요`() {
        val korean = listOf(line(joined(word("서울", 100, 180), word("B과", 180, 300, 0.4f))))
        val chinese = listOf(line(joined(word("XY", 100, 180, null), word("特別市", 180, 300, null))))

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(listOf("서울特別市"), result.readings)
        assertEquals(listOf(1, 0, 0, 0, 0), result.stats.confidenceBuckets)
    }

    @Test
    fun `로그용 신뢰도 분포는 두 글자 이상 묶음을 구간별로 세요`() {
        val korean = listOf(line(word("가나다라마바사아자차카타파하", 100, 660, 0.3f)))
        val chinese = listOf(
            line(
                word("江南", 100, 180, 0.2f),
                word("大路", 200, 280, 0.45f),
                word("中洞", 300, 380, 0.7f),
                word("驛三", 400, 480, 0.9f),
                word("松島", 500, 580, null),
            ),
        )

        assertEquals(listOf(1, 1, 1, 1, 1), HanjaMerge.merge(korean, chinese).stats.confidenceBuckets)
    }

    // ── 문자 판정 ──

    @Test
    fun `한자 판정 - 통합 한자, 확장, 호환 한자`() {
        assertTrue(HanjaMerge.isHanja("特"))
        assertTrue(HanjaMerge.isHanja("區"))
        assertTrue(HanjaMerge.isHanja("㐀")) // 확장 A
        assertTrue(HanjaMerge.isHanja("豈")) // 호환 한자 U+F900
        assertTrue(HanjaMerge.isHanja(String(Character.toChars(0x20000)))) // 확장 B
        assertFalse(HanjaMerge.isHanja("가"))
        assertFalse(HanjaMerge.isHanja("A"))
        assertFalse(HanjaMerge.isHanja("○"))
        assertFalse(HanjaMerge.isHanja(""))
        assertFalse(HanjaMerge.isHanja("特가"))
    }

    @Test
    fun `의미 있는 한자 수 - 획이 단순한 한자와 한글·숫자는 세지 않아요`() {
        assertEquals(5, HanjaMerge.meaningfulHanjaCount("서울特別市 江南 45"))
        assertEquals(0, HanjaMerge.meaningfulHanjaCount("010一0000一1234"))
        assertEquals(1, HanjaMerge.meaningfulHanjaCount("口中"))
        assertEquals(0, HanjaMerge.meaningfulHanjaCount("M.010-0000-1234"))
    }
}
