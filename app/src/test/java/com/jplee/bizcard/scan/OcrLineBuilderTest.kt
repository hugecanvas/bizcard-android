package com.jplee.bizcard.scan

import com.jplee.bizcard.scan.OcrLineBuilder.RawElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ML Kit Line/Element/Symbol 값을 합치기용 모델로 바꾸는 규칙 */
class OcrLineBuilderTest {

    private fun box(left: Int, right: Int) = OcrBox(left, 100, right, 140)

    private fun symbols(text: String, left: Int, confidence: Float? = 0.9f): List<OcrGlyph> =
        OcrLineBuilder.codePointStrings(text).mapIndexed { index, char ->
            OcrGlyph(char, box(left + index * 40, left + (index + 1) * 40), confidence)
        }

    private fun element(text: String, left: Int, withSymbols: Boolean = true, confidence: Float? = 0.8f) = RawElement(
        text = text,
        box = box(left, left + 40 * OcrLineBuilder.codePointStrings(text).size),
        confidence = confidence,
        symbols = if (withSymbols) symbols(text, left) else emptyList(),
    )

    @Test
    fun `낱말 단위 Element는 줄 글자의 띄어쓰기대로 낱말이 돼요`() {
        val line = OcrLineBuilder.build(
            lineText = "서울特別市 江南區",
            lineBox = box(100, 420),
            lineConfidence = 0.7f,
            elements = listOf(element("서울特別市", 100), element("江南區", 300)),
        )

        assertEquals(listOf("서울特別市", "江南區"), line.words.map { it.text })
        assertTrue(line.hasGlyphGeometry)
        assertEquals(OcrBox(300, 100, 340, 140), line.words[1].glyphs[0].box)
    }

    @Test
    fun `글자마다 Element가 나와도 줄 글자의 공백으로 낱말을 묶어요`() {
        val elements = listOf("特", "別", "市").mapIndexed { i, c -> element(c, 100 + i * 40) } +
            listOf("江", "南", "區").mapIndexed { i, c -> element(c, 240 + i * 40) }

        val line = OcrLineBuilder.build("特別市 江南區", box(100, 360), null, elements)

        assertEquals(listOf("特別市", "江南區"), line.words.map { it.text })
        assertTrue(line.hasGlyphGeometry)
    }

    @Test
    fun `글자 값이 Element 글자와 다르면 Element 상자를 글자 수로 나눠요`() {
        val mismatched = element("가상", 100).copy(symbols = symbols("가", 100))

        val line = OcrLineBuilder.build("가상", box(100, 180), null, listOf(mismatched))

        assertEquals(listOf(OcrBox(100, 100, 140, 140), OcrBox(140, 100, 180, 140)), line.words.single().glyphs.map { it.box })
        // 글자 신뢰도가 없으면 Element 신뢰도를 써요.
        assertEquals(listOf(0.8f, 0.8f), line.words.single().glyphs.map { it.confidence })
    }

    @Test
    fun `신뢰도는 글자, 없으면 Element, 그것도 없으면 줄 신뢰도를 써요`() {
        val noSymbolConfidence = element("가", 100, confidence = 0.6f).let { it.copy(symbols = symbols("가", 100, null)) }
        val nothing = element("나", 160, withSymbols = false, confidence = null)

        val line = OcrLineBuilder.build("가 나", box(100, 200), 0.5f, listOf(noSymbolConfidence, nothing))

        assertEquals(listOf(0.6f, 0.5f), line.words.map { it.glyphs.single().confidence })
    }

    @Test
    fun `위치를 모르는 Element가 있으면 낱말을 비워 합치기에서 건드리지 않게 해요`() {
        val noBox = RawElement(text = "江南區", box = null, confidence = 0.9f, symbols = emptyList())

        val line = OcrLineBuilder.build("서울 江南區", box(100, 300), null, listOf(element("서울", 100), noBox))

        assertTrue(line.words.isEmpty())
        assertFalse(line.hasGlyphGeometry)
        assertEquals("서울 江南區", line.text)
    }

    @Test
    fun `줄 글자와 Element를 맞추지 못하면 글자 위치를 믿지 않아요`() {
        // 줄 글자는 "서울특별시"인데 Element를 이으면 "서울특별"이라(글자 빠짐) 글자 단위로 다시 만들면 원문이 바뀌어요.
        val line = OcrLineBuilder.build("서울특별시", box(100, 300), null, listOf(element("서울", 100), element("특별", 180)))

        assertFalse(line.hasGlyphGeometry)
    }

    @Test
    fun `줄 글자의 앞뒤 공백과 겹친 공백은 낱말 비교에서 무시해요`() {
        val line = OcrLineBuilder.build("  가상  누리 ", box(100, 300), null, listOf(element("가상", 100), element("누리", 200)))

        assertEquals("가상  누리", line.text)
        assertTrue(line.hasGlyphGeometry)
    }

    @Test
    fun `고르게 나누기는 코드 포인트 단위예요`() {
        val wide = String(Character.toChars(0x20000)) + "洞"

        val glyphs = OcrLineBuilder.evenSplit(wide, box(0, 100), 0.9f)

        assertEquals(listOf(String(Character.toChars(0x20000)), "洞"), glyphs.map { it.text })
        assertEquals(listOf(OcrBox(0, 100, 50, 140), OcrBox(50, 100, 100, 140)), glyphs.map { it.box })
    }
}
