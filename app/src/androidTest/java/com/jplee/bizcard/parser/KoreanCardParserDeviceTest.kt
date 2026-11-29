package com.jplee.bizcard.parser

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Modifier
import java.util.regex.Pattern

/**
 * 기기(Android, ICU 정규식)에서 파서를 검증해요. JVM 단위 테스트와 같은 공유 케이스(ParserCases)를 써요.
 * 실행: Checker가 에뮬레이터에서 `connectedDebugAndroidTest`로 돌려요.
 */
@RunWith(AndroidJUnit4::class)
class KoreanCardParserDeviceTest {

    private val parser = ParserModule.provideCardParser()

    @Test
    fun parserRegexesCompileOnDevice() {
        // 클래스 초기화가 실패하면(ICU PatternSyntaxException → ExceptionInInitializerError) 여기서 바로 드러나요.
        val failures = mutableListOf<String>()
        var total = 0
        for (className in ParserCases.REGEX_HOLDER_CLASSES) {
            val cls = try {
                Class.forName(className, true, javaClass.classLoader)
            } catch (t: Throwable) {
                failures += "$className 초기화 실패: $t (원인: ${t.cause})"
                continue
            }
            var count = 0
            for (field in cls.declaredFields) {
                if (!Modifier.isStatic(field.modifiers)) continue
                field.isAccessible = true
                val pattern = when (val value = field.get(null)) {
                    is Regex -> value.pattern
                    is Pattern -> value.pattern()
                    else -> continue
                }
                // 같은 패턴을 기기 정규식 엔진으로 다시 컴파일해 확인해요.
                try {
                    Pattern.compile(pattern)
                    count++
                } catch (t: Throwable) {
                    failures += "$className.${field.name}: $t"
                }
            }
            if (count == 0 && failures.none { it.startsWith(className) }) failures += "$className: 정규식 필드를 찾지 못했어요"
            total += count
        }
        assertTrue("기기에서 컴파일되지 않은 정규식:\n" + failures.joinToString("\n"), failures.isEmpty())
        assertTrue("확인한 정규식이 없어요", total > 0)
    }

    @Test
    fun syntheticCardsParseOnDevice() {
        assertNoMismatch(ParserCases.synthetic)
    }

    @Test
    fun hangulAdjacentLinesParseOnDevice() {
        assertNoMismatch(ParserCases.hangulAdjacent)
    }

    private fun assertNoMismatch(cases: List<ParserCases.Case>) {
        assertTrue("케이스가 비어 있어요", cases.isNotEmpty())
        val mismatches = ParserCases.mismatches(parser, cases)
        assertTrue(
            "기기(ICU)에서 ${cases.size}건 중 ${mismatches.size}건이 기대값과 달라요:\n" + mismatches.joinToString("\n"),
            mismatches.isEmpty(),
        )
    }
}
