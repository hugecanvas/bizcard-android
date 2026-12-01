package com.jplee.bizcard.ui.detail

import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.ui.testing.FakeCardRepository
import com.jplee.bizcard.ui.testing.FakeCardScanner
import com.jplee.bizcard.ui.testing.MainDispatcherRule
import com.jplee.bizcard.ui.testing.sampleCard
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CardDetailViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val scanner = FakeCardScanner()

    private fun viewModel(
        repo: FakeCardRepository = FakeCardRepository(listOf(sampleCard(id = 1))),
        imageExists: (String) -> Boolean = { true },
    ) = CardDetailViewModel(
        cardId = 1,
        cardRepository = repo,
        cardScanner = scanner,
        ioDispatcher = main.dispatcher,
        imageExists = imageExists,
    )

    private fun TestScope.collectEvents(vm: CardDetailViewModel): MutableList<DetailEvent> {
        val events = mutableListOf<DetailEvent>()
        backgroundScope.launch { vm.events.collect { events += it } }
        return events
    }

    @Test
    fun `다시 인식은 확인 다이얼로그를 거친다`() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.requestReprocess()
        assertEquals(DetailConfirm.REPROCESS, vm.pendingConfirm.value)
        assertTrue(scanner.reprocessCalls.isEmpty())

        vm.dismissConfirm()
        assertNull(vm.pendingConfirm.value)
        assertTrue(scanner.reprocessCalls.isEmpty())

        vm.requestReprocess()
        vm.confirm()
        assertNull(vm.pendingConfirm.value)
        assertEquals(listOf(1L), scanner.reprocessCalls)
    }

    @Test
    fun `다시 인식 중 Error가 나도 앱을 끝내지 않고 실패 문구를 보낸다`() = runTest(main.dispatcher) {
        scanner.reprocessBehavior = { throw ExceptionInInitializerError("parser init") }
        val vm = viewModel()
        val events = collectEvents(vm)

        vm.requestReprocess()
        vm.confirm()
        advanceUntilIdle()

        assertFalse(vm.reprocessing.value)
        assertEquals(listOf(DetailEvent.Message("명함을 다시 인식하지 못했어요")), events)
    }

    @Test
    fun `다시 인식 결과를 알린다`() = runTest(main.dispatcher) {
        val vm = viewModel()
        val events = collectEvents(vm)
        vm.requestReprocess()
        vm.confirm()
        advanceUntilIdle()
        assertEquals(listOf(DetailEvent.Message("명함을 다시 인식했어요")), events)

        scanner.reprocessBehavior = { false }
        vm.requestReprocess()
        vm.confirm()
        advanceUntilIdle()
        assertEquals(DetailEvent.Message("명함을 다시 인식하지 못했어요"), events.last())
    }

    @Test
    fun `다시 인식 중에는 삭제와 다시 인식을 요청할 수 없다`() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Boolean>()
        scanner.reprocessBehavior = { gate.await() }
        val vm = viewModel()

        vm.requestReprocess()
        vm.confirm()
        assertTrue(vm.reprocessing.value)
        assertTrue(vm.busy)

        vm.requestDelete()
        assertNull(vm.pendingConfirm.value)
        vm.requestReprocess()
        assertNull(vm.pendingConfirm.value)

        gate.complete(true)
        advanceUntilIdle()
        assertFalse(vm.reprocessing.value)
        vm.requestDelete()
        assertEquals(DetailConfirm.DELETE, vm.pendingConfirm.value)
    }

    @Test
    fun `맞아요를 누르면 값은 그대로 두고 확인 표시와 후보만 지운다`() = runTest(main.dispatcher) {
        val unsure = sampleCard(id = 1).copy(review = CardReview(setOf(ReviewField.NAME), listOf("김가산")))
        val repo = FakeCardRepository(listOf(unsure))
        val vm = viewModel(repo)
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()

        vm.confirmReview()
        runCurrent()

        assertEquals(listOf(unsure.copy(review = CardReview.NONE)), repo.cards.value)
    }

    @Test
    fun `즐겨찾기는 즐겨찾기 열만 바꾼다`() = runTest(main.dispatcher) {
        val repo = FakeCardRepository(listOf(sampleCard(id = 1, favorite = false)))
        val vm = viewModel(repo)
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()

        vm.toggleFavorite()
        advanceUntilIdle()

        assertEquals(listOf(1L to true), repo.favoriteCalls)
        assertTrue("카드 전체 갱신을 쓰면 안 돼요", repo.updateCalls.isEmpty())
        assertEquals(true, (vm.state.value as DetailState.Loaded).card.favorite)
    }

    @Test
    fun `삭제는 확인 후에만 하고 끝나면 Deleted를 보낸다`() = runTest(main.dispatcher) {
        val repo = FakeCardRepository(listOf(sampleCard(id = 1)))
        val vm = viewModel(repo)
        val events = collectEvents(vm)

        vm.requestDelete()
        assertTrue(repo.deleted.isEmpty())
        vm.confirm()
        advanceUntilIdle()

        assertEquals(listOf(1L), repo.deleted)
        assertEquals(listOf<DetailEvent>(DetailEvent.Deleted), events)
    }

    @Test
    fun `삭제 실패는 문구로 알리고 다시 시도할 수 있다`() = runTest(main.dispatcher) {
        val repo = FakeCardRepository(listOf(sampleCard(id = 1))).apply { deleteError = IllegalStateException("db") }
        val vm = viewModel(repo)
        val events = collectEvents(vm)

        vm.requestDelete()
        vm.confirm()
        advanceUntilIdle()

        assertEquals(listOf(DetailEvent.Message("명함을 삭제하지 못했어요")), events)
        assertFalse(vm.deleting.value)
        vm.requestDelete()
        assertEquals(DetailConfirm.DELETE, vm.pendingConfirm.value)
    }

    @Test
    fun `사본 이미지 상태를 구분한다`() = runTest(main.dispatcher) {
        fun imageOf(path: String?, exists: Boolean): ImageStatus {
            val vm = viewModel(FakeCardRepository(listOf(sampleCard(id = 1, imagePath = path))), imageExists = { exists })
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()
            return (vm.state.value as DetailState.Loaded).image
        }
        assertEquals(ImageStatus.NONE, imageOf(null, exists = true))
        assertEquals(ImageStatus.AVAILABLE, imageOf("/data/cards/a.jpg", exists = true))
        assertEquals(ImageStatus.MISSING, imageOf("/data/cards/gone.jpg", exists = false))
    }
}
