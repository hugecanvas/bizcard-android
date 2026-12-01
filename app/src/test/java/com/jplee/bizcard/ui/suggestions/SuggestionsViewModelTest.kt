package com.jplee.bizcard.ui.suggestions

import com.jplee.bizcard.domain.model.CardSuggestion
import com.jplee.bizcard.domain.model.SuggestedField
import com.jplee.bizcard.domain.model.SuggestedField.COMPANY
import com.jplee.bizcard.domain.model.SuggestedField.NAME
import com.jplee.bizcard.ui.testing.FakeCardRepository
import com.jplee.bizcard.ui.testing.MainDispatcherRule
import com.jplee.bizcard.ui.testing.sampleCard
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 바뀔 값 고르기. 가상 데이터만 써요. */
@OptIn(ExperimentalCoroutinesApi::class)
class SuggestionsViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val first = CardSuggestion(sampleCard(1), mapOf(NAME to "김가산", COMPANY to "(주)샘플전기"))
    private val second = CardSuggestion(sampleCard(2), mapOf(NAME to "김나산"))
    private val repository = FakeCardRepository().apply { suggestions.value = listOf(first, second) }

    private fun TestScope.start(vm: SuggestionsViewModel): MutableList<String> {
        val messages = mutableListOf<String>()
        backgroundScope.launch { vm.state.collect {} }
        backgroundScope.launch { vm.messages.collect { messages += it } }
        runCurrent()
        return messages
    }

    @Test
    fun `처음에는 아무것도 고르지 않고 저장도 할 수 없어요`() = runTest(main.dispatcher) {
        val vm = SuggestionsViewModel(repository)
        start(vm)
        assertEquals(SuggestionsState(listOf(first, second)), vm.state.value)
        assertEquals(3, vm.state.value!!.totalCount)
        vm.apply()
        runCurrent()
        assertTrue(repository.appliedSuggestions.isEmpty())
    }

    @Test
    fun `고른 값만 저장하고 나머지는 목록에 남겨요`() = runTest(main.dispatcher) {
        val vm = SuggestionsViewModel(repository)
        val messages = start(vm)
        vm.toggle(1, NAME)
        vm.toggle(1, COMPANY)
        vm.toggle(1, COMPANY) // 다시 누르면 빠져요.
        runCurrent()
        assertEquals(mapOf(1L to setOf(NAME)), vm.state.value!!.selected)

        vm.apply()
        runCurrent()
        assertEquals(listOf(mapOf(1L to setOf(NAME))), repository.appliedSuggestions)
        assertEquals(listOf("1개의 값을 바꿨어요"), messages)
        assertEquals(listOf(first.copy(changes = mapOf(COMPANY to "(주)샘플전기")), second), vm.state.value!!.suggestions)
        assertEquals(emptyMap<Long, Set<SuggestedField>>(), vm.state.value!!.selected)
        assertFalse(vm.saving.value)
    }

    @Test
    fun `모두 고르거나 모두 뺄 수 있어요`() = runTest(main.dispatcher) {
        val vm = SuggestionsViewModel(repository)
        start(vm)
        vm.selectAll()
        runCurrent()
        assertTrue(vm.state.value!!.allSelected)
        assertEquals(3, vm.state.value!!.selectedCount)
        vm.clearSelection()
        runCurrent()
        assertEquals(0, vm.state.value!!.selectedCount)
    }

    @Test
    fun `모두 선택해도 고친 적이 있는 명함은 빼고, 하나씩은 고를 수 있어요`() = runTest(main.dispatcher) {
        val edited = CardSuggestion(sampleCard(3).let { it.copy(updatedAt = it.createdAt + 1) }, mapOf(COMPANY to "옛 회사", NAME to "김다산"))
        repository.suggestions.value = listOf(first, second, edited)
        val vm = SuggestionsViewModel(repository)
        start(vm)
        assertEquals(mapOf(1L to setOf(NAME, COMPANY), 2L to setOf(NAME)), vm.state.value!!.selectable)

        vm.toggle(3, NAME)
        vm.selectAll()
        runCurrent()
        assertEquals(
            mapOf(1L to setOf(NAME, COMPANY), 2L to setOf(NAME), 3L to setOf(NAME)),
            vm.state.value!!.selected,
        )
        assertTrue(vm.state.value!!.allSelected)

        vm.clearSelection()
        repository.suggestions.value = listOf(edited)
        vm.selectAll()
        runCurrent()
        assertEquals(0, vm.state.value!!.selectedCount)
        assertFalse(vm.state.value!!.allSelected)
    }

    @Test
    fun `그대로 두면 명함을 바꾸지 않고 목록에서만 빼요`() = runTest(main.dispatcher) {
        val vm = SuggestionsViewModel(repository)
        val messages = start(vm)
        vm.selectAll()
        vm.keep(setOf(2))
        runCurrent()
        assertEquals(listOf(setOf(2L)), repository.dismissedSuggestions)
        assertEquals(listOf(first), vm.state.value!!.suggestions)
        assertEquals(setOf(1L), vm.state.value!!.selected.keys)
        vm.keepAll()
        runCurrent()
        assertTrue(vm.state.value!!.suggestions.isEmpty())
        assertTrue(repository.appliedSuggestions.isEmpty())
        assertEquals(listOf("명함 1장은 그대로 뒀어요", "명함 1장은 그대로 뒀어요"), messages)
    }

    @Test
    fun `저장이 실패하면 알리고 고른 값을 그대로 둬요`() = runTest(main.dispatcher) {
        repository.suggestionError = IllegalStateException("DB 오류")
        val vm = SuggestionsViewModel(repository)
        val messages = start(vm)
        vm.toggle(1, NAME)
        runCurrent()
        vm.apply()
        runCurrent()
        assertEquals(listOf("고른 값을 저장하지 못했어요. 다시 시도해 주세요."), messages)
        assertEquals(mapOf(1L to setOf(NAME)), vm.state.value!!.selected)
        assertFalse(vm.saving.value)
    }

    @Test
    fun `그 사이 사라진 제안은 고른 것에서도 빼요`() = runTest(main.dispatcher) {
        val vm = SuggestionsViewModel(repository)
        start(vm)
        vm.selectAll()
        repository.suggestions.value = listOf(first.copy(changes = mapOf(NAME to "김가산")))
        runCurrent()
        assertEquals(mapOf(1L to setOf(NAME)), vm.state.value!!.selected)
    }
}
