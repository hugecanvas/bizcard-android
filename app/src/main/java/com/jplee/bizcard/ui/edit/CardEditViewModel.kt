package com.jplee.bizcard.ui.edit

import androidx.compose.runtime.derivedStateOf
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
import com.jplee.bizcard.domain.CompanyPeers
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ReviewField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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

    private var original by mutableStateOf<BusinessCard?>(null)
    private var originalForm by mutableStateOf<CardForm?>(null)

    /** 같은 회사인지 비교할 다른 명함들 */
    private var others by mutableStateOf<List<BusinessCard>>(emptyList())

    val imagePath: String? get() = original?.imagePath

    /** 지금 입력한 회사와 다른, 같은 회사 명함들이 쓰는 이름 */
    val peerName: CompanyPeers.PeerName? by derivedStateOf {
        original?.let { CompanyPeers.commonName(form.applyTo(it, now = it.updatedAt), others) }
    }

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
            } catch (_: Throwable) {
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
                others = try {
                    cardRepository.observeCards().first().filter { it.id != cardId }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    emptyList() // 같은 회사 이름을 알려 주지 못할 뿐, 편집은 할 수 있어요.
                }
            }
        }
    }

    fun update(newForm: CardForm) {
        form = newForm
    }

    /** 확인이 필요하고 아직 고치지 않은 칸인지 */
    fun isFlagged(field: ReviewField): Boolean =
        field in original?.review?.fields.orEmpty() && originalForm?.valueOf(field) == form.valueOf(field)

    /** 다르게 읽은 값. 다른 값으로 바꿨으면 원래 값으로도 되돌릴 수 있어요. 지금 값은 빼요. */
    fun candidates(field: ReviewField): List<String> {
        val review = original?.review ?: return emptyList()
        val saved = originalForm?.valueOf(field).orEmpty()
        val found = review.candidates(field)
        return (if (found.isEmpty()) emptyList() else found + saved).filter { it.isNotBlank() && it != form.valueOf(field) }.distinct()
    }

    /** 후보를 칸에 넣어요. 저장해야 명함이 바뀌어요. */
    fun choose(field: ReviewField, value: String) {
        form = when (field) {
            ReviewField.NAME -> form.copy(name = value)
            ReviewField.COMPANY -> form.copy(company = value)
        }
    }

    fun swapNameAndCompany() {
        form = form.copy(name = form.company, company = form.name)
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
            } catch (_: Throwable) {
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
