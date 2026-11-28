package com.jplee.bizcard.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Normalizer

class SearchTextTest {

    // ---- 초성 추출 ----

    @Test
    fun initials_basicName() {
        assertEquals("ㄱㄱㅅ", SearchText.initials("김가상"))
        assertEquals("ㅇㅇㅅ", SearchText.initials("이예시"))
    }

    @Test
    fun initials_firstAndLastSyllable() {
        assertEquals("ㄱ", SearchText.initials("가"))
        assertEquals("ㅎ", SearchText.initials("힣"))
    }

    @Test
    fun initials_doubleConsonants() {
        assertEquals("ㄲㅊ", SearchText.initials("까치"))
        assertEquals("ㅃㄸㅆㅉ", SearchText.initials("빠따싸짜"))
    }

    @Test
    fun initials_dropsNonHangul() {
        assertEquals("ㅈㅅㅍㅌㅋ", SearchText.initials("(주)샘플 테크"))
        assertEquals("ㄱㅅ", SearchText.initials("Kim 가상 123"))
        assertEquals("", SearchText.initials("Sample Inc."))
        assertEquals("", SearchText.initials(""))
    }

    @Test
    fun initials_keepsStandaloneConsonantsAndDropsVowels() {
        assertEquals("ㄱㄴ", SearchText.initials("ㄱㅏㄴ"))
    }

    @Test
    fun initials_handlesDecomposedHangul() {
        val nfd = Normalizer.normalize("김가상", Normalizer.Form.NFD)
        assertEquals("ㄱㄱㅅ", SearchText.initials(nfd))
    }

    @Test
    fun searchInitials_joinsNameAndCompanyWithSpace() {
        assertEquals("ㄱㄱㅅ ㅈㅅㅍㅌㅋ", SearchText.searchInitials("김가상", "(주)샘플테크"))
        assertEquals("ㅇㅅㅅㅅ", SearchText.searchInitials("", "예시상사"))
        assertEquals("ㄱㄱㅅ", SearchText.searchInitials("김가상", "Example Co."))
        assertEquals("", SearchText.searchInitials("", ""))
    }

    // ---- 숫자 추출 ----

    @Test
    fun searchDigits_joinsDigitsOfEachPhone() {
        assertEquals(
            "01012345678 021234567 021234568",
            SearchText.searchDigits("010-1234-5678", "02-123-4567", "02-123-4568"),
        )
    }

    @Test
    fun searchDigits_skipsEmptyFields() {
        assertEquals("01098765432", SearchText.searchDigits("010-9876-5432", "", ""))
        assertEquals("0311234567", SearchText.searchDigits("", "(031) 123-4567", "팩스 없음"))
        assertEquals("", SearchText.searchDigits("", "", ""))
    }

    // ---- LIKE 이스케이프 ----

    @Test
    fun escapeLike_escapesWildcardsAndEscapeChar() {
        assertEquals("100\\%", SearchText.escapeLike("100%"))
        assertEquals("a\\_b", SearchText.escapeLike("a_b"))
        assertEquals("c:\\\\dir", SearchText.escapeLike("c:\\dir"))
        assertEquals("\\%\\_\\\\", SearchText.escapeLike("%_\\"))
    }

    @Test
    fun escapeLike_leavesOrdinaryTextAlone() {
        assertEquals("김가상 sample@example.com", SearchText.escapeLike("김가상 sample@example.com"))
        assertEquals("", SearchText.escapeLike(""))
    }

    @Test
    fun containsPattern_wrapsEscapedText() {
        assertEquals("%50\\%\\_off%", SearchText.containsPattern("50%_off"))
        assertEquals("%예시%", SearchText.containsPattern("예시"))
    }

    // ---- 쿼리 분류 ----

    @Test
    fun classify_blankIsNull() {
        assertNull(SearchText.classify(""))
        assertNull(SearchText.classify("   "))
        assertNull(SearchText.classify("\t\n"))
    }

    @Test
    fun classify_plainText() {
        val q = assertNotNullQuery("  김가상 ")
        assertEquals("김가상", q.text)
        assertNull(q.digits)
        assertNull(q.initials)
        assertFalse(q.isDigitSearch)
        assertFalse(q.isInitialSearch)
        assertEquals("%김가상%", q.textPattern)
        assertNull(q.digitsPattern)
        assertNull(q.initialsPattern)
    }

    @Test
    fun classify_phoneDigits() {
        val q = assertNotNullQuery("010-1234")
        assertEquals("010-1234", q.text)
        assertEquals("0101234", q.digits)
        assertTrue(q.isDigitSearch)
        assertNull(q.initials)
        assertEquals("%0101234%", q.digitsPattern)
    }

    @Test
    fun classify_singleDigitIsTextOnly() {
        val q = assertNotNullQuery("7")
        assertNull(q.digits)
        val mixed = assertNotNullQuery("개발1팀")
        assertNull(mixed.digits)
    }

    @Test
    fun classify_twoDigitsAnywhereEnablesDigitSearch() {
        assertEquals("12", assertNotNullQuery("a1b2").digits)
        assertEquals("56", assertNotNullQuery("56").digits)
    }

    @Test
    fun classify_consonantsOnlyIsInitialSearch() {
        val q = assertNotNullQuery("ㄱㄱㅅ")
        assertEquals("ㄱㄱㅅ", q.initials)
        assertTrue(q.isInitialSearch)
        assertNull(q.digits)
        assertEquals("%ㄱㄱㅅ%", q.initialsPattern)
    }

    @Test
    fun classify_initialsIgnoreInnerSpaces() {
        assertEquals("ㄱㅅ", assertNotNullQuery(" ㄱ ㅅ ").initials)
    }

    @Test
    fun classify_mixedConsonantAndSyllableIsNotInitialSearch() {
        assertNull(assertNotNullQuery("ㄱ가").initials)
        assertNull(assertNotNullQuery("ㄱa").initials)
        assertNull(assertNotNullQuery("ㅏ").initials)
    }

    @Test
    fun classify_conjoiningChoseongMappedToCompatibility() {
        // 조합형 초성 U+1100(ᄀ), U+1109(ᄉ)
        assertEquals("ㄱㅅ", assertNotNullQuery("\u1100\u1109").initials)
    }

    @Test
    fun classify_wildcardTextIsEscapedInPattern() {
        val q = assertNotNullQuery("100%")
        assertEquals("%100\\%%", q.textPattern)
        assertEquals("100", q.digits)
    }

    @Test
    fun isHangulConsonant_range() {
        assertTrue(SearchText.isHangulConsonant('ㄱ'))
        assertTrue(SearchText.isHangulConsonant('ㅎ'))
        assertTrue(SearchText.isHangulConsonant('ㄲ'))
        assertFalse(SearchText.isHangulConsonant('ㅏ'))
        assertFalse(SearchText.isHangulConsonant('가'))
        assertFalse(SearchText.isHangulConsonant('k'))
    }

    private fun assertNotNullQuery(query: String): SearchQuery {
        val q = SearchText.classify(query)
        assertNotNull("'$query' 는 분류되어야 해요", q)
        return q!!
    }
}
