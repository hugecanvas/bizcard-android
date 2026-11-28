package com.jplee.bizcard.ui.edit

import com.jplee.bizcard.domain.model.BusinessCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CardFormTest {

    private val card = BusinessCard(
        id = 7,
        name = "김가상",
        company = "(주)샘플테크",
        mobile = "010-0000-1234",
        imagePath = "/data/cards/a.jpg",
        sourceUri = "content://sample/1",
        rawText = "원문",
        favorite = true,
        createdAt = 100L,
        updatedAt = 100L,
    )

    @Test
    fun `from과 applyTo는 값을 왕복한다`() {
        val form = CardForm.from(card)
        val applied = form.applyTo(card, now = 100L)
        assertEquals(card, applied)
    }

    @Test
    fun `저장 시 전화번호를 형식에 맞추고 updatedAt을 바꾼다`() {
        val form = CardForm.from(card).copy(
            mobile = "01000005678",
            phone = "021234567",
            fax = " 0311234567 ",
        )
        val saved = form.applyTo(card, now = 999L)
        assertEquals("010-0000-5678", saved.mobile)
        assertEquals("02-123-4567", saved.phone)
        assertEquals("031-123-4567", saved.fax)
        assertEquals(999L, saved.updatedAt)
        assertEquals(100L, saved.createdAt)
    }

    @Test
    fun `저장 시 편집하지 않는 필드는 유지한다`() {
        val saved = CardForm.from(card).copy(name = "  이예시 ").applyTo(card, now = 5L)
        assertEquals("이예시", saved.name)
        assertEquals(7L, saved.id)
        assertEquals("/data/cards/a.jpg", saved.imagePath)
        assertEquals("content://sample/1", saved.sourceUri)
        assertEquals("원문", saved.rawText)
        assertEquals(true, saved.favorite)
    }

    @Test
    fun `빈 전화번호는 빈 값으로 저장한다`() {
        val saved = CardForm.from(card).copy(mobile = "   ").applyTo(card, now = 5L)
        assertEquals("", saved.mobile)
    }

    @Test
    fun `메모는 줄바꿈을 유지하고 끝 공백만 정리한다`() {
        val saved = CardForm.from(card).copy(memo = "첫 줄\n둘째 줄  \n").applyTo(card, now = 5L)
        assertEquals("첫 줄\n둘째 줄", saved.memo)
    }

    @Test
    fun `값이 바뀌면 폼이 달라진다`() {
        val original = CardForm.from(card)
        assertEquals(original, CardForm.from(card))
        assertNotEquals(original, original.copy(email = "sample@example.com"))
    }
}
