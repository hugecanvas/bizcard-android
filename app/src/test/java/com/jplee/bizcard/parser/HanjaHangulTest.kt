package com.jplee.bizcard.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 한자 독음표(Java 리소스)와 주소 한자 변환을 JVM에서 확인해요. 기기에서는 KoreanCardParserDeviceTest. */
class HanjaHangulTest {

    @Test fun tableLoadsFromResources() {
        assertTrue("독음표 글자 수: ${HanjaHangul.entryCount}", HanjaHangul.entryCount >= 11500)
        assertTrue("원본: ${HanjaHangul.source}", HanjaHangul.source.startsWith("Unicode Unihan 18.0.0"))
    }

    @Test fun tableFileIsWellFormed() {
        val stream = HanjaHangul::class.java.getResourceAsStream("/com/jplee/bizcard/parser/hanja_hangul.tsv")
        val lines = stream!!.bufferedReader(Charsets.UTF_8).readLines().filterNot { it.startsWith("#") }
        var previous = -1
        for (line in lines) {
            val (cp, readings) = line.split('\t')
            val code = cp.toInt(16)
            assertTrue("범위 밖: $line", code in 0x4E00..0x9FFF || code in 0xF900..0xFAFF)
            assertTrue("정렬·중복: $line", code > previous)
            assertTrue("독음 형식: $line", readings.split(' ').all { it.length == 1 && it[0] in '가'..'힣' })
            previous = code
        }
        assertEquals(HanjaHangul.entryCount, lines.size)
        // 라이선스 고지가 표와 함께 있어야 해요(Unicode License V3).
        val notice = HanjaHangul::class.java.getResourceAsStream("/com/jplee/bizcard/parser/hanja_hangul_LICENSE.txt")
        assertTrue(notice!!.bufferedReader(Charsets.UTF_8).readText().contains("UNICODE LICENSE V3"))
    }

    @Test fun primaryReadingsPreferEducationalReading() {
        // kHangul은 가나다순이라 첫 독음이 대표가 아니에요(北 "배:0N 북:0E").
        assertEquals('북', HanjaHangul.reading('北'))
        assertEquals('동', HanjaHangul.reading('洞'))
        assertEquals('금', HanjaHangul.reading('金'))
        assertTrue('김' in HanjaHangul.readings('金'))
        assertEquals('락', HanjaHangul.reading('樂'))
        assertEquals('로', HanjaHangul.reading('路'))
        // 간체·이체자는 번체자 독음을 빌려요.
        assertEquals('구', HanjaHangul.reading('区'))
        assertEquals('역', HanjaHangul.reading('驿'))
        // 간체자가 한국에서 드물게 쓰는 다른 한자와 모양이 같으면 한국에서 쓰는 글자의 독음이 먼저예요. 원래 독음도 남아요.
        assertEquals(listOf('광', '엄'), HanjaHangul.readings('广'))
        assertEquals(listOf('잠', '천'), HanjaHangul.readings('蚕'))
        assertEquals('녕', HanjaHangul.reading('宁'))
        assertEquals('로', HanjaHangul.reading('芦'))
        assertEquals('체', HanjaHangul.reading('体'))
        // 한국에서 널리 쓰는 글자는 그대로예요.
        assertEquals('리', HanjaHangul.reading('里'))
        assertEquals('침', HanjaHangul.reading('沈'))
        assertEquals('간', HanjaHangul.reading('干'))
        assertEquals('욱', HanjaHangul.reading('郁'))
        // 이체자 관계를 여러 번 따라가야 찾는 글자(镇 → 鎮 → 鎭)와 일본 신자체
        assertEquals('진', HanjaHangul.reading('镇'))
        assertEquals('향', HanjaHangul.reading('乡'))
        assertEquals('락', HanjaHangul.reading('楽'))
        assertEquals(null, HanjaHangul.reading('가'))
    }

    @Test fun initialSoundRule() {
        assertEquals('논', HanjaHangul.initialSound('론'))
        assertEquals('용', HanjaHangul.initialSound('룡'))
        assertEquals('여', HanjaHangul.initialSound('려'))
        assertEquals('여', HanjaHangul.initialSound('녀'))
        assertEquals('예', HanjaHangul.initialSound('례'))
        assertEquals('뇌', HanjaHangul.initialSound('뢰'))
        assertEquals('능', HanjaHangul.initialSound('릉'))
        assertEquals('나', HanjaHangul.initialSound('나'))
        assertEquals('강', HanjaHangul.initialSound('강'))
    }

    @Test fun convertsAddressesWithSharedCases() {
        val failures = ParserCases.hanjaReadings.mapNotNull { (hanja, hangul) ->
            HanjaHangul.toHangul(hanja).takeIf { it != hangul }?.let { "$hanja\n  기대: $hangul\n  실제: $it" }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun conversionIsIdempotentAndLeavesHangulAlone() {
        for ((hanja, _) in ParserCases.hanjaReadings) {
            val once = HanjaHangul.toHangul(hanja)
            assertEquals(once, HanjaHangul.toHangul(once))
        }
        assertEquals("서울특별시 강남구 테헤란로 123", HanjaHangul.toHangul("서울특별시 강남구 테헤란로 123"))
    }
}
