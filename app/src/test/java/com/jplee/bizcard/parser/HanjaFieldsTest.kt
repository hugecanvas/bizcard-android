package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 한자로 인쇄한 이름·회사·부서·직함을 한국식으로 읽고, 한국어 결과는 바꾸지 않는지 확인해요(가상 인물·회사만 써요). */
class HanjaFieldsTest {

    private val parser = ParserModule.provideCardParser()

    /** 다른 인식기만 읽은 줄. 신뢰도는 글자마다 [confidence]이고, [low]의 글자만 0.3이에요. */
    private fun line(hanja: String, height: Int = 40, confidence: Float? = 0.8f, low: String = "", text: String = ""): OcrLine =
        OcrLine(
            text, 0, 0, 100, height,
            alternatives = listOf(hanja),
            alternativeConfidences = listOf(hanja.map { c -> if (c in low) 0.3f else confidence.takeIf { c != ' ' } }),
        )

    private fun read(vararg lines: OcrLine) = HanjaFields.read(lines.toList()).let { listOf(it.name, it.company, it.department, it.title) }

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

    @Test fun fillsOnlyBlankFieldsAndNeverOverridesKorean() {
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

    @Test fun requestsHanjaReadingsWhenNameIsMissing() {
        val noName = OcrResult("", listOf(OcrLine("서울특별시 중구 세종대로 110"), OcrLine("M. 010-0000-0001")))
        assertTrue("이름이 없고 연락처가 있으면 한자 이름일 수 있어요", parser.wantsAlternativeReadings(noName, parser.parse(noName)))
        val full = OcrResult("", listOf(OcrLine("김가람"), OcrLine("서울특별시 중구 세종대로 110"), OcrLine("M. 010-0000-0001")))
        assertFalse("이름과 주소가 다 있으면 한 번만 읽어요", parser.wantsAlternativeReadings(full, parser.parse(full)))
        val noContact = OcrResult("", listOf(OcrLine("서울특별시 중구 세종대로 110")))
        assertFalse(parser.wantsAlternativeReadings(noContact, parser.parse(noContact)))
    }
}
