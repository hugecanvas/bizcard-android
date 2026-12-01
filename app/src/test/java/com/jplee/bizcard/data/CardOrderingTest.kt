package com.jplee.bizcard.data

import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class CardOrderingTest {

    private fun card(
        id: Long,
        name: String = "",
        company: String = "",
        favorite: Boolean = false,
        createdAt: Long = 1_000L,
    ) = BusinessCard(id = id, name = name, company = company, favorite = favorite, createdAt = createdAt)

    @Test
    fun name_sortsKoreanAlphabetically() {
        val cards = listOf(
            card(1, name = "홍예시"),
            card(2, name = "김가상"),
            card(3, name = "이샘플"),
            card(4, name = "박테스트"),
            card(5, name = "강가상"),
        )
        val sorted = CardOrdering.sort(cards, SortOrder.NAME).map { it.name }
        assertEquals(listOf("강가상", "김가상", "박테스트", "이샘플", "홍예시"), sorted)
    }

    @Test
    fun name_usesCompanyWhenNameBlank() {
        val cards = listOf(
            card(1, name = "나예시"),
            card(2, name = "", company = "가나상사"),
            card(3, name = "  ", company = "다라테크"),
        )
        val sorted = CardOrdering.sort(cards, SortOrder.NAME).map { it.id }
        assertEquals(listOf(2L, 1L, 3L), sorted)
    }

    @Test
    fun name_cardsWithoutNameAndCompanyGoLast() {
        val cards = listOf(
            card(1),
            card(2, name = "하예시"),
            card(3, company = "가상회사"),
        )
        val sorted = CardOrdering.sort(cards, SortOrder.NAME).map { it.id }
        assertEquals(listOf(3L, 2L, 1L), sorted)
    }

    @Test
    fun name_favoritesFirst() {
        val cards = listOf(
            card(1, name = "가나다"),
            card(2, name = "하하하", favorite = true),
            card(3, name = "나나나"),
            card(4, name = "다다다", favorite = true),
        )
        val sorted = CardOrdering.sort(cards, SortOrder.NAME).map { it.id }
        assertEquals(listOf(4L, 2L, 1L, 3L), sorted)
    }

    @Test
    fun favoritesCanBeMixedWithOthers() {
        val cards = listOf(
            card(id = 1, name = "나가상", favorite = true, createdAt = 1),
            card(id = 2, name = "가가상", createdAt = 2),
            card(id = 3, name = "다가상", createdAt = 3),
        )
        assertEquals(listOf(2L, 1L, 3L), CardOrdering.sort(cards, SortOrder.NAME, favoritesFirst = false).map { it.id })
        assertEquals(listOf(3L, 2L, 1L), CardOrdering.sort(cards, SortOrder.RECENT, favoritesFirst = false).map { it.id })
        assertEquals(listOf(1L, 2L, 3L), CardOrdering.sort(cards, SortOrder.NAME).map { it.id })
    }

    @Test
    fun name_sameNameTieBreaksByNewestThenId() {
        val cards = listOf(
            card(1, name = "김가상", createdAt = 100),
            card(2, name = "김가상", createdAt = 300),
            card(3, name = "김가상", createdAt = 300),
        )
        val sorted = CardOrdering.sort(cards, SortOrder.NAME).map { it.id }
        assertEquals(listOf(2L, 3L, 1L), sorted)
    }

    @Test
    fun recent_sortsByCreatedAtDescending() {
        val cards = listOf(
            card(1, name = "가", createdAt = 100),
            card(2, name = "나", createdAt = 300),
            card(3, name = "다", createdAt = 200),
        )
        val sorted = CardOrdering.sort(cards, SortOrder.RECENT).map { it.id }
        assertEquals(listOf(2L, 3L, 1L), sorted)
    }

    @Test
    fun recent_favoritesFirst() {
        val cards = listOf(
            card(1, createdAt = 500),
            card(2, createdAt = 100, favorite = true),
            card(3, createdAt = 400),
            card(4, createdAt = 200, favorite = true),
        )
        val sorted = CardOrdering.sort(cards, SortOrder.RECENT).map { it.id }
        assertEquals(listOf(4L, 2L, 1L, 3L), sorted)
    }

    @Test
    fun recent_sameTimeTieBreaksByIdDescending() {
        val cards = listOf(card(1, createdAt = 100), card(3, createdAt = 100), card(2, createdAt = 100))
        val sorted = CardOrdering.sort(cards, SortOrder.RECENT).map { it.id }
        assertEquals(listOf(3L, 2L, 1L), sorted)
    }

    @Test
    fun nameKey_trimsAndFallsBackToCompany() {
        assertEquals("김가상", CardOrdering.nameKey(card(1, name = " 김가상 ", company = "샘플")))
        assertEquals("샘플테크", CardOrdering.nameKey(card(1, name = " ", company = " 샘플테크")))
        assertEquals("", CardOrdering.nameKey(card(1)))
    }
}
