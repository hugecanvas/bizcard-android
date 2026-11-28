package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class KoreanCardParserTest(private val text: String, private val expected: ParsedCardFields, private val heights: List<Int>) {
    @Test fun parsesCard() {
        val lines = text.lines().zip(heights) { s, h -> OcrLine(s, bottom = h) }
        assertEquals(expected, ParserModule.provideCardParser().parse(OcrResult(text, lines)))
    }

    companion object {
        private fun card(text: String, expected: ParsedCardFields, vararg heights: Int): Array<Any> =
            arrayOf(text, expected, heights.toList())

        @JvmStatic @Parameterized.Parameters(name = "{index}: {0}")
        fun cards(): List<Array<Any>> = listOf(
            card("㈜구름예제\n김 가 온 부장\n영업팀\nM. 010-0000-0001\nT. 02-000-0002 F. 02-000-0003\nE-mail: DEMO @ example.com.\nwww.example.com\n주소: 서울시 가상구 예제로 12\n가상빌딩 3층",
                ParsedCardFields("김가온", "㈜구름예제", "영업팀", "부장", "010-0000-0001", "02-000-0002", "02-000-0003", "demo@example.com", "www.example.com", "서울시 가상구 예제로 12 가상빌딩 3층")),
            card("Sample Inc.\nDemo Sample\nDesign Dept.\nSenior Engineer", ParsedCardFields(name = "Demo Sample", company = "Sample Inc.", department = "Design Dept.", jobTitle = "Senior Engineer")),
            card("Email.DEMO.ONE @ EXAMPLE.COM.", ParsedCardFields(email = "demo.one@example.com")),
            card("sample@example.com https://example.org/team", ParsedCardFields(email = "sample@example.com", website = "https://example.org/team")),
            card("example.co.kr", ParsedCardFields(website = "example.co.kr")),
            card("H.P +82 10 0000 0004", ParsedCardFields(mobile = "010-0000-0004")),
            card("C.P 82-10-0000-0005", ParsedCardFields(mobile = "010-0000-0005")),
            card("Office (02) 000 0006", ParsedCardFields(phone = "02-000-0006")),
            card("Direct 031.000.0007", ParsedCardFields(phone = "031-000-0007")),
            card("07000000008", ParsedCardFields(phone = "070-0000-0008")),
            card("1588-0009", ParsedCardFields(phone = "1588-0009")),
            card("011-000-0010", ParsedCardFields(mobile = "011-000-0010")),
            card("핸드폰 010-OOoO-00Il", ParsedCardFields(mobile = "010-0000-0011")),
            card("팩스: 02-000-0012", ParsedCardFields(fax = "02-000-0012")),
            card("010-0000-0013\n010-0000-0014", ParsedCardFields(mobile = "010-0000-0013", phone = "010-0000-0014")),
            card("010-0000-0015\n010-0000-0016\n대표 02-000-0017", ParsedCardFields(mobile = "010-0000-0015", phone = "02-000-0017")),
            card("Fax 010-0000-0018", ParsedCardFields(fax = "010-0000-0018")),
            card("Add. (12345) 경기도 가상시 예제로 19\n201호", ParsedCardFields(address = "(12345) 경기도 가상시 예제로 19 201호")),
            card("우)12345 가상군 예제길 20", ParsedCardFields(address = "우)12345 가상군 예제길 20")),
            card("재단법인 가상재단\n연구본부\n책임연구원", ParsedCardFields(company = "재단법인 가상재단", department = "연구본부", jobTitle = "책임연구원")),
            card("남궁예솔 대표이사", ParsedCardFields(name = "남궁예솔", jobTitle = "대표이사")),
            card("문 솔", ParsedCardFields(name = "문솔")),
            card("과장 홍예솔", ParsedCardFields(name = "홍예솔", jobTitle = "과장")),
            card("ACME DEMO\n김예솔", ParsedCardFields(name = "김예솔", company = "ACME DEMO"), 30, 18),
            card("박예솔\n이예솔", ParsedCardFields(name = "이예솔"), 12, 28),
            card("유한회사 예제팀", ParsedCardFields(company = "유한회사 예제팀")),
            card("개발팀 김예솔 대리", ParsedCardFields(name = "김예솔", department = "개발팀", jobTitle = "대리")),
            card("Example Group\nCTO", ParsedCardFields(company = "Example Group", jobTitle = "CTO")),
            card("M. 0I0-0000-0031", ParsedCardFields(mobile = "010-0000-0031")),
            card("0l0.0000.0032", ParsedCardFields(mobile = "010-0000-0032")),
            card("+82 I0 0000 0033", ParsedCardFields(mobile = "010-0000-0033")),
            card("l588-0034", ParsedCardFields(phone = "1588-0034")),
            card("oIo-oooo-oooo", ParsedCardFields()),
            card("demo0I0-0000-0035@example.com", ParsedCardFields(email = "demo0i0-0000-0035@example.com")),
            card("!!\n12345", ParsedCardFields()),
            card("", ParsedCardFields()),
        )
    }
}
