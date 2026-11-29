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

    class Case(val name: String, val text: String, val expected: ParsedCardFields, private val lines: List<OcrLine>) {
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
            ParsedCardFields(name = "김가람", company = "가상누리", department = "기획팀", jobTitle = "과장"), 42, 56, 24),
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
        probe("p05 자간 줄 합침, 늘→들 오인식", ParsedCardFields(name = "최하들", company = "가상누리주식회사", department = "경영지원본부", jobTitle = "부장", mobile = "010-0000-5678", phone = "031-000-2222", fax = "031-000-3333", email = "haneul.choi@example.com"),
            L("가상누리 주식회사", 90, 70, 436, 118), L("최", 90, 195, 180, 285), L("하 들", 250, 195, 660, 285), L("부장", 543, 195, 608, 231), L("Haneul Choi", 90, 320, 360, 350), L("경영지원본부", 90, 370, 252, 400), L("MO10.0000.5678", 90, 470, 468, 500), L("TEL 031-000-2222 FAX 031-000-3333", 90, 520, 900, 550), L("HANEUL.CHOI@EXAMPLE.COM", 90, 570, 711, 600), L("쇼 라 OOF을 7", 90, 740, 279, 770)),
        probe("p06 OCR이 낀 공백(Exam ple, 플랫폼개 발팀)", ParsedCardFields(name = "정민준", company = "Exam ple가상누리", department = "플랫폼개 발팀", jobTitle = "선임", mobile = "010-0000-1111", phone = "02-0000-1234", email = "gar.am@example.com", website = "www.example.co.kr"),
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
        probe("q02 한글·영문 이름 한 줄", ParsedCardFields(name = "김가람", company = "가상누리", department = "기획팀", jobTitle = "과장", mobile = "010-0000-3201", phone = "02-0000-3202", email = "garam.kim@example.com", address = "서울특별시 중구 세종대로 110"),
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

    /** 위 카드 중 한자 주소가 있는 16장: scan이 중국어 인식기의 한자를 합쳐 넘긴 경우(쓰레기 주소 줄 → 인쇄한 한자 줄). */
    val probeHanja: List<Case> = listOf(
        probe("p03 한자 합침: 京畿道 城南市 盆唐區 板橋驛路 235", ParsedCardFields(name = "김가람", company = "주식회사가상누리", department = "전략기획팀", jobTitle = "팀장", mobile = "010-0000-9012", phone = "02-0000-3456", email = "garam_lee@example.co.kr", address = "경기도 성남시 분당구 판교역로 235"),
            L("주식회사 가상 누리", 90, 70, 450, 120), L("김 가람", 90, 210, 306, 290), L("팀장", 388, 210, 453, 246), L("전략기획팀", 90, 330, 234, 362), L("H.P) 010-0000-9012", 90, 450, 549, 480), L("Tel : 02)0000-3456", 90, 500, 522, 530), L("E. garam_lee@example.co.kr", 90, 550, 765, 580), L("京畿道 城南市 盆唐區 板橋驛路 235", 90, 740, 630, 770)),
        probe("p04 한자 합침: 서울特別市 龍山區 漢江大路 23", ParsedCardFields(name = "이도윤", company = "(주)가상누리", department = "AI플랫폼연구소", jobTitle = "책임연구원", mobile = "010-0000-7890", phone = "070-0000-4444", email = "doyun@example.kr", address = "서울특별시 용산구 한강대로 23"),
            L("(주)가상누리", 90, 70, 405, 120), L("이도윤", 90, 210, 306, 290), L("책임연구원", 445, 210, 598, 244), L("AI플랫폼연구소", 90, 330, 320, 362), L("010 0000 7890", 90, 450, 387, 480), L("직통 070-0000-4444", 90, 500, 495, 530), L("Email: doyun@example.kr", 90, 550, 684, 580), L("서울特別市 龍山區 漢江大路 23", 90, 740, 549, 770)),
        probe("p05 한자 합침: 京畿道 金浦市 ○○路 7", ParsedCardFields(name = "최하들", company = "가상누리주식회사", department = "경영지원본부", jobTitle = "부장", mobile = "010-0000-5678", phone = "031-000-2222", fax = "031-000-3333", email = "haneul.choi@example.com", address = "경기도 김포시 ○○로 7"),
            L("가상누리 주식회사", 90, 70, 436, 118), L("최", 90, 195, 180, 285), L("하 들", 250, 195, 660, 285), L("부장", 543, 195, 608, 231), L("Haneul Choi", 90, 320, 360, 350), L("경영지원본부", 90, 370, 252, 400), L("MO10.0000.5678", 90, 470, 468, 500), L("TEL 031-000-2222 FAX 031-000-3333", 90, 520, 900, 550), L("HANEUL.CHOI@EXAMPLE.COM", 90, 570, 711, 600), L("京畿道 金浦市 ○○路 7", 90, 740, 441, 770)),
        probe("p06 한자 합침: 서울特別市 江南區 論峴洞 45", ParsedCardFields(name = "정민준", company = "Exam ple가상누리", department = "플랫폼개 발팀", jobTitle = "선임", mobile = "010-0000-1111", phone = "02-0000-1234", email = "gar.am@example.com", website = "www.example.co.kr", address = "서울특별시 강남구 논현동 45"),
            L("Exam ple 가상누리", 90, 70, 625, 124), L("정 민준", 90, 210, 306, 290), L("Minjun Jung", 421, 210, 727, 244), L("플랫폼개 발팀 선임", 90, 330, 320, 362), L("+82 10-0000-1111", 90, 450, 495, 480), L("T. 02-0000-1234", 90, 500, 468, 530), L("gar.am@example.com", 90, 550, 576, 580), L("WwW.example.co.kr", 90, 600, 549, 630), L("서울特別市 江南區 論峴洞 45", 90, 740, 522, 770)),
        probe("p07 한자 합침: 仁川廣域市 延壽區 松島洞 12", ParsedCardFields(name = "강예린", company = "가상리", jobTitle = "디자이너", mobile = "010-0000-7001", phone = "1588-0000", email = "yerin@example.com", address = "인천광역시 연수구 송도동 12"),
            L("가", 90, 60, 154, 124), L("상", 298, 60, 362, 124), L("리", 714, 60, 778, 124), L("강예린", 90, 210, 306, 290), L("디자이너", 417, 210, 539, 244), L("브랜드리자인 림", 90, 330, 292, 362), L("대표 1588-0000", 90, 450, 387, 480), L("M 010-0000-7001", 90, 500, 468, 530), L("yerin@example.com", 90, 550, 549, 580), L("仁川廣域市 延壽區 松島洞 12", 90, 740, 522, 770)),
        probe("p08 한자 합침: 서울特別市 江南區 驛三洞 123-45", ParsedCardFields(name = "조하준", company = "에시상사", department = "해외영업부", jobTitle = "차장", mobile = "010-0000-8001", phone = "02-0000-8002", email = "hajun@example.com", address = "서울특별시 강남구 역삼동 123-45"),
            L("에시상사", 90, 70, 263, 118), L("조하준", 90, 200, 306, 280), L("차장", 360, 200, 425, 236), L("해외영업부", 90, 320, 234, 352), L("M. 010-0000-8001", 90, 450, 495, 480), L("T. 02-0000-8002", 90, 500, 468, 530), L("E. hajun@example.com", 90, 550, 603, 580), L("서울特別市 江南區 驛三洞 123-45", 90, 740, 630, 770)),
        probe("p09 한자 합침: 釜山廣域市 海雲臺區 中洞 1", ParsedCardFields(name = "윤지우", company = "주식회사다온시스템", department = "기술지원팀", jobTitle = "과장", mobile = "010-0000-8101", phone = "051-000-8102", fax = "051-000-8103", email = "jiwoo@example.co.kr", address = "부산광역시 해운대구 중동 1"),
            L("주식회사 다온시스템", 90, 70, 479, 118), L("윤지우", 90, 200, 306, 280), L("과장", 360, 200, 425, 236), L("기술지원팀", 90, 320, 234, 352), L("Mobile 010-0000-8101", 90, 450, 603, 480), L("Tel 051-000-8102", 90, 500, 495, 530), L("Fax 051-000-8103", 90, 550, 495, 580), L("jiwoo@example.co.kr", 90, 600, 603, 630), L("釜山廣域市 海雲臺區 中洞 1", 90, 740, 495, 770)),
        probe("p10 한자 합침: 주소: 京畿道 城南市 盆唐區 板橋驛路 235", ParsedCardFields(name = "장서준", company = "가온테크주식회사", department = "솔루션사업부", jobTitle = "대리", mobile = "010-0000-8201", phone = "031-000-8202", email = "seojun@example.kr", website = "www.example.kr", address = "경기도 성남시 분당구 판교역로 235"),
            L("가온테크 주식회사", 90, 70, 436, 118), L("장서준", 90, 200, 306, 280), L("대리", 360, 200, 425, 236), L("솔루션사업부", 90, 320, 263, 352), L("M010-0000-8201", 90, 450, 468, 480), L("T 031-000-8202", 90, 500, 441, 530), L("seojun@example.kr", 90, 550, 549, 580), L("www.example.kr", 90, 600, 468, 630), L("주소: 京畿道 城南市 盆唐區 板橋驛路 235", 90, 740, 738, 770)),
        probe("p11 한자 합침: 서울特別市 龍山區 漢江大路 23", ParsedCardFields(name = "임나래", company = "한빛가상주식회사", jobTitle = "실장", mobile = "010-0000-8301", phone = "02-0000-8302", fax = "02-0000-8303", email = "narae@example.com", address = "서울특별시 용산구 한강대로 23"),
            L("한빛가상 주식회사", 90, 70, 436, 118), L("임나래", 90, 200, 306, 280), L("실장", 360, 200, 425, 236), L("디자인센 러", 90, 320, 234, 352), L("M. 010-0000-8301", 90, 450, 495, 480), L("T. 02-0000-8302", 90, 500, 468, 530), L("F. 02-0000-8303", 90, 550, 468, 580), L("naraeCexample.com", 90, 600, 549, 630), L("서울特別市 龍山區 漢江大路 23", 90, 740, 549, 770)),
        probe("p12 한자 합침: 仁川廣域市 延壽區 松島洞 12", ParsedCardFields(name = "한도현", company = "(주)누리소프트", department = "연구개발본부", jobTitle = "수석", mobile = "010-0000-8401", phone = "032-000-8402", email = "dohyun@example.com", address = "인천광역시 연수구 송도동 12"),
            L("(주)누리소프트", 90, 70, 436, 118), L("한도현", 90, 200, 306, 280), L("수석", 358, 200, 423, 236), L("연구개발본부", 90, 320, 263, 352), L("M 010-0000-8401", 90, 450, 443, 478), L("T 032-000-8402", 90, 495, 418, 523), L("dohyun@example.com", 90, 540, 544, 568), L("仁川廣域市 延壽區 松島洞 12", 90, 760, 407, 782)),
        probe("p13 한자 합침: 서울特別市 강남구 論峴洞 45, 가상빌딩 3층", ParsedCardFields(name = "오수아", company = "예시물산", department = "마케팅팀", jobTitle = "매니저", mobile = "010-0000-8501", phone = "02-0000-8502", email = "sua@example.com", address = "서울특별시 강남구 논현동 45, 가상빌딩 3층"),
            L("예시물산", 90, 70, 277, 122), L("오수아", 90, 200, 306, 280), L("매니저", 358, 200, 455, 236), L("마케팅팀", 90, 320, 205, 352), L("M 010-0000-8501", 90, 450, 468, 480), L("T 02-0000-8502", 90, 500, 441, 530), L("sua@example.com", 90, 550, 495, 580), L("서울特別市 강남구 論峴洞 45, 가상빌딩 3층", 90, 740, 765, 770)),
        probe("p14 한자 합침: 京畿道 城南市 盆唐區 板橋驛路 235", ParsedCardFields(name = "송다온", company = "(株)가상누리", department = "경영기획실", jobTitle = "이사", mobile = "010-0000-8601", phone = "02-0000-8602", email = "daon@example.co.kr", address = "경기도 성남시 분당구 판교역로 235"),
            L("(株)가상누리", 90, 70, 349, 118), L("송다온", 90, 200, 306, 280), L("이사", 360, 200, 425, 236), L("경영기획실", 90, 320, 234, 352), L("M. 010-0000-8601", 90, 450, 441, 476), L("T. 02-0000-8602", 90, 492, 418, 518), L("daon@example.co.kr", 90, 534, 511, 560), L("京畿道 城南市 盆唐區 板橋驛路 235", 90, 760, 450, 780)),
        probe("p25 한자 합침: 서울特別市 江南區 驛三洞 123-45", ParsedCardFields(name = "김가람", company = "(주)가상누리", department = "기획팀", jobTitle = "과장", mobile = "010-0000-5678", phone = "02-0000-1234", email = "garam@example.com", address = "서울특별시 강남구 역삼동 123-45"),
            L("(주) 가상누리", 90, 70, 392, 118), L("김가람", 90, 200, 306, 280), L("과장", 358, 200, 423, 236), L("기획팀", 90, 320, 176, 352), L("T. 02-0000-1234", 90, 450, 443, 478), L("M 010.0000.5678", 90, 495, 443, 523), L("GARAM@EXAMPLE.COM", 90, 540, 518, 568), L("서울特別市 江南區 驛三洞 123-45", 90, 730, 594, 758)),
        probe("p26 한자 합침: 京畿道 城南市 盆唐區 板橋驛路 235", ParsedCardFields(name = "김가람", company = "주식회사가상누리", department = "총무팀", jobTitle = "대리", mobile = "010-0000-2601", phone = "02-0000-2602", fax = "02-0000-2603", email = "garam@example.com", address = "경기도 성남시 분당구 판교역로 235"),
            L("주식회사 가상 누리", 90, 70, 436, 118), L("김가람", 90, 200, 306, 280), L("대리", 415, 200, 480, 236), L("총무팀", 90, 320, 176, 352), L("휴대폰 010-0000-2601", 90, 450, 493, 478), L("전화 02-0000-2602", 90, 495, 443, 523), L("백스 02-0000-2603", 90, 540, 443, 568), L("garam@example,com", 90, 590, 427, 612), L("京畿道 城南市 盆唐區 板橋驛路 235", 90, 740, 594, 768)),
        probe("q05 한자 합침: 京畿道 城南市 盆唐區 板橋驛路 235", ParsedCardFields(name = "정하준", company = "(주)가상누리", jobTitle = "과장", mobile = "010-0000-3501", phone = "031-000-3502", email = "hajunjung@example.com", address = "경기도 성남시 분당구 판교역로 235"),
            L("(주)가상누리", 90, 70, 392, 118), L("정하준", 90, 200, 306, 280), L("과장", 358, 200, 423, 236), L("M010-0000-3501", 90, 400, 468, 430), L("TEL. 031-000-3502", 90, 450, 522, 480), L("hajunjung @example.com", 90, 500, 657, 530), L("京畿道 城南市 盆唐區 板橋驛路 235", 90, 700, 882, 744)),
        probe("q06 한자 합침: 仁川廣域市 延壽區 松島洞 12", ParsedCardFields(name = "류시안", company = "다온시스템", jobTitle = "대리", mobile = "010-0000-3601", phone = "02-0000-3602", fax = "02-0000-3603", email = "sian@example.com", website = "www.example.com", address = "인천광역시 연수구 송도동 12"),
            L("다온 시스템", 90, 70, 324, 122), L("류시안", 90, 200, 306, 280), L("대리", 414, 200, 479, 236), L("M. 010-0000-3601", 90, 440, 360, 460), L("T. 02-0000-3602", 90, 472, 342, 492), L("F. 02-0000-3603", 90, 504, 367, 526), L("E. sian@example.com", 90, 538, 414, 558), L("www.example.com", 90, 570, 387, 592), L("仁川廣域市 延壽區 松島洞 12", 90, 700, 724, 744)),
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
            ParsedCardFields(name = "김가람", company = "가상누리", department = "기획팀", jobTitle = "과장"), 54, 56, 32),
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
    )

    val all: List<Case> = synthetic + hangulAdjacent + probe + rules + probeCards + probeHanja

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
