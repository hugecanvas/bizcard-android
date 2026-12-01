package com.jplee.bizcard.parser

import com.jplee.bizcard.parser.RomanNames.Match
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 로마자 이름 → 한글. 이름은 모두 가상이에요. */
class RomanNamesTest {

    private fun first(text: String): String? = RomanNames.toHangul(text).firstOrNull()?.hangul

    @Test
    fun `로마자 표기법으로 적은 이름을 한글로 바꿔요`() {
        val written = mapOf(
            "홍길동" to "Hong Gildong", "김가람" to "Gim Garam", "박서연" to "Bak Seoyeon", "이도윤" to "I Doyun",
            "최하늘" to "Choe Haneul", "정나리" to "Jeong Nari", "강예린" to "Gang Yerin", "한도현" to "Han Dohyeon",
            "송다온" to "Song Daon", "남궁가온" to "Namgung Gaon",
        )
        val wrong = written.filter { (name, text) -> first(text) != name }.map { "${it.key} ← ${it.value}: ${first(it.value)}" }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `흔한 관용 표기도 읽어요`() {
        assertEquals("이도윤", first("Lee Do-yoon"))
        assertEquals("박도현", first("Do Hyun Park"))
        assertEquals("김나정", first("Kim Na Jung"))
        assertEquals("신다온", first("Shin Daon"))
    }

    @Test
    fun `성과 이름의 순서와 쉼표, 대소문자, 붙임표를 구별하지 않아요`() {
        for (text in listOf("Hong, Gil-Dong", "Gil-dong Hong", "HONG GIL DONG", "Hong GilDong", "Gil Dong, Hong", "hong gil-dong")) {
            assertEquals(text, "홍길동", first(text))
        }
    }

    @Test
    fun `한국 이름으로 읽을 수 없으면 후보가 없어요`() {
        for (text in listOf("John Smith", "Maria Garcia", "Taro Yamada", "Smith", "", "G. D. Hong", "Hong", "A B C D E")) {
            assertEquals(text, emptyList<String>(), RomanNames.toHangul(text).map { it.hangul })
        }
    }

    @Test
    fun `1순위가 2순위보다 3배 이상 유력할 때만 분명하다고 봐요`() {
        assertTrue(RomanNames.isClear(RomanNames.toHangul("Hong Gildong")))
        // "Jeon"은 전과 정을 가리지 않지만, 이름 "Jun"은 준과 전으로 모두 읽혀요.
        assertFalse(RomanNames.isClear(emptyList()))
        val close = listOf(RomanNames.Candidate("가", -1.0), RomanNames.Candidate("나", -2.0))
        val far = listOf(RomanNames.Candidate("가", -1.0), RomanNames.Candidate("나", -2.2))
        assertFalse(RomanNames.isClear(close))
        assertTrue(RomanNames.isClear(far))
        assertTrue(RomanNames.isClear(close.take(1)))
    }

    @Test
    fun `영문 이름이 한글 이름과 같은 사람인지 봐요`() {
        assertEquals(Match.FULL, RomanNames.match("Kim Ga-ram", "김가람"))
        assertEquals(Match.FULL, RomanNames.match("GARAM KIM", "김가람"))
        assertEquals(Match.FULL, RomanNames.match("Namgung, Sol", "남궁솔"))
        assertEquals(Match.INITIALS, RomanNames.match("G. R. Kim", "김가람"))
        assertEquals(Match.INITIALS, RomanNames.match("K.R. Kim", "김가람"))
        assertEquals(Match.SURNAME, RomanNames.match("Haneul Choi", "최하들"))
        assertEquals(Match.NONE, RomanNames.match("Doyun Lee", "김가람"))
        assertEquals(Match.NONE, RomanNames.match("John Smith", "김가람"))
    }

    @Test
    fun `글자마다 비율의 합은 1이고 표기법 표기가 가장 높아요`() {
        for ((syllable, standard) in mapOf('길' to "gil", '동' to "dong", '람' to "ram", '연' to "yeon", '식' to "sik", '겁' to "geop")) {
            val variants = RomanNames.variants(syllable)
            assertEquals(1.0, variants.values.sum(), 1e-9)
            assertEquals("$syllable", standard, variants.maxBy { it.value }.key)
        }
        assertEquals(emptyMap<String, Double>(), RomanNames.variants('A'))
    }

    @Test
    fun `도메인에 이름의 로마자 표기가 있는지 봐요`() {
        assertTrue(RomanNames.containsRomanOf("hanbittech", "한빛"))
        assertTrue(RomanNames.containsRomanOf("gasangelectric", "가상"))
        assertFalse(RomanNames.containsRomanOf("example", "가상"))
        assertFalse("짧은 표기는 우연히 겹치기 쉬워요", RomanNames.containsRomanOf("doi", "도이"))
    }

    @Test
    fun `성씨를 찾아요`() {
        assertEquals("홍", RomanNames.surnameOf("홍길동"))
        assertEquals("남궁", RomanNames.surnameOf("남궁솔"))
        assertEquals("", RomanNames.surnameOf("뷁길동"))
        assertTrue(RomanNames.surnameWeight("김") > RomanNames.surnameWeight("홍"))
        assertEquals(0, RomanNames.surnameWeight("뷁"))
    }
}
