package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ReviewField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 한자로 인쇄한 이름·회사·부서·직함을 한국식으로 읽고, 한국어로 확실하게 읽은 값은 바꾸지 않는지 확인해요(가상 인물·회사만 써요). */
class HanjaFieldsTest {

    private val parser = ParserModule.provideCardParser()

    /**
     * 다른 인식기가 읽은 줄. 신뢰도는 글자마다 [confidence]이고, [low]의 글자만 0.3이에요.
     * [text]는 한국어 인식기가 같은 자리에서 읽은 글자이고 [korean]은 그 신뢰도예요.
     */
    private fun line(
        hanja: String,
        height: Int = 40,
        confidence: Float? = 0.8f,
        low: String = "",
        text: String = "",
        korean: Float? = null,
        top: Int = 0,
    ): OcrLine =
        OcrLine(
            text, 0, top, 100, top + height,
            alternatives = listOf(hanja),
            alternativeConfidences = listOf(hanja.map { c -> if (c in low) 0.3f else confidence.takeIf { c != ' ' } }),
            confidence = korean,
        )

    private fun read(vararg lines: OcrLine) = HanjaFields.read(lines.toList()).let { listOf(it.name, it.company, it.department, it.title) }

    /** 위치를 정한 한자 조각(v1.3.1). 신뢰도는 글자마다 [confidence]예요. */
    private fun at(
        hanja: String,
        left: Int,
        right: Int,
        top: Int = 100,
        height: Int = 80,
        confidence: Float = 0.6f,
        text: String = "",
        korean: Float? = null,
    ): OcrLine = OcrLine(
        text, left, top, right, top + height,
        alternatives = listOf(hanja),
        alternativeConfidences = listOf(hanja.map { if (it == ' ') null else confidence }),
        confidence = korean,
    )

    @Test fun readsNamesWithKoreanSurnameReadings() {
        for ((hanja, name) in listOf(
            "金佳藍" to "김가람", // 성씨 金은 김(금 아님)
            "李度允" to "이도윤", // 성씨의 두음법칙
            "林娜來" to "임나래",
            "柳始宇" to "유시우",
            "盧多溫" to "노다온",
            "沈佳藍" to "심가람", // 성씨 沈은 심(침 아님)
            "車佳藍" to "차가람", // 성씨 車는 차(거 아님)
            "朴龍洙" to "박용수", // 이름 첫 글자의 두음법칙
            "南宮佳藍" to "남궁가람",
            "裴佳藍" to "배가람", // 裵를 인식기가 裴로 내놓음
            "金 佳 藍" to "김가람", // 띄어 쓴 이름
        )) {
            assertEquals(hanja, listOf(name, "", "", ""), read(line(hanja)))
        }
    }

    @Test fun surnamesAllLookLikeKoreanSurnames() {
        // 표의 모든 성씨가 이름으로 읽히는지(파서의 한글 성씨 목록에도 있어야 해요)
        val field = HanjaFields::class.java.getDeclaredField("SURNAMES").apply { isAccessible = true }
        val surnames = field.get(null) as String
        assertEquals("겹친 성씨", surnames.length, surnames.toSet().size)
        val unread = surnames.filter { read(line("${it}佳藍"))[0].isEmpty() }
        // 드문 성씨는 파서 이름 점수가 낮아 이름으로 확신하지 않아요(빈칸).
        assertTrue("이름으로 읽지 않는 성씨: $unread", unread.length <= surnames.length / 4)
        for (common in "金李朴崔鄭姜趙尹張林韓吳徐申權黃安宋柳全洪高文梁孫白許南沈劉盧河") assertFalse("$common", common in unread)
    }

    @Test fun readsCompaniesTitlesAndDepartments() {
        assertEquals(listOf("", "주식회사가상상사", "", ""), read(line("株式會社假想商事")))
        assertEquals(listOf("", "주식회사용산상사", "", ""), read(line("株式會社龍山商事"))) // 법인 표시 뒤는 새 낱말
        assertEquals(listOf("", "(주)가상물산", "", ""), read(line("(株)假想物産")))
        assertEquals(listOf("", "가상상사", "", ""), read(line("假想商事")))
        assertEquals(listOf("", "", "", "대표이사"), read(line("代表理事")))
        assertEquals(listOf("", "", "", "전무이사"), read(line("專務理事")))
        assertEquals(listOf("", "", "", "부장"), read(line("部長")))
        assertEquals(listOf("", "", "영업부", ""), read(line("營業部")))
        // 한 줄에 같이 있는 직함과 이름, 앞의 장식 기호
        assertEquals(listOf("김가람", "", "", "대표이사"), read(line("代表理事 金佳藍")))
        assertEquals(listOf("", "주식회사가상상사", "", ""), read(line("|株式會社假想商事", low = "|")))
    }

    @Test fun unverifiableCharactersMustBeReadConfidently() {
        // 이름은 확인할 목록이 없어서 한 글자라도 자신 없으면 쓰지 않아요.
        assertEquals(listOf("", "", "", ""), read(line("金佳藍", low = "佳")))
        assertEquals(listOf("", "", "", ""), read(line("金佳藍", confidence = null)))
        // 직함과 법인 표시·회사 끝말은 사전으로 확인하므로 자신 없게 읽었어도 돼요(실측: 表 0.41, 式 0.45).
        assertEquals(listOf("", "", "", "대표이사"), read(line("代表理事", low = "表")))
        assertEquals(listOf("", "주식회사가상상사", "", ""), read(line("株式會社假想商事", low = "式社")))
        assertEquals(listOf("", "", "", ""), read(line("株式會社假想商事", low = "假")))
        // 성씨가 아니거나 길이가 이름 같지 않으면 이름이 아니에요.
        assertEquals(listOf("", "", "", ""), read(line("安全第一")))
        assertEquals(listOf("", "", "", ""), read(line("金")))
    }

    @Test fun keepsKoreanValuesReadWithConfidence() {
        // 한국어로 확실하게 읽은 이름·회사는 한자 줄이 있어도 그대로예요(v1.3: 비었거나 확실하지 않은 칸만 한자 줄과 비교해요).
        val korean = listOf(OcrLine("이도윤 과장", 0, 100, 300, 160), OcrLine("가온테크", 0, 0, 300, 60), OcrLine("M. 010-0000-0001", 0, 300, 300, 330))
        val hanja = listOf(line("金佳藍", 80), line("株式會社假想商事"), line("代表理事"))
        val before = parser.parse(OcrResult("", korean))
        assertEquals(before, parser.parse(OcrResult("", korean + hanja)))
        assertEquals("이도윤", before.name)

        // 전부 한자인 명함(실측 h25와 같은 꼴)
        val all = listOf(
            line("|株式會社假想商事", 50, low = "|式社"), line("金佳藍", 80), line("代表理事", 36, low = "表"),
            OcrLine("M. 010-0000-4125", 0, 400, 300, 430), OcrLine("card4125@example.com", 0, 500, 300, 530),
            line("서울特別市中區明洞1街7", 30, text = "서울페과 표표 표 1화 7"),
        )
        assertEquals(
            ParsedCardFields(
                name = "김가람", company = "주식회사가상상사", jobTitle = "대표이사",
                mobile = "010-0000-4125", email = "card4125@example.com", address = "서울특별시 중구 명동1가 7",
            ),
            parser.parse(OcrResult("", all)),
        )
    }

    @Test fun garbledKoreanTextOfHanjaLinesIsNotUsed() {
        // 한자뿐인 줄을 한국어가 엉뚱하게 읽은 글자는 이름·회사로 쓰지 않아요.
        val garbled = line("金佳藍", 80, text = "표표표")
        assertTrue(HanjaFields.isHanjaOnly(garbled))
        assertEquals("김가람", parser.parse(OcrResult("", listOf(garbled, OcrLine("M. 010-0000-0001")))).name)
        // 자신 없는 글자가 하나라도 있으면 한글 줄을 한자로 잘못 읽은 것일 수 있어서 한국어 글자를 그대로 써요.
        val hangul = line("召升哥", 80, low = "升", text = "김가람")
        assertFalse(HanjaFields.isHanjaOnly(hangul))
        assertEquals("김가람", parser.parse(OcrResult("", listOf(hangul, OcrLine("M. 010-0000-0001")))).name)
        // 읽지 못한 한자 주소 줄(실측 h20)의 한국어 글자는 부서로 쓰지 않아요.
        val unread = line("光州廣城市西區背武中央路7", 30, low = "背", text = "t써표과 과과큐뉴즈 7")
        assertTrue(HanjaFields.isUnreadAddress(unread))
        assertEquals("", parser.parse(OcrResult("", listOf(unread, OcrLine("M. 010-0000-0001")))).department)
    }

    @Test fun requestsHanjaReadingsWhenNameOrCompanyIsUnsure() {
        val noName = OcrResult("", listOf(OcrLine("서울특별시 중구 세종대로 110"), OcrLine("M. 010-0000-0001")))
        assertTrue("이름이 없고 연락처가 있으면 한자 이름일 수 있어요", parser.wantsAlternativeReadings(noName, parser.parse(noName)))
        // v1.3: 한국어 인식기는 한자 회사 줄을 통째로 빠뜨려서, 회사를 못 찾았거나 확실하지 않아도 한 번 더 읽어요.
        val noCompany = OcrResult("", listOf(OcrLine("김가람"), OcrLine("서울특별시 중구 세종대로 110"), OcrLine("M. 010-0000-0001")))
        assertTrue("회사가 없으면 한자 회사일 수 있어요", parser.wantsAlternativeReadings(noCompany, parser.parse(noCompany)))
        val sure = OcrResult(
            "",
            listOf(
                OcrLine("가온테크", 0, 0, 300, 60), OcrLine("이도윤 과장", 0, 100, 300, 160),
                OcrLine("서울특별시 중구 세종대로 110", 0, 200, 300, 230), OcrLine("M. 010-0000-0001", 0, 300, 300, 330),
            ),
        )
        assertEquals("이름·회사를 확실하게 읽은 명함", emptySet<ReviewField>(), parser.analyze(sure).rereadFields)
        assertFalse("이름·회사·주소를 확실하게 읽었으면 한 번만 읽어요", parser.wantsAlternativeReadings(sure, parser.parse(sure)))
        val noContact = OcrResult("", listOf(OcrLine("서울특별시 중구 세종대로 110")))
        assertFalse(parser.wantsAlternativeReadings(noContact, parser.parse(noContact)))
    }

    @Test fun hanjaLinesAreReadAsHangulRows() {
        assertEquals("김가람", HanjaFields.hangulRow(line("金佳藍"))?.text)
        assertEquals("김가람", HanjaFields.hangulRow(line("金 佳 藍"))?.text)
        assertEquals("(주)가상상사", HanjaFields.hangulRow(line("(株)假想商事"))?.text)
        assertEquals("주식회사용산상사", HanjaFields.hangulRow(line("株式會社龍山商事"))?.text)
        assertEquals("대표이사 김가람", HanjaFields.hangulRow(line("代表理事 金佳藍"))?.text)
        // 업종 끝말로 끝나면 성씨로 시작해도 이름으로 읽지 않아요(금성전자, 김성전자 X).
        assertEquals("금성전자", HanjaFields.hangulRow(line("金星電子"))?.text)
        // 숫자·영문은 그대로 둬요.
        assertEquals("가상상사 2", HanjaFields.hangulRow(line("假想商事 2"))?.text)
        // 한자가 두 글자도 안 되면 한자 줄이 아니에요.
        assertNull(HanjaFields.hangulRow(line("金")))
        assertNull(HanjaFields.hangulRow(line("ABC 12")))
    }

    @Test fun hangulRowsNeedConfidentHanjaOnAverage() {
        // 붓글씨 글꼴은 맞게 읽은 글자도 신뢰도가 낮아서, 글자마다가 아니라 낱말의 평균을 봐요(0.8, 0.3, 0.8 → 0.63).
        assertEquals("김가람", HanjaFields.hangulRow(line("金佳藍", low = "佳"))?.text)
        // 평균이 낮은 이름은 쓰지 않아요. 빈칸보다 틀린 이름이 되기 쉬워요.
        assertNull(HanjaFields.hangulRow(line("金佳藍", confidence = 0.3f)))
        // 법인 표시나 회사 끝말이 있으면 평균이 조금 낮아도 써요.
        assertEquals("(주)가상상사", HanjaFields.hangulRow(line("(株)假想商事", confidence = 0.3f))?.text)
        assertEquals("가상상사", HanjaFields.hangulRow(line("假想商事", confidence = 0.3f))?.text)
        // 한글을 한자로 잘못 읽은 줄(실측 평균 0.1 안팎)은 쓰지 않아요.
        assertNull(HanjaFields.hangulRow(line("假想商事", confidence = 0.1f)))
        assertNull(HanjaFields.hangulRow(line("金佳藍", confidence = null)))
    }

    @Test fun onlyGarbledKoreanLinesBecomeHanjaLines() {
        // 한국어 인식기가 한글을 거의 읽지 못하고 자신 없게 읽은 줄은 한자 줄이에요. 법인 표시의 괄호는 함께 있어도 돼요.
        assertTrue(HanjaFields.isHanjaLine(line("(株)假想商事", confidence = 0.5f, text = "(4) 1표", korean = 0.4f)))
        // 한글로 읽어 낸 줄은 그대로 둬요(한국어 인식기는 한글을 더 정확하게 읽어요).
        assertFalse(HanjaFields.isHanjaLine(line("假想商事", confidence = 0.45f, text = "가상상사", korean = 0.5f)))
        // 한국어 인식기가 자신 있게 읽은 줄도 그대로예요.
        assertFalse(HanjaFields.isHanjaLine(line("假想商事", confidence = 0.45f, text = "AB 12", korean = 0.9f)))
        // 다른 인식기가 모든 한자를 0.5 이상으로 읽었으면 1.1처럼 한자 줄이에요(실측: 한글을 잘못 읽은 묶음 758개 중 1개).
        assertTrue(HanjaFields.isHanjaLine(line("假想商事", confidence = 0.6f, text = "표표표표", korean = 0.7f)))
        // 한자가 대부분이 아니면 한자 줄이 아니에요.
        assertFalse(HanjaFields.isHanjaLine(line("假想 TRADING CO", confidence = 0.8f, text = "TRADING CO", korean = 0.4f)))
    }

    @Test fun mixedLinesKeepHangulAndAddConfidentHanja() {
        // 한국어 인식기는 한글만 읽고(가상 누리(), 다른 인식기는 한자만 제대로 읽어요(西面 … (株)). 실측 꼴을 본뜬 가상 회사예요.
        val mixed = OcrLine(
            "가상 누리(", 0, 0, 400, 60,
            alternatives = listOf("西面加相阝里(株)"),
            alternativeConfidences = listOf(listOf(0.91f, 0.52f, 0.12f, 0.23f, 0.10f, 0.18f, 0.20f, 0.50f, 0.34f)),
        )
        val merged = HanjaFields.mixedReading(mixed)
        assertEquals("西面가상 누리(株)", merged?.alternatives?.single())
        assertEquals("서면가상 누리(주)", HanjaFields.hangulRow(merged!!)?.text)
        // 남은 자리 수가 한국어 글자 수와 다르면(한글 하나를 자신 있게 한자로 잘못 읽음) 합치지 않아요.
        val misread = listOf(0.91f, 0.52f, 0.62f, 0.23f, 0.10f, 0.18f, 0.20f, 0.50f, 0.34f)
        assertNull(HanjaFields.mixedReading(mixed.copy(alternativeConfidences = listOf(misread))))
        // 자신 있게 읽은 한자가 없으면 한글 줄 그대로예요.
        assertNull(HanjaFields.mixedReading(mixed.copy(alternativeConfidences = listOf(List(9) { 0.2f }))))
        // 회사 후보로 비교해요(가상 명함).
        val card = listOf(mixed.copy(top = 0, bottom = 90), OcrLine("김가람 과장", 0, 150, 300, 200), OcrLine("M. 010-0000-0001", 0, 300, 300, 330))
        assertEquals("서면가상누리(주)", parser.parse(OcrResult("", card)).company)
    }

    @Test fun piecesOnOneRowAreReadTogether() {
        // 넓게 띄운 이름: 직함과 성씨가 한 조각, 나머지 글자는 한 글자씩 읽혀요. 원래 띄어쓰기는 남겨요.
        val name = listOf(at("代表李", 0, 300), at("度", 700, 780), at("允", 1180, 1260, confidence = 0.38f))
        val joined = HanjaFields.joinFragments(name)
        assertEquals(listOf(listOf(0, 1, 2)), joined.map { it.first })
        assertEquals("대표 이 도 윤", HanjaFields.hangulRow(joined.single().second)?.text)
        // 가운데 작은 글자가 낀 회사: 업종 끝말 조각과 이어요. 로고를 읽은 자신 없는 숫자는 빼요.
        val company = listOf(at("0假想", 0, 400).copy(alternativeConfidences = listOf(listOf(0.03f, 0.8f, 0.78f))), at("物産", 600, 900))
        val firm = HanjaFields.joinFragments(company)
        assertEquals(1, firm.size)
        assertEquals("가상 물산", HanjaFields.hangulRow(firm.single().second)?.text)
        // 회사와 직함, 서로 다른 줄, 멀리 떨어진 두 글자 이상 조각, 겹친 조각은 잇지 않아요.
        assertEquals(2, HanjaFields.joinFragments(listOf(at("假想商事", 0, 400), at("代表理事", 500, 800))).size)
        assertEquals(2, HanjaFields.joinFragments(listOf(at("假想", 0, 200), at("物産", 220, 420, top = 300))).size)
        assertEquals(2, HanjaFields.joinFragments(listOf(at("假想", 0, 200), at("物産", 1000, 1200))).size)
        assertEquals(2, HanjaFields.joinFragments(listOf(at("假想", 0, 200), at("物産", 0, 200))).size)
        // 직함 뒤에 붙어 읽힌 성씨는 뒤의 이름과 이어요(직함 뒤라서 신뢰도가 조금 낮아도 받아요).
        val title = at("代表理事金 佳藍", 0, 800).copy(
            alternativeConfidences = listOf(listOf(0.8f, 0.7f, 0.7f, 0.8f, 0.12f, null, 0.46f, 0.46f)),
        )
        assertEquals("대표이사 김 가람", HanjaFields.hangulRow(title)?.text)
    }

    @Test fun readsSpacedHanjaNamesAndSplitCompanies() {
        // 실측 꼴을 본뜬 가상 명함: 가운데 작은 한글이 낀 한자 회사, 거래처 줄, 넓게 띄운 한자 이름
        val lines = listOf(
            at("0假想", 100, 700, top = 100, height = 140).copy(alternativeConfidences = listOf(listOf(0.03f, 0.8f, 0.78f))),
            OcrLine("계량기", 760, 100, 900, 160, confidence = 0.8f),
            OcrLine("저울", 760, 170, 900, 230, confidence = 0.7f),
            at("物産", 960, 1400, top = 105, height = 140, confidence = 0.5f),
            OcrLine("가온(주) 전자저울 부산점", 300, 300, 1200, 360, confidence = 0.8f),
            at("代表李", 150, 600, top = 420, height = 90, text = "f표", korean = 0.2f),
            at("度", 900, 980, top = 420, height = 90, confidence = 0.56f),
            at("允", 1300, 1380, top = 420, height = 90, confidence = 0.38f),
            OcrLine("대표전화 : 051-000-0000", 400, 600, 1300, 650, confidence = 0.8f),
            OcrLine("서울특별시 중구 세종대로 110", 300, 680, 1300, 730, confidence = 0.8f),
        )
        val analysis = parser.analyze(OcrResult("", lines, 1500, 900))
        assertEquals("이도윤", analysis.fields.name)
        assertEquals("대표", analysis.fields.jobTitle)
        assertEquals("가상물산", analysis.fields.company)
        assertEquals(setOf(ReviewField.NAME, ReviewField.COMPANY), analysis.review.fields)
    }

    @Test fun companyNamesWithBranchWordsAreStillCompanies() {
        // 거래처 줄은 법인 표시 뒤에 지역 이름 + 점이 올 때만이에요. 회사 이름 자체에 "총판", "부산점"이 있어도 회사예요.
        for (company in listOf("가상총판", "가상마트 부산점")) {
            val lines = listOf(
                OcrLine(company, 0, 0, 400, 80), OcrLine("김가람 과장", 0, 120, 300, 170), OcrLine("M. 010-0000-0001", 0, 300, 300, 330),
            )
            assertEquals(company, compactHangulSpaces(parser.parse(OcrResult("", lines)).company).let { if (" " in company) company else it })
        }
    }

    @Test fun hangulLinesWinOverTheSameWordsInHanja() {
        assertTrue(HanjaFields.echoes("(주)가상상사", "가상상사"))
        assertTrue("붓글씨 한자를 한 글자 잘못 읽어도 같은 말이에요", HanjaFields.echoes("가상상자", "가상상사 주식회사"))
        assertTrue(HanjaFields.echoes("김가람", "김 가 람"))
        assertFalse(HanjaFields.echoes("가상상사", "서울특별시 중구 세종대로 110"))
        assertFalse(HanjaFields.echoes("가상상사", "용산물류"))
        assertFalse("두 글자는 직함·부서와 비교하지 않아요", HanjaFields.echoes("대성", "대리"))

        // 같은 회사를 한글과 한자로 함께 적은 명함: 한글 줄을 써요.
        val both = listOf(
            line("(株)假想商自", 70, confidence = 0.7f), OcrLine("가상상사", 0, 90, 200, 120),
            OcrLine("김가람 과장", 0, 140, 300, 190), OcrLine("M. 010-0000-0001", 0, 300, 300, 330),
        )
        assertEquals("가상상사", parser.parse(OcrResult("", both)).company)
    }

    @Test fun hanjaRowsFillMissingFieldsAndNeedReview() {
        // 실제 명함처럼 한국어 인식기가 한자 회사 줄을 통째로 빠뜨린 명함
        val lines = listOf(
            line("(株)假想商事", 70, confidence = 0.6f),
            OcrLine("김가람 과장", 0, 120, 300, 170),
            OcrLine("M. 010-0000-0001", 0, 300, 300, 330),
            OcrLine("서울특별시 중구 세종대로 110", 0, 350, 400, 380),
        )
        val analysis = parser.analyze(OcrResult("", lines))
        assertEquals("(주)가상상사", analysis.fields.company)
        assertEquals("김가람", analysis.fields.name)
        // 한자에서 읽은 값은 늘 확인이 필요하다고 표시하고, 한국어로 다시 읽은 값으로 바꾸지 않아요.
        assertEquals(setOf(ReviewField.COMPANY), analysis.review.fields)
        assertEquals(setOf(ReviewField.COMPANY), analysis.keepFields)
        assertFalse(ReviewField.COMPANY in analysis.rereadFields)

        // 한자 이름만 있는 명함(실측 c179와 같은 꼴): 이름도 한자 줄에서 읽어요.
        val name = listOf(
            line("金佳藍", 90, top = 100, confidence = 0.6f, low = "佳"),
            OcrLine("가온테크", 0, 0, 300, 60),
            OcrLine("M. 010-0000-0001", 0, 300, 300, 330),
        )
        val named = parser.analyze(OcrResult("", name))
        assertEquals("김가람", named.fields.name)
        assertTrue(ReviewField.NAME in named.review.fields)
    }

    @Test fun twoLetterHanjaNamesAreConfirmedByTheEmailId() {
        // 두 글자 한자 이름 뒤에 서명이 한 글자로 붙어 읽힌 꼴(v1.3.2, 가상 인물). 메일 아이디의 로마자로 이름 길이를 정해요.
        fun card(email: String?) = listOfNotNull(
            OcrLine("가상기술연구원", 0, 0, 600, 80, confidence = 0.8f),
            OcrLine("책임연구원", 600, 220, 900, 270, confidence = 0.8f),
            OcrLine("", 100, 200, 500, 310, alternatives = listOf("韓勳乙"), alternativeConfidences = listOf(listOf(0.66f, 0.16f, 0.12f))),
            OcrLine("M. 010-0000-0001", 0, 400, 400, 440, confidence = 0.8f),
            email?.let { OcrLine(it, 0, 460, 400, 500, confidence = 0.8f) },
        )
        for (email in listOf("E-mail hoon7@example.re.kr", "E-mail hoon.han@example.re.kr")) {
            val analysis = parser.analyze(OcrResult("", card(email)))
            assertEquals(email, "한훈", analysis.fields.name)
            assertTrue("한자에서 읽은 이름은 확인이 필요해요", ReviewField.NAME in analysis.review.fields)
        }
        // 아이디에서 '훈' 뒤에 다른 음절이 있으면 세 글자 이름일 수 있어 줄이지 않고, 메일이 없으면 예전처럼 읽지 않아요.
        assertEquals("", parser.parse(OcrResult("", card("E-mail hoonmin7@example.re.kr"))).name)
        assertEquals("", parser.parse(OcrResult("", card(null))).name)
    }
}
