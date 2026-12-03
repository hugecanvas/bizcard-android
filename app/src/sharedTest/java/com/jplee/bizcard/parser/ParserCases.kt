package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrRect
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.OcrToken
import com.jplee.bizcard.domain.model.ParsedCardFields

/**
 * JVM 단위 테스트(test, OpenJDK 정규식)와 기기 테스트(androidTest, ICU 정규식)가 함께 쓰는 가상 명함 케이스.
 * 두 환경에서 같은 결과가 나와야 해요. Kotlin 표준 라이브러리와 앱 코드만 써요(JVM/Android 전용 API 금지).
 * 이름·회사·번호·메일은 모두 가상이에요(010-0000-xxxx, 02-000(0)-xxxx, example.com).
 */
object ParserCases {

    class Case(val name: String, val text: String, val expected: ParsedCardFields, val lines: List<OcrLine>) {
        /** heights가 있으면 줄마다 글자 높이를 주고(OcrLine.bottom), 없으면 lines를 비워 text로 파싱하게 해요. */
        fun toOcrResult(): OcrResult = OcrResult(text, lines)

        override fun toString(): String = name
    }

    private fun card(text: String, expected: ParsedCardFields, vararg heights: Int): Case =
        Case(displayName(text), text, expected, text.lines().zip(heights.asList()) { s, h -> OcrLine(s, bottom = h) })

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
        // 점이나 하이픈을 쉼표·밑줄로 읽은 번호
        card("H.P 010,0000,0031", ParsedCardFields(mobile = "010-0000-0031")),
        card("M. 010, 0000. 0032", ParsedCardFields(mobile = "010-0000-0032")),
        card("010.0000,0033", ParsedCardFields(mobile = "010-0000-0033")),
        card("TEL : 031,000,0034\nFAX : 031_000_0035", ParsedCardFields(phone = "031-000-0034", fax = "031-000-0035")),
        card("T.(02) 000, 0036", ParsedCardFields(phone = "02-000-0036")),
        card("T. 02-000-0037, 0038 / 010-0000-0039", ParsedCardFields(mobile = "010-0000-0039", phone = "02-000-0037")),
        card("012,345,67890", ParsedCardFields()),
        // 맨 앞 글자를 잘못 읽은 휴대폰 번호
        card("HO10-0000-0041", ParsedCardFields(mobile = "010-0000-0041")),
        card("H 02-000-0042", ParsedCardFields(phone = "02-000-0042")),
        card("G010 0000 0043", ParsedCardFields(mobile = "010-0000-0043")),
        card("휴대폰 10-0000-0044", ParsedCardFields(mobile = "010-0000-0044")),
        card("10-0000-0045", ParsedCardFields()),
        // 다른 표지가 붙은 휴대폰 번호는 휴대폰 칸이 비어 있을 때만 옮김
        card("TEL 010-0000-0046\nFAX 02-000-0047", ParsedCardFields(mobile = "010-0000-0046", fax = "02-000-0047")),
        card("T. 02-000-0048\n대표전화 010-0000-0049", ParsedCardFields(mobile = "010-0000-0049", phone = "02-000-0048")),
        card("TEL 010-0000-0051\nH.P 010-0000-0052", ParsedCardFields(mobile = "010-0000-0052", phone = "010-0000-0051")),
        card("Add. (12345) 경기도 가상시 예제로 19\n201호", ParsedCardFields(address = "(12345) 경기도 가상시 예제로 19 201호")),
        card("우)12345 가상군 예제길 20", ParsedCardFields(address = "우)12345 가상군 예제길 20")),
        card("재단법인 가상재단\n연구본부\n책임연구원", ParsedCardFields(company = "재단법인가상재단", department = "연구본부", jobTitle = "책임연구원")),
        card("남궁예솔 대표이사", ParsedCardFields(name = "남궁예솔", jobTitle = "대표이사")),
        card("문 솔", ParsedCardFields(name = "문솔")),
        card("과장 홍예솔", ParsedCardFields(name = "홍예솔", jobTitle = "과장")),
        card("ACME DEMO\n김예솔", ParsedCardFields(name = "김예솔", company = "ACME DEMO"), 30, 18),
        card("박예솔\n이예솔", ParsedCardFields(name = "이예솔"), 12, 28),
        card("유한회사 예제팀", ParsedCardFields(company = "유한회사예제팀")),
        card("개발팀 김예솔 대리", ParsedCardFields(name = "김예솔", department = "개발팀", jobTitle = "대리")),
        card("Example Group\nCTO", ParsedCardFields(company = "Example Group", jobTitle = "CTO")),
        card("M. 0I0-0000-0031", ParsedCardFields(mobile = "010-0000-0031")),
        card("0l0.0000.0032", ParsedCardFields(mobile = "010-0000-0032")),
        card("+82 I0 0000 0033", ParsedCardFields(mobile = "010-0000-0033")),
        card("l588-0034", ParsedCardFields(phone = "1588-0034")),
        card("oIo-oooo-oooo", ParsedCardFields()),
        card("demo0I0-0000-0035@example.com", ParsedCardFields(email = "demo0i0-0000-0035@example.com")),
        // v1.3.2: 한 글자씩 띄어 쓴 직함. 영문 직함보다 앞서고, 붙여 쓴 한글 직함이 따로 있으면 그쪽을 써요. 구간 일부만 잇지 않아요.
        card("홍가온\n부 장", ParsedCardFields(name = "홍가온", jobTitle = "부장")),
        card("홍가온\n부 장\nManager", ParsedCardFields(name = "홍가온", jobTitle = "부장")),
        card("홍가온\n이 사\n공학박사", ParsedCardFields(name = "홍가온", jobTitle = "공학박사")),
        card("홍가온\n가 상 이 사", ParsedCardFields(name = "홍가온")),
        // v1.3.2: 메일 아이디·웹 주소의 쉼표, 가운데가 띄어 읽힌 메일 도메인(웹 주소로 바로잡음), "+ 82" 번호
        card("gil,dong@example.com", ParsedCardFields(email = "gil.dong@example.com")),
        card("www.example.com,gil@example.com", ParsedCardFields(email = "gil@example.com", website = "www.example.com")),
        card("010-0000-0061,gil@example.com", ParsedCardFields(mobile = "010-0000-0061", email = "gil@example.com")),
        card("www.example.co,kr", ParsedCardFields(website = "www.example.co.kr")),
        card("E-mail gildong@exanple site.co.kr\nwww.example-site.co.kr",
            ParsedCardFields(email = "gildong@example-site.co.kr", website = "www.example-site.co.kr")),
        card("gildong@sample site.co.kr", ParsedCardFields()),
        card("FAX :+ 82-51-000-0062", ParsedCardFields(fax = "051-000-0062")),
        card("CELL: + 82-10-0000-0063", ParsedCardFields(mobile = "010-0000-0063")),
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

    // 에뮬레이터 탐사에서 합성 명함을 읽어 얻은 OCR 줄. 자간으로 갈린 줄은 인쇄 배치로 좌표를 근사해요.
    val probe: List<Case> = listOf(
        card("기획팀 김 가람 괴과장", ParsedCardFields(name = "김가람", department = "기획팀")),
        card("가상누리\n김가람 Kim Ga-ram\n과장 | 기획팀",
            ParsedCardFields(name = "김가람", company = "가상누리", department = "기획팀", jobTitle = "과장", nameEn = "Kim Ga-ram"), 42, 56, 24),
        Case("p05 자간이 넓은 이름", "최\n하 들\n부장", ParsedCardFields(name = "최하들", jobTitle = "부장"),
            listOf(OcrLine("최", 60, 150, 145, 240), OcrLine("하 들", 220, 151, 475, 241), OcrLine("부장", 485, 180, 545, 210))),
        Case("p07 자간이 넓은 상호", "가\n상\n리\n강예린", ParsedCardFields(name = "강예린", company = "가상리"),
            listOf(OcrLine("가", 60, 35, 123, 99), OcrLine("상", 162, 36, 225, 100),
                OcrLine("리", 365, 36, 428, 100), OcrLine("강예린", 60, 150, 310, 235))),
        card("()가상누리\n홍예솔", ParsedCardFields(name = "홍예솔", company = "가상누리"), 38, 48),
        card("다온 시스템\n류시안", ParsedCardFields(name = "류시안", company = "다온시스템"), 44, 66),
        card("주소: 귀 R가즘튜 235", ParsedCardFields()),
        card("서울 강남구 습4로7 45, 가상빌딩 3층", ParsedCardFields()),
        card("서울特別市 江南區 論峴洞 45", ParsedCardFields(address = "서울특별시 강남구 논현동 45")),
        card("주소: 京畿道 金浦市 가상路 7", ParsedCardFields(address = "경기도 김포시 가상로 7")),
        card("M. 010-0000-31 01", ParsedCardFields(mobile = "010-0000-3101")),
        card("M\n0 10 - 0000 -9 30 1\nT\n0 2 -0 000 -930 2\nF\n0 2 - 0 0 00 -930 3",
            ParsedCardFields(mobile = "010-0000-9301", phone = "02-0000-9302", fax = "02-0000-9303")),
        card("백스 02-0000-2603", ParsedCardFields(fax = "02-0000-2603")),
        card("패스 02-0000-3403", ParsedCardFields(fax = "02-0000-3403")),
        card("ta e o @exa mple.co m", ParsedCardFields(email = "taeo@example.com")),
        card("E. ta e o @example.com", ParsedCardFields(email = "taeo@example.com")),
        card("garam@example,com", ParsedCardFields(email = "garam@example.com")),
        card("naraeCexample.com", ParsedCardFields(email = "narae@example.com")),
        card("WEb: WWW.example.com/Contact", ParsedCardFields(website = "www.example.com/Contact")),
        card("TEL 031-000-2222 FAX 031-000-3333", ParsedCardFields(phone = "031-000-2222", fax = "031-000-3333")),
        card("MO10.0000.5678", ParsedCardFields(mobile = "010-0000-5678")),
        card("CELL O10-0000-2801", ParsedCardFields(mobile = "010-0000-2801")),
        card("T. 02-0000 1234 (내선 123)", ParsedCardFields(phone = "02-0000-1234")),
        card("Tel : 02)0000-3456", ParsedCardFields(phone = "02-0000-3456")),
        card("010-0000-9101 02-0000-9102", ParsedCardFields(mobile = "010-0000-9101", phone = "02-0000-9102")),
        card("사업자번호 123-45-67890\n2026-11-29\n(12345)", ParsedCardFields()),
    )

    /** 줄 상자(원본 1400×850 기준 좌표). 탐사 카드는 manifest.json printedRuns의 x·y·글자 크기로 근사했어요. */
    private fun L(text: String, left: Int, top: Int, right: Int, bottom: Int) = OcrLine(text, left, top, right, bottom)

    private fun probe(name: String, expected: ParsedCardFields, vararg lines: OcrLine): Case =
        Case(name.trim(), lines.joinToString("\n") { it.text }, expected, lines.toList())

    /**
     * 에뮬레이터 OCR 탐사 34장(.orch/ocr-probe/results.json)의 OCR 원문 그대로. 한국어 인식기만 쓴 1.0 결과라 한자 주소는 쓰레기 글자예요.
     * 기대값은 탐사의 의도 값에 v1.1 표기 규칙(회사 한글 공백 제거)을 적용하고, OCR이 잘못 읽거나 빠뜨려 파서로 되살릴 수 없는 값
     * (results.md 4.6: 늘→들, 누 빠짐, 예→에, 총→종, 태테, 데혜, 디자인센 러, 번지 숫자 누락, 메일 로컬 부분 '.' 누락)과
     * 한자 미인식 주소(빈 값)는 OCR 결과대로 적었어요.
     */
    val probeCards: List<Case> = listOf(
        probe("p01 ", ParsedCardFields(name = "박서연", company = "주식회사예시물산", department = "영업팀", jobTitle = "대리", mobile = "010-0000-1001", phone = "02-0000-1002", fax = "02-0000-1003", email = "seoyeon@example.com", website = "www.example.com", address = "서울특별시 강남구 테헤란로 123, 4층"),
            L("주식회사 예시물산", 90, 70, 436, 118), L("박서연", 90, 200, 306, 280), L("대리", 358, 200, 423, 236), L("영업팀", 90, 320, 176, 352), L("M. 010-0000-1001", 90, 450, 495, 480), L("T. 02-0000-1002", 90, 500, 468, 530), L("F. 02-0000-1003", 90, 550, 468, 580), L("E. seoyeon@example.com", 90, 600, 657, 630), L("www.example.com", 90, 650, 495, 680), L("서울특별시 강남구 테헤란로 123, 4층", 90, 740, 576, 770)),
        probe("p02 ", ParsedCardFields(name = "김가람", company = "가상누리", department = "기획팀", jobTitle = "과장", mobile = "010-0000-2001", phone = "02-0000-2002", email = "garam@example.com", address = "서울특별시 중구 세종대로 110"),
            L("가상누리", 90, 70, 306, 130), L("김가람", 90, 210, 317, 294), L("과장", 431, 210, 496, 246), L("기획팀", 90, 330, 176, 362), L("M. 010-0000-2001", 90, 450, 495, 480), L("T. 02-0000-2002", 90, 500, 468, 530), L("E. garam@example.com", 90, 550, 603, 580), L("서울특별시 중구 세종대로 110", 90, 740, 468, 770)),
        probe("p03 한자 주소 미인식", ParsedCardFields(name = "김가람", company = "주식회사가상누리", department = "전략기획팀", jobTitle = "팀장", mobile = "010-0000-9012", phone = "02-0000-3456", email = "garam_lee@example.co.kr"),
            L("주식회사 가상 누리", 90, 70, 450, 120), L("김 가람", 90, 210, 306, 290), L("팀장", 388, 210, 453, 246), L("전략기획팀", 90, 330, 234, 362), L("H.P) 010-0000-9012", 90, 450, 549, 480), L("Tel : 02)0000-3456", 90, 500, 522, 530), L("E. garam_lee@example.co.kr", 90, 550, 765, 580), L("짜과 효W표 235", 90, 740, 306, 770)),
        probe("p04 ", ParsedCardFields(name = "이도윤", company = "(주)가상누리", department = "AI플랫폼연구소", jobTitle = "책임연구원", mobile = "010-0000-7890", phone = "070-0000-4444", email = "doyun@example.kr"),
            L("(주)가상누리", 90, 70, 405, 120), L("이도윤", 90, 210, 306, 290), L("책임연구원", 445, 210, 598, 244), L("AI플랫폼연구소", 90, 330, 320, 362), L("010 0000 7890", 90, 450, 387, 480), L("직통 070-0000-4444", 90, 500, 495, 530), L("Email: doyun@example.kr", 90, 550, 684, 580), L("서울케과 끓E t 23", 90, 740, 333, 770)),
        probe("p05 자간 줄 합침, 늘→들 오인식", ParsedCardFields(name = "최하들", nameEn = "Haneul Choi", company = "가상누리주식회사", department = "경영지원본부", jobTitle = "부장", mobile = "010-0000-5678", phone = "031-000-2222", fax = "031-000-3333", email = "haneul.choi@example.com"),
            L("가상누리 주식회사", 90, 70, 436, 118), L("최", 90, 195, 180, 285), L("하 들", 250, 195, 660, 285), L("부장", 543, 195, 608, 231), L("Haneul Choi", 90, 320, 360, 350), L("경영지원본부", 90, 370, 252, 400), L("MO10.0000.5678", 90, 470, 468, 500), L("TEL 031-000-2222 FAX 031-000-3333", 90, 520, 900, 550), L("HANEUL.CHOI@EXAMPLE.COM", 90, 570, 711, 600), L("쇼 라 OOF을 7", 90, 740, 279, 770)),
        probe("p06 OCR이 낀 공백(Exam ple, 플랫폼개 발팀)", ParsedCardFields(name = "정민준", nameEn = "Minjun Jung", company = "Exam ple가상누리", department = "플랫폼개 발팀", jobTitle = "선임", mobile = "010-0000-1111", phone = "02-0000-1234", email = "gar.am@example.com", website = "www.example.co.kr"),
            L("Exam ple 가상누리", 90, 70, 625, 124), L("정 민준", 90, 210, 306, 290), L("Minjun Jung", 421, 210, 727, 244), L("플랫폼개 발팀 선임", 90, 330, 320, 362), L("+82 10-0000-1111", 90, 450, 495, 480), L("T. 02-0000-1234", 90, 500, 468, 530), L("gar.am@example.com", 90, 550, 576, 580), L("WwW.example.co.kr", 90, 600, 549, 630), L("서울B과 H좌E 45", 90, 740, 333, 770)),
        probe("p07 자간 줄 합침, 누 빠짐", ParsedCardFields(name = "강예린", company = "가상리", jobTitle = "디자이너", mobile = "010-0000-7001", phone = "1588-0000", email = "yerin@example.com"),
            L("가", 90, 60, 154, 124), L("상", 298, 60, 362, 124), L("리", 714, 60, 778, 124), L("강예린", 90, 210, 306, 290), L("디자이너", 417, 210, 539, 244), L("브랜드리자인 림", 90, 330, 292, 362), L("대표 1588-0000", 90, 450, 387, 480), L("M 010-0000-7001", 90, 500, 468, 530), L("yerin@example.com", 90, 550, 549, 580)),
        probe("p08 ", ParsedCardFields(name = "조하준", company = "에시상사", department = "해외영업부", jobTitle = "차장", mobile = "010-0000-8001", phone = "02-0000-8002", email = "hajun@example.com"),
            L("에시상사", 90, 70, 263, 118), L("조하준", 90, 200, 306, 280), L("차장", 360, 200, 425, 236), L("해외영업부", 90, 320, 234, 352), L("M. 010-0000-8001", 90, 450, 495, 480), L("T. 02-0000-8002", 90, 500, 468, 530), L("E. hajun@example.com", 90, 550, 603, 580), L("서울#케라 F표m 드 123-45", 90, 740, 495, 770)),
        probe("p09 ", ParsedCardFields(name = "윤지우", company = "주식회사다온시스템", department = "기술지원팀", jobTitle = "과장", mobile = "010-0000-8101", phone = "051-000-8102", fax = "051-000-8103", email = "jiwoo@example.co.kr"),
            L("주식회사 다온시스템", 90, 70, 479, 118), L("윤지우", 90, 200, 306, 280), L("과장", 360, 200, 425, 236), L("기술지원팀", 90, 320, 234, 352), L("Mobile 010-0000-8101", 90, 450, 603, 480), L("Tel 051-000-8102", 90, 500, 495, 530), L("Fax 051-000-8103", 90, 550, 495, 580), L("jiwoo@example.co.kr", 90, 600, 603, 630)),
        probe("p10 주소: 표지 + 쓰레기 주소", ParsedCardFields(name = "장서준", company = "가온테크주식회사", department = "솔루션사업부", jobTitle = "대리", mobile = "010-0000-8201", phone = "031-000-8202", email = "seojun@example.kr", website = "www.example.kr"),
            L("가온테크 주식회사", 90, 70, 436, 118), L("장서준", 90, 200, 306, 280), L("대리", 360, 200, 425, 236), L("솔루션사업부", 90, 320, 263, 352), L("M010-0000-8201", 90, 450, 468, 480), L("T 031-000-8202", 90, 500, 441, 530), L("seojun@example.kr", 90, 550, 549, 580), L("www.example.kr", 90, 600, 468, 630), L("주소: 귀 R가즘튜 235", 90, 740, 387, 770)),
        probe("p11 @→C 메일", ParsedCardFields(name = "임나래", company = "한빛가상주식회사", jobTitle = "실장", mobile = "010-0000-8301", phone = "02-0000-8302", fax = "02-0000-8303", email = "narae@example.com"),
            L("한빛가상 주식회사", 90, 70, 436, 118), L("임나래", 90, 200, 306, 280), L("실장", 360, 200, 425, 236), L("디자인센 러", 90, 320, 234, 352), L("M. 010-0000-8301", 90, 450, 495, 480), L("T. 02-0000-8302", 90, 500, 468, 530), L("F. 02-0000-8303", 90, 550, 468, 580), L("naraeCexample.com", 90, 600, 549, 630), L("서울페라 끓E법 L 23", 90, 740, 360, 770)),
        probe("p12 ", ParsedCardFields(name = "한도현", company = "(주)누리소프트", department = "연구개발본부", jobTitle = "수석", mobile = "010-0000-8401", phone = "032-000-8402", email = "dohyun@example.com"),
            L("(주)누리소프트", 90, 70, 436, 118), L("한도현", 90, 200, 306, 280), L("수석", 358, 200, 423, 236), L("연구개발본부", 90, 320, 263, 352), L("M 010-0000-8401", 90, 450, 443, 478), L("T 032-000-8402", 90, 495, 418, 523), L("dohyun@example.com", 90, 540, 544, 568), L("JI과 쾌 소튜피 12", 90, 760, 268, 782)),
        probe("p13 로+숫자 쓰레기 주소", ParsedCardFields(name = "오수아", company = "예시물산", department = "마케팅팀", jobTitle = "매니저", mobile = "010-0000-8501", phone = "02-0000-8502", email = "sua@example.com"),
            L("예시물산", 90, 70, 277, 122), L("오수아", 90, 200, 306, 280), L("매니저", 358, 200, 455, 236), L("마케팅팀", 90, 320, 205, 352), L("M 010-0000-8501", 90, 450, 468, 480), L("T 02-0000-8502", 90, 500, 441, 530), L("sua@example.com", 90, 550, 495, 580), L("서울 강남구 습4로7 45, 가상빌딩 3층", 90, 740, 576, 770)),
        probe("p14 (株) → ()", ParsedCardFields(name = "송다온", company = "가상누리", department = "경영기획실", jobTitle = "이사", mobile = "010-0000-8601", phone = "02-0000-8602", email = "daon@example.co.kr"),
            L("()가상누리", 90, 70, 349, 118), L("송다온", 90, 200, 306, 280), L("이사", 360, 200, 425, 236), L("경영기획실", 90, 320, 234, 352), L("M. 010-0000-8601", 90, 450, 441, 476), L("T. 02-0000-8602", 90, 492, 418, 518), L("daon@example.co.kr", 90, 534, 511, 560), L("RR 2WE4S 235", 90, 760, 270, 780)),
        probe("p15 묶음 안 공백 번호", ParsedCardFields(name = "서지호", company = "주식회사예시물산", department = "구매팀", jobTitle = "과장", mobile = "010-0000-9101", phone = "02-0000-9102", fax = "02-0000-9103", email = "jiho@example.com", website = "www.example.co.kr", address = "경기도 수원시 팔달구 효원로 1"),
            L("주식회사 예시물산", 90, 70, 378, 110), L("서지호", 90, 200, 263, 264), L("과장", 306, 200, 356, 228), L("구매팀", 90, 300, 155, 324), L("M. 010-0000-91 01", 90, 520, 333, 538), L("I. 02-0000-9102", 90, 548, 317, 566), L("F. 02-0000-9103", 90, 576, 317, 594), L("E. jiho @example.com", 90, 604, 382, 622), L("www.example.co.kr", 90, 632, 365, 650), L("경기도 수원시 팔달구 효원로 1", 90, 700, 301, 718)),
        probe("p16 ", ParsedCardFields(name = "신유나", company = "누리소프트주식회사", department = "고객지원팀", jobTitle = "대리", mobile = "010-0000-9201", phone = "02-0000-9202", email = "yuna@example.co.kr", address = "서울특별시 마포구 월드컵북로 400"),
            L("누리소프트 주식회사", 90, 70, 463, 116), L("신유나", 90, 200, 295, 276), L("대리", 346, 200, 407, 234), L("고객지원팀", 90, 320, 225, 350), L("Mobile 010-0000-9201", 90, 480, 466, 502), L("Tel 02-0000-9202 (내선 123)", 90, 516, 526, 538), L("yuna@example.co.kr", 90, 552, 446, 574), L("서울특별시 마포구 월드컵북로 400", 90, 740, 407, 762)),
        probe("p17 표지만 있는 줄 + 자간 번호·메일", ParsedCardFields(name = "권태오", company = "가온테크", department = "품질관리팀", jobTitle = "팀장", mobile = "010-0000-9301", phone = "02-0000-9302", fax = "02-0000-9303", email = "taeo@example.com", address = "서울특별시 송파구 올림픽로 300"),
            L("가온테크", 90, 70, 277, 122), L("권태오", 90, 200, 306, 280), L("팀장", 358, 200, 423, 236), L("품질관리팀", 90, 320, 234, 352), L("M", 90, 450, 110, 480), L("0 10 - 0000 -9 30 1", 90, 450, 441, 480), L("T", 90, 500, 110, 530), L("0 2 -0 000 -930 2", 90, 500, 414, 530), L("F", 90, 550, 110, 580), L("0 2 - 0 0 00 -930 3", 90, 550, 414, 580), L("ta e o @exa mple.co m", 90, 600, 522, 630), L("서울특별시 송파구 올림픽로 300", 90, 740, 495, 770)),
        probe("p18 ", ParsedCardFields(name = "김가람", company = "다온물산", department = "종무팀", jobTitle = "주임", mobile = "010-0000-1808", phone = "02-0000-1234", email = "garam@example.com", website = "www.example.com", address = "서울특별시 종로구 가상로 18"),
            L("다온물산", 90, 70, 277, 122), L("김가람", 90, 200, 306, 280), L("주임", 360, 200, 425, 236), L("종무팀", 90, 320, 176, 352), L("T. 02-0000 1234", 90, 450, 464, 482), L("M010-0000-1808", 90, 500, 493, 532), L("garam@example.com", 90, 550, 580, 582), L("www.example.com", 90, 600, 522, 632), L("서울특별시 종로구 가상로 18", 90, 740, 441, 770)),
        probe("p19 ", ParsedCardFields(name = "류시안", company = "주식회사누리랩스", department = "데이터랩", jobTitle = "연구원", mobile = "010-0000-1901", phone = "02-0000-1902", email = "garam.kim@example.com", address = "대전광역시 유성구 대학로 99"),
            L("주식회사 누리랩스", 90, 70, 436, 118), L("류시안", 90, 200, 306, 280), L("연구원", 358, 200, 455, 236), L("데이터랩", 90, 320, 205, 352), L("Mobile. 010-0O00-1901", 90, 450, 630, 480), L("Office. 02-0000-1902", 90, 500, 603, 530), L("garam.kim @example.com", 90, 550, 657, 580), L("대전광역시 유성구 대학로 99", 90, 740, 441, 770)),
        probe("p20 ", ParsedCardFields(name = "배하람", company = "(주)가온태테크", department = "생산관리팀", jobTitle = "차장", mobile = "010-0000-2001", phone = "031-000-2222", fax = "031-000-3333", email = "gar.am@example.com", website = "www.example.kr", address = "경기도 안양시 동안구 시민대로 230"),
            L("(주)가온태테크", 90, 70, 436, 118), L("배하람", 90, 200, 306, 280), L("차장", 358, 200, 423, 236), L("생산관리팀", 90, 320, 234, 352), L("TEL 031-000-2222 FAX 031-000-3333", 90, 450, 900, 480), L("MOBILE 010-0000-2001", 90, 500, 603, 530), L("gar.am@example.com", 90, 550, 576, 580), L("WWW.example.kr", 90, 600, 468, 630), L("경기도 안양시 동안구 시민대로 230", 90, 740, 522, 770)),
        probe("p21 ", ParsedCardFields(name = "전나연", company = "가상누리", department = "인사팀", jobTitle = "선임", mobile = "010-0000-2101", phone = "02-0000-2102", email = "nayeon@example.co.kr", website = "www.example.co.kr", address = "광주광역시 서구 내방로 11"),
            L("가상누리", 90, 70, 284, 124), L("전나연", 90, 200, 301, 278), L("선임", 352, 200, 413, 234), L("인사팀", 90, 320, 171, 350), L("M. 010-0000-2101", 90, 470, 414, 494), L("T. 02-0000-2102 ext. 123", 90, 508, 544, 532), L("E. nayeon@example.co.kr", 90, 546, 565, 570), L("www.example.co.kr", 90, 584, 457, 608), L("광주광역시 서구 내방로 11", 90, 740, 371, 766)),
        probe("p22 ", ParsedCardFields(name = "남궁민", company = "주식회사가상누리", jobTitle = "대표이사", mobile = "010-0000-2201", phone = "02-0000-2202", email = "garam@example.kr", address = "서울특별시 영등포구 국제금융로 10"),
            L("주식회사 가상 누리", 90, 70, 436, 118), L("남궁 민", 90, 200, 306, 280), L("대표이사", 386, 200, 516, 236), L("H.P) 010-0000-2201", 90, 450, 549, 480), L("Tel. 02-0000-2202", 90, 500, 522, 530), L("Email: garam @example.kr", 90, 550, 684, 580), L("서울특별시 영등포구 국제금융로 10", 90, 740, 522, 770)),
        probe("p23 ", ParsedCardFields(name = "이가람", company = "예시상사", department = "재무팀", jobTitle = "과장", mobile = "010-0000-7890", phone = "02-0000-2302", fax = "02-0000-2303", email = "garam_lee@example.co.kr", address = "서울특별시 서초구 서초대로 7"),
            L("예시상사", 90, 70, 277, 122), L("이가람", 90, 200, 306, 280), L("과장", 358, 200, 423, 236), L("재무팀", 90, 320, 176, 352), L("E. garam_lee @example.co.kr", 90, 480, 540, 500), L("M 010 0000 7890", 90, 512, 306, 532), L("T02-0000-2302", 90, 544, 324, 564), L("F02-0000-2303", 90, 576, 324, 596), L("서울특별시 서초구 서초대로 7", 90, 740, 324, 760)),
        probe("p24 ", ParsedCardFields(name = "황보윤", company = "주식회사예시물산", department = "영업본부", jobTitle = "부장", mobile = "010-0000-2401", phone = "02-0000-2402", fax = "02-0000-2403", email = "yoon@example.com", address = "서울특별시 강남구 테헤란로 152"),
            L("주식회사 예시물산", 90, 70, 436, 118), L("황보 윤", 90, 200, 306, 280), L("부장", 386, 200, 451, 236), L("영업본부", 90, 320, 205, 352), L("M. 010-0000-2401", 90, 460, 414, 484), L("T. 02-0000-2402", 90, 500, 392, 524), L("F. 02-0000-2403", 90, 540, 392, 564), L("E. yoon@example.com", 90, 580, 479, 604), L("서울특별시 강남구 테헤란로 152", 90, 740, 414, 764)),
        probe("p25 ", ParsedCardFields(name = "김가람", company = "(주)가상누리", department = "기획팀", jobTitle = "과장", mobile = "010-0000-5678", phone = "02-0000-1234", email = "garam@example.com"),
            L("(주) 가상누리", 90, 70, 392, 118), L("김가람", 90, 200, 306, 280), L("과장", 358, 200, 423, 236), L("기획팀", 90, 320, 176, 352), L("T. 02-0000-1234", 90, 450, 443, 478), L("M 010.0000.5678", 90, 495, 443, 523), L("GARAM@EXAMPLE.COM", 90, 540, 518, 568), L("서울웨과 H좌M 드 123-45", 90, 730, 443, 758)),
        probe("p26 팩스 표지 백스, 도메인 쉼표", ParsedCardFields(name = "김가람", company = "주식회사가상누리", department = "총무팀", jobTitle = "대리", mobile = "010-0000-2601", phone = "02-0000-2602", fax = "02-0000-2603", email = "garam@example.com"),
            L("주식회사 가상 누리", 90, 70, 436, 118), L("김가람", 90, 200, 306, 280), L("대리", 415, 200, 480, 236), L("총무팀", 90, 320, 176, 352), L("휴대폰 010-0000-2601", 90, 450, 493, 478), L("전화 02-0000-2602", 90, 495, 443, 523), L("백스 02-0000-2603", 90, 540, 443, 568), L("garam@example,com", 90, 590, 427, 612), L("표과 235", 90, 740, 216, 768)),
        probe("p27 ", ParsedCardFields(name = "도하윤", company = "가상누리Inc.", department = "물류팀", jobTitle = "주임", mobile = "010-0000-1111", phone = "02-0000-2702", email = "hayoon@example.com", address = "인천광역시 중구 공항로 272"),
            L("가상누리 Inc.", 90, 70, 450, 120), L("도하윤", 90, 200, 306, 280), L("주임", 358, 200, 423, 236), L("물류팀", 90, 320, 176, 352), L("+82 10-0000-1111", 90, 450, 468, 478), L("Tel +82-2-0000-2702", 90, 495, 544, 523), L("Email: hayoon@example.com", 90, 540, 695, 568), L("인천광역시 중구 공항로 272", 90, 740, 441, 770)),
        probe("p28 ", ParsedCardFields(name = "채하린", company = "(주)예시상사", department = "회계팀", jobTitle = "사원", mobile = "010-0000-2801", phone = "02-0000-2802", fax = "02-0000-2803", email = "lee.il1@example.com", website = "www.example.com", address = "울산광역시 남구 삼산로 1"),
            L("(주)예시 상사", 90, 70, 392, 118), L("채하린", 90, 200, 306, 280), L("사원", 358, 200, 423, 236), L("회계팀", 90, 320, 176, 352), L("TEL. 02-0000-2802", 90, 450, 522, 480), L("CELL O10-0000-2801", 90, 500, 549, 530), L("FAX. 02-0000-2803", 90, 550, 522, 580), L("lee.il1 @example.com", 90, 600, 603, 630), L("Www.example.com", 90, 650, 495, 680), L("울산광역시 남구 삼산로 1", 90, 740, 387, 770)),
        probe("q01 부서·이름·직함 한 줄(괴과장 오인식)", ParsedCardFields(name = "김가람", company = "주식회사가상누리", department = "기획팀", mobile = "010-0000-3101", email = "garam@example.com", address = "서울특별시 중구 세종대로 110"),
            L("주식회사 가상누리", 90, 70, 436, 118), L("기획팀 김 가람 괴과장", 90, 220, 446, 264), L("M. 010-0000-31 01", 90, 450, 495, 480), L("E. garam@example.com", 90, 500, 603, 530), L("서울특별시 중구 세종대로 110", 90, 740, 468, 770)),
        probe("q02 한글·영문 이름 한 줄", ParsedCardFields(name = "김가람", nameEn = "Kim Ga-ram", company = "가상누리", department = "기획팀", jobTitle = "과장", mobile = "010-0000-3201", phone = "02-0000-3202", email = "garam.kim@example.com", address = "서울특별시 중구 세종대로 110"),
            L("가상누리", 90, 70, 284, 124), L("김가람 Kim Ga-ram", 333, 210, 938, 266), L("과장 | 기획팀", 90, 320, 263, 352), L("Mobile 010-0000-3201", 90, 450, 603, 480), L("T 02-0000-3202", 90, 500, 441, 530), L("garam.kim@example.com", 90, 550, 657, 580), L("서울특별시 중구 세종대로 110", 90, 740, 468, 770)),
        probe("q03 ", ParsedCardFields(name = "이도윤", company = "가상누리주식회사", jobTitle = "대리", mobile = "010-0000-3301", phone = "02-0000-3302", fax = "02-0000-3303", email = "doyun.lee@example.co.kr", website = "www.example.co.kr", address = "서울특별시 강남구 데혜란로 427"),
            L("가상누리 주식회사", 90, 70, 436, 118), L("이 도윤", 90, 200, 306, 280), L("대리", 414, 200, 479, 236), L("M. 010-0000-3301", 90, 450, 414, 474), L("T. 02-0000-3302", 90, 490, 392, 514), L("F. 02-0000-3303", 90, 530, 392, 554), L("E. doyun.lee @example.co.kr", 90, 570, 630, 594), L("www.example.co.kr", 90, 610, 457, 634), L("서울특별시 강남구 데혜란로 427", 90, 740, 414, 764)),
        probe("q04 팩스 표지 패스", ParsedCardFields(name = "박서연", company = "(주)예시물산", jobTitle = "주임", mobile = "010-0000-3401", phone = "02-0000-3402", fax = "02-0000-3403", email = "seoyeon.park@example.com", address = "경기도 성남시 분당구 판교역로 166"),
            L("(주)예시물산", 90, 70, 392, 118), L("박서연", 90, 200, 306, 280), L("주임", 414, 200, 479, 236), L("휴대폰 010-0000-3401", 90, 470, 378, 490), L("전화 02-0000-3402", 90, 502, 342, 522), L("패스 02-0000-3403", 90, 534, 342, 554), L("seoyeon.park@example.com", 90, 566, 522, 586), L("경기도 성남시 분당구 판교역로 166", 90, 740, 378, 760)),
        probe("q05 로컬 부분 . 누락(고칠 수 없음)", ParsedCardFields(name = "정하준", company = "(주)가상누리", jobTitle = "과장", mobile = "010-0000-3501", phone = "031-000-3502", email = "hajunjung@example.com"),
            L("(주)가상누리", 90, 70, 392, 118), L("정하준", 90, 200, 306, 280), L("과장", 358, 200, 423, 236), L("M010-0000-3501", 90, 400, 468, 430), L("TEL. 031-000-3502", 90, 450, 522, 480), L("hajunjung @example.com", 90, 500, 657, 530), L("t관금 홈료 #지름 235", 90, 700, 526, 744)),
        probe("q06 표지 없는 띄어 쓴 상호", ParsedCardFields(name = "류시안", company = "다온시스템", jobTitle = "대리", mobile = "010-0000-3601", phone = "02-0000-3602", fax = "02-0000-3603", email = "sian@example.com", website = "www.example.com"),
            L("다온 시스템", 90, 70, 324, 122), L("류시안", 90, 200, 306, 280), L("대리", 414, 200, 479, 236), L("M. 010-0000-3601", 90, 440, 360, 460), L("T. 02-0000-3602", 90, 472, 342, 492), L("F. 02-0000-3603", 90, 504, 367, 526), L("E. sian@example.com", 90, 538, 414, 558), L("www.example.com", 90, 570, 387, 592), L("금 E볶표 12", 90, 700, 328, 744)),
    )

    /** 탐사 34장 가운데 한자 주소 명함 16장(나머지 18장은 한글 주소). */
    val PROBE_HANJA_IDS: Set<String> = setOf(
        "p03", "p04", "p05", "p06", "p07", "p08", "p09", "p10", "p11", "p12", "p13", "p14", "p25", "p26", "q05", "q06",
    )

    /** 한국어 인식기가 한자 주소 줄을 통째로 빠뜨린 카드(탐사 p07·p09): scan이 글자 없는 줄에 후보만 붙여 넣어요. */
    private val DROPPED_ADDRESS_LINE = setOf("p07", "p09")

    fun probeId(case: Case): String = case.name.substringBefore(' ')

    /**
     * 탐사 카드 [id]의 한국어 결과에 다른 인식기 후보를 붙인 2차 입력. 주소 줄(마지막 줄)에 [readings]를 붙이고,
     * 주소 줄이 없는 카드는 인쇄 자리에 글자 없는 줄을 넣어요. [others]는 다른 줄(번호 = 줄 순서)에 붙일 후보예요:
     * 파서가 그 후보를 이름·회사·연락처에 쓰지 않는지 확인해요. 기대값은 주소만 바뀌어요.
     */
    private fun withReadings(id: String, note: String, address: String, vararg readings: String, others: Map<Int, String> = emptyMap()): Case {
        val base = probeCards.first { it.name == id || it.name.startsWith("$id ") }
        val lines = base.lines.mapIndexed { i, line -> others[i]?.let { line.copy(alternatives = listOf(it)) } ?: line }.toMutableList()
        if (id in DROPPED_ADDRESS_LINE) {
            lines += OcrLine("", 90, 740, 600, 770, alternatives = readings.toList())
        } else {
            lines[lines.lastIndex] = lines.last().copy(alternatives = readings.toList())
        }
        return Case("$id 후보: $note", base.text, base.expected.copy(address = address), lines)
    }

    /**
     * 한자 주소 16장의 2차 입력(v1.1 후보 검증). 한국어 text는 탐사 원문 그대로(쓰레기 주소 줄)이고, 후보는
     * [중국어 단독 읽기, 한국어·중국어를 섞은 읽기] 순서예요.
     * - 섞은 읽기는 Checker 4차(qa-checker-4.md 3번 표)의 "1.1.0 원문(합친 줄)" 관찰값이에요.
     * - 중국어 단독 읽기는 관찰값으로 만든 가정이에요: 합친 줄에 들어온 한자는 그대로(오인식 京最道·論幌洞·量 포함),
     *   신뢰도가 낮아 버려진 한자는 인쇄한 대로 읽었다고 가정했고, 인쇄된 한글은 중국어 인식기가 비슷한 한자로 잘못 읽어요
     *   (서울 → 对鲁, 기기 테스트 관찰). 글자 사이 띄어쓰기는 없어요. p05의 ○○는 영문 O로, p14(흐림)는 京을 宗으로 읽었다고 가정했어요.
     * 기대값: 사전으로 맞출 수 있으면 정확한 주소, 아니면 빈칸. 틀린 시도·시군구는 없어야 해요.
     */
    val probeHanja: List<Case> by lazy {
        listOf(
            withReadings("p03", "버려진 京畿道·板橋驛路를 중국어 단독 읽기로", "경기도 성남시 분당구 판교역로 235",
                "京畿道城南市盆唐區板橋驛路235", "城南市 盆唐區 235"),
            withReadings("p04", "서量特別市 → 서울특별시(한 글자 바로잡기)", "서울특별시 용산구 한강대로 23",
                "对量特別市龍山區漢江大路23", "서量特別市 龍山區漢江大路23", others = mapOf(1 to "李道允", 4 to "010 0000 7890")),
            withReadings("p05", "○○路를 OO로 읽음 → 도로 이름 깨짐 → 빈칸", "",
                "京畿道金浦市OO路7", "京畿道金浦市 OOF을 7"),
            withReadings("p06", "論峴洞을 論幌洞으로 읽음 → 공식 동 이름으로 논현동", "서울특별시 강남구 논현동 45",
                "对鲁特別市江南區論幌洞45", "서울B과 江南區論幌洞 45"),
            withReadings("p07", "한국어가 빠뜨린 줄", "인천광역시 연수구 송도동 12",
                "仁川廣域市延壽區松島洞12"),
            withReadings("p08", "서울#케라 → 서울특별시", "서울특별시 강남구 역삼동 123-45",
                "对鲁特別市江南區驛三洞123-45", "서울#케라 江南區驛三洞123-45"),
            withReadings("p09", "한국어가 빠뜨린 줄", "부산광역시 해운대구 중동 1",
                "釜山廣域市海雲臺區中洞1"),
            withReadings("p10", "주소 표지 + 중국어 단독 읽기", "경기도 성남시 분당구 판교역로 235",
                "子仝:京畿道城南市盆唐區板橋驛路235"),
            withReadings("p11", "서울페라 → 서울특별시(D4)", "서울특별시 용산구 한강대로 23",
                "对鲁特別市龍山區漢江大路23", "서울페라 龍山區漢江大路23",
                others = mapOf(0 to "韓光加上株式會社", 1 to "任那來", 3 to "設計中心", 4 to "M.010-0000-8301", 7 to "narae@example.com")),
            withReadings("p12", "붙은 한자 띄우기(D3)", "인천광역시 연수구 송도동 12",
                "仁川廣域市延壽區松島洞12", "仁川廣域市 延壽區松島洞 12"),
            withReadings("p13", "중국어 단독은 시군구가 깨져 버림, 섞은 읽기만 맞음", "서울 강남구 논현동 45, 가상빌딩 3층",
                "对鲁特別市江甫九論峴洞45,加上明目3层", "서울 강남구 論峴洞 45, 가상빌딩 3층"),
            withReadings("p14", "흐림: 京을 宗으로 → 경기도(한 글자 바로잡기)", "경기도 성남시 분당구 판교역로 235",
                "宗畿道城南市盆唐區板橋驛路235"),
            withReadings("p25", "서울웨과 → 서울특별시(D4)", "서울특별시 강남구 역삼동 123-45",
                "对鲁特別市江南區驛三洞123-45", "서울웨과 江南區驛三洞 123-45"),
            withReadings("p26", "京最道 → 경기도(한 글자 바로잡기)", "경기도 성남시 분당구 판교역로 235",
                "京最道城南市盆唐區板橋驛路235", "京最道城南市 235"),
            withReadings("q05", "섞은 읽기는 쓰레기가 남아 버리고 중국어 단독 읽기로", "경기도 성남시 분당구 판교역로 235",
                "京畿道城南市盆唐區板橋驛路235", "京畿道城南市 盆唐區 #지름 235",
                others = mapOf(1 to "鄭夏俊", 4 to "TEL.031-000-3502", 5 to "hajun.jung@example.com")),
            withReadings("q06", "섞은 읽기는 도로·동이 없어 버리고 중국어 단독 읽기로", "인천광역시 연수구 송도동 12",
                "仁川廣域市延壽區松島洞12", "금 延壽區 12"),
        )
    }

    /**
     * 관찰값만 쓴 보수적인 2차 입력: 한국어 text + Checker 4차에서 실제로 본 섞은 읽기(qa-checker-4.md 3번 표 "합친 줄") 하나.
     * 중국어 단독 읽기 가정이 없어서, 중국어 인식기가 4차 때만큼만 읽을 때의 아래쪽 기대치예요.
     * 섞은 읽기가 관찰되지 않은 카드(p07·p09·p10·p13·p14)는 빠져요.
     */
    val probeHanjaObserved: List<Case> by lazy {
        listOf(
            withReadings("p03", "관찰값만: 도로 없음 → 빈칸", "", "城南市 盆唐區 235"),
            withReadings("p04", "관찰값만: 서量特別市 → 서울특별시", "서울특별시 용산구 한강대로 23", "서量特別市 龍山區漢江大路23"),
            withReadings("p05", "관찰값만: OOF을 → 빈칸", "", "京畿道金浦市 OOF을 7"),
            withReadings("p06", "관찰값만: 論幌洞 → 논현동", "서울특별시 강남구 논현동 45", "서울B과 江南區論幌洞 45"),
            withReadings("p08", "관찰값만: 서울#케라 → 서울특별시", "서울특별시 강남구 역삼동 123-45", "서울#케라 江南區驛三洞123-45"),
            withReadings("p11", "관찰값만: 서울페라 → 서울특별시", "서울특별시 용산구 한강대로 23", "서울페라 龍山區漢江大路23"),
            withReadings("p12", "관찰값만: 띄어쓰기", "인천광역시 연수구 송도동 12", "仁川廣域市 延壽區松島洞 12"),
            withReadings("p25", "관찰값만: 서울웨과 → 서울특별시", "서울특별시 강남구 역삼동 123-45", "서울웨과 江南區驛三洞 123-45"),
            withReadings("p26", "관찰값만: 도로 없음 → 빈칸", "", "京最道城南市 235"),
            withReadings("q05", "관찰값만: #지름 → 빈칸", "", "京畿道城南市 盆唐區 #지름 235"),
            withReadings("q06", "관찰값만: 도로 없음 → 빈칸", "", "금 延壽區 12"),
        )
    }

    /** 한글 주소 18장에 (원래는 붙지 않을) 후보를 모든 줄에 붙여도 결과가 같아야 해요(한글 주소는 한국어 text 규칙 그대로). */
    val probeHangulWithReadings: List<Case> by lazy {
        probeCards.filter { probeId(it) !in PROBE_HANJA_IDS }.map { base ->
            Case("${base.name} + 모든 줄에 후보", base.text, base.expected,
                base.lines.map { it.copy(alternatives = listOf("京畿道城南市盆唐區板橋驛路235", "对鲁特別市江南區論峴洞45")) })
        }
    }

    private fun reading(name: String, text: String, address: String, vararg readings: String): Case =
        Case(name, text, ParsedCardFields(address = address), listOf(OcrLine(text, alternatives = readings.toList())))

    /** 후보 검증 규칙(B·C): 바로잡기, 버리기, 짝 검사, 띄어쓰기, 옛 이름·새 이름 */
    val readingRules: List<Case> = listOf(
        // 바로잡기와 시도 채우기
        reading("서量特別市 → 서울특별시", "서울케과 끓E t 23", "서울특별시 용산구 한강대로 23", "서量特別市 龍山區漢江大路23"),
        reading("京最道 → 경기도", "", "경기도 성남시 분당구 판교역로 235", "京最道城南市盆唐區板橋驛路235"),
        reading("시도가 두 글자 다름 → 버리고 시군구로 채움", "", "서울특별시 강남구 논현동 45", "对鲁特別市江南區論峴洞45"),
        reading("서량시 + 용산구 → 서울시(서산시 아님)", "", "서울시 용산구 한강대로 23", "서량시 龍山區 漢江大路 23"),
        reading("성넘시 분당구 → 성남시", "", "경기도 성남시 분당구 판교역로 235", "京畿道 성넘시 盆唐區 板橋驛路 235"),
        // 빈칸이 맞는 경우(틀린 시도·시군구를 저장하지 않음)
        reading("번지 앞에 도로·동 없음 → 빈칸", "", "", "对鲁特別市江南區 45"),
        reading("시군구가 한 글자 차이로 여럿이지만 논현동은 강남구에만 있음", "", "서울특별시 강남구 논현동 45", "서울特別市 江甫區 論峴洞 45"),
        reading("시군구가 한 글자 차이로 여럿(강북·강남·강서·강동)이고 다음이 도로 → 빈칸", "", "", "서울特別市 江甫區 中央路 45"),
        reading("시도·시군구 짝 안 맞음 → 빈칸", "", "", "釜山廣域市 江南區 論峴洞 45"),
        reading("시·일반구 짝 안 맞음 → 빈칸", "", "", "京畿道 水原市 盆唐區 板橋驛路 235"),
        reading("시도만 두 글자 다르고 시군구 없음 → 빈칸", "", "", "对鲁特別市 가상路 7"),
        reading("서량시만(서울시·서산시 둘 다 한 글자 차이) → 빈칸", "", "", "서량시 漢江大路 23"),
        reading("경최도만(짝 지을 시군구 없음) → 빈칸", "", "", "京最道 가상路 7"),
        reading("사전에 없는 시 → 빈칸", "", "", "京畿道 架空市 가상路 7"),
        reading("도로 자리에 쓰레기 → 빈칸", "", "", "京畿道城南市 盆唐區 #지름 235"),
        reading("쓰레기만 → 빈칸", "주소: 귀 R가즘튜 235", "", "主所: 鬼R加 235"),
        // 한자끼리 비교: 독음이 같거나 비슷해도 공식 한자와 다르면 다른 곳이에요
        reading("九路區(독음 구로구)는 九老區가 아님 → 빈칸", "", "", "서울特別市 九路區 鍾路 1"),
        reading("量川區(독음 양천구): 양천구·금천구와 한 글자 차이 → 빈칸", "", "", "서울特別市 量川區 加山路 168"),
        reading("重區(독음 중구)는 中區가 아님 → 빈칸", "", "", "蔚山廣域市 重區 中央路 201"),
        reading("玉川郡(독음 옥천군): 옥천군·진천군과 한 글자 차이 → 빈칸", "", "", "忠淸北道 玉川郡 校成里 1"),
        reading("量寧郡: 의령군·창녕군과 한 글자 차이 → 빈칸", "", "", "慶尙南道 量寧郡 東洞里 1"),
        reading("廣域市만 떨어져도 廣州市로 고치지 않음 → 빈칸", "", "", "蔚里廣域市 南區 中央路 201"),
        reading("始興九: 기흥구가 아니라 정왕동이 있는 시흥시", "", "경기도 시흥시 정왕동 1", "京畿道 始興九 正往洞 1"),
        reading("始興九 + 도로: 기흥구로 고치지 않음 → 빈칸", "", "", "京畿道 始興九 中央路 1"),
        reading("시군구 뒤 모르는 …도를 버리고 임동으로 저장하지 않음 → 빈칸", "", "", "서울特別市 九老區 신도 林洞 337"),
        reading("工寧市 → 보령시(독음이 비슷한 공주시 아님)", "", "충청남도 보령시 대천동 618", "忠淸南道 工寧市 大川洞 618"),
        reading("金主市 → 김해시(독음이 비슷한 진주시 아님)", "", "경남 김해시 주촌면 농소리 1", "慶南 金主市 酒村面 農所里 1"),
        reading("量楊州市 → 남양주시(양주시 아님)", "", "경기도 남양주시 화도읍 묵현리 1", "京畿道 量楊州市 和道邑 墨峴里 1"),
        reading("釜山廣城市 → 부산광역시(끝말 오인식)", "", "부산광역시 해운대구 중동 1", "釜山廣城市 海雲臺區 中洞 1"),
        reading("띄어 쓴 釜山 廣域市", "", "부산광역시 중구 중앙동4가 17", "釜山 廣域市 中區 中央洞4街 17"),
        // 공식 동 이름과 대조(법정동코드, 없어진 이름 포함)
        reading("論幌洞(논황동은 없음) → 강남구에서 한 글자 다른 이름은 논현동뿐", "", "서울특별시 강남구 논현동 45", "서울特別市 江南區 論幌洞 45"),
        reading("丸宜洞(환의동은 없음) → 광진구 구의동", "", "서울특별시 광진구 구의동 546", "서울特別市 廣津區 丸宜洞 546"),
        reading("大浦洞: 강남구 개포동·대치동과 모두 한 글자 차이 → 빈칸", "", "", "서울特別市 江南區 大浦洞 45"),
        reading("없는 동(가공동): 한 글자 다른 가락동은 강남구에서 없어진 이름이라 고치지 않음 → 빈칸", "", "", "서울特別市 江南區 架空洞 45"),
        reading("없어진 이름과 꼭 같으면 옛 주소로 받음(1988년 전 강남구 가락동)", "", "서울특별시 강남구 가락동 45", "서울特別市 江南區 可樂洞 45"),
        reading("행정동(역삼1동)은 법정동으로 봄", "", "서울특별시 강남구 역삼1동 823", "서울特別市 江南區 驛三1洞 823"),
        reading("가를 빼고 쓴 동(명동1가·2가의 명동)", "", "서울특별시 중구 명동 7", "서울特別市 中區 明洞 7"),
        reading("리는 읍·면 뒤에서만: 大川里(보령시 대천리)로 저장하지 않음 → 빈칸", "", "", "忠南 保寧市 大川里 1"),
        reading("없는 리(오암리) → 탕정면에서 한 글자 다른 명암리", "", "충청남도 아산시 탕정면 명암리 200", "忠淸南道 牙山市 湯井面 嗚岩里 200"),
        // 한 글자가 빠지거나 끼어듦
        reading("昌原市海區(鎭 빠짐) → 진해구", "", "경상남도 창원시 진해구 경화동 1", "慶尚南道昌原市海區 慶和洞1"),
        reading("釜山區(鎭 빠짐) → 부산진구", "", "부산광역시 부산진구 전포동 100", "釜山廣域市 釜山區田浦洞 100"),
        reading("器區(興 빠짐) → 기흥구", "", "경기도 용인시 기흥구 농서동 산24", "京畿道龍仁市 器區農書洞 山24"),
        reading("陵市(江 빠짐) → 강릉시", "", "강원도 강릉시 교동 100", "江原道陵市 教洞 100"),
        reading("忠清请南道(请 끼어듦) → 충청남도", "", "충청남도 아산시 온천동 200", "忠清请南道牙山市 溫泉洞 200"),
        reading("安市(安山·安城·安養 모두 한 글자 빠짐) → 빈칸", "", "", "京畿道 安市 中央路 1"),
        // 다음 동으로 애매한 시군구 정하기
        reading("重區 + 陽亭洞 → 양정동이 있는 북구", "", "울산광역시 북구 양정동 700", "蔚山廣域市 重區 陽亭洞 700"),
        reading("重區 + 도로 → 정하지 못함, 빈칸", "", "", "蔚山廣域市 重區 番榮路 700"),
        // 시군구·번지 구조
        reading("시군구가 깨져 없음(鐵川都鋼川邑) → 빈칸", "", "", "忠清北道鐵川都鋼川邑校成里1"),
        reading("시군구 없이 도로만 → 빈칸", "", "", "京畿道 板橋驛路 235"),
        reading("번지가 두 번(街를 놓침) → 빈칸", "", "", "서울特別市 中區乙支路2 199-15"),
        // 옛 지명
        reading("馬山市 → 마산시", "", "경상남도 마산시 합포구 오동동 1", "慶尙南道 馬山市 合浦區 午東洞 1"),
        reading("龍仁郡 器興面 → 용인군 기흥면", "", "경기도 용인군 기흥면 농서리 산24", "京畿道 龍仁郡 器興面 農書里 山24"),
        reading("釜山直轄市 → 부산직할시", "", "부산직할시 중구 대교로1가 1", "釜山直轄市 中區 大橋路1街 1"),
        reading("儀旺市(2007년 전 한자) → 의왕시", "", "경기도 의왕시 포일동 1", "京畿道 儀旺市 浦一洞 1"),
        reading("高城郡 → 강원도 고성군", "", "강원도 고성군 간성읍 상리 1", "江原道 高城郡 杆城邑 上里 1"),
        reading("固城郡 → 경상남도 고성군", "", "경상남도 고성군 고성읍 성내리 1", "慶尙南道 固城郡 固城邑 城內里 1"),
        // 쓰레기 토큰 버리기(D4)
        reading("서울페라 → 서울특별시", "서울페라 끓E법 L 23", "서울특별시 용산구 한강대로 23", "서울페라 龍山區漢江大路23"),
        reading("서울 B과 용산구 → B과 버림", "", "서울 용산구 한강대로 23", "서울 B과 龍山區 漢江大路 23"),
        reading("앞 쓰레기 버림", "", "성남시 분당구 판교역로 235", "짜과 城南市 盆唐區 板橋驛路 235"),
        reading("서울대로는 도로 이름(시도로 자르지 않음)", "", "", "서울대로 23"),
        // 띄어쓰기(D3)
        reading("붙은 한자 띄우기", "", "인천광역시 연수구 송도동 12", "仁川廣域市延壽區松島洞12"),
        reading("九里市는 한 낱말", "", "경기도 구리시 인창동 12", "京畿道九里市仁倉洞12"),
        reading("鍾路區 鍾路", "", "서울특별시 종로구 종로 1", "서울特別市鍾路區鍾路1"),
        reading("道林洞의 道는 지명 첫 글자", "", "서울특별시 영등포구 도림동 12", "서울特別市永登浦區道林洞12"),
        reading("줄임말 시도 + 시군구", "", "서울 강남구 논현동 45", "서울江南區論峴洞45"),
        reading("일반구", "", "경기도 수원시 영통구 광교로 12", "京畿道水原市靈通區光敎路12"),
        reading("번지 뒤 건물·층", "", "서울특별시 강남구 논현동 45, 가상빌딩 3층", "서울特別市江南區論峴洞45, 가상빌딩 3層"),
        // 옛 이름·새 이름
        reading("군위군(대구, 2023 편입 후)", "", "대구광역시 군위군 군위읍 중앙로 12", "大邱廣域市 軍威郡 軍威邑 中央路 12"),
        reading("군위군(경상북도, 옛 주소)", "", "경상북도 군위군 군위읍 중앙로 12", "慶尙北道 軍威郡 軍威邑 中央路 12"),
        reading("인천 영종구(2026 신설)", "", "인천광역시 영종구 공항로 272", "仁川廣域市 永宗區 空港路 272"),
        reading("인천 중구(옛 주소)", "", "인천광역시 중구 공항로 272", "仁川廣域市 中區 空港路 272"),
        reading("전남광주통합특별시(2026 출범)", "", "전남광주통합특별시 광산구 가상로 12", "全南光州統合特別市 光山區 가상路 12"),
        reading("광주광역시(옛 주소)", "", "광주광역시 광산구 가상로 12", "光州廣域市 光山區 가상路 12"),
        reading("강원도(옛 이름) 춘천시", "", "강원도 춘천시 가상로 12", "江原道 春川市 가상路 12"),
        reading("세종특별자치시(시군구 없음)", "", "세종특별자치시 한누리대로 2130", "世宗特別自治市 한누리大路 2130"),
        // 후보는 주소에만 써요
        Case("글자 없는 줄의 후보는 이름에 쓰지 않음", "가상누리", ParsedCardFields(company = "가상누리"),
            listOf(OcrLine("가상누리", 60, 30, 300, 80), OcrLine("", 60, 120, 300, 200, alternatives = listOf("金佳藍")))),
        Case("번지 숫자 없는 줄(회사)의 후보는 보지 않음", "가상누리\n김가람",
            ParsedCardFields(name = "김가람", company = "가상누리"),
            listOf(OcrLine("가상누리", 60, 30, 300, 80, alternatives = listOf("京畿道城南市盆唐區板橋驛路235")), OcrLine("김가람", 60, 120, 300, 200))),
        Case("연락처 줄의 후보는 보지 않음", "T. 02-0000-1234", ParsedCardFields(phone = "02-0000-1234"),
            listOf(OcrLine("T. 02-0000-1234", alternatives = listOf("京畿道城南市盆唐區板橋驛路235")))),
        Case("한글 주소가 맞으면 후보를 보지 않음", "서울특별시 중구 세종대로 110",
            ParsedCardFields(address = "서울특별시 중구 세종대로 110"),
            listOf(OcrLine("서울특별시 중구 세종대로 110", alternatives = listOf("京畿道城南市盆唐區板橋驛路235")))),
        Case("후보 주소 뒤 건물 줄", "", ParsedCardFields(address = "경기도 성남시 분당구 판교역로 235 가상빌딩 3층"),
            listOf(OcrLine("", alternatives = listOf("京畿道城南市盆唐區板橋驛路235")), OcrLine("가상빌딩 3층"))),
    )

    /** 요청 1~3의 경계·회귀 케이스 (가상 값) */
    val rules: List<Case> = listOf(
        // A. 이름·회사 띄어쓰기
        card("주식회사 가상 누리\n김가람", ParsedCardFields(name = "김가람", company = "주식회사가상누리")),
        card("(주)예시 상사", ParsedCardFields(company = "(주)예시상사")),
        card("(주) 가상누리", ParsedCardFields(company = "(주)가상누리")),
        card("LG 전자\n김가람", ParsedCardFields(name = "김가람", company = "LG전자"), 50, 80),
        card("가상누리 Inc.", ParsedCardFields(company = "가상누리Inc.")),
        card("Example Corp\nJohn Smith", ParsedCardFields(name = "John Smith", company = "Example Corp")),
        card("주식회사 가상누리\n기획팀 김 가 람 과장", ParsedCardFields(name = "김가람", company = "주식회사가상누리", department = "기획팀", jobTitle = "과장")),
        card("가상누리\n김 가 람 Kim Ga-ram\n과장 | 기획팀",
            ParsedCardFields(name = "김가람", company = "가상누리", department = "기획팀", jobTitle = "과장", nameEn = "Kim Ga-ram"), 54, 56, 32),
        card("디지털 혁신팀\n김가람", ParsedCardFields(name = "김가람", department = "디지털 혁신팀")),
        probe("넓은 자간 이름(오인식 없음)", ParsedCardFields(name = "최하늘", jobTitle = "부장"),
            L("최", 90, 195, 180, 285), L("하 늘", 250, 195, 660, 285), L("부장", 543, 195, 608, 231)),
        card("金佳藍\n가상누리", ParsedCardFields(name = "金佳藍", company = "가상누리"), 80, 50),
        card("김가람\n金佳藍", ParsedCardFields(name = "김가람"), 80, 40),
        card("(株)가상누리\n송다온", ParsedCardFields(name = "송다온", company = "(株)가상누리"), 48, 80),
        card("株式會社 가상누리", ParsedCardFields(company = "株式會社가상누리")),
        // B. 한자 주소, 엉뚱한 주소 거르기, 정상 주소 유지
        card("주소: 京畿道 城南市 盆唐區 板橋驛路 235", ParsedCardFields(address = "경기도 성남시 분당구 판교역로 235")),
        card("京畿道 金浦市 ○○路 7", ParsedCardFields(address = "경기도 김포시 ○○로 7")),
        card("서울特別市 강남구 論峴洞 45, 가상빌딩 3層", ParsedCardFields(address = "서울특별시 강남구 논현동 45, 가상빌딩 3층")),
        card("全羅南道 麗水市 가상路 12", ParsedCardFields(address = "전라남도 여수시 가상로 12")),
        card("주소: 경기도 성남시 R가즘튜 235", ParsedCardFields()),
        card("주소: RR 2WE4S 235", ParsedCardFields()),
        card("서울특별시 금천구 가산디지털1로 123 IT캐슬 2층", ParsedCardFields(address = "서울특별시 금천구 가산디지털1로 123 IT캐슬 2층")),
        card("서울특별시 강남구 테헤란로 152 SK빌딩 B1층", ParsedCardFields(address = "서울특별시 강남구 테헤란로 152 SK빌딩 B1층")),
        card("주소: 테헤란로 123, 4층", ParsedCardFields(address = "테헤란로 123, 4층")),
        card("Add. 123 Teheran-ro, Gangnam-gu, Seoul", ParsedCardFields(address = "123 Teheran-ro, Gangnam-gu, Seoul")),
        // C. 전화
        card("M. 010-0000-91 01\nI. 02-0000-9102", ParsedCardFields(mobile = "010-0000-9101", phone = "02-0000-9102")),
        card("T. 02-0000-12 34 F. 02-0000-56 78", ParsedCardFields(phone = "02-0000-1234", fax = "02-0000-5678")),
        card("펙스 02-0000-0041", ParsedCardFields(fax = "02-0000-0041")),
        card("Tel\n02-0000-0042", ParsedCardFields(phone = "02-0000-0042")),
        card("대표\n02-0000-0043", ParsedCardFields(phone = "02-0000-0043", jobTitle = "대표")),
        card("010 0000 7890", ParsedCardFields(mobile = "010-0000-7890")),
        card("Tel 02-0000-9202 (내선 123)", ParsedCardFields(phone = "02-0000-9202")),
        card("T. 02-0000-2102 ext. 123", ParsedCardFields(phone = "02-0000-2102")),
        card("Tel +82-2-0000-2702\n+82 10-0000-1111", ParsedCardFields(mobile = "010-0000-1111", phone = "02-0000-2702")),
        card("우편번호 06236\n사업자등록번호 000-00-00000\n1988.05.17", ParsedCardFields()),
        // C. 메일·웹사이트
        card("demo @ example . com", ParsedCardFields(email = "demo@example.com")),
        card("M. 010-0000-0044 E. a@example.com", ParsedCardFields(mobile = "010-0000-0044", email = "a@example.com")),
        card("WwW.example.co.kr", ParsedCardFields(website = "www.example.co.kr")),
        card("demo@example.com\nexample.com", ParsedCardFields(email = "demo@example.com", website = "example.com")),
        card("Web: example.kr", ParsedCardFields(website = "example.kr")),
        card("가상 mple.co", ParsedCardFields()),
        card("demo@example.com\nmyCompany.com", ParsedCardFields(email = "demo@example.com", website = "mycompany.com")),
        card("eunji@example.com", ParsedCardFields(email = "eunji@example.com")),
    )

    /**
     * 낱말·글자 위치까지 있는 줄(v1.2, 실제 인식 결과와 같은 꼴). 한글은 [size] 너비, 영문·숫자는 그 6할이고 띄어쓰기는 [gap]이에요.
     */
    fun word(text: String, left: Int, top: Int, size: Int, gap: Int = size / 3, confidence: Float? = null): OcrLine {
        var x = left
        val tokens = text.split(' ').map { part ->
            val glyphs = part.map { c ->
                val width = if (c.code < 128) size * 6 / 10 else size
                OcrRect(x, top, x + width, top + size).also { x += width }
            }
            x += gap
            OcrToken(part, glyphs.reduce(OcrRect::union), glyphs)
        }
        val box = tokens.map { it.box }.reduce(OcrRect::union)
        return OcrLine(text, box.left, box.top, box.right, box.bottom, tokens = tokens, confidence = confidence)
    }

    /** 위아래에 놓인 글자를 인식기가 세로 한 줄로 묶은 것 */
    private fun vertical(text: String, left: Int, top: Int, size: Int, pitch: Int): OcrLine {
        val glyphs = text.indices.map { OcrRect(left, top + it * pitch, left + size, top + it * pitch + size) }
        val box = glyphs.reduce(OcrRect::union)
        return OcrLine(text, box.left, box.top, box.right, box.bottom, tokens = listOf(OcrToken(text, box, glyphs)), angle = 90f)
    }

    /** 시계 방향으로 90도 돌아간 사진의 줄 */
    private fun turned(line: OcrLine, height: Int): OcrLine {
        fun turn(box: OcrRect) = OcrRect(height - box.bottom, box.left, height - box.top, box.right)
        val box = turn(OcrRect(line.left, line.top, line.right, line.bottom))
        val tokens = line.tokens.map { OcrToken(it.text, turn(it.box), it.glyphs.map(::turn)) }
        return line.copy(left = box.left, top = box.top, right = box.right, bottom = box.bottom, tokens = tokens, angle = 90f)
    }

    private fun layout(name: String, expected: ParsedCardFields, vararg lines: OcrLine): Case =
        Case("배치: $name", lines.joinToString("\n") { it.text }, expected, lines.toList())

    private val mobileLine = word("M. 010-0000-1234", 100, 560, 30)
    private val phoneLine = word("T. 02-0000-5678", 100, 610, 30)

    /** 글자 위치로 이름을 다시 잇고 이름과 회사를 함께 고르는 케이스(v1.2). 실제 명함에서 본 모양을 가상 값으로 만들었어요. */
    val layoutCases: List<Case> = listOf(
        // 자간을 띄운 이름
        layout("자간을 띄운 이름이 세 줄로 갈리고 가운데 글자는 아래 줄과 세로로 묶임",
            ParsedCardFields(name = "홍길동", company = "(주)가상전기", jobTitle = "과장", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("(주)가상전기", 100, 80, 60), word("홍", 100, 300, 80), vertical("길서", 340, 300, 80, 220),
            word("동", 580, 300, 80), word("과장", 720, 320, 40), mobileLine, phoneLine),
        layout("같은 자리의 글자를 두 번 읽음",
            ParsedCardFields(name = "홍길동", company = "가상전기", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상전기", 100, 80, 60), word("홍 길", 100, 300, 80, gap = 150),
            OcrLine("길동", 332, 300, 640, 380, tokens = listOf(
                OcrToken("길동", OcrRect(332, 300, 640, 380), listOf(OcrRect(332, 300, 409, 380), OcrRect(560, 300, 640, 380))),
            )), mobileLine, phoneLine),
        layout("성과 떨어져 이름과 직함이 붙음",
            ParsedCardFields(name = "홍길동", company = "가상전기", jobTitle = "과장", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상전기", 100, 80, 60), word("홍", 100, 300, 80), word("길동과장", 320, 300, 80), mobileLine, phoneLine),
        layout("이름과 직함이 한 낱말",
            ParsedCardFields(name = "홍길동", company = "가상전기", jobTitle = "부장", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상전기", 100, 80, 60), word("홍길동부장", 100, 300, 60), mobileLine, phoneLine),
        layout("직함과 성이 붙고 이름은 띄움",
            ParsedCardFields(name = "홍길동", company = "가상전기", jobTitle = "이사", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상전기", 100, 80, 60), word("이사홍 길 동", 100, 300, 60, gap = 60), mobileLine, phoneLine),
        layout("이름과 직함 사이 세로줄을 1로 읽음",
            ParsedCardFields(name = "홍길동", company = "가상전기", jobTitle = "영업이사", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상전기", 100, 80, 60), word("홍 길 동1 영업이사", 100, 300, 60, gap = 40), mobileLine, phoneLine),
        layout("직함과 같은 글자로 시작하는 이름",
            ParsedCardFields(name = "전무영", company = "가상전기", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상전기", 100, 80, 60), word("전무영", 100, 300, 60), mobileLine, phoneLine),
        layout("부서 낱말로 시작하는 이름",
            ParsedCardFields(name = "정보영", company = "가상전기", department = "정보팀", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상전기", 100, 80, 60), word("정보영", 100, 300, 60), word("정보팀", 100, 420, 30), mobileLine, phoneLine),
        layout("두 글자 성씨와 외자 이름",
            ParsedCardFields(name = "남궁솔", company = "가상전기", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상전기", 100, 80, 60), word("남궁 솔", 100, 300, 60), mobileLine, phoneLine),
        layout("이름과 휴대폰이 한 줄",
            ParsedCardFields(name = "홍길동", company = "가상전기", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상전기", 100, 80, 60), word("홍 길 동 010-0000-1234", 100, 300, 50, gap = 60), phoneLine),
        layout("90도 돌아간 사진",
            ParsedCardFields(name = "홍길동", company = "(주)가상전기", jobTitle = "과장", mobile = "010-0000-1234", phone = "02-0000-5678"),
            *listOf(word("(주)가상전기", 100, 80, 60), word("홍", 100, 300, 80), word("길 동", 320, 300, 80, gap = 140),
                word("과장", 720, 320, 40), mobileLine, phoneLine).map { turned(it, 800) }.toTypedArray()),
        // 이름과 회사
        layout("이름이 회사보다 크고 위에 있음",
            ParsedCardFields(name = "홍길동", company = "가상전기", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("홍 길 동", 100, 80, 100, gap = 80), word("가상전기", 100, 420, 44), mobileLine, phoneLine),
        layout("거래처 줄이 회사보다 큼",
            ParsedCardFields(name = "홍길동", company = "누리설비", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상전자(주) 대리점", 100, 60, 70), word("누리설비", 100, 180, 50), word("홍 길 동", 100, 320, 60, gap = 60), mobileLine, phoneLine),
        layout("계좌·품목·인증 줄은 회사가 아님",
            ParsedCardFields(name = "홍길동", company = "누리설비", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("누리설비", 100, 60, 50), word("홍 길 동", 100, 200, 60, gap = 60), word("가상은행 예금주 누리", 100, 330, 60),
            word("배관·밸브·펌프 전문", 100, 420, 60), word("KOSPI", 900, 60, 80), mobileLine, phoneLine),
        layout("로고 뒤에 (주)로 시작하는 회사",
            ParsedCardFields(name = "홍길동", company = "(주)가상전기", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("KG (주)가상전기", 100, 80, 60), word("홍길동", 100, 300, 60), mobileLine, phoneLine),
        layout("로고 한 글자",
            ParsedCardFields(name = "홍길동", company = "가상전기", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("S 가상전기", 100, 80, 60), word("홍길동", 100, 300, 60), mobileLine, phoneLine),
        layout("회사 이름에 쓰는 머리글자는 떼지 않음",
            ParsedCardFields(name = "홍길동", company = "LG가상전기", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("LG 가상전기", 100, 80, 60, gap = 30), word("홍길동", 100, 300, 60), mobileLine, phoneLine),
        layout("깨진 (주)를 바로잡음",
            ParsedCardFields(name = "홍길동", company = "(주)가상전기", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("|주|가상전기", 100, 80, 60), word("홍길동", 100, 300, 60), mobileLine, phoneLine),
        layout("모두 다른 방향의 짧은 영문 줄이어도 멈추지 않음", ParsedCardFields(),
            vertical("AB", 100, 100, 40, 60), vertical("CD", 300, 100, 40, 60), vertical("EF", 500, 100, 40, 60)),
        layout("지역 이름으로 시작하는 회사는 주소가 아님",
            ParsedCardFields(name = "홍길동", company = "대구공구", mobile = "010-0000-1234", phone = "02-0000-5678", address = "대구광역시 중구 가상로 12"),
            word("대구공구", 100, 80, 60), word("홍길동", 100, 300, 60), mobileLine, phoneLine,
            word("대구광역시 중구 가상로 12", 100, 660, 30)),
        layout("직함과 같은 글자로 끝나는 회사",
            ParsedCardFields(name = "홍길동", company = "가상포장이사", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상포장이사", 100, 80, 60), word("홍길동", 100, 300, 60), mobileLine, phoneLine),
        layout("1주 1회는 깨진 (주)가 아님",
            ParsedCardFields(name = "홍길동", company = "누리식품", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("누리식품", 100, 80, 60), word("홍길동", 100, 300, 60), word("1주 1회 신선 배송", 100, 420, 40), mobileLine, phoneLine),
        layout("자리를 모르는 줄이 섞여도 나머지 줄의 자리를 씀",
            ParsedCardFields(name = "홍길동", company = "가상전기", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상전기", 100, 80, 60), word("홍", 100, 300, 80), word("길동", 320, 300, 80), mobileLine, phoneLine,
            OcrLine("www.example.com")).let { case ->
            Case(case.name, case.text, case.expected.copy(website = "www.example.com"), case.lines)
        },
        layout("세로줄 뒤의 주식회사는 그대로",
            ParsedCardFields(name = "홍길동", company = "주식회사가상전기", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("주식회사 가상전기", 100, 80, 60), word("홍길동", 100, 300, 60), mobileLine, phoneLine),
        // 영문 이름
        layout("한국 주소(영어)의 영문 이름은 한글로",
            ParsedCardFields(name = "홍길동", nameEn = "Hong, Gil-Dong", company = "Gasang Electric", jobTitle = "Manager", mobile = "010-0000-1234",
                phone = "02-0000-5678", address = "12, Sejong-daero, Jung-gu, Seoul, Korea"),
            word("Gasang Electric", 100, 80, 70), word("Hong, Gil-Dong", 100, 300, 50), word("Manager", 100, 380, 30),
            mobileLine, phoneLine, word("12, Sejong-daero, Jung-gu,", 100, 660, 28), word("Seoul, Korea", 100, 700, 28)),
        layout("한국 주소(한글)의 영문 이름은 한글로",
            ParsedCardFields(name = "박서연", nameEn = "Seoyeon Park", company = "가상전기", jobTitle = "Manager", mobile = "010-0000-1234",
                phone = "02-0000-5678", address = "서울특별시 중구 세종대로 110"),
            word("가상전기", 100, 80, 60), word("Seoyeon Park", 100, 300, 50), word("Manager", 100, 380, 30),
            mobileLine, phoneLine, word("서울특별시 중구 세종대로 110", 100, 660, 28)),
        layout("외국 주소의 영문 이름은 그대로",
            ParsedCardFields(name = "Min Park", company = "Gasang Electric", jobTitle = "Manager", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("Gasang Electric", 100, 80, 70), word("Min Park", 100, 300, 50), word("Manager", 100, 380, 30),
            mobileLine, phoneLine, word("12 Sample Street, Example City, USA", 100, 660, 28)),
        layout("한국 주소여도 한국 이름이 아니면 영문 그대로",
            ParsedCardFields(name = "John Smith", company = "가상전기", jobTitle = "Manager", mobile = "010-0000-1234",
                phone = "02-0000-5678", address = "서울특별시 중구 세종대로 110"),
            word("가상전기", 100, 80, 60), word("John Smith", 100, 300, 50), word("Manager", 100, 380, 30),
            mobileLine, phoneLine, word("서울특별시 중구 세종대로 110", 100, 660, 28)),
        layout("한글과 영문 이름이 함께 있으면 둘 다",
            ParsedCardFields(name = "김가람", nameEn = "KIM, Ga Ram", company = "가상전기", mobile = "010-0000-1234", phone = "02-0000-5678"),
            word("가상전기", 100, 80, 60), word("김 가 람", 100, 300, 60, gap = 60), word("KIM, Ga Ram", 100, 400, 30), mobileLine, phoneLine),
    )

    /** 한자 → 한글 대표 변환(행정 단위, 두음법칙, 지명 다음자). 기기에서 독음표 리소스를 읽는지도 이걸로 확인해요. */
    val hanjaReadings: List<Pair<String, String>> = listOf(
        "서울特別市 江南區 論峴洞" to "서울특별시 강남구 논현동",
        "論峴洞 龍山區 麗水市 女" to "논현동 용산구 여수시 여",
        "特別市 廣域市 特別自治市 特別自治道 道 市 郡 區 邑 面 洞 里 路 街 番地 號 層 棟" to
            "특별시 광역시 특별자치시 특별자치도 도 시 군 구 읍 면 동 리 로 가 번지 호 층 동",
        "京畿道 金浦市" to "경기도 김포시",
        "慶尙北道 金泉市" to "경상북도 김천시",
        "慶尙南道 金海市" to "경상남도 김해시",
        "全羅北道 金堤市" to "전라북도 김제시",
        "釜山廣域市 金井區" to "부산광역시 금정구",
        "世宗特別自治市" to "세종특별자치시",
        "濟州特別自治道 西歸浦市" to "제주특별자치도 서귀포시",
        "江原特別自治道 江陵市" to "강원특별자치도 강릉시",
        "仁川廣域市 延壽區 松島洞" to "인천광역시 연수구 송도동",
        "釜山廣域市 海雲臺區 中洞" to "부산광역시 해운대구 중동",
        "大邱廣域市 達西區" to "대구광역시 달서구",
        "光州廣域市 北區" to "광주광역시 북구",
        "大田廣域市 儒城區" to "대전광역시 유성구",
        "蔚山廣域市 南區" to "울산광역시 남구",
        "忠淸北道 淸州市" to "충청북도 청주시",
        "忠淸南道 論山市" to "충청남도 논산시",
        "全羅南道 羅州市" to "전라남도 나주시",
        "慶尙北道 龜尾市" to "경상북도 구미시",
        "慶尙南道 陜川郡" to "경상남도 합천군",
        "京畿道 驪州市 利川市 龍仁市 漣川郡" to "경기도 여주시 이천시 용인시 연천군",
        "忠淸南道 禮山郡 保寧市" to "충청남도 예산군 보령시",
        "慶尙南道 宜寧郡 昌寧郡" to "경상남도 의령군 창녕군",
        "鍾路區 鍾路 1" to "종로구 종로 1",
        "蘆原區 鷺梁津路 栗谷路 樂園洞 道林洞 里門洞 九里市 梨泰院路" to "노원구 노량진로 율곡로 낙원동 도림동 이문동 구리시 이태원로",
        "江南區論峴洞 강남구論峴洞 江南區道林洞" to "강남구논현동 강남구논현동 강남구도림동",
        "123番地 3號 5層 A棟" to "123번지 3호 5층 A동",
        "仁川广域市 延寿区 海云台区" to "인천광역시 연수구 해운대구",
        "比率 先烈 金湖" to "비율 선열 금호",
        // 행정 단위 글자가 지명 가운데 있으면 거기서 낱말이 끝나지 않아요(두음법칙을 적용하지 않음).
        "新道林洞 上道洞 踏十里洞 往十里路 淸凉里洞 鶴洞路 南洞大路 西面路 和道邑 明洞길 道林洞" to
            "신도림동 상도동 답십리동 왕십리로 청량리동 학동로 남동대로 서면로 화도읍 명동길 도림동",
        "京畿道利川市 江原道寧越郡 湯井面龍頭里 莞島邑郡內里 鬱陵邑道洞里 中區廳路" to
            "경기도이천시 강원도영월군 탕정면용두리 완도읍군내리 울릉읍도동리 중구청로",
        "서울龍山區 全南 麗水市" to "서울용산구 전남 여수시",
        // 지명에서만 다르게 읽는 글자
        "石串洞 月串洞 碌磻洞 金良場洞 金村洞 車岩洞" to "석관동 월곶동 녹번동 김량장동 금촌동 차암동",
        // 인식기가 간체자·신자체로 내놓아도 한국 한자음으로 읽어요(중국식으로 읽지 않아요).
        "广州市 广津区 蚕室洞 芦原区 镇海区 镇川郡 机张郡 宁越郡 昌宁郡 福台洞 乡校" to
            "광주시 광진구 잠실동 노원구 진해구 진천군 기장군 영월군 창녕군 복대동 향교",
        "保宁市 宜宁郡 郁陵郡 金良场洞 体育馆路 楽園洞 鉄原郡" to "보령시 의령군 울릉군 김량장동 체육관로 낙원동 철원군",
        // 한국에서도 널리 쓰는 글자는 간체자로 보지 않아요.
        "三里 石谷洞 沈谷洞 千戶洞 面牧洞" to "삼리 석곡동 침곡동 천호동 면목동",
        // 한자 숫자 + 街·層
        "乙支路二街 鍾路三街 三層 地下一層 十五層 二十層 驛三洞" to "을지로2가 종로3가 3층 지하1층 십오층 이십층 역삼동",
        "○○路 7" to "○○로 7",
    )

    class RefineCase(val name: String, val existing: ParsedCardFields, val rawText: String, val expected: ParsedCardFields) {
        override fun toString(): String = name
    }

    /** 기존 명함 정리(refine). 값의 형태만 바꾸고 빈 연락처만 채워요. 두 번 적용해도 같아야 해요. */
    val refineCases: List<RefineCase> = listOf(
        RefineCase(
            "띄어쓰기·한자 주소",
            ParsedCardFields(name = "김 가 람", company = "주식회사 가상 누리", department = "플랫폼개 발팀", address = "서울特別市 江南區 論峴洞 45"),
            "",
            ParsedCardFields(name = "김가람", company = "주식회사가상누리", department = "플랫폼개 발팀", address = "서울특별시 강남구 논현동 45"),
        ),
        RefineCase(
            "빈 연락처만 채움",
            ParsedCardFields(name = "임나래", mobile = "010-0000-0001", website = "naraeCexample.com"),
            "임나래\nM. 010-0000-0099\nT. 02-0000-0002\n백스 02-0000-0003\nnaraeCexample.com",
            ParsedCardFields(name = "임나래", mobile = "010-0000-0001", phone = "02-0000-0002", fax = "02-0000-0003",
                email = "narae@example.com", website = "naraeCexample.com"),
        ),
        RefineCase(
            "다른 칸에 있는 번호는 다시 넣지 않음",
            ParsedCardFields(phone = "02-0000-0003"),
            "F. 02-0000-0003\nM. 010-0000-31 01",
            ParsedCardFields(mobile = "010-0000-3101", phone = "02-0000-0003"),
        ),
        RefineCase(
            "엉뚱해 보이는 주소도 지우지 않음",
            ParsedCardFields(company = "Example   Corp", address = "귀 R가즘튜 235"),
            "주소: 귀 R가즘튜 235",
            ParsedCardFields(company = "Example Corp", address = "귀 R가즘튜 235"),
        ),
        RefineCase(
            "붙은 한자 주소 띄우기",
            ParsedCardFields(address = "서울特別市 龍山區漢江大路23"),
            "",
            ParsedCardFields(address = "서울특별시 용산구 한강대로 23"),
        ),
    )

    val all: List<Case> = synthetic + hangulAdjacent + probe + rules + probeCards + probeHanja + probeHanjaObserved +
        probeHangulWithReadings + readingRules + layoutCases

    /**
     * 다른 인식기 후보 요청(wantsAlternativeReadings)이 탐사 34장에서 기대와 다른 카드. 한국어 결과(1차)로 물어요.
     * 기대: 한자 주소 16장은 true, 한글 주소 18장은 false(한 번만 인식해 속도를 지켜요).
     */
    fun wantsAlternativeMismatches(parser: CardParser): List<String> = probeCards.mapNotNull { case ->
        val result = case.toOcrResult()
        val wanted = parser.wantsAlternativeReadings(result, parser.parse(result))
        // 한자 주소 명함은 늘, 한글 명함은 이름·회사를 확실하게 읽지 못했을 때만(v1.3) 한 번 더 읽어요.
        val expected = probeId(case) in PROBE_HANJA_IDS || parser.analyze(result).rereadFields.isNotEmpty()
        if (wanted == expected) null else "${case.name}: 기대 $expected, 실제 $wanted"
    }

    /**
     * parser 패키지에서 정적 Regex 필드를 가진 클래스. 기기 테스트가 이 클래스들을 초기화해 정규식이 ICU에서
     * 컴파일되는지 확인해요. 목록이 빠짐없는지는 JVM의 RegexPortabilityTest가 검사해요.
     */
    val REGEX_HOLDER_CLASSES: List<String> = listOf(
        "com.jplee.bizcard.parser.KoreanCardParserKt",
        "com.jplee.bizcard.parser.ParserDictionaries",
        "com.jplee.bizcard.parser.ContactReaderKt",
        "com.jplee.bizcard.parser.AddressCheck",
        "com.jplee.bizcard.parser.AddressReadingKt",
        "com.jplee.bizcard.parser.EnglishAddress",
        "com.jplee.bizcard.parser.EnglishNames",
        "com.jplee.bizcard.parser.NameCompanyPickerKt",
        "com.jplee.bizcard.parser.HanjaFields",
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
