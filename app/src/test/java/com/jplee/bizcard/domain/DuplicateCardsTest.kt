package com.jplee.bizcard.domain

import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ReviewField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateCardsTest {
    private val first = BusinessCard(
        id = 1, name = "이 가 상", company = "(주)예시산업", mobile = "010-0000-1537",
        email = "TEST@example.org", phone = "02-0000-1155", jobTitle = "부장",
        memo = "첫 메모", imagePath = "first.jpg", rawText = "원문 1", sourceUri = "first",
        review = CardReview(setOf(ReviewField.NAME)), createdAt = 15, updatedAt = 20,
    )
    private val second = BusinessCard(
        id = 2, name = "이가상", company = "예시산업 주식회사", phone = "+82 (0)10 0000 1537",
        email = " test@Example.org ", department = "개발팀", jobTitle = "이사",
        memo = "둘째 메모", favorite = true, imagePath = "second.jpg", rawText = "원문 2",
        sourceUri = "second", createdAt = 10, updatedAt = 22,
    )
    private fun find(a: BusinessCard, b: BusinessCard) = DuplicateCards.find(listOf(a, b))

    @Test fun multipleReasonsMakeOnePairAndRecentIsOfferedFirst() {
        val pair = find(first, second).single()
        assertEquals(setOf(MatchReason.EMAIL, MatchReason.NAME_COMPANY, MatchReason.MOBILE), pair.reasons)
        assertEquals(second, pair.first)
        assertEquals(1L to 2L, pair.key)
    }

    @Test fun phoneWorksAfterJobChangeAndWithCountryPrefix() {
        val new = BusinessCard(id = 3, mobile = "+82 10-0000-1537", name = "이예시", company = "새회사")
        assertEquals(setOf(MatchReason.MOBILE), find(first, new).single().reasons)
    }

    @Test fun emailAloneIgnoresWhitespaceAndCase() {
        assertEquals(setOf(MatchReason.EMAIL),
            find(first, BusinessCard(id = 3, email = "test@EXAMPLE.org  ")).single().reasons)
    }

    @Test fun nameAndCompanyMatchWithDifferentFormatting() {
        val other = second.copy(phone = "", email = "")
        assertEquals(setOf(MatchReason.NAME_COMPANY), find(first, other).single().reasons)
    }

    @Test fun sharedOfficeAndRoleMailboxDoNotLinkDifferentPeople() {
        val card = first.copy(mobile = "", email = "info@example.org")
        assertTrue(find(card, card.copy(id = 4, name = "김예시")).isEmpty())
        assertTrue(find(card, card.copy(id = 4, name = "")).isEmpty())
    }

    @Test fun justANameOrBadValuesCannotTriggerAMatch() {
        val empty = BusinessCard(id = 1, mobile = "123", email = "@", company = "(주)", name = "이예시")
        assertTrue(find(empty, empty.copy(id = 2)).isEmpty())
        assertTrue(find(first, first).isEmpty())
    }

    @Test fun matchingOfficeLineRequiresSameName() {
        val phone = BusinessCard(id = 2, name = "이가상", phone = "+82 2 0000 1155")
        assertEquals(setOf(MatchReason.NAME_PHONE), find(first, phone).single().reasons)
    }

    @Test fun threeCardsAreComparedDirectlyAndSkippingIsOrderIndependent() {
        val third = first.copy(id = 3)
        val cards = listOf(second, first, third)
        assertEquals(3, DuplicateCards.find(cards).size)
        val visible = DuplicateCards.find(cards, skipped = setOf(1L to 2L))
        assertEquals(setOf(1L to 3L, 2L to 3L), visible.map { it.key }.toSet())
        assertEquals(1, DuplicateCards.find(cards, limit = 1).size)
    }

    @Test fun doesNotLinkTwoPeopleThroughAnIntermediateMatch() {
        val a = BusinessCard(id = 1, mobile = "010-0000-1111")
        val b = a.copy(id = 2, email = "person@example.com")
        val c = BusinessCard(id = 3, email = "person@example.com")
        assertEquals(setOf(1L to 2L, 2L to 3L), DuplicateCards.find(listOf(a, b, c)).map { it.key }.toSet())
    }

    @Test fun mergeUsesSelectionFillsBlanksAndRetainsOriginalPhoto() {
        val merged = DuplicateCards.merged(first, second, setOf(MergeField.TITLE), 40)
        assertEquals(first.id, merged.id)
        assertEquals("이사", merged.jobTitle)
        assertEquals("개발팀", merged.department)
        assertEquals(first.mobile, merged.mobile)
        assertEquals(first.company, merged.company)
        assertEquals(first.rawText, merged.rawText)
        assertEquals(first.imagePath, merged.imagePath)
        assertEquals(first.sourceUri, merged.sourceUri)
        assertEquals(first.createdAt, merged.createdAt)
        assertEquals(40L, merged.updatedAt)
        assertTrue(merged.favorite)
        assertTrue(merged.memo.contains(first.memo) && merged.memo.contains(second.memo) && merged.memo.contains("부장"))
        assertFalse(merged.review.isNeeded)
        assertEquals("부장", first.jobTitle)
    }

    @Test fun blankSelectionCannotEraseAValueAndEqualMemosAreKeptOnce() {
        val other = second.copy(memo = first.memo, jobTitle = "")
        val merged = DuplicateCards.merged(first, other, setOf(MergeField.TITLE), 20)
        assertEquals(first.memo, merged.memo)
        assertEquals("부장", merged.jobTitle)
        assertTrue(merged.updatedAt > first.updatedAt)
    }
}
