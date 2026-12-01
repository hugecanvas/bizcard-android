package com.jplee.bizcard.parser

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jplee.bizcard.domain.CompanyNames
import org.junit.Assert.assertEquals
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

    @Test
    fun focusedCasesParseOnDevice() {
        assertNoMismatch(ParserCases.probe)
    }

    @Test
    fun ruleCasesParseOnDevice() {
        assertNoMismatch(ParserCases.rules)
    }

    @Test
    fun layoutCasesParseOnDevice() {
        // 글자 위치로 이름을 다시 잇기, 이름과 회사 함께 고르기, 영문 이름(v1.2)
        assertNoMismatch(ParserCases.layoutCases)
    }

    @Test
    fun nameAndCompanyRulesOnDevice() {
        assertEquals("홍길동", RomanNames.toHangul("Hong, Gil-Dong").first().hangul)
        assertTrue(RomanNames.toHangul("John Smith").isEmpty())
        assertTrue(EnglishAddress.isKorean("12, Teheran-ro 5-gil, Gangnam-gu, Seoul"))
        assertTrue(!EnglishAddress.isKorean("12 Sample Street, Example City, USA"))
        assertEquals("가상전기", CompanyNames.key("(주)가상 전기 Co., Ltd."))
    }

    @Test
    fun probeCardsParseOnDevice() {
        // 에뮬레이터 OCR 탐사 34장의 OCR 원문, 한자 16장에 다른 인식기 후보를 붙인 2차 입력, 한글 18장에 후보를 붙여도 그대로인지
        assertNoMismatch(ParserCases.probeCards)
        assertNoMismatch(ParserCases.probeHanja)
        assertNoMismatch(ParserCases.probeHanjaObserved)
        assertNoMismatch(ParserCases.probeHangulWithReadings)
    }

    @Test
    fun addressReadingRulesOnDevice() {
        // 주소 후보 검증(사전 바로잡기·버리기·짝 검사·띄어쓰기·옛 이름)
        assertNoMismatch(ParserCases.readingRules)
    }

    @Test
    fun requestsAlternativeReadingsOnlyForHanjaCards() {
        // 탐사 34장: 한자 주소 16장은 true, 한글 주소 18장은 false
        val mismatches = ParserCases.wantsAlternativeMismatches(parser)
        assertTrue("후보 요청이 기대와 다른 카드:\n" + mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    @Test
    fun adminRegionsLoadFromPackagedTable() {
        // APK에 들어간 Java 리소스(admin_regions.tsv)를 기기에서 읽는지 확인해요.
        assertEquals("2026-11-30", AdminRegions.asOf)
        assertEquals(16, AdminRegions.currentSidoCount)
        assertEquals(229, AdminRegions.sigunguCount)
        assertEquals(39, AdminRegions.guCount)
    }

    @Test
    fun addressReadingsLoadFromPackagedTable() {
        // APK에 들어간 Java 리소스(hanja_hangul.tsv)를 기기에서 읽는지 확인해요.
        assertTrue("독음표 글자 수: ${HanjaHangul.entryCount}", HanjaHangul.entryCount >= 11000)
        assertTrue("원본: ${HanjaHangul.source}", HanjaHangul.source.startsWith("Unicode Unihan 18.0.0"))
        val failures = ParserCases.hanjaReadings.mapNotNull { (hanja, hangul) ->
            HanjaHangul.toHangul(hanja).takeIf { it != hangul }?.let { "$hanja\n  기대: $hangul\n  실제: $it" }
        }
        assertTrue("기기에서 다르게 바뀐 한자:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun hanjaAddressesAreReadTheKoreanWayOnDevice() {
        // 전국 한자 주소를 정자·간체, 띄어쓰기 있음·없음 네 가지 꼴로 읽어요. 공식 한자 표기(admin_regions_hanja.tsv)도 기기에서 읽어요.
        assertTrue("한자 표기 시군구 ${RegionHanja.sigunguNames.size}곳", RegionHanja.sigunguNames.size > 240)
        val failures = HanjaAddressCases.mismatches()
        assertTrue("기기에서 기대와 다른 한자 주소 ${failures.size}개:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun refineOnDevice() {
        assertEquals(2, parser.version)
        for (case in ParserCases.refineCases) {
            val once = parser.refine(case.existing, case.rawText)
            assertEquals(case.name, case.expected, once)
            assertEquals("${case.name}: 두 번 적용", once, parser.refine(once, case.rawText))
        }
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
