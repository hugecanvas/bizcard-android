package com.jplee.bizcard.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 로마자로 적은 한국 주소. 실제 지명과 도로 이름을 쓰지만 번지와 건물은 가상이에요. */
class EnglishAddressTest {

    @Test
    fun `한국 주소를 알아봐요`() {
        val addresses = listOf(
            "12, Teheran-ro 5-gil, Gangnam-gu, Seoul",
            "123 Sejong-daero, Jung-gu, Seoul, Republic of Korea",
            "45, Example-ro, Namdong-gu, Incheon, Korea",
            "1-2, Sample-dong, Suwon-si, Gyeonggi-do",
            "77 Gasang-ro, Changwon - si, Kyungnam, KOREA",
            "Busan, Korea",
        )
        for (address in addresses) assertTrue(address, EnglishAddress.isKorean(address))
    }

    @Test
    fun `외국 주소와 주소가 아닌 글은 한국 주소로 보지 않아요`() {
        val others = listOf(
            "12 Sample Street, Example City, USA",
            "1-2-3 Example-cho, Tokyo, Japan",
            "Korea", "SALES Korea Office", "Hong Gil-dong", "Kim Ga-ram", "Gasang Electric Co., Ltd.",
            "서울특별시 중구 세종대로 110", "www.example.co.kr", "Example Seoul Branch",
            "12 Example-ro, Seoul, Korea / 34 Sample Street, USA",
        )
        for (text in others) assertFalse(text, EnglishAddress.isKorean(text))
    }

    @Test
    fun `여러 줄로 나뉜 주소를 합쳐요`() {
        val lines = listOf(
            "Gasang Electric", "Hong, Gil-Dong", "Office : 501-ho, Gasang Bldg.,", "12, Teheran-ro, Gangnam-gu,", "Seoul, Korea", "Manager",
        )
        assertEquals("501-ho, Gasang Bldg., 12, Teheran-ro, Gangnam-gu, Seoul, Korea" to 2..4, EnglishAddress.find(lines))
    }

    @Test
    fun `주소 다음의 다른 줄은 합치지 않아요`() {
        val lines = listOf("12, Teheran-ro, Gangnam-gu, Seoul", "Manager", "Hong Gil-dong")
        assertEquals("12, Teheran-ro, Gangnam-gu, Seoul" to 0..0, EnglishAddress.find(lines))
        assertNull(EnglishAddress.find(listOf("Gasang Electric", "Hong Gil-dong")))
    }
}
