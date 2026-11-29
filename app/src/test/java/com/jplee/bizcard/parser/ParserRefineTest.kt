package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.model.ParsedCardFields
import org.junit.Assert.assertEquals
import org.junit.Test

class ParserRefineTest {
    private val parser = ParserModule.provideCardParser()

    @Test fun normalizesStoredValuesAndFillsOnlyMissingContacts() {
        val before = ParsedCardFields(name = "김 가 람", company = "(주) () 가상 누리", address = "서울特別市 龍山區",
            jobTitle = "과장", department = "영업 팀", phone = "010 0000 1234", email = "kept@example.com")
        val raw = "M. 010-0000-1234\nF. 02-0000-1235\ndemo@example.com\nhttps://EXAMPLE.COM/Office"
        val expected = before.copy(name = "김가람", company = "(주)가상누리", address = "서울특별시 용산구",
            fax = "02-0000-1235", website = "https://example.com/Office")
        assertEquals(2, parser.version)
        assertEquals(expected, parser.refine(before, raw))
        assertEquals(expected, parser.refine(expected, raw))
    }

    @Test fun sharedRefineCasesAreIdempotent() {
        for (case in ParserCases.refineCases) {
            val once = parser.refine(case.existing, case.rawText)
            assertEquals(case.name, case.expected, once)
            assertEquals("${case.name}: 두 번 적용", once, parser.refine(once, case.rawText))
        }
    }

    @Test fun refineIsIdempotentForProbeCards() {
        // 탐사 카드의 1.0 저장값(빈 칸 포함)에 두 번 적용해도 같아야 해요.
        for (case in ParserCases.probeCards + ParserCases.probeHanja) {
            val raw = case.text
            val stored = ParserModule.provideCardParser().parse(case.toOcrResult()).copy(mobile = "", email = "")
            val once = parser.refine(stored, raw)
            assertEquals(case.name, once, parser.refine(once, raw))
        }
    }

    @Test fun preservesExistingAddressEvenWhenItWouldBeRejectedDuringParsing() {
        val before = ParsedCardFields(company = "Example   Corp", address = "귀 R가즘튜 235")
        assertEquals(before.copy(company = "Example Corp"), parser.refine(before, ""))
    }

    @Test fun readsAdministrativeUnitsAndPlaceNames() {
        assertEquals("특별시 광역시 특별자치시 특별자치도 도 시 군 구 읍 면 동 리 로 가 번지 호 층 동",
            HanjaHangul.toHangul("特別市 廣域市 特別自治市 特別自治道 道 市 郡 區 邑 面 洞 里 路 街 番地 號 層 棟"))
        assertEquals("논현동 용산구 여수시 여 김포 김천 김해 김제 금호",
            HanjaHangul.toHangul("論峴洞 龍山區 麗水市 女 金浦 金泉 金海 金堤 金湖"))
    }
}
