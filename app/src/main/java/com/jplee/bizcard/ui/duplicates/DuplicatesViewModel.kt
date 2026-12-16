package com.jplee.bizcard.ui.duplicates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jplee.bizcard.data.ArchivedCard
import com.jplee.bizcard.data.CardMerges
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.DuplicateCards
import com.jplee.bizcard.domain.DuplicatePair
import com.jplee.bizcard.domain.MergeField
import com.jplee.bizcard.domain.model.BusinessCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal data class DuplicateList(
    val candidates: List<DuplicatePair>,
    val archived: List<ArchivedCard>,
    val names: Map<Long, String>,
    val skipped: Boolean,
    val error: Boolean = false,
)

internal data class Comparison(
    val keep: BusinessCard,
    val other: BusinessCard,
    val selected: Set<MergeField> = emptySet(),
) {
    val result get() = DuplicateCards.merged(keep, other, selected, keep.updatedAt)
}

internal class DuplicatesViewModel(
    repository: CardRepository,
    private val store: CardMerges,
) : ViewModel() {
    private val skipped = MutableStateFlow<Set<Pair<Long, Long>>>(emptySet())
    private val messages = Channel<String>(Channel.BUFFERED)
    val events = messages.receiveAsFlow()
    val comparison = MutableStateFlow<Comparison?>(null)
    val saving = MutableStateFlow(false)

    val list = combine(repository.observeCards(), store.archived(), skipped) { cards, archive, ignore ->
        DuplicateList(
            DuplicateCards.find(cards, ignore), archive,
            cards.associate { it.id to it.displayName }, ignore.isNotEmpty(),
        )
    }.flowOn(Dispatchers.Default).catch {
        emit(DuplicateList(emptyList(), emptyList(), emptyMap(), false, error = true))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun skip(pair: DuplicatePair) { skipped.value += pair.key }
    fun showAll() { skipped.value = emptySet() }

    fun merge(choice: Comparison) = save("명함을 한 장으로 합쳤어요. 다른 명함은 보관함에 있어요.") {
        store.merge(choice.keep, choice.other, choice.selected)
    }

    fun separate(item: ArchivedCard) = save("보관한 명함을 목록에 다시 표시했어요.") {
        store.separate(item)
    }

    private fun save(message: String, operation: suspend () -> Boolean) {
        if (!saving.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val changed = operation()
                comparison.value = null
                messages.send(if (changed) message else "명함이 변경됐어요. 최신 내용을 다시 확인해 주세요.")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                messages.send("저장하지 못했어요. 명함은 그대로예요. 다시 시도해 주세요.")
            } finally {
                saving.value = false
            }
        }
    }
}
