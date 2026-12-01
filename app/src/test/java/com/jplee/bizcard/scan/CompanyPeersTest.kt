package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CompanyPeers
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ReviewField
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 같은 회사 명함 비교. 회사와 주소는 모두 가상이에요. */
class CompanyPeersTest {

    private fun card(
        id: Long,
        company: String,
        email: String = "user$id@gasang.example.com",
        phone: String = "",
        review: CardReview = CardReview.NONE,
        updatedAt: Long = 1,
    ) = BusinessCard(id = id, company = company, email = email, phone = phone, review = review, createdAt = 1, updatedAt = updatedAt)

    @Test
    fun `더 많은 명함에 있는 비슷한 이름을 권해요`() {
        val all = listOf(card(1, "가상전거"), card(2, "(주)가상전기"), card(3, "(주)가상전기"), card(4, "가상전기"))
        assertEquals(CompanyPeers.Suggestion("(주)가상전기", isStrong = true), CompanyPeers.suggestionFor(all[0], all))
        assertNull("많은 쪽은 바꾸지 않아요", CompanyPeers.suggestionFor(all[1], all))
    }

    @Test
    fun `장수가 같으면 어느 쪽이 맞는지 알 수 없어요`() {
        val all = listOf(card(1, "가상전거"), card(2, "가상전기"))
        assertEquals(CompanyPeers.Suggestion("가상전기", isStrong = false), CompanyPeers.suggestionFor(all[0], all))
        assertEquals(CompanyPeers.Suggestion("가상전거", isStrong = false), CompanyPeers.suggestionFor(all[1], all))
    }

    @Test
    fun `다른 회사와 무료 메일 명함은 비교하지 않아요`() {
        val free = listOf(card(1, "가상전거", "a@naver.com"), card(2, "가상전기", "b@naver.com"), card(3, "가상전기", "c@naver.com"))
        assertNull(CompanyPeers.suggestionFor(free[0], free))
        val different = listOf(card(1, "가상전거", "a@one.example.com"), card(2, "가상전기", "b@two.example.com"))
        assertNull(CompanyPeers.suggestionFor(different[0], different))
        val names = listOf(card(1, "누리설비"), card(2, "가상전기"), card(3, "가상전기"))
        assertNull("비슷하지 않은 이름으로는 바꾸지 않아요", CompanyPeers.suggestionFor(names[0], names))
        assertEquals("후보로는 보여 줘요", "가상전기", CompanyPeers.agreedName(names[0], names))
        assertNull("한 장뿐이면 후보로도 보여 주지 않아요", CompanyPeers.agreedName(names[0], names.take(2)))
    }

    @Test
    fun `편집 화면에는 같은 회사 명함들이 쓰는 다른 이름과 장수를 알려 줘요`() {
        val all = listOf(card(1, "BEST PARTNER"), card(2, "가상전기"), card(3, "(주)가상전기"), card(4, "가상전거"))
        assertEquals(CompanyPeers.PeerName("(주)가상전기", 2), CompanyPeers.commonName(all[0], all))
        assertEquals(CompanyPeers.PeerName("(주)가상전기", 2), CompanyPeers.commonName(all[3], all))
        assertEquals("비어 있어도 알려 줘요", 2, CompanyPeers.commonName(card(5, ""), all)?.cards)
        assertNull("가장 흔한 이름이면 알릴 것이 없어요", CompanyPeers.commonName(all[1], all.filter { it.id != 4L }))
        assertNull("한 장뿐인 전혀 다른 이름", CompanyPeers.commonName(all[0], all.take(2)))
        assertEquals("한 장이라도 비슷한 이름", "가상전거", CompanyPeers.commonName(all[1], listOf(all[1], all[3]))?.company)
    }

    @Test
    fun `웹 주소와 대표번호로도 같은 회사를 찾아요`() {
        val a = BusinessCard(id = 1, website = "https://www.gasang.example.com/about", phone = "02-0000-5678", fax = "1234")
        assertEquals(setOf("gasang.example.com", "0200005678"), CompanyPeers.keysOf(a))
        assertEquals(emptySet<String>(), CompanyPeers.keysOf(BusinessCard(mobile = "010-0000-1234", website = "blog.naver.com/x", email = "x")))
    }

    private class Env(vararg cards: BusinessCard) {
        val repository = FakeCardRepository().apply { cards.forEach { this.cards[it.id] = it } }
        val logs = mutableListOf<String>()
        val checker = CompanyChecker(repository) { message, _ -> logs += message }
        fun company(id: Long) = repository.cards.getValue(id).company
        fun review(id: Long) = repository.cards.getValue(id).review
    }

    @Test
    fun `새로 등록한 명함을 더 많은 쪽으로 맞추고 원래 값은 후보로 남겨요`() = runTest {
        val env = Env(card(1, "가상전기"), card(2, "가상전기"), card(3, "가상전거", review = CardReview(setOf(ReviewField.COMPANY))))
        env.checker.onRegistered(3)
        assertEquals("가상전기", env.company(3))
        assertEquals(CardReview(companyCandidates = listOf("가상전거")), env.review(3))
        assertEquals("수정 시각은 그대로예요", 1L, env.repository.cards.getValue(3).updatedAt)
    }

    @Test
    fun `예전에 저장한 명함과 사용자가 고친 명함은 바꾸지 않아요`() = runTest {
        val old = Env(card(1, "가상전거"), card(2, "가상전기"), card(3, "가상전기"))
        old.checker.onRegistered(3)
        assertEquals("이번 스캔에서 등록하지 않은 명함", "가상전거", old.company(1))
        assertEquals(CardReview.NONE, old.review(1))

        val edited = Env(card(1, "가상전기"), card(2, "가상전기"), card(3, "가상전거", updatedAt = 9))
        edited.checker.onRegistered(3)
        assertEquals("사용자가 고친 명함", "가상전거", edited.company(3))
    }

    @Test
    fun `같은 스캔에서 먼저 등록한 명함도 새 명함이 들어오면 다시 비교해요`() = runTest {
        val env = Env(card(1, "가상전거"))
        env.checker.onRegistered(1)
        env.repository.cards[2] = card(2, "가상전기")
        env.checker.onRegistered(2)
        assertEquals("한 장씩이면 둘 다 확인을 부탁해요", setOf(ReviewField.COMPANY), env.review(1).fields)
        assertEquals(listOf("가상전거"), env.review(2).companyCandidates)

        env.repository.cards[3] = card(3, "가상전기")
        env.checker.onRegistered(3)
        assertEquals("가상전기", env.company(1))
        assertEquals(emptySet<ReviewField>(), env.review(1).fields)

        env.checker.reset()
        env.repository.cards[4] = card(4, "가상천기")
        env.checker.onRegistered(4)
        assertEquals("새 스캔에서는 앞 스캔의 명함을 바꾸지 않아요", "가상전기", env.company(3))
        assertEquals("가상전기", env.company(4))
    }

    @Test
    fun `확실하지 않은 회사는 같은 회사 명함의 이름을 첫 후보로 보여 줘요`() = runTest {
        val unsure = CardReview(setOf(ReviewField.COMPANY), companyCandidates = listOf("누리"))
        val env = Env(card(1, "가상전기"), card(2, "가상전기"), card(3, "BEST PARTNER", review = unsure), card(4, ""), card(5, "다온물산"))
        for (id in 3L..5L) env.checker.onRegistered(id)
        assertEquals("BEST PARTNER", env.company(3))
        assertEquals(listOf("가상전기", "누리"), env.review(3).companyCandidates)
        assertEquals("", env.company(4))
        assertEquals(CardReview(setOf(ReviewField.COMPANY), companyCandidates = listOf("가상전기")), env.review(4))
        assertEquals("확실한 회사는 그대로예요", CardReview.NONE, env.review(5))
    }

    @Test
    fun `비교가 실패해도 등록을 막지 않아요`() = runTest {
        val env = Env(card(1, "가상전기"), card(2, "가상전기"), card(3, "가상전거"))
        env.repository.failUpdateOcr = true
        env.checker.onRegistered(3)
        assertEquals("가상전거", env.company(3))
        assertEquals(1, env.logs.size)
    }
}
