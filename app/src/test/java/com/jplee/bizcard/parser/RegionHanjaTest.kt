package com.jplee.bizcard.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 시도·시군구 한자 표기(admin_regions_hanja.tsv)와 한자 비교, 한자 주소 읽기를 JVM에서 확인해요. */
class RegionHanjaTest {

    private fun rows(file: String): List<List<String>> =
        RegionHanja::class.java.getResourceAsStream("/com/jplee/bizcard/parser/$file")!!
            .bufferedReader(Charsets.UTF_8).readLines().filterNot { it.startsWith("#") || it.isBlank() }.map { it.split('\t') }

    /** 사전(admin_regions.tsv)의 모든 시군구·일반구 이름 */
    private fun dictionaryNames(): Set<String> = rows("admin_regions.tsv").filter { it[0] != "S" }
        .flatMap { (if (it[0] == "U" || it[0] == "W") it[3] else it[2]).split(' ') }.filter(String::isNotEmpty).toSet()

    @Test fun everyRegionNameHasHanjaExceptUncertainOnes() {
        assertEquals("한자 표기가 없는 시군구", setOf("만세구"), dictionaryNames() - RegionHanja.sigunguNames)
        assertEquals("사전에 없는 시군구 표기", emptySet<String>(), RegionHanja.sigunguNames - dictionaryNames())
        for (name in RegionHanja.sidoNames) assertTrue("사전에 없는 시도 표기: $name", AdminRegions.sido(name) != null)
        // 정식 이름은 모두 한자 표기가 있어야 해요(서울은 한글 + 特別市).
        for (sido in AdminRegions.sidos) assertTrue("시도 표기 없음: ${sido.official}", RegionHanja.sidoForms(sido.official).isNotEmpty())
    }

    @Test fun everyHanjaFormIsReadAsItsKoreanName() {
        val wrong = mutableListOf<String>()
        fun check(name: String, forms: List<String>) {
            for (form in forms) {
                val read = HanjaHangul.toHangul(form)
                if (read != name) wrong += "$form → $read (기대 $name)"
                if (form.length != name.length) wrong += "$form 길이가 $name 과 달라요"
            }
        }
        for (name in RegionHanja.sigunguNames) check(name, RegionHanja.sigunguForms(name))
        for (name in RegionHanja.sidoNames) check(name, RegionHanja.sidoForms(name))
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun sameHanjaNeverMeansTwoPlaces() {
        fun owners(names: Set<String>, forms: (String) -> List<String>) =
            names.flatMap { n -> forms(n).map { f -> f.map(RegionHanja::standard).joinToString("") to n } }.groupBy({ it.first }, { it.second })
        for (map in listOf(owners(RegionHanja.sigunguNames, RegionHanja::sigunguForms), owners(RegionHanja.sidoNames, RegionHanja::sidoForms))) {
            for ((form, names) in map) assertEquals("$form 을 쓰는 이름", 1, names.distinct().size)
        }
        // 강원 고성군과 경남 고성군은 한자가 달라요.
        assertEquals(setOf("高城郡", "固城郡"), RegionHanja.sigunguForms("고성군").toSet())
    }

    @Test fun variantsAreTheSameCharacterWithTheSameReading() {
        val seen = HashMap<Char, Char>()
        for (row in rows("admin_regions_hanja.tsv").filter { it[0] == "V" }) {
            val main = row[1][0]
            assertEquals("표기에 쓴 글자는 스스로가 기준이에요: $main", main, RegionHanja.standard(main))
            for (c in row[1].drop(1)) {
                assertNull("$c 가 두 글자($main·${seen[c]})에 이어져요", seen.put(c, main))
                assertEquals(main, RegionHanja.standard(c))
                // 호환 한자(U+F900~)는 KS X 1001이 같은 글자를 다른 독음(丹 란, 樂 요 …)으로 한 번 더 넣은 것이라 독음이 달라요.
                if (c in '\uF900'..'\uFAFF') continue
                // 郁(욱)은 鬱의 간체자로, 陝(섬)은 陜川(합천)을 흔히 이렇게 써서 지명에서만 같은 글자로 봐요.
                if (c in "郁陝陕") continue
                val read = HanjaHangul.readings(c)
                assertTrue("$c 독음 $read 에 $main 의 ${HanjaHangul.reading(main)}이 없어요", read.isEmpty() || HanjaHangul.reading(main) in read)
            }
        }
        assertTrue("다른 꼴 수: ${seen.size}", seen.size > 100)
    }

    @Test fun comparesHanjaNotReadings() {
        // 같은 글자의 간체·번체·신자체·이체자는 같은 이름이에요.
        for ((read, form, name) in listOf(
            Triple("广津区", "廣津區", "광진구"), Triple("镇海区", "鎭海區", "진해구"), Triple("鎮海區", "鎭海區", "진해구"),
            Triple("芦原区", "蘆原區", "노원구"), Triple("钟路区", "鍾路區", "종로구"), Triple("鐘路區", "鍾路區", "종로구"),
            Triple("灵岩郡", "靈巖郡", "영암군"), Triple("郁陵郡", "鬱陵郡", "울릉군"), Triple("清州市", "淸州市", "청주시"),
            Triple("尚州市", "尙州市", "상주시"), Triple("龟尾市", "龜尾市", "구미시"), Triple("海云台区", "海雲臺區", "해운대구"),
            Triple("鉄原郡", "鐵原郡", "철원군"), Triple("강南區", "江南區", "강남구"), Triple("서울特别市", "서울特別市", "서울특별시"),
            Triple("\uF95E陽郡", "丹陽郡", "단양군"),
        )) {
            assertEquals("$read = $form", 0, RegionHanja.difference(read, form, name))
        }
        // 독음이 같아도 다른 한자면 달라요.
        assertEquals(1, RegionHanja.difference("九路區", "九老區", "구로구"))
        assertEquals(1, RegionHanja.difference("廣州市", "光州市", "광주시"))
        assertEquals(0, RegionHanja.onlyDifference("量川區", "陽川區", "양천구"))
        assertNull(RegionHanja.onlyDifference("陽川區", "陽川區", "양천구"))
        assertNull("길이가 달라요", RegionHanja.difference("楊州市", "南楊州市", "남양주시"))
    }

    @Test fun readsRealisticHanjaAddressesTheKoreanWay() {
        assertTrue("주소 수: ${HanjaAddressCases.addresses.size}", HanjaAddressCases.addresses.size >= 170)
        val failures = HanjaAddressCases.mismatches()
        assertTrue("기대와 다른 주소 ${failures.size}개:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun singleMisreadHanjaNeverYieldsAnotherRegion() {
        // 한자를 한 글자씩 오인식 꼴로 바꿔도 다른 시도·시군구가 저장되면 안 돼요(빈칸은 괜찮아요).
        // 방향 글자(東西南北)는 다른 실제 지명이 되므로 빼요. 大邱 → 大田도 실제 다른 도시의 한자라 글자만으로는 알 수 없어 건너뛰어요.
        val confusables = "量最鲁对丁日大九口田重里工玉主"
        var tried = 0
        var accepted = 0
        val problems = mutableListOf<String>()
        fun regions(address: String) = address.split(' ').map(AddressReading::trimPunct).filter(AdminRegions::isName)
        for (a in HanjaAddressCases.addresses) {
            val intended = regions(a.hangul)
            val intendedSido = intended.firstNotNullOfOrNull(AdminRegions::sido)
            for (input in listOf(a.hanja, HanjaAddressCases.withoutHanjaSpaces(a.simplified))) {
                for (i in input.indices) {
                    if (!HanjaHangul.isHanja(input[i])) continue
                    for (c in confusables) {
                        if (c == input[i]) continue
                        val mutated = input.substring(0, i) + c + input.substring(i + 1)
                        if ("大田" in mutated && "大田" !in input) continue
                        tried++
                        val got = AddressReading.best(listOf(mutated))?.address ?: continue
                        accepted++
                        for (t in regions(got)) {
                            val sido = AdminRegions.sido(t)
                            val wrong = if (sido != null && AdminRegions.sigungu(t).isEmpty()) sido !== intendedSido else t !in intended
                            if (wrong) problems += "$mutated → $got ($t, 의도 ${intended.joinToString(" ")})"
                        }
                    }
                }
            }
        }
        assertTrue("시험한 오인식: $tried", tried > 40_000)
        assertTrue("바르게 살린 오인식: $accepted", accepted > tried / 2)
        assertTrue("다른 지역 ${problems.size}건:\n" + problems.take(30).joinToString("\n"), problems.isEmpty())
    }
}
