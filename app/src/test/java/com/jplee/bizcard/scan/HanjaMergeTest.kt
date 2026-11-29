package com.jplee.bizcard.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 한국어·중국어 OCR 결과 합치기 규칙. 글자 상자는 실제처럼 "인쇄된 자리"에 맞춰 만들어요.
 * 기본 배치: 한 글자 40px, 낱말 사이 20px, 줄 높이 100..140.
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

    private fun unchanged(lines: List<OcrTextLine>) = lines.map { MergedLine(it.text, it.box) }

    private fun texts(result: HanjaMerge.Result) = result.lines.map { it.text }

    // ── 한자 줄 합치기 ──

    @Test
    fun `브리프 예시 - 한국어 쓰레기 자리에 중국어 한자만 끼워 넣어요`() {
        val korean = listOf(line(joined(word("서울", 100, 180), word("쓰뭐뭐", 180, 300, 0.4f)), word("짜과", 320, 440, 0.35f)))
        val chinese = listOf(line(joined(word("AB", 100, 180, 0.3f), word("特別市", 180, 300, 0.9f)), word("江南區", 320, 440, 0.9f)))

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(listOf("서울特別市 江南區"), texts(result))
        assertEquals(OcrBox(100, 100, 440, 140), result.lines.single().box)
        assertEquals(2, result.stats.merged)
        assertEquals(1, result.stats.changedLines)
    }

    @Test
    fun `한 한국어 쓰레기 낱말이 한자 두 낱말을 덮으면 띄어 써요`() {
        // 인쇄 "京畿道 城南市 235" → 한국어 "짜과 235"
        val korean = listOf(line(word("짜과", 100, 340, 0.4f), word("235", 380, 440, 0.97f)))
        val chinese = listOf(line(word("京畿道", 100, 220, 0.9f), word("城南市", 240, 360, 0.88f), word("235", 380, 440, 0.95f)))

        assertEquals(listOf("京畿道 城南市 235"), texts(HanjaMerge.merge(korean, chinese)))
    }

    @Test
    fun `한글과 영문이 섞인 쓰레기는 한국어 신뢰도가 중간이어도 바꿔요`() {
        // 탐사 p06: "서울特別市 江南區 論峴洞 45" → "서울B과 H좌E 45"
        val korean = listOf(
            line(joined(word("서울", 100, 180, 0.9f), word("B과", 180, 300, 0.7f)), word("H좌E", 320, 440, 0.7f), word("45", 600, 640)),
        )
        val chinese = listOf(
            line(joined(word("AI", 100, 180, 0.2f), word("特別市", 180, 300, 0.8f)), word("江南區", 320, 440, 0.8f), word("45", 600, 640)),
        )

        assertEquals(listOf("서울特別市 江南區 45"), texts(HanjaMerge.merge(korean, chinese)))
    }

    @Test
    fun `한국어가 빠뜨린 자리에는 신뢰도가 높을 때만 끼워 넣고 앞 낱말에 붙여요`() {
        // 탐사 p13: "서울特別市 강남구" → 한국어 "서울 강남구"(特別市가 통째로 빠짐)
        val korean = listOf(line(word("서울", 100, 180), word("강남구", 320, 440)))
        val strong = listOf(line(joined(word("XY", 100, 180, 0.3f), word("特別市", 180, 300, 0.85f)), word("UV", 320, 440, 0.3f)))
        val weak = listOf(line(joined(word("XY", 100, 180, 0.3f), word("特別市", 180, 300, 0.65f)), word("UV", 320, 440, 0.3f)))

        assertEquals(listOf("서울特別市 강남구"), texts(HanjaMerge.merge(korean, strong)))
        assertEquals(1, HanjaMerge.merge(korean, strong).stats.inserted)
        val weakResult = HanjaMerge.merge(korean, weak)
        assertEquals(unchanged(korean), weakResult.lines)
        assertEquals(1, weakResult.stats.skippedLowConfidence)
    }

    @Test
    fun `줄 끝에서 빠진 한자는 가까우면 붙이고 멀면 버려요`() {
        val korean = listOf(line(word("서울", 100, 180)))
        val near = listOf(line(joined(word("XY", 100, 180, 0.3f), word("特別市", 180, 300, 0.9f))))
        // 중국어 줄은 한국어 줄과 겹치지만, 한자 묶음은 한국어 줄 끝에서 600px 떨어져 있어요.
        val far = listOf(line(word("XY", 100, 180, 0.3f), word("江南區", 780, 900, 0.9f)))

        assertEquals(listOf("서울特別市"), texts(HanjaMerge.merge(korean, near)))
        val farResult = HanjaMerge.merge(korean, far)
        assertEquals(unchanged(korean), farResult.lines)
        assertEquals(1, farResult.stats.skippedNoPlace)
    }

    @Test
    fun `한글 한자 섞인 줄 - 한자 자리만 바뀌고 한글 낱말과 숫자는 그대로예요`() {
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
                // 중국어가 한글 "강남구"를 한자로 잘못 읽었지만, 한국어 신뢰도가 높아 그대로 둬요.
                word("江南口", 320, 440, 0.7f),
                word("論峴洞", 460, 580, 0.9f),
                word("45,", 600, 660),
                word("JIAB", 680, 840, 0.2f),
                // 한 글자짜리 고립 한자는 버려요.
                joined(word("3", 860, 890), word("層", 890, 920, 0.9f)),
            ),
        )

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(listOf("서울特別市 강남구 論峴洞 45, 가상빌딩 3층"), texts(result))
        assertEquals(2, result.stats.merged)
        assertEquals(1, result.stats.skippedKoreanTrusted)
        assertEquals(1, result.stats.skippedSingle)
    }

    @Test
    fun `한국어 줄이 통째로 빠진 한자 줄은 조건을 만족할 때만 새 줄로 더해요`() {
        // 탐사 p07·p09: 궁서·굴림 한자 주소 줄을 한국어가 통째로 빠뜨림
        val korean = listOf(line(word("김가상", 100, 220, top = 20, bottom = 60)))
        val chinese = listOf(
            line(
                word("仁川廣域市", 100, 300, 0.85f),
                word("延壽區", 320, 440, 0.85f),
                word("松島洞", 460, 580, 0.85f),
                word("12", 600, 640, 0.9f),
            ),
            // 신뢰도가 낮은 줄(로고·도형을 읽었을 수 있음)
            line(word("王國", 100, 180, 0.5f, top = 300, bottom = 340), word("中心", 200, 280, 0.5f, top = 300, bottom = 340)),
            // 한자 비율이 낮은 줄
            line(word("ABCDEFG", 100, 380, 0.9f, top = 400, bottom = 440), word("大路", 400, 480, 0.9f, top = 400, bottom = 440)),
        )

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(listOf("김가상", "仁川廣域市 延壽區 松島洞 12"), texts(result))
        assertEquals(1, result.stats.addedLines)
    }

    // ── 정상 줄 불변 (가장 중요한 약속) ──

    @Test
    fun `한자가 없는 정상 한글 줄은 중국어가 한자로 자신 있게 읽어도 그대로예요`() {
        val korean = listOf(
            line(word("서울특별시", 100, 300), word("강남구", 320, 440, 0.93f), word("테헤란로", 460, 620, 0.92f), word("427", 640, 700)),
            line(word("김가상", 100, 220, top = 20, bottom = 60)),
        )
        val chinese = listOf(
            line(word("什兮特別市", 100, 300, 0.9f), word("江南口", 320, 440, 0.85f), word("大部蘭路", 460, 620, 0.8f), word("427", 640, 700)),
            line(word("金加尙", 100, 220, 0.95f, top = 20, bottom = 60)),
        )

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(unchanged(korean), result.lines)
        assertEquals(0, result.stats.merged)
        assertEquals(4, result.stats.skippedKoreanTrusted)
    }

    @Test
    fun `한글만으로 된 줄은 신뢰도 차이가 작으면 바꾸지 않아요`() {
        val korean = listOf(line(joined(word("서울", 100, 180), word("케과", 180, 300, 0.7f))))
        val chinese = listOf(line(joined(word("XY", 100, 180, 0.3f), word("特別市", 180, 300, 0.8f))))

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(unchanged(korean), result.lines)
        assertEquals(1, result.stats.skippedKoreanPreferred)
    }

    @Test
    fun `영문·숫자 줄 - 줄표를 한자로 읽어도 그대로예요`() {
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

        assertEquals(unchanged(korean), result.lines)
        assertEquals(2, result.stats.skippedSingle)
        assertEquals(1, result.stats.skippedStrokeLike)
    }

    @Test
    fun `장식 선을 한자로 읽은 줄은 새 줄로 더하지 않아요`() {
        val korean = listOf(line(word("김가상", 100, 220)))
        val chinese = listOf(line(word("一一一一一一", 100, 700, 0.95f, top = 300, bottom = 340)))

        assertEquals(unchanged(korean), HanjaMerge.merge(korean, chinese).lines)
    }

    @Test
    fun `글자 위치를 모르는 한국어 줄은 건드리지 않아요`() {
        val korean = listOf(OcrTextLine("서울쓰뭐뭐 짜과", OcrBox(100, 100, 440, 140), emptyList()))
        val chinese = listOf(line(joined(word("AB", 100, 180, 0.3f), word("特別市", 180, 300, 0.9f)), word("江南區", 320, 440, 0.9f)))

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(unchanged(korean), result.lines)
        assertEquals(2, result.stats.skippedNoPlace)
    }

    // ── 상자 어긋남 ──

    @Test
    fun `두 인식기 상자가 조금 어긋나도 같은 자리로 봐요`() {
        val korean = listOf(line(joined(word("서울", 100, 180), word("쓰뭐뭐", 180, 300, 0.4f)), word("짜과", 320, 440, 0.35f)))
        val chinese = listOf(
            line(
                joined(word("AB", 106, 186, 0.3f, top = 105, bottom = 146), word("特別市", 186, 306, 0.9f, top = 105, bottom = 146)),
                word("江南區", 326, 446, 0.9f, top = 105, bottom = 146),
            ),
        )

        assertEquals(listOf("서울特別市 江南區"), texts(HanjaMerge.merge(korean, chinese)))
    }

    @Test
    fun `다른 행의 중국어 줄은 한국어 줄을 바꾸지 않아요`() {
        val korean = listOf(line(joined(word("서울", 100, 180), word("쓰뭐뭐", 180, 300, 0.4f))))
        // 세로로 10px만 겹쳐요(낮은 쪽 높이 40px의 절반 이상 겹쳐야 같은 행).
        val otherRow = listOf(line(word("江南", 100, 180, 0.9f, top = 130, bottom = 170)))

        val result = HanjaMerge.merge(korean, otherRow)

        assertEquals(korean.single().text, result.lines.first().text)
        assertEquals(korean.single().box, result.lines.first().box)
    }

    @Test
    fun `같은 자리를 두 중국어 줄이 읽으면 먼저 받은 것만 써요`() {
        val korean = listOf(line(joined(word("서울", 100, 180), word("쓰뭐뭐", 180, 300, 0.4f))))
        val chinese = listOf(
            line(joined(word("XY", 100, 180, 0.3f), word("特別市", 180, 300, 0.9f))),
            line(word("特别市", 180, 300, 0.85f)),
        )

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(listOf("서울特別市"), texts(result))
        assertEquals(1, result.stats.skippedNoPlace)
    }

    // ── 중국어 결과 없음/실패 ──

    @Test
    fun `중국어 결과가 없으면 한국어 결과 그대로예요`() {
        val korean = listOf(line(word("서울쓰뭐뭐", 100, 300, 0.4f)), line(word("김가상", 100, 220, top = 20, bottom = 60)))

        val result = HanjaMerge.merge(korean, emptyList())

        assertEquals(unchanged(korean), result.lines)
        assertEquals(HanjaMerge.Stats(), result.stats)
    }

    @Test
    fun `중국어 인식기가 신뢰도를 주지 않으면 합치지 않아요`() {
        val korean = listOf(line(joined(word("서울", 100, 180), word("B과", 180, 300, 0.4f))))
        val chinese = listOf(line(joined(word("XY", 100, 180, null), word("特別市", 180, 300, null))))

        val result = HanjaMerge.merge(korean, chinese)

        assertEquals(unchanged(korean), result.lines)
        assertEquals(1, result.stats.skippedNoConfidence)
    }

    @Test
    fun `한국어 신뢰도를 모르면 섞인 글자이거나 빈자리일 때만 바꿔요`() {
        val noisy = listOf(line(joined(word("서울", 100, 180, null), word("B과", 180, 300, null))))
        val clean = listOf(line(joined(word("서울", 100, 180, null), word("케과", 180, 300, null))))
        val chinese = listOf(line(joined(word("XY", 100, 180, 0.3f), word("特別市", 180, 300, 0.9f))))

        assertEquals(listOf("서울特別市"), texts(HanjaMerge.merge(noisy, chinese)))
        assertEquals(unchanged(clean), HanjaMerge.merge(clean, chinese).lines)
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
    fun `섞인 글자 판정 - 한글에 영문·기호가 끼면 쓰레기 흔적, 숫자·흔한 부호는 정상`() {
        listOf("B과", "H좌E", "#케라", "OOF을", "R가즘튜", "끓E").forEach { assertTrue(it, HanjaMerge.isMixedScript(it)) }
        listOf("3층", "(주)가상누리", "45,", "가상빌딩", "Example", "010-0000", "서울·경기").forEach {
            assertFalse(it, HanjaMerge.isMixedScript(it))
        }
    }
}
