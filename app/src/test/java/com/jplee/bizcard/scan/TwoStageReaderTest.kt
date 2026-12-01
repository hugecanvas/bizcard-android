package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.scan.TwoStageReader.Stage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.coroutines.cancellation.CancellationException

/** 2단계 처리 흐름(파서 판단 → 중국어 후보 → 다시 파싱 → 실패하면 1단계). 가상 데이터만 써요. */
class TwoStageReaderTest {

    private val koreanText = "김가상\n서울츄뫼라 H꿉 45\n010 0000 1234"
    private val first = OcrResult(koreanText, koreanText.lines().map { OcrLine(it) })
    private val second = OcrResult(
        text = koreanText,
        lines = listOf(
            OcrLine("김가상"),
            OcrLine("서울츄뫼라 H꿉 45", alternatives = listOf("对鲁特別市江南區 45", "서울特別市 江南區 45")),
            OcrLine("", alternatives = listOf("論峴洞 45")),
            OcrLine("010 0000 1234"),
        ),
    )
    private val infos = mutableListOf<String>()
    private val warnings = mutableListOf<Pair<String, Throwable?>>()

    /** 2단계 결과나 실패를 정해 둔 가짜 이미지 */
    private class FakePass(
        override val result: OcrResult,
        private val alternatives: () -> AlternativePass,
    ) : KoreanPass {
        var alternativeCalls = 0
        override val elapsedMs: Long = 2100

        override suspend fun readAlternatives(): AlternativePass {
            alternativeCalls++
            return alternatives()
        }

        override fun close() {}
    }

    private fun passWith(result: OcrResult = second) =
        FakePass(first) { AlternativePass(result, chineseMs = 1900, stats = AlternativeReadings.Stats(linesWithAlternatives = 1, addedLines = 1)) }

    private fun reader(parser: CardParser, enabled: Boolean = true) = TwoStageReader(
        parser = parser,
        alternativesEnabled = enabled,
        info = { infos += it },
        warn = { message, error -> warnings += message to error },
        clockMs = { 0L },
    )

    @Test
    fun `파서가 후보를 원하지 않으면 중국어로 읽지 않고 1단계 결과를 써요`() = runTest {
        val parser = AlternativeAwareParser(wants = false)
        val pass = passWith()

        val reading = reader(parser).read(pass)

        assertEquals(Stage.NOT_REQUESTED, reading.stage)
        assertEquals(0, pass.alternativeCalls)
        assertEquals(listOf(first), parser.parsed)
        assertEquals(first, reading.ocr)
        assertEquals("", reading.fields.address)
        assertTrue(infos.single(), "2단계 안 함" in infos.single())
    }

    @Test
    fun `파서가 후보를 원하면 같은 이미지를 중국어로 읽어 후보를 붙이고 다시 파싱해요`() = runTest {
        val parser = AlternativeAwareParser(wants = true)
        val pass = passWith()

        val reading = reader(parser).read(pass)

        assertEquals(Stage.ALTERNATIVES, reading.stage)
        assertEquals(1, pass.alternativeCalls)
        assertEquals(listOf(first, second), parser.parsed)
        assertEquals(1, parser.asked)
        assertEquals("对鲁特別市江南區 45", reading.fields.address) // 가짜 파서는 "特別市"가 든 첫 후보를 써요.
        assertEquals("김가상", reading.fields.name)
        assertEquals(koreanText, reading.rawText) // 저장 원문은 한국어 결과 글자예요.
        assertEquals(second, reading.ocr)
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun `2단계 결과의 원문이 달라도 저장 원문은 한국어 결과 글자예요`() = runTest {
        val pass = passWith(second.copy(text = "다른 원문"))

        val reading = reader(AlternativeAwareParser(wants = true)).read(pass)

        assertEquals(koreanText, reading.rawText)
    }

    @Test
    fun `중국어 인식이 실패하면 1단계 결과를 그대로 쓰고 실패로 만들지 않아요`() = runTest {
        val parser = AlternativeAwareParser(wants = true)
        val errors = listOf<() -> Throwable>(
            { IllegalStateException("중국어 인식기를 쓸 수 없어요") },
            { ExceptionInInitializerError(IllegalArgumentException("모델")) },
            { OutOfMemoryError("테스트") },
        )
        for (makeError in errors) {
            val pass = FakePass(first) { throw makeError() }

            val reading = reader(parser).read(pass)

            assertEquals(Stage.FALLBACK, reading.stage)
            assertEquals(first, reading.ocr)
            assertEquals("김가상", reading.fields.name)
        }
        assertEquals(3, warnings.size)
        assertTrue(warnings.all { "1단계 결과" in it.first })
    }

    @Test
    fun `후보를 넣은 다시 파싱이 실패해도 1단계 결과를 써요`() = runTest {
        val parser = object : CardParser {
            override fun parse(result: OcrResult): ParsedCardFields {
                if (result.lines.any { it.alternatives.isNotEmpty() }) throw IllegalArgumentException("후보 처리 오류")
                return SimpleParser.parse(result)
            }

            override fun wantsAlternativeReadings(result: OcrResult, parsed: ParsedCardFields) = true
        }

        val reading = reader(parser).read(passWith())

        assertEquals(Stage.FALLBACK, reading.stage)
        assertEquals(first, reading.ocr)
        assertEquals("김가상", reading.fields.name)
    }

    @Test
    fun `후보 요청 판단이 실패하면 2단계 없이 1단계 결과를 써요`() = runTest {
        val parser = object : CardParser {
            override fun parse(result: OcrResult) = SimpleParser.parse(result)
            override fun wantsAlternativeReadings(result: OcrResult, parsed: ParsedCardFields): Boolean =
                throw NoClassDefFoundError("테스트")
        }
        val pass = passWith()

        val reading = reader(parser).read(pass)

        assertEquals(Stage.NOT_REQUESTED, reading.stage)
        assertEquals(0, pass.alternativeCalls)
        assertEquals(1, warnings.size)
    }

    @Test
    fun `스위치를 끄면 1_0_0처럼 한 번만 인식해요 - 파서에 묻지도 중국어로 읽지도 않아요`() = runTest {
        val parser = AlternativeAwareParser(wants = true)
        val pass = passWith()

        val reading = reader(parser, enabled = false).read(pass)

        assertEquals(Stage.DISABLED, reading.stage)
        assertEquals(0, parser.asked)
        assertEquals(0, pass.alternativeCalls)
        assertEquals(listOf(first), parser.parsed)
        assertEquals(first, reading.ocr)
        assertTrue(infos.single(), "2단계 끔" in infos.single())
    }

    @Test
    fun `스위치를 켜면 같은 입력으로 2단계를 돌아요 - 켬과 끔의 차이`() = runTest {
        val on = reader(AlternativeAwareParser(wants = true), enabled = true).read(passWith())
        val off = reader(AlternativeAwareParser(wants = true), enabled = false).read(passWith())

        assertEquals("对鲁特別市江南區 45", on.fields.address)
        assertEquals("", off.fields.address)
        assertEquals(on.rawText, off.rawText)
    }

    @Test
    fun `기본 스위치 값은 ScanConfig 상수를 따라요`() {
        assertEquals(ScanConfig.HANJA_ALTERNATIVES_ENABLED, TwoStageReader(SimpleParser).alternativesEnabled)
    }

    @Test
    fun `1단계 파싱 실패는 던져요(지금처럼 FAILED)`() = runTest {
        try {
            reader(ThrowingParser { ExceptionInInitializerError(IllegalArgumentException("정규식")) }).read(passWith())
            fail("파서 오류가 전파되어야 해요")
        } catch (e: ExceptionInInitializerError) {
            // 기대한 동작
        }
    }

    @Test
    fun `2단계 중 취소는 다시 던져요`() = runTest {
        val pass = FakePass(first) { throw CancellationException("취소") }

        try {
            reader(AlternativeAwareParser(wants = true)).read(pass)
            fail("취소가 전파되어야 해요")
        } catch (e: CancellationException) {
            // 기대한 동작
        }
        assertTrue(warnings.isEmpty())
    }

    // ---------- 다시 읽기(v1.2) ----------

    /** 다시 읽은 글자나 실패를 정해 둔 가짜 이미지 */
    private class RereadPass(text: String, private val textOf: (RereadVariant) -> String) : KoreanPass {
        override val result = OcrResult(text, text.lines().map { OcrLine(it) })
        override val elapsedMs = 0L
        val calls = mutableListOf<RereadVariant>()
        override suspend fun readAlternatives(): AlternativePass = throw IllegalStateException("부르지 않아요")
        override suspend fun reread(variant: RereadVariant): OcrResult {
            calls += variant
            val text = textOf(variant)
            return OcrResult(text, text.lines().map { OcrLine(it) })
        }
        override fun close() {}
    }

    private val unsureName = UnsureParser(ReviewField.NAME)

    @Test
    fun `확실하지 않은 칸이 있으면 모든 방법으로 다시 읽어 비교해요`() = runTest {
        val pass = RereadPass("김가\n010 0000 1234") { "김가상\n010 0000 9999" }

        val reading = reader(unsureName).read(pass)

        assertEquals(RereadVariant.entries, pass.calls)
        assertEquals("김가상", reading.fields.name)
        assertEquals("010 0000 1234", reading.fields.mobile) // 연락처는 기본 읽기 값이에요.
        assertEquals("김가\n010 0000 1234", reading.rawText)
        assertEquals(2, reading.rereads)
        assertFalse(reading.review.isNeeded)
        assertTrue(infos.any { "2번 다시 읽음" in it })
    }

    @Test
    fun `확실하면 다시 읽지 않고, 스위치를 끄면 읽지 않고 확인만 부탁해요`() = runTest {
        val sure = RereadPass("김가상") { "다른 이름" }
        assertEquals(0, reader(SimpleParser).read(sure).rereads)
        assertTrue(sure.calls.isEmpty())

        val pass = RereadPass("김가상") { "김가" }
        val off = TwoStageReader(unsureName, rereadEnabled = false).read(pass)
        assertTrue(pass.calls.isEmpty())
        assertEquals("김가상", off.fields.name)
        assertEquals(setOf(ReviewField.NAME), off.review.fields)
    }

    @Test
    fun `다시 읽기 일부가 실패하면 나머지로 비교하고, 모두 실패하면 기본 읽기를 쓰고 확인을 부탁해요`() = runTest {
        val partly = RereadPass("김가상") { if (it == RereadVariant.NARROW) throw OutOfMemoryError("테스트") else "김가상" }
        val first = reader(unsureName).read(partly)
        assertEquals(1, first.rereads)
        assertFalse("두 번 같으면 믿어요", first.review.isNeeded)
        assertEquals(1, warnings.size)

        val failed = reader(unsureName).read(RereadPass("김가상") { throw IllegalStateException("테스트") })
        assertEquals("김가상", failed.fields.name)
        assertEquals(setOf(ReviewField.NAME), failed.review.fields)
        assertFalse("로그에 글자를 남기지 않아요", (infos + warnings.map { it.first }).any { "김가상" in it })
    }

    @Test
    fun `다시 읽는 중 취소는 다시 던져요`() = runTest {
        try {
            reader(unsureName).read(RereadPass("김가상") { throw CancellationException("취소") })
            fail("취소가 전파되어야 해요")
        } catch (e: CancellationException) {
            // 기대한 동작
        }
    }

    @Test
    fun `로그는 숫자만 남기고 명함 글자는 담지 않아요`() = runTest {
        reader(AlternativeAwareParser(wants = true)).read(passWith())
        reader(AlternativeAwareParser(wants = false)).read(passWith())
        reader(AlternativeAwareParser(wants = true)).read(FakePass(first) { throw IllegalStateException("x") })

        val all = infos + warnings.map { it.first }
        assertEquals(3, all.size)
        for (message in all) {
            listOf("김가상", "서울", "010", "特別市", "論峴洞").forEach { assertFalse(message, it in message) }
        }
        assertTrue(infos.first(), "중국어 1900ms" in infos.first())
        assertTrue(infos.first(), "한국어 2100ms" in infos.first())
        assertTrue(infos.first(), "후보 붙인 줄 1/" in infos.first())
        assertTrue(infos.first(), "새 줄 1" in infos.first())
    }
}
