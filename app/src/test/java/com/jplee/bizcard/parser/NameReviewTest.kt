package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ReviewField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 확실하지 않은 칸과 다른 후보([KoreanCardParser.analyze]). 가상 데이터만 써요. */
class NameReviewTest {

    private val parser = KoreanCardParser()
    private val mobile = ParserCases.word("M. 010-0000-1234", 100, 560, 30)

    private fun analyze(vararg lines: OcrLine) = parser.analyze(OcrResult(lines.joinToString("\n") { it.text }, lines.toList()))

    @Test
    fun `분명한 명함은 다시 읽지 않고 확인도 부탁하지 않아요`() {
        val result = analyze(
            ParserCases.word("(주)가상전기", 100, 80, 60, confidence = 0.8f),
            ParserCases.word("홍 길 동", 100, 300, 60, gap = 60, confidence = 0.7f),
            ParserCases.word("과장", 500, 320, 40), mobile,
        )
        assertEquals(emptySet<ReviewField>(), result.rereadFields)
        assertFalse(result.review.isNeeded)
    }

    @Test
    fun `글자를 확실히 읽지 못했거나 비어 있으면 다시 읽을 칸이에요`() {
        val blurry = analyze(
            ParserCases.word("(주)가상전기", 100, 80, 60, confidence = 0.5f),
            ParserCases.word("홍길동", 100, 300, 60, confidence = 0.3f), mobile,
        )
        assertEquals(setOf(ReviewField.NAME, ReviewField.COMPANY), blurry.rereadFields)

        val noName = analyze(ParserCases.word("(주)가상전기", 100, 80, 60, confidence = 0.9f), mobile)
        assertEquals(setOf(ReviewField.NAME), noName.rereadFields)

        // 넓게 띄운 이름에서 한 글자를 빠뜨리면 두 글자 이름처럼 보여요.
        val twoLetters = analyze(
            ParserCases.word("(주)가상전기", 100, 80, 60, confidence = 0.9f), ParserCases.word("홍 길", 100, 300, 60, gap = 200), mobile,
        )
        assertEquals(setOf(ReviewField.NAME), twoLetters.rereadFields)
    }

    @Test
    fun `연락처가 없으면 명함이 아닐 때가 많아 다시 읽지 않아요`() {
        val result = analyze(ParserCases.word("가상전기", 100, 80, 60, confidence = 0.2f))
        assertEquals(emptySet<ReviewField>(), result.rereadFields)
    }

    @Test
    fun `비슷하게 유력한 회사가 둘이면 다시 읽고 다른 후보로 남겨요`() {
        val result = analyze(
            ParserCases.word("가상전기", 100, 80, 60), ParserCases.word("누리설비", 100, 180, 60),
            ParserCases.word("홍 길 동", 100, 320, 60, gap = 60), mobile,
        )
        assertTrue(ReviewField.COMPANY in result.rereadFields)
        assertEquals(setOf("가상전기", "누리설비"), (result.review.companyCandidates + result.fields.company).toSet())
    }

    @Test
    fun `한글 이름과 영문 이름이 다르면 영문으로 읽은 이름을 후보로 보여 줘요`() {
        // '늘'을 '들'로 잘못 읽은 경우
        val result = analyze(
            ParserCases.word("가상전기", 100, 80, 60), ParserCases.word("최하들", 100, 300, 60),
            ParserCases.word("Haneul Choi", 100, 400, 30), mobile,
        )
        assertEquals("최하들", result.fields.name)
        assertEquals("Haneul Choi", result.fields.nameEn)
        assertEquals(setOf(ReviewField.NAME), result.review.fields)
        assertTrue("${result.review.nameCandidates}", "최하늘" in result.review.nameCandidates)
    }

    @Test
    fun `여러 이름으로 읽히는 영문은 가장 유력한 이름을 쓰고 확인을 부탁해요`() {
        // "Jun"은 준·전 등으로, "Sun"은 선·순 등으로 읽혀요.
        val result = analyze(
            ParserCases.word("가상전기", 100, 80, 60), ParserCases.word("Sun Jun Park", 100, 300, 50), mobile,
            ParserCases.word("서울특별시 중구 세종대로 110", 100, 660, 28),
        )
        assertTrue(result.fields.name, result.fields.name.startsWith("박"))
        assertEquals("Sun Jun Park", result.fields.nameEn)
        assertEquals(setOf(ReviewField.NAME), result.review.fields)
        assertTrue(result.review.nameCandidates.isNotEmpty())
        assertFalse(result.fields.name in result.review.nameCandidates)
    }

    @Test
    fun `외국 주소의 영문 이름은 바꾸지 않고 확인도 부탁하지 않아요`() {
        val result = analyze(
            ParserCases.word("Gasang Electric", 100, 80, 60), ParserCases.word("Sun Jun Park", 100, 300, 50), mobile,
            ParserCases.word("12 Sample Street, Example City, USA", 100, 660, 28),
        )
        assertEquals("Sun Jun Park", result.fields.name)
        assertEquals("", result.fields.nameEn)
        assertFalse(result.review.isNeeded)
    }

    @Test
    fun `좌표와 신뢰도가 없는 글자도 analyze와 parse의 값이 같아요`() {
        for (case in ParserCases.all) {
            val input = case.toOcrResult()
            assertEquals(case.name, parser.parse(input), parser.analyze(input).fields)
        }
    }
}
