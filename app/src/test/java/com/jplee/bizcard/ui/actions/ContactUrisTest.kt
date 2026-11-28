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
