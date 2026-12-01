package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 인식기 줄 → OcrResult(원본 이미지 좌표, 읽는 순서). 2단계에서도 한국어 줄 글자·순서·원문이 그대로인지 봐요. */
class OcrResultsTest {

    /** 비트맵 1000×500 → 원본 2000×1000 (2배로 되돌려요) */
    private val frame = OcrFrame(bitmapWidth = 1000, bitmapHeight = 500, imageWidth = 2000, imageHeight = 1000)

    private fun plain(text: String, left: Int, top: Int, right: Int, bottom: Int) =
        OcrTextLine(text, OcrBox(left, top, right, bottom), emptyList())

    /** 인식기가 준 순서가 읽는 순서와 다른 한국어 줄들 */
    private val korean = listOf(
        plain("M. 010-0000-1234", 50, 300, 300, 330),
        plain("김가상", 50, 20, 150, 50),
        plain("   ", 50, 400, 100, 430),
        plain("서울츄뫼라 H꿉 45", 50, 150, 400, 180),
        plain("과장", 200, 22, 260, 52),
    )

    @Test
    fun `1단계 - 빈 줄은 빼고 원본 좌표로 되돌려 읽는 순서로 정렬해요`() {
        val result = OcrResults.build(korean, frame)

        assertEquals(listOf("김가상", "과장", "서울츄뫼라 H꿉 45", "M. 010-0000-1234"), result.lines.map { it.text })
        assertEquals("김가상\n과장\n서울츄뫼라 H꿉 45\nM. 010-0000-1234", result.text)
        assertEquals(OcrLine("김가상", 100, 40, 300, 100), result.lines.first())
        assertEquals(2000, result.imageWidth)
        assertEquals(1000, result.imageHeight)
        assertTrue(result.lines.all { it.alternatives.isEmpty() })
    }

    @Test
    fun `낱말과 글자 자리, 기울기, 신뢰도를 원본 좌표로 넘겨요`() {
        fun glyph(text: String, left: Int) = OcrGlyph(text, OcrBox(left, 20, left + 30, 50), 0.5f)
        val line = OcrTextLine(
            text = "홍 길동", box = OcrBox(50, 20, 200, 50), angle = 1.5f, confidence = 0.7f,
            words = listOf(OcrWord(listOf(glyph("홍", 50))), OcrWord(listOf(glyph("길", 120), glyph("동", 160)))),
        )
        // 가로만 줄여 읽은 비트맵이어도(가로 4배, 세로 2배로 되돌림) 원본 좌표예요.
        val result = OcrResults.build(listOf(line, plain("과장", 300, 20, 340, 50)), frame.copy(bitmapWidth = 500))

        val (name, title) = result.lines
        assertEquals(listOf("홍", "길동"), name.tokens.map { it.text })
        assertEquals(OcrRect(480, 40, 760, 100), name.tokens[1].box)
        assertEquals(listOf(OcrRect(480, 40, 600, 100), OcrRect(640, 40, 760, 100)), name.tokens[1].glyphs)
        assertEquals(1.5f, name.angle)
        assertEquals(0.7f, name.confidence)
        assertEquals("글자 위치를 모르는 줄은 비어 있어요", OcrLine("과장", 1200, 40, 1360, 100), title)
    }

    @Test
    fun `2단계 - 한국어 줄 글자·좌표·순서와 원문은 1단계와 같고 후보만 붙어요`() {
        val attachment = AlternativeReadings.Attachment(
            alternatives = listOf(
                emptyList(), emptyList(), emptyList(),
                listOf(OcrReading("对鲁特別市江南區 45", List(12) { 0.5f }), OcrReading("서울特別市 江南區 45")),
                emptyList(),
            ),
            added = listOf(AlternativeReadings.AddedLine(OcrReading("釜山廣域市 海雲臺區 中洞 1"), OcrBox(50, 220, 450, 250))),
            stats = AlternativeReadings.Stats(),
        )

        val first = OcrResults.build(korean, frame)
        val second = OcrResults.build(korean, frame, attachment)

        assertEquals(first.text, second.text)
        val koreanLines = second.lines.filter { it.text.isNotEmpty() }
        assertEquals(first.lines, koreanLines.map { it.copy(alternatives = emptyList(), alternativeConfidences = emptyList()) })
        val address = koreanLines.single { "H꿉" in it.text }
        assertEquals(listOf("对鲁特別市江南區 45", "서울特別市 江南區 45"), address.alternatives)
        // 후보와 같은 순서의 글자별 신뢰도. 모르는 후보는 비어 있어요.
        assertEquals(listOf(List(12) { 0.5f }, emptyList()), address.alternativeConfidences)
        // 새 줄은 글자가 비어 있고 후보만 있으며, 주소 줄과 전화 줄 사이(읽는 순서 자리)에 들어가요.
        assertEquals(listOf("김가상", "과장", "서울츄뫼라 H꿉 45", "", "M. 010-0000-1234"), second.lines.map { it.text })
        assertEquals(OcrLine("", 100, 440, 900, 500, listOf("釜山廣域市 海雲臺區 中洞 1")), second.lines[3])
    }

    @Test
    fun `새 줄 끼우기 - 같은 행이면 왼쪽 오른쪽, 맨 위, 맨 아래`() {
        val base = listOf(OcrLine("A", 0, 0, 100, 40), OcrLine("B", 0, 100, 100, 140), OcrLine("C", 0, 200, 100, 240))

        val rightOfB = OcrResults.insertInReadingOrder(base, listOf(OcrLine("", 200, 102, 300, 142)))
        val top = OcrResults.insertInReadingOrder(base, listOf(OcrLine("", 0, -60, 100, -20)))
        val bottom = OcrResults.insertInReadingOrder(base, listOf(OcrLine("", 0, 300, 100, 340)))
        val two = OcrResults.insertInReadingOrder(base, listOf(OcrLine("x", 0, 50, 100, 90), OcrLine("y", 0, 150, 100, 190)))

        assertEquals(listOf("A", "B", "", "C"), rightOfB.map { it.text })
        assertEquals(listOf("", "A", "B", "C"), top.map { it.text })
        assertEquals(listOf("A", "B", "C", ""), bottom.map { it.text })
        assertEquals(listOf("A", "x", "B", "y", "C"), two.map { it.text })
    }

    @Test
    fun `2단계에 붙일 것이 없으면 1단계와 똑같아요`() {
        val empty = AlternativeReadings.Attachment(List(korean.size) { emptyList() }, emptyList(), AlternativeReadings.Stats())

        assertEquals(OcrResults.build(korean, frame), OcrResults.build(korean, frame, empty))
    }
}
