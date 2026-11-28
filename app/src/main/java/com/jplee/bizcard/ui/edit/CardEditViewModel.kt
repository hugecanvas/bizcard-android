package com.jplee.bizcard.ui.edit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.model.BusinessCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

sealed interface EditEvent {
    data object Saved : EditEvent
    data class Message(val text: String) : EditEvent
}

enum class EditLoad { LOADING, READY, MISSING }

/**
 * 편집 입력값은 Compose 상태로 ViewModel에 들고 있어서 화면 회전에도 그대로 남고,
 * 한글 조합 입력도 끊기지 않아요.
 */
class CardEditViewModel(
    private val cardId: Long,
    private val cardRepository: CardRepository,
) : ViewModel() {

    var load by mutableStateOf(EditLoad.LOADING)
        private set

    var form by mutableStateOf(CardForm())
        private set

    var saving by mutableStateOf(false)
        private set

    private var original: BusinessCard? = null
    private var originalForm by mutableStateOf<CardForm?>(null)

    /** 불러온 값에서 바뀐 게 있는지 */
    val isDirty: Boolean
        get() = originalForm.let { it != null && it != form }

    private val _events = Channel<EditEvent>(Channel.BUFFERED)
    val events: Flow<EditEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            val card = try {
                cardRepository.getCard(cardId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (card == null) {
                load = EditLoad.MISSING
            } else {
                original = card
                val loaded = CardForm.from(card)
                originalForm = loaded
                form = loaded
                load = EditLoad.READY
            }
        }
    }

    fun update(newForm: CardForm) {
        form = newForm
    }

    fun save() {
        val base = original ?: return
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                cardRepository.updateCard(form.applyTo(base, now = System.currentTimeMillis()))
                _events.send(EditEvent.Saved)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                saving = false
                _events.send(EditEvent.Message("저장하지 못했어요. 다시 시도해 주세요."))
            }
        }
    }

    companion object {
        fun factory(container: AppContainer, cardId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer { CardEditViewModel(cardId, container.cardRepository) }
        }
    }
}
