package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier
import java.util.jar.JarFile
import java.util.regex.Pattern

/**
 * Android의 java.util.regex는 ICU 기반이라 OpenJDK(JVM 단위 테스트)와 문법 해석이 달라요.
 * JVM에서는 ICU를 돌릴 수 없으므로, parser 패키지의 정규식 패턴에 ICU에서 깨지거나 뜻이 달라지는
 * 문법이 없는지 정적으로 검사해요. (실제 사고: "[:."를 ICU가 POSIX 속성식으로 읽어 PatternSyntaxException)
 */
class RegexPortabilityTest {

    private val packageName = "com.jplee.bizcard.parser"

    @Test
    fun parserRegexFieldsAvoidIcuIncompatibleSyntax() {
        val patterns = collectRegexFields()
        // 검사가 헛돌지 않도록 알려진 필드가 실제로 수집됐는지 확인해요.
        assertTrue("수집된 정규식: ${patterns.keys}", "KoreanCardParserKt.addressLabel" in patterns)
        assertTrue("수집된 정규식: ${patterns.keys}", "ParserDictionaries.COMPANY_MARKER" in patterns)
        assertTrue("정규식 필드가 너무 적어요: ${patterns.keys}", patterns.size >= 10)

        val problems = patterns.flatMap { (field, pattern) ->
            portabilityProblems(pattern).map { "$field: $it\n    $pattern" }
        }
        assertTrue("ICU/OpenJDK 해석이 다른 정규식 문법:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun deviceTestRegexHolderListIsComplete() {
        // 기기 테스트(KoreanCardParserDeviceTest)는 ParserCases.REGEX_HOLDER_CLASSES만 초기화해 ICU 컴파일을 확인해요.
        // 정적 Regex/Pattern 필드를 가진 클래스가 새로 생기면 그 목록에도 넣어야 해요.
        val holders = parserClasses().filter { cls ->
            cls.declaredFields.any {
                Modifier.isStatic(it.modifiers) &&
                    (Regex::class.java.isAssignableFrom(it.type) || Pattern::class.java.isAssignableFrom(it.type))
            }
        }.map { it.name }.toSet()
        assertEquals(holders, ParserCases.REGEX_HOLDER_CLASSES.toSet())
    }

    @Test
    fun parserSourcesAvoidIcuIncompatibleSyntax() {
        // 함수 안에서 바로 만든 Regex(...)는 리플렉션으로 못 잡으므로 소스도 훑어요(주석 줄 제외).
        val dir = listOf(
            File("src/main/java/com/jplee/bizcard/parser"),
            File("app/src/main/java/com/jplee/bizcard/parser"),
        ).firstOrNull { it.isDirectory } ?: run {
            fail("parser 소스 폴더를 찾지 못했어요 (작업 폴더: ${File(".").absolutePath})")
            return
        }
        val forbidden = listOf("[:", "[^:", "\\w", "\\W", "\\d", "\\D", "\\b", "\\B", "\\p{", "\\P{", "(?x", "(?ix", "(?xi")
        val problems = mutableListOf<String>()
        val files = dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".kt") }
        assertTrue("parser 소스 파일이 없어요: $dir", files.isNotEmpty())
        for (file in files) {
            file.readLines().forEachIndexed { index, line ->
                val code = line.trimStart()
                if (code.startsWith("//") || code.startsWith("*") || code.startsWith("/*")) return@forEachIndexed
                forbidden.filter { it in line }.forEach { problems += "${file.name}:${index + 1}: '$it'\n    ${line.trim()}" }
            }
        }
        assertTrue("ICU/OpenJDK 해석이 다른 정규식 문법:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun checkerDetectsKnownBadPatterns() {
        // 검사기 자체가 동작하는지 확인 (이번 장애의 원래 패턴 포함)
        assertTrue(portabilityProblems("""(?i)^(?:주소\s*[:.]?|a[.:])\s*""").isNotEmpty())
        assertTrue(portabilityProblems("""[^:]+""").isNotEmpty())
        assertTrue(portabilityProblems("""[[:alpha:]]""").isNotEmpty())
        assertTrue(portabilityProblems("""\w+""").isNotEmpty())
        assertTrue(portabilityProblems("""\bTel\b""").isNotEmpty())
        assertTrue(portabilityProblems("""\d{3}""").isNotEmpty())
        assertTrue(portabilityProblems("""\p{Alpha}""").isNotEmpty())
        assertTrue(portabilityProblems("""(?ix)a b""").isNotEmpty())
        assertTrue(portabilityProblems("""[a-z--q]""").isNotEmpty())
        // 문제없는 패턴
        assertTrue(portabilityProblems("""(?i)^(?:주소\s*[.:]?|a[.:])\s*""").isEmpty())
        assertTrue(portabilityProblems("""\[:\]""").isEmpty())
        assertTrue(portabilityProblems("""(?i:(?<![a-z])inc\.?)[0-9]+[\s.-]*""").isEmpty())
    }

    @Test
    fun unicodeSpacesAreNormalizedBeforeMatching() {
        // ICU의 \s는 NBSP/전각 공백도 포함하지만 OpenJDK는 아니에요. 파서가 미리 ' '로 바꿔 두 환경을 같게 만들어요.
        val text = "F. 02-000-0003\n주소:　서울시 가상구 예제로 12"
        assertEquals(
            ParsedCardFields(fax = "02-000-0003", address = "서울시 가상구 예제로 12"),
            parse(text),
        )
    }

    @Test
    fun hangulNextToLabelsUsesAsciiBoundaries() {
        // \b 대신 ASCII 기준 경계를 써서, 라벨/주소 앞뒤에 한글이 붙어도 ICU와 OpenJDK가 같게 동작해요.
        assertEquals(ParsedCardFields(website = "www.example.com"), parse("홈페이지www.example.com"))
        assertEquals(ParsedCardFields(address = "서울시 가상구 예제로 12"), parse("Address서울시 가상구 예제로 12"))
        assertEquals(ParsedCardFields(address = "서울시 가상구 예제로 12"), parse("Add. 서울시 가상구 예제로 12"))
    }

    private fun parse(text: String): ParsedCardFields =
        ParserModule.provideCardParser().parse(OcrResult(text, text.lines().map { OcrLine(it) }))

    /** parser 패키지(main) 클래스의 정적 Regex/Pattern 필드 → 패턴 문자열 */
    private fun collectRegexFields(): Map<String, String> {
        val result = linkedMapOf<String, String>()
        for (cls in parserClasses()) {
            for (field in cls.declaredFields) {
                if (!Modifier.isStatic(field.modifiers)) continue
                val isRegex = Regex::class.java.isAssignableFrom(field.type)
                val isPattern = Pattern::class.java.isAssignableFrom(field.type)
                if (!isRegex && !isPattern) continue
                field.isAccessible = true
                val pattern = when (val value = field.get(null)) {
                    is Regex -> value.pattern
                    is Pattern -> value.pattern()
                    else -> continue
                }
                result["${cls.simpleName}.${field.name}"] = pattern
            }
        }
        return result
    }

    private fun parserClasses(): List<Class<*>> {
        val path = packageName.replace('.', '/')
        val location = File(ParserDictionaries::class.java.protectionDomain.codeSource.location.toURI())
        val names = if (location.isDirectory) {
            File(location, path).listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".class") }.map { it.name }
        } else {
            JarFile(location).use { jar ->
                jar.entries().asSequence().map { it.name }
                    .filter { it.startsWith("$path/") && it.endsWith(".class") && it.indexOf('/', path.length + 1) < 0 }
                    .map { it.substringAfterLast('/') }
                    .toList()
            }
        }
        assertTrue("parser 클래스를 찾지 못했어요: $location", names.isNotEmpty())
        return names.map { Class.forName("$packageName.${it.removeSuffix(".class")}", true, javaClass.classLoader) }
    }

    /** ICU와 OpenJDK가 다르게 해석하는 정규식 문법을 찾아요. */
    private fun portabilityProblems(pattern: String): List<String> {
        val problems = mutableListOf<String>()
        var inClass = 0
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            if (c == '\\' && i + 1 < pattern.length) {
                val n = pattern[i + 1]
                if (n in "wWdDbB") problems += "\\$n: ICU는 유니코드 기준, OpenJDK는 ASCII 기준 (index $i)"
                if (n == 'p' || n == 'P') problems += "\\$n{..}: 속성 이름이 엔진마다 달라요 (index $i)"
                i += 2
                continue
            }
            when {
                c == '[' -> {
                    if (pattern.startsWith(":", i + 1) || pattern.startsWith("^:", i + 1)) {
                        problems += "'[:': ICU가 POSIX 속성식([:alpha:])으로 읽어요 (index $i)"
                    }
                    inClass++
                }
                c == ']' && inClass > 0 -> inClass--
                inClass > 0 && c == '-' && pattern.getOrNull(i + 1) == '-' -> problems += "'--': ICU에서는 차집합 (index $i)"
            }
            i++
        }
        Regex("""\(\?[a-zA-Z]*[xdUuw][a-zA-Z]*[):]""").find(pattern)?.let {
            problems += "플래그 ${it.value}: 엔진마다 지원/의미가 달라요"
        }
        return problems
    }
}
