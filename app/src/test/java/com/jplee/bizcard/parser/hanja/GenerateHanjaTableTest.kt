package com.jplee.bizcard.parser.hanja

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 독음표 생성기의 대표 독음 고르기와 예일 로마자 변환을 확인해요(Unihan 원본 없이 돌아요). */
class GenerateHanjaTableTest {

    @Test fun picksEducationalThenNameReading() {
        assertEquals(listOf("북", "배"), GenerateHanjaTable.fromHangul("배:0N 북:0E"))
        assertEquals(listOf("금", "김"), GenerateHanjaTable.fromHangul("금:0E 김:0N"))
        assertEquals(listOf("락", "낙", "악", "요"), GenerateHanjaTable.fromHangul("낙:0 락:0E 악:0N 요:0N"))
        assertEquals(listOf("로", "노"), GenerateHanjaTable.fromHangul("노:0 로:0N"))
        assertEquals(listOf("곶", "관"), GenerateHanjaTable.fromHangul("곶:0N 관:0N"))
        assertEquals(emptyList<String>(), GenerateHanjaTable.fromHangul(null))
    }

    @Test fun ranksCharactersByKoreanUsage() {
        // 교육용(E) > KS X 1001(0) > 인명용(N) > 독음만 있음 > 없음
        assertEquals(13, GenerateHanjaTable.usage("광:0E"))
        assertEquals(7, GenerateHanjaTable.usage("잠:0N"))
        assertEquals(3, GenerateHanjaTable.usage("엄:1N"))
        assertEquals(1, GenerateHanjaTable.usage("천:1"))
        assertEquals(0, GenerateHanjaTable.usage(null))
    }

    @Test fun simplifiedFormTakesReadingOfMoreUsedKoreanCharacter() {
        val fields = mapOf(
            0x8695 to mapOf("kHangul" to "천:1", "kTraditionalVariant" to "U+8695 U+8836"), // 蚕
            0x8836 to mapOf("kHangul" to "잠:0N"), // 蠶
            0x5E72 to mapOf("kHangul" to "간:0E", "kTraditionalVariant" to "U+4E7E U+5E72 U+5E79"), // 干
            0x4E7E to mapOf("kHangul" to "건:0E"), // 乾
            0x5E79 to mapOf("kHangul" to "간:0E"), // 幹
            0x82A6 to mapOf("kHangul" to "호:0N", "kTraditionalVariant" to "U+82A6 U+8606"), // 芦
            0x8606 to mapOf("kHangul" to "노:0 로:0N"), // 蘆
        )
        fun korean(cp: Int) = GenerateHanjaTable.fromMoreUsedTraditional(cp, fields.getValue(cp)["kTraditionalVariant"], fields)
        assertEquals(listOf("잠"), korean(0x8695))
        // 한국에서 똑같이 많이 쓰는 글자는 바꾸지 않아요.
        assertEquals(emptyList<String>(), korean(0x5E72))
        // 쓰임이 같은 芦·蘆는 지명에 蘆만 써서 따로 정해 둬요.
        assertEquals(listOf("로", "노"), korean(0x82A6))
        assertEquals(listOf("잠", "천"), GenerateHanjaTable.merge(listOf("잠"), listOf("천", "잠")))
    }

    @Test fun followsVariantsThatAlreadyHaveReadings() {
        // 镇 → 鎮(독음을 이미 찾음)
        val table = mapOf(0x93AE to listOf("진"))
        assertEquals(listOf("진"), GenerateHanjaTable.fromResolved(0x9547, "U+93AE", table))
        assertEquals(listOf("진"), GenerateHanjaTable.fromResolved(0x9547, "U+9547 U+93AE<kMatthews", table))
        assertEquals(emptyList<String>(), GenerateHanjaTable.fromResolved(0x9547, "U+9547", table))
        assertEquals(emptyList<String>(), GenerateHanjaTable.fromResolved(0x9547, null, table))
    }

    @Test fun convertsYaleRomanization() {
        assertEquals("관", GenerateHanjaTable.yaleToHangul("KWAN"))
        assertEquals("역", GenerateHanjaTable.yaleToHangul("YEK"))
        assertEquals("택", GenerateHanjaTable.yaleToHangul("THAYK"))
        assertEquals("룡", GenerateHanjaTable.yaleToHangul("LYONG"))
        assertEquals("례", GenerateHanjaTable.yaleToHangul("LYEY"))
        assertEquals("쇠", GenerateHanjaTable.yaleToHangul("SOY"))
        assertEquals("흑", GenerateHanjaTable.yaleToHangul("HUK"))
        assertEquals("우", GenerateHanjaTable.yaleToHangul("WU"))
        assertNull(GenerateHanjaTable.yaleToHangul("XQ"))
    }
}
