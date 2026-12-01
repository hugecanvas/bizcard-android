package com.jplee.bizcard.ui.suggestions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.model.CardSuggestion
import com.jplee.bizcard.domain.model.SuggestedField
import com.jplee.bizcard.domain.model.wasChanged
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 바뀔 값 고르기 화면의 내용
 * @param selected 고른 칸(명함 id → 칸). 지금 목록에 있는 것만 들어 있어요.
 */
data class SuggestionsState(
    val suggestions: List<CardSuggestion>,
    val selected: Map<Long, Set<SuggestedField>> = emptyMap(),
) {
    val selectedCount: Int get() = selected.values.sumOf { it.size }
    val totalCount: Int get() = suggestions.sumOf { it.changes.size }

    /**
     * "모두 선택"으로 고를 칸(명함 id → 칸). 고친 적이 있는 명함은 빼요.
     * 직접 고친 값을 한꺼번에 되돌리는 실수를 막고, 필요하면 하나씩 고를 수 있어요.
     */
    val selectable: Map<Long, Set<SuggestedField>> =
        suggestions.filterNot { it.card.wasChanged }.associate { it.card.id to it.changes.keys.toSet() }

    /** "모두 선택"으로 고를 칸을 모두 골랐는지 */
    val allSelected: Boolean
        get() = selectable.isNotEmpty() && selectable.all { (id, fields) -> selected[id].orEmpty().containsAll(fields) }
}

/**
 * 저장된 명함을 다시 확인해 찾은 값 가운데 사용자가 고른 것만 적용해요(v1.2).
 * 처음에는 아무것도 고르지 않은 상태예요(직접 고친 값을 실수로 되돌리지 않게).
 */
class SuggestionsViewModel(private val cardRepository: CardRepository) : ViewModel() {

    private val chosen = MutableStateFlow<Map<Long, Set<SuggestedField>>>(emptyMap())

    /** null이면 아직 불러오는 중 */
    val state: StateFlow<SuggestionsState?> =
        combine(cardRepository.observeSuggestions(), chosen) { suggestions, chosen ->
            // 그 사이 사라진 제안은 고른 것에서도 빼요.
            val selected = suggestions.associate { it.card.id to chosen[it.card.id].orEmpty().intersect(it.changes.keys) }
            SuggestionsState(suggestions, selected.filterValues { it.isNotEmpty() })
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    fun toggle(cardId: Long, field: SuggestedField) = chosen.update { current ->
        val fields = current[cardId].orEmpty()
        current + (cardId to if (field in fields) fields - field else fields + field)
    }

    /** 고친 적이 없는 명함의 값을 모두 골라요. 따로 골라 둔 값은 그대로예요. */
    fun selectAll() {
        val all = state.value?.selectable.orEmpty()
        chosen.update { it + all }
    }

    fun clearSelection() {
        chosen.value = emptyMap()
    }

    /** 고른 값만 저장해요. 고르지 않은 값은 명함도 목록도 그대로예요. */
    fun apply() {
        val selected = state.value?.selected.orEmpty()
        if (selected.isEmpty()) return
        save("고른 값을 저장하지 못했어요. 다시 시도해 주세요.") {
            val count = cardRepository.applySuggestions(selected)
            chosen.update { it - selected.keys }
            "${count}개의 값을 바꿨어요"
        }
    }

    /** 명함 하나 또는 남은 명함 모두를 그대로 두고 목록에서 빼요. */
    fun keep(cardIds: Set<Long>) {
        if (cardIds.isEmpty()) return
        save("목록에서 빼지 못했어요. 다시 시도해 주세요.") {
            cardRepository.dismissSuggestions(cardIds)
            chosen.update { it - cardIds }
            "명함 ${cardIds.size}장은 그대로 뒀어요"
        }
    }

    fun keepAll() = keep(state.value?.suggestions.orEmpty().map { it.card.id }.toSet())

    private fun save(failure: String, block: suspend () -> String) {
        if (_saving.value) return
        _saving.value = true
        viewModelScope.launch {
            val message = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                failure
            } finally {
                _saving.value = false
            }
            _messages.send(message)
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { SuggestionsViewModel(container.cardRepository) }
        }
    }
}
