package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 행정구역 사전, 주소 후보 검증·띄어쓰기, 다른 인식기 후보 요청(wantsAlternativeReadings)을 JVM에서 확인해요. */
class AddressReadingTest {

    private val parser = ParserModule.provideCardParser()

    @Test fun dictionaryLoadsFromResources() {
        assertEquals("2026-11-30", AdminRegions.asOf)
        // 지금 시도 16곳(광주광역시·전라남도는 2026-07-01 전남광주통합특별시) + 옛 시도 2곳
        assertEquals(16, AdminRegions.currentSidoCount)
        assertEquals(18, AdminRegions.sidoCount)
        // 기초자치단체 227곳(인천 2군 9구 반영) + 제주 행정시 2곳
        assertEquals(229, AdminRegions.sigunguCount)
        assertEquals(39, AdminRegions.guCount)
        assertTrue(AdminRegions.oldSigunguCount > 0)
    }

    @Test fun dictionaryIsWellFormed() {
        val stream = AdminRegions::class.java.getResourceAsStream("/com/jplee/bizcard/parser/admin_regions.tsv")
        val rows = stream!!.bufferedReader(Charsets.UTF_8).readLines().filterNot { it.startsWith("#") || it.isBlank() }.map { it.split('\t') }
        val officials = rows.filter { it[0] == "S" }.map { it[1] }.toSet()
        val cities = HashMap<String, MutableSet<String>>()
        for (row in rows) {
            assertTrue("형식: $row", row[0] in setOf("S", "G", "O", "U") && row.size >= 3)
            if (row[0] != "S") assertTrue("시도 정식 이름: $row", row[1] in officials)
            val names = when (row[0]) {
                "U" -> row[3].split(' ')
                else -> row[2].split(' ')
            }.filter(String::isNotEmpty)
            for (n in names) assertTrue("한글 이름: $n", n.length >= 2 && n.all { it in '가'..'힣' })
            if (row[0] == "G") {
                assertEquals("같은 시도 안에서 겹친 이름: $row", names.size, names.toSet().size)
                cities.getOrPut(row[1]) { mutableSetOf() } += names
            }
        }
        // 일반구의 시는 같은 시도의 시여야 해요.
        for (row in rows.filter { it[0] == "U" }) assertTrue("일반구의 시: $row", row[2] in cities[row[1]].orEmpty())
        // 시도 이름(정식·다른 이름)은 서로 겹치지 않아요.
        val sidoNames = rows.filter { it[0] == "S" }.flatMap { listOf(it[1]) + it[2].split(' ').filter(String::isNotEmpty) }
        assertEquals(sidoNames.size, sidoNames.toSet().size)
    }

    @Test fun dictionaryKnowsRecentReorganizations() {
        assertEquals("전남광주통합특별시", AdminRegions.sido("광주광역시")!!.currentName)
        assertEquals("강원특별자치도", AdminRegions.sido("강원도")!!.official)
        assertEquals("전북특별자치도", AdminRegions.sido("전라북도")!!.official)
        assertEquals(setOf("대구광역시", "경상북도"), AdminRegions.sigungu("군위군").map { it.sido.official }.toSet())
        assertTrue(AdminRegions.sigungu("영종구").single().sido.official == "인천광역시")
        assertTrue(AdminRegions.sigungu("서해구").isNotEmpty() && AdminRegions.sigungu("검단구").isNotEmpty())
        assertTrue(AdminRegions.sigungu("중구").any { it.sido.official == "인천광역시" && it.old })
        assertEquals("화성시", AdminRegions.sigungu("동탄구").single().city)
        assertEquals("부천시", AdminRegions.sigungu("원미구").single().city)
        assertTrue(AdminRegions.sigungu("광산구").any { it.sido.official == "전남광주통합특별시" && !it.old })
    }

    @Test fun oneOffCorrectionNeedsSameSuffixAndTwoLetterPrefix() {
        assertEquals(listOf("서울특별시"), AdminRegions.oneOffNames("서량특별시"))
        assertEquals(listOf("경기도"), AdminRegions.oneOffNames("경최도"))
        assertEquals(setOf("서울시", "서산시"), AdminRegions.oneOffNames("서량시").toSet())
        // 앞부분이 한 글자면 바로잡지 않아요(산구 → 중구? 남구?).
        assertTrue(AdminRegions.oneOffNames("산구").isEmpty())
        // 두 글자 이상 다르면 후보가 없어요.
        assertTrue(AdminRegions.oneOffNames("대로특별시").isEmpty())
    }

    @Test fun spacesHanjaAddressWords() {
        assertEquals(listOf("서울특별시", "용산구", "한강대로", "23"), AddressReading.tokens("서울特別市龍山區漢江大路23"))
        assertEquals(listOf("인천광역시", "연수구", "송도동", "12"), AddressReading.tokens("仁川廣域市延壽區松島洞12"))
        assertEquals(listOf("경기도", "구리시", "인창동", "12"), AddressReading.tokens("京畿道九里市仁倉洞12"))
        assertEquals(listOf("서울특별시", "영등포구", "도림동", "12"), AddressReading.tokens("서울特別市永登浦區道林洞12"))
        assertEquals(listOf("서량특별시", "용산구", "한강대로", "23"), AddressReading.tokens("서量特別市 龍山區漢江大路23"))
        assertEquals(listOf("경기", "광주시", "가상로", "7"), AddressReading.tokens("경기廣州市가상路7"))
        assertEquals(listOf("자동:", "경기도", "성남시"), AddressReading.tokens("子仝:京畿道城南市"))
        // 한자가 없으면 띄어쓰기를 바꾸지 않아요(refine).
        assertEquals("서울특별시 강남구역삼동 1", AddressReading.toHangulSpaced("서울특별시 강남구역삼동 1"))
        assertEquals("서울특별시 강남구 역삼동 123-45", AddressReading.toHangulSpaced("서울特別市 江南區驛三洞123-45"))
    }

    @Test fun neverStoresUnknownRegionNames() {
        // 후보 케이스의 결과 주소에서 시도·시군구 꼴(…특별시·광역시·도·시·군·구) 토큰은 모두 사전 이름이어야 해요.
        val cases = ParserCases.probeHanja + ParserCases.probeHanjaObserved + ParserCases.readingRules
        val problems = mutableListOf<String>()
        for (case in cases) {
            val address = parser.parse(case.toOcrResult()).address
            problems += unknownRegions(address).map { "${case.name}: $it ($address)" }
            // 후보 하나하나를 따로 검증해도 마찬가지예요.
            for (line in case.lines) for (alt in line.alternatives) {
                val reading = AddressReading.evaluate(alt) ?: continue
                problems += unknownRegions(reading.address).map { "${case.name} 후보 '$alt': $it (${reading.address})" }
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test fun singleMisreadNeverYieldsAnotherRegion() {
        // 한자 16장의 중국어 단독 읽기에서 한자 한 글자를 오인식 꼴로 바꿔도, 결과의 시도·시군구는 의도한 것이거나 없어야 해요.
        // (같은 독음 글자 九·口 → 구는 같은 이름이 되므로 문제없어요. 다른 실제 이름과 똑같이 읽히는 오인식(南 → 北)은 사전으로 막을 수 없어요.)
        val confusables = "量最鲁对了丁日目大小九口甫"
        var tried = 0
        var accepted = 0
        val problems = mutableListOf<String>()
        for (case in ParserCases.probeHanja) {
            val intended = case.expected.address
            if (intended.isEmpty()) continue
            val intendedTokens = intended.split(' ').map(AddressReading::trimPunct)
            val intendedSido = intendedTokens.firstNotNullOfOrNull(AdminRegions::sido)
            val reading = case.lines.first { it.alternatives.isNotEmpty() }.alternatives.first()
            for (i in reading.indices) {
                if (!HanjaHangul.isHanja(reading[i])) continue
                for (c in confusables) {
                    if (c == reading[i]) continue
                    val mutated = reading.substring(0, i) + c + reading.substring(i + 1)
                    tried++
                    val result = AddressReading.evaluate(mutated) ?: continue
                    accepted++
                    for (t in result.address.split(' ').map(AddressReading::trimPunct)) {
                        val sido = AdminRegions.sido(t)
                        val wrong = when {
                            sido != null -> sido !== intendedSido
                            AdminRegions.sigungu(t).isNotEmpty() -> t !in intendedTokens
                            else -> t.length >= 2 && t.all { it in '가'..'힣' } && t.last() in "시군구도"
                        }
                        if (wrong) problems += "${case.name}: '$mutated' → ${result.address} ($t)"
                    }
                }
            }
        }
        assertTrue("시험한 오인식: $tried", tried > 500)
        assertTrue("받아들인 오인식: $accepted", accepted > 0)
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test fun rejectsWhatTheDictionaryCannotVouchFor() {
        assertNull(AddressReading.evaluate("서量特別市 235"))
        assertNull(AddressReading.evaluate("对鲁特別市江南區 45"))
        assertNull(AddressReading.evaluate("서울케과 끓E t 23"))
        assertNull(AddressReading.evaluate("테헤란로 123"))
        assertEquals("서울특별시 용산구 한강대로 23", AddressReading.evaluate("서量特別市 龍山區漢江大路23")!!.address)
    }

    @Test fun requestsAlternativesForHanjaCardsOnly() {
        // 탐사 34장: 한자 주소 16장은 true, 한글 주소 18장은 false
        assertEquals(emptyList<String>(), ParserCases.wantsAlternativeMismatches(parser))
        val (hanja, hangul) = ParserCases.probeCards.partition { ParserCases.probeId(it) in ParserCases.PROBE_HANJA_IDS }
        assertEquals(16, hanja.size)
        assertEquals(18, hangul.size)
        // 주소 단서가 있는 줄로 잡히는 것은 14장, 한국어가 주소 줄을 통째로 빠뜨린 p07·p09는 "연락처는 있는데 주소 없음"으로 잡아요.
        val byHint = hanja.filter { case -> case.lines.any { AddressReading.isHintLine(it.text) } }.map(ParserCases::probeId)
        assertEquals(ParserCases.PROBE_HANJA_IDS - setOf("p07", "p09"), byHint.toSet())
    }

    @Test fun doesNotRequestAgainOrWhenAddressFound() {
        val withReadings = OcrResult("표과 235", listOf(OcrLine("표과 235", alternatives = listOf("京畿道城南市 235"))))
        assertFalse(parser.wantsAlternativeReadings(withReadings, ParsedCardFields(phone = "02-0000-0001")))
        val found = OcrResult("서울특별시 중구 세종대로 110", listOf(OcrLine("서울특별시 중구 세종대로 110")))
        assertFalse(parser.wantsAlternativeReadings(found, parser.parse(found)))
        // 명함 내용이 없는 사진(연락처·주소 단서 없음)은 요청하지 않아요.
        val notCard = OcrResult("SALE\n50%", listOf(OcrLine("SALE"), OcrLine("50%")))
        assertFalse(parser.wantsAlternativeReadings(notCard, parser.parse(notCard)))
    }

    @Test fun hintLinesIgnoreContactsDatesAndPostalCodes() {
        assertFalse(AddressReading.isHintLine("T. 02-0000-1234 (내선 123)"))
        assertFalse(AddressReading.isHintLine("우편번호 06236"))
        assertFalse(AddressReading.isHintLine("2026-11-29"))
        assertFalse(AddressReading.isHintLine("사업자번호 123-45-67890"))
        assertFalse(AddressReading.isHintLine("김가람 과장"))
        assertTrue(AddressReading.isHintLine("서울페라 끓E법 L 23"))
        assertTrue(AddressReading.isHintLine("주소: 귀 R가즘튜 235"))
        assertTrue(AddressReading.isHintLine("RR 2WE4S 235"))
    }

    /** 주소에서 시도·시군구 꼴(…특별시·광역시·도·시·군·구로 끝나는 한글 낱말)인데 사전에 없는 토큰 */
    private fun unknownRegions(address: String): List<String> =
        address.split(' ').map(AddressReading::trimPunct).filter { t ->
            t.length >= 2 && t.all { it in '가'..'힣' } && t.last() in "시군구도" && !AdminRegions.isName(t)
        }
}
