package com.jplee.bizcard.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.CardScanner
import com.jplee.bizcard.domain.model.BusinessCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface DetailState {
    data object Loading : DetailState
    data class Loaded(val card: BusinessCard) : DetailState
    data object Missing : DetailState
}

sealed interface DetailEvent {
    data class Message(val text: String) : DetailEvent
    data object Deleted : DetailEvent
}

class CardDetailViewModel(
    private val cardId: Long,
    private val cardRepository: CardRepository,
    private val cardScanner: CardScanner,
) : ViewModel() {

    val state: StateFlow<DetailState> =
        cardRepository.observeCard(cardId)
            .map { card -> if (card == null) DetailState.Missing else DetailState.Loaded(card) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailState.Loading)

    private val _reprocessing = MutableStateFlow(false)
    val reprocessing: StateFlow<Boolean> = _reprocessing.asStateFlow()

    private val _deleting = MutableStateFlow(false)
    val deleting: StateFlow<Boolean> = _deleting.asStateFlow()

    private val _events = Channel<DetailEvent>(Channel.BUFFERED)
    val events: Flow<DetailEvent> = _events.receiveAsFlow()

    fun toggleFavorite() {
        val card = (state.value as? DetailState.Loaded)?.card ?: return
        viewModelScope.launch {
            runSafely("즐겨찾기를 바꾸지 못했어요") {
                cardRepository.updateCard(card.copy(favorite = !card.favorite))
            }
        }
    }

    fun reprocess() {
        if (_reprocessing.value) return
        _reprocessing.value = true
        viewModelScope.launch {
            try {
                val ok = cardScanner.reprocess(cardId)
                _events.send(
                    DetailEvent.Message(if (ok) "명함을 다시 인식했어요" else "명함을 다시 인식하지 못했어요"),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(DetailEvent.Message("명함을 다시 인식하지 못했어요"))
            } finally {
                _reprocessing.value = false
            }
        }
    }

    fun delete() {
        if (_deleting.value) return
        _deleting.value = true
        viewModelScope.launch {
            try {
                cardRepository.deleteCard(cardId)
                _events.send(DetailEvent.Deleted)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _deleting.value = false
                _events.send(DetailEvent.Message("명함을 삭제하지 못했어요"))
            }
        }
    }

    private suspend fun runSafely(errorMessage: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _events.send(DetailEvent.Message(errorMessage))
        }
    }

    companion object {
        fun factory(container: AppContainer, cardId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer { CardDetailViewModel(cardId, container.cardRepository, container.cardScanner) }
        }
    }
}
