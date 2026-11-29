package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields

/**
 * JVM 단위 테스트(test, OpenJDK 정규식)와 기기 테스트(androidTest, ICU 정규식)가 함께 쓰는 가상 명함 케이스.
 * 두 환경에서 같은 결과가 나와야 해요. Kotlin 표준 라이브러리와 앱 코드만 써요(JVM/Android 전용 API 금지).
 * 이름·회사·번호·메일은 모두 가상이에요(010-0000-xxxx, 02-000(0)-xxxx, example.com).
 */
object ParserCases {

    class Case(val name: String, val text: String, val expected: ParsedCardFields, val heights: List<Int>) {
        /** heights가 있으면 줄마다 글자 높이를 주고(OcrLine.bottom), 없으면 lines를 비워 text로 파싱하게 해요. */
        fun toOcrResult(): OcrResult = OcrResult(text, text.lines().zip(heights) { s, h -> OcrLine(s, bottom = h) })

        override fun toString(): String = name
    }

    private fun card(text: String, expected: ParsedCardFields, vararg heights: Int): Case =
        Case(displayName(text), text, expected, heights.toList())

    /** 테스트 이름에 보이지 않는 공백이 섞이지 않게 바꿔 보여줘요. */
    private fun displayName(text: String): String = text
        .replace("\n", " / ")
        .replace(" ", "<NBSP>")
        .replace("　", "<전각공백>")
        .ifEmpty { "<빈 텍스트>" }

    /** 기존 합성 명함 케이스 (KoreanCardParserTest에서 옮겨 왔어요) */
    val synthetic: List<Case> = listOf(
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

    /**
     * 한글과 영문·숫자가 붙어 있거나 NBSP·전각 공백이 섞인 OCR 줄.
     * ICU와 OpenJDK의 \b·\w·\s 해석 차이가 드러나는 입력이라 기기에서 꼭 확인해요.
     */
    val hangulAdjacent: List<Case> = listOf(
        card("회사www.example.com", ParsedCardFields(website = "www.example.com")),
        card("홈페이지:www.example.co.kr", ParsedCardFields(website = "www.example.co.kr")),
        card("TEL.02-0000-1234", ParsedCardFields(phone = "02-0000-1234")),
        card("휴대폰010-0000-1234", ParsedCardFields(mobile = "010-0000-1234")),
        card("Mobile:010-0000-1235", ParsedCardFields(mobile = "010-0000-1235")),
        card("팩스02-0000-5678", ParsedCardFields(fax = "02-0000-5678")),
        card("T.02-0000-1234/F.02-0000-5678", ParsedCardFields(phone = "02-0000-1234", fax = "02-0000-5678")),
        card("주소:서울특별시 가상구 가상로 42", ParsedCardFields(address = "서울특별시 가상구 가상로 42")),
        card("Address서울특별시 가상구 가상로 42", ParsedCardFields(address = "서울특별시 가상구 가상로 42")),
        card("서울특별시 가상구　가상로 42", ParsedCardFields(address = "서울특별시 가상구 가상로 42")),
        card("Tel. 02-0000-1234　Fax. 02-0000-5678", ParsedCardFields(phone = "02-0000-1234", fax = "02-0000-5678")),
        card("E-mail:　demo@example.com", ParsedCardFields(email = "demo@example.com")),
        card("E-mail:demo @ example.com", ParsedCardFields(email = "demo@example.com")),
        card(
            "(주)가상테크\n홍 길 동　부장\nTEL.02-0000-1234\nM. 010-0000-1234\n" +
                "E-mail:　demo@example.com\n회사www.example.com\n주소:서울특별시 가상구 가상로 42",
            ParsedCardFields(
                name = "홍길동", company = "(주)가상테크", jobTitle = "부장", mobile = "010-0000-1234",
                phone = "02-0000-1234", email = "demo@example.com", website = "www.example.com",
                address = "서울특별시 가상구 가상로 42",
            ),
        ),
    )

    val all: List<Case> = synthetic + hangulAdjacent

    /**
     * parser 패키지에서 정적 Regex 필드를 가진 클래스. 기기 테스트가 이 클래스들을 초기화해 정규식이 ICU에서
     * 컴파일되는지 확인해요. 목록이 빠짐없는지는 JVM의 RegexPortabilityTest가 검사해요.
     */
    val REGEX_HOLDER_CLASSES: List<String> = listOf(
        "com.jplee.bizcard.parser.KoreanCardParserKt",
        "com.jplee.bizcard.parser.ParserDictionaries",
        "com.jplee.bizcard.parser.ContactReaderKt",
        "com.jplee.bizcard.parser.AddressCheck",
    )

    /** 기대값과 다른 케이스를 설명 문자열로 돌려줘요. 파싱 중 예외/오류(초기화 실패 포함)도 실패로 담아요. */
    fun mismatches(parser: CardParser, cases: List<Case>): List<String> = cases.mapNotNull { case ->
        val actual = runCatching { parser.parse(case.toOcrResult()) }
        actual.fold(
            onSuccess = { if (it == case.expected) null else "${case.name}\n  기대: ${case.expected}\n  실제: $it" },
            onFailure = { "${case.name}\n  예외: $it" },
        )
    }
}
