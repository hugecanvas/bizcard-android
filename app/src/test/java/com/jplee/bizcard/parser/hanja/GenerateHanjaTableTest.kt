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
