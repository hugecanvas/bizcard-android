package com.jplee.bizcard.ui.actions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactUrisTest {

    @Test
    fun `웹 주소에 스킴이 없으면 https를 붙인다`() {
        assertEquals("https://www.example.com", ContactUris.web("www.example.com"))
        assertEquals("https://example.com/path?a=1", ContactUris.web("example.com/path?a=1"))
    }

    @Test
    fun `웹 주소의 기존 스킴은 유지하고 소문자로 바꾼다`() {
        assertEquals("http://example.com", ContactUris.web("http://example.com"))
        assertEquals("https://Example.com", ContactUris.web("HTTPS://Example.com"))
    }

    @Test
    fun `웹 주소의 공백을 제거한다`() {
        assertEquals("https://www.example.com", ContactUris.web("  www. example .com "))
    }

    @Test
    fun `빈 웹 주소는 null`() {
        assertNull(ContactUris.web(""))
        assertNull(ContactUris.web("   "))
        assertNull(ContactUris.web("https://"))
        assertNull(ContactUris.web("//"))
    }

    @Test
    fun `전화와 문자 URI는 숫자와 플러스만 남긴다`() {
        assertEquals("tel:01012345678", ContactUris.tel("010-1234-5678"))
        assertEquals("tel:+821012345678", ContactUris.tel("+82 10-1234-5678"))
        assertEquals("smsto:0212345678", ContactUris.sms("02) 1234-5678"))
        assertNull(ContactUris.tel("없음"))
        assertNull(ContactUris.sms(""))
    }

    @Test
    fun `내선 번호는 쉼표 대기 문자 뒤에 붙인다`() {
        assertEquals("tel:0200001234,123", ContactUris.tel("02-0000-1234 내선 123"))
        assertEquals("tel:0200001234,123", ContactUris.tel("02-0000-1234 (내선123)"))
        assertEquals("tel:0200001234,45", ContactUris.tel("02-0000-1234 ext. 45"))
        assertEquals("tel:0200001234,45", ContactUris.tel("02-0000-1234 EXT:45"))
        assertEquals("tel:0200001234,7", ContactUris.tel("02-0000-1234 x7"))
        assertEquals("tel:0200001234,890", ContactUris.tel("02-0000-1234#890"))
        // 문자는 내선 없이 대표 번호로
        assertEquals("smsto:01000001234", ContactUris.sms("010-0000-1234 내선 5"))
        // 내선 표기만 있고 숫자가 없으면 그대로
        assertEquals("tel:0200001234", ContactUris.tel("02-0000-1234 내선"))
    }

    @Test
    fun `대표 번호 뒤의 다른 번호 표기는 떼어 낸다`() {
        assertEquals("tel:0200001234", ContactUris.tel("02-0000-1234~5"))
        assertEquals("tel:01000001234", ContactUris.tel("010-0000-1234 / 010-0000-5678"))
        // 앞부분이 번호로 짧으면 떼지 않아요.
        assertEquals("tel:0200001234", ContactUris.tel("02/0000-1234"))
    }

    @Test
    fun `휴대폰 번호만 문자 대상이다`() {
        assertEquals(true, ContactUris.isMobile("010-0000-1234"))
        assertEquals(true, ContactUris.isMobile("011-000-1234"))
        assertEquals(true, ContactUris.isMobile("+82 10-0000-1234"))
        assertEquals(false, ContactUris.isMobile("02-0000-1234"))
        assertEquals(false, ContactUris.isMobile("031-000-1234"))
        assertEquals(false, ContactUris.isMobile("070-0000-1234"))
        assertEquals(false, ContactUris.isMobile("1588-0000"))
        assertEquals(false, ContactUris.isMobile(""))
    }

    @Test
    fun `지도 앱이 없을 때 쓰는 웹 지도 검색 주소`() {
        assertEquals(
            "https://map.naver.com/p/search/%EC%84%9C%EC%9A%B8%20%EC%A4%91%EA%B5%AC%20%EC%98%88%EC%8B%9C%EB%A1%9C%201",
            ContactUris.webMap(" 서울 중구   예시로 1 "),
        )
        assertNull(ContactUris.webMap(""))
    }

    @Test
    fun `메일 URI`() {
        assertEquals("mailto:sample@example.com", ContactUris.mailto(" sample@example.com "))
        assertEquals("mailto:sample@example.com", ContactUris.mailto("mailto:sample@example.com"))
        assertNull(ContactUris.mailto(" "))
    }

    @Test
    fun `지도 URI는 주소를 퍼센트 인코딩한다`() {
        assertEquals(
            "geo:0,0?q=%EC%84%9C%EC%9A%B8%20%EC%A4%91%EA%B5%AC%20%EC%98%88%EC%8B%9C%EB%A1%9C%201",
            ContactUris.geo("서울 중구  예시로 1"),
        )
        assertEquals("geo:0,0?q=1%2B1%20%26%20A", ContactUris.geo("1+1 & A"))
        assertNull(ContactUris.geo("  "))
    }
}
