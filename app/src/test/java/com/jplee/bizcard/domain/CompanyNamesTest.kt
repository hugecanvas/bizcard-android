package com.jplee.bizcard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 회사 이름 비교. 회사 이름은 모두 가상이에요. */
class CompanyNamesTest {

    @Test
    fun `법인 표시와 띄어쓰기, 기호가 달라도 같은 이름이에요`() {
        val same = listOf("(주)가상전기", "주식회사 가상전기", "가상 전기(주)", "㈜가상전기", "가상전기 Co., Ltd.", "（주）가상·전기")
        for (name in same) assertEquals(name, "가상전기", CompanyNames.key(name))
        assertTrue(CompanyNames.isSame("Gasang Inc.", "GASANG"))
        assertFalse(CompanyNames.isSame("(주)", "주식회사"))
        assertFalse(CompanyNames.isSame("가상전기", "가상전자"))
        assertEquals("회사 이름에 든 '주'는 남겨요", "주가상", CompanyNames.key("주가상"))
    }

    @Test
    fun `몇 획만 다르게 읽은 이름은 비슷한 이름이에요`() {
        assertTrue(CompanyNames.isSimilar("(주)가상전기", "가상전거"))
        assertTrue(CompanyNames.isSimilar("가상에너지", "가상애너지"))
        assertFalse("같은 이름은 비슷한 이름이 아니에요", CompanyNames.isSimilar("(주)가상전기", "가상전기"))
        assertFalse(CompanyNames.isSimilar("가상전기", "누리설비"))
        assertFalse("글자 수가 두 글자 이상 다르면 다른 이름이에요", CompanyNames.isSimilar("가상전기", "가상전기산업"))
        assertFalse(CompanyNames.isSimilar("가", "나"))
        assertFalse(CompanyNames.isSimilar("", "가상전기"))
    }

    @Test
    fun `자모로 풀어 잰 거리예요`() {
        assertEquals(0, CompanyNames.jamoDistance("가상", "가상"))
        assertEquals(1, CompanyNames.jamoDistance("가상", "가산"))
        assertEquals(1, CompanyNames.jamoDistance("가상", "가사"))
        assertEquals(2, CompanyNames.jamoDistance("가", ""))
        assertEquals(1, CompanyNames.jamoDistance("ab", "ac"))
    }

    @Test
    fun `무료 메일과 블로그 주소를 알아봐요`() {
        for (host in listOf("naver.com", "gmail.com", "BLOG.naver.com", "hanmail.net")) assertTrue(host, CompanyNames.isFreeMailHost(host))
        for (host in listOf("example.com", "gasang.co.kr", "navertech.example.com")) assertFalse(host, CompanyNames.isFreeMailHost(host))
    }
}
