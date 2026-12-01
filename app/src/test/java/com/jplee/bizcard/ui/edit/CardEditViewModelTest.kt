package com.jplee.bizcard.ui.edit

import com.jplee.bizcard.domain.CompanyPeers
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ReviewField.COMPANY
import com.jplee.bizcard.domain.model.ReviewField.NAME
import com.jplee.bizcard.ui.testing.FakeCardRepository
import com.jplee.bizcard.ui.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 편집 화면의 이름·회사 바꾸기, 확인 필요, 후보. 가상 데이터만 써요. */
@OptIn(ExperimentalCoroutinesApi::class)
class CardEditViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val card = BusinessCard(
        id = 1, name = "김가상", company = "가상누라", email = "kim@nuri.example.com", memo = "메모", createdAt = 1, updatedAt = 1,
        review = CardReview(setOf(COMPANY), companyCandidates = listOf("가상누리", "BEST")),
    )

    private fun peer(id: Long, company: String) =
        BusinessCard(id = id, company = company, email = "user$id@nuri.example.com", createdAt = 1, updatedAt = 1)

    private fun TestScope.viewModel(repository: FakeCardRepository): CardEditViewModel =
        CardEditViewModel(1, repository).also { runCurrent() }

    @Test
    fun `이름과 회사를 바꿔도 저장하기 전에는 명함이 그대로예요`() = runTest(main.dispatcher) {
        val repository = FakeCardRepository(listOf(card))
        val vm = viewModel(repository)
        assertFalse(vm.isDirty)

        vm.swapNameAndCompany()
        assertEquals("가상누라" to "김가상", vm.form.name to vm.form.company)
        assertTrue(vm.isDirty)
        assertTrue(repository.updateCalls.isEmpty())

        vm.swapNameAndCompany()
        assertFalse("다시 누르면 원래대로예요", vm.isDirty)
    }

    @Test
    fun `확인이 필요한 칸은 고치기 전까지만 표시하고 저장하면 표시를 지워요`() = runTest(main.dispatcher) {
        val repository = FakeCardRepository(listOf(card))
        val vm = viewModel(repository)
        assertTrue(vm.isFlagged(COMPANY))
        assertFalse(vm.isFlagged(NAME))
        assertEquals(listOf("가상누리", "BEST"), vm.candidates(COMPANY))
        assertEquals(emptyList<String>(), vm.candidates(NAME))

        vm.choose(COMPANY, "가상누리")
        assertEquals("가상누리", vm.form.company)
        assertFalse(vm.isFlagged(COMPANY))
        assertEquals("원래 값으로도 되돌릴 수 있어요", listOf("BEST", "가상누라"), vm.candidates(COMPANY))

        vm.save()
        runCurrent()
        val saved = repository.updateCalls.single()
        assertEquals("가상누리", saved.company)
        assertEquals(CardReview.NONE, saved.review)
        assertEquals("메모", saved.memo)
    }

    @Test
    fun `같은 회사 명함들이 쓰는 이름을 알려 줘요`() = runTest(main.dispatcher) {
        val repository = FakeCardRepository(listOf(card, peer(2, "가상누리"), peer(3, "가상누리"), peer(4, "가상누리")))
        val vm = viewModel(repository)
        assertEquals(CompanyPeers.PeerName("가상누리", 3), vm.peerName)
        vm.choose(COMPANY, "가상누리")
        assertNull("같은 이름이 되면 알릴 것이 없어요", vm.peerName)
    }

    @Test
    fun `영문 이름도 편집하고 저장해요`() = runTest(main.dispatcher) {
        val repository = FakeCardRepository(listOf(card.copy(nameEn = "Kim Gasang")))
        val vm = viewModel(repository)
        assertEquals("Kim Gasang", vm.form.nameEn)
        vm.update(vm.form.copy(nameEn = " Gasang Kim "))
        vm.save()
        runCurrent()
        assertEquals("Gasang Kim", repository.updateCalls.single().nameEn)
    }

    @Test
    fun `없는 명함이면 편집하지 않아요`() = runTest(main.dispatcher) {
        val vm = viewModel(FakeCardRepository())
        assertEquals(EditLoad.MISSING, vm.load)
        assertNull(vm.peerName)
        assertFalse(vm.isFlagged(NAME))
        vm.save()
        assertFalse(vm.saving)
    }
}
