package com.jplee.bizcard.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 한국어 줄마다 중국어 후보 붙이기. 한국어 줄 글자는 바뀌지 않고, 후보는 줄과 같은 순서로 나와요.
 * 기본 배치: 한 글자 40px, 줄 높이 40px(100..140). 가상 데이터만 써요.
 */
class AlternativeReadingsTest {

    private val AlternativeReadings.Attachment.texts: List<List<String>> get() = alternatives.map { line -> line.map { it.text } }

    /** 글자 위치 없이 줄 글자·상자만 아는 줄(합친 읽기는 생기지 않아요 → 중국어 읽기 후보만 봐요) */
    private fun plain(text: String, left: Int, right: Int, top: Int = 100, bottom: Int = 140) =
        OcrTextLine(text, OcrBox(left, top, right, bottom), emptyList())

    private fun word(text: String, left: Int, right: Int, confidence: Float? = 0.95f, top: Int = 100, bottom: Int = 140) =
        OcrWord(OcrLineBuilder.evenSplit(text, OcrBox(left, top, right, bottom), confidence))

    private fun joined(vararg parts: OcrWord) = OcrWord(parts.flatMap { it.glyphs })

    private fun line(vararg words: OcrWord) = OcrTextLine(
        text = words.joinToString(" ") { it.text },
        box = OcrBox.unionOf(words.mapNotNull { it.box }),
        words = words.toList(),
    )

    @Test
    fun `한국어가 빠뜨린 자리의 한자 한 글자도 자신 있게 읽었으면 새 줄로 넣어요`() {
        // 넓게 띄운 한자 이름(李 度 允)은 글자마다 따로 읽혀요(v1.3.1). 파서가 같은 높이의 조각과 이어 읽어요.
        val korean = listOf(plain("M. 010-0000-1234", 100, 420, top = 300, bottom = 340))
        val chinese = listOf(
            line(word("度", 100, 140, confidence = 0.56f)),
            line(word("允", 500, 540, confidence = 0.2f)), // 너무 자신 없는 글자
            line(word("口", 700, 740, confidence = 0.9f)), // 네모 무늬일 수 있는 획이 단순한 한자
        )

        val result = AlternativeReadings.attach(korean, chinese)

        assertEquals(listOf("度"), result.added.map { it.reading.text })
        assertEquals(2, result.stats.skippedReadings)
        assertTrue(AlternativeReadings.isSingleHanja(OcrReading("度", listOf(0.3f))))
        assertEquals(false, AlternativeReadings.isSingleHanja(OcrReading("度", emptyList())))
        assertEquals(false, AlternativeReadings.isSingleHanja(OcrReading("度 2", listOf(0.9f, null, 0.9f))))
    }

    @Test
    fun `같은 행에서 겹치는 중국어 줄의 읽기를 그 한국어 줄 후보로 붙여요`() {
        val korean = listOf(
            plain("김가상", 100, 220, top = 20, bottom = 60),
            plain("서울츄뫼라 H꿉 45", 100, 640),
            plain("M. 010-0000-1234", 100, 420, top = 200, bottom = 240),
        )
        val chinese = listOf(
            // 상자가 조금 어긋나도 같은 행이에요(세로 겹침 35/40).
            plain("对鲁特別市江南區 45", 104, 650, top = 105, bottom = 146),
            // 한자가 없는 읽기는 쓸모가 없어 붙이지 않아요.
            plain("M.010-0000-1234", 100, 420, top = 200, bottom = 240),
        )

        val result = AlternativeReadings.attach(korean, chinese)

        assertEquals(listOf(emptyList(), listOf("对鲁特別市江南區 45"), emptyList<String>()), result.texts)
        assertTrue("글자 위치를 모르면 신뢰도도 몰라요", result.alternatives[1].single().confidences.isEmpty())
        assertTrue(result.added.isEmpty())
        assertEquals(1, result.stats.linesWithAlternatives)
        assertEquals(1, result.stats.chineseReadings)
        assertEquals(1, result.stats.skippedReadings)
    }

    @Test
    fun `한국어 줄 하나에 중국어 조각이 여럿이면 읽는 순서로 이어 붙여요`() {
        val korean = listOf(plain("서울 강남구 습4로7 45", 100, 640))
        // ML Kit이 한 행을 두 줄로 나눠 읽었고, 결과 순서도 뒤바뀌었어요.
        val chinese = listOf(plain("論峴洞 45", 460, 640), plain("特別市 江南區", 180, 440))

        val result = AlternativeReadings.attach(korean, chinese)

        assertEquals(listOf(listOf("特別市 江南區 論峴洞 45")), result.texts)
    }

    @Test
    fun `같은 행의 한국어 줄 여러 개에 걸친 중국어 줄은 낱말마다 자리에 맞는 줄에 나눠 줘요`() {
        // 한국어는 한 행을 두 줄로, 중국어는 한 줄로 읽었어요.
        val korean = listOf(plain("서울케과", 100, 260), plain("H꿉 45", 320, 640))
        val chinese = listOf(
            line(word("量特別市", 140, 300, 0.7f), word("江南區", 320, 440), word("論峴洞", 460, 580), word("45", 600, 640)),
        )

        val result = AlternativeReadings.attach(korean, chinese)

        assertEquals(listOf(listOf("量特別市"), listOf("江南區 論峴洞 45")), result.texts)
        // 글자마다 신뢰도를 담고, 띄어쓰기는 null이에요.
        assertEquals(List(4) { 0.7f }, result.alternatives[0].single().confidences)
        assertEquals(listOf(0.95f, 0.95f, 0.95f, null), result.alternatives[1].single().confidences.take(4))
    }

    @Test
    fun `한국어가 통째로 빠뜨린 줄은 새 줄로 돌려주고 한자가 모자란 줄은 버려요`() {
        // 탐사 p07: 궁서체 한자 주소 줄을 한국어가 통째로 빠뜨림
        val korean = listOf(
            plain("김가상", 100, 220, top = 20, bottom = 60),
            plain("M. 010-0000-1234", 100, 420, top = 300, bottom = 340),
        )
        val chinese = listOf(
            plain("仁川廣域市 延壽區 松島洞 12", 100, 640),
            // 장식 선·로고를 읽은 줄
            plain("一一一一一一", 100, 700, top = 400, bottom = 440),
            plain("LOGO", 500, 640, top = 20, bottom = 60),
        )

        val result = AlternativeReadings.attach(korean, chinese)

        assertEquals(
            listOf(AlternativeReadings.AddedLine(OcrReading("仁川廣域市 延壽區 松島洞 12"), OcrBox(100, 100, 640, 140))),
            result.added,
        )
        assertEquals(listOf(emptyList<String>(), emptyList()), result.texts)
        assertEquals(1, result.stats.addedLines)
        assertEquals(2, result.stats.skippedReadings)
    }

    @Test
    fun `세로 겹침이 모자란 중국어 줄은 다른 행이라 후보가 아니라 새 줄이에요`() {
        val korean = listOf(plain("서울쓰뭐뭐", 100, 300))
        // 세로로 10px만 겹쳐요(낮은 쪽 높이 40px의 절반 이상 겹쳐야 같은 행).
        val chinese = listOf(plain("江南區", 100, 220, top = 130, bottom = 170))

        val result = AlternativeReadings.attach(korean, chinese)

        assertEquals(listOf(emptyList<String>()), result.texts)
        assertEquals(1, result.added.size)
    }

    @Test
    fun `글자 위치를 알면 중국어 읽기 다음에 합친 읽기를 붙여요`() {
        val korean = listOf(line(joined(word("서울", 100, 180), word("쓰뭐뭐", 180, 300, 0.4f)), word("짜과", 320, 440, 0.35f)))
        val chinese = listOf(line(joined(word("AB", 100, 180, 0.3f), word("特別市", 180, 300, 0.9f)), word("江南區", 320, 440, 0.9f)))

        val result = AlternativeReadings.attach(korean, chinese)

        assertEquals(listOf(listOf("AB特別市 江南區", "서울特別市 江南區")), result.texts)
        assertEquals(1, result.stats.chineseReadings)
        assertEquals(1, result.stats.fusedReadings)
        assertTrue(result.alternatives[0].all { it.confidences.size == it.text.length })
    }

    @Test
    fun `정상 한글 줄에도 중국어 읽기는 붙지만 합친 읽기는 없어요 - 고르는 것은 파서예요`() {
        val korean = listOf(
            line(word("서울특별시", 100, 300), word("강남구", 320, 440, 0.93f), word("테헤란로", 460, 620, 0.92f), word("427", 640, 700)),
        )
        val chinese = listOf(
            line(word("什兮特別市", 100, 300, 0.9f), word("江南口", 320, 440, 0.85f), word("大部蘭路", 460, 620, 0.8f), word("427", 640, 700)),
        )

        val result = AlternativeReadings.attach(korean, chinese)

        assertEquals(listOf(listOf("什兮特別市 江南口 大部蘭路 427")), result.texts)
        assertEquals(0, result.stats.fusedReadings)
    }

    @Test
    fun `중국어 결과가 없으면 후보도 새 줄도 없어요`() {
        val korean = listOf(plain("김가상", 100, 220), plain("서울쓰뭐뭐", 100, 300, top = 200, bottom = 240))

        val result = AlternativeReadings.attach(korean, emptyList())

        assertEquals(listOf(emptyList<String>(), emptyList()), result.texts)
        assertTrue(result.added.isEmpty())
        assertEquals(0, result.stats.linesWithAlternatives)
    }

    @Test
    fun `한자 수 판정 - 획이 단순한 한자를 뺀 한자가 두 글자 이상`() {
        assertTrue(AlternativeReadings.hasEnoughHanja("江南區 45"))
        assertTrue(AlternativeReadings.hasEnoughHanja("中洞 1"))
        assertEquals(false, AlternativeReadings.hasEnoughHanja("3層"))
        assertEquals(false, AlternativeReadings.hasEnoughHanja("02一一0000"))
        assertEquals(false, AlternativeReadings.hasEnoughHanja("sample@example.com"))
    }
}
