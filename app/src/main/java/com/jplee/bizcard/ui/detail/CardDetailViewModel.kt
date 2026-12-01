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
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.ui.common.runCatchingNonCancellation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

/** 명함 사본 이미지 상태 */
enum class ImageStatus {
    /** 이미지 경로가 없음 */
    NONE,

    /** 사본 파일이 있음 → 누르면 크게 보기 */
    AVAILABLE,

    /** 경로는 있는데 파일이 없음 → "이미지를 찾을 수 없어요" */
    MISSING,
}

sealed interface DetailState {
    data object Loading : DetailState
    data class Loaded(val card: BusinessCard, val image: ImageStatus) : DetailState
    data object Missing : DetailState
}

/** 확인 다이얼로그 종류 */
enum class DetailConfirm { REPROCESS, DELETE }

sealed interface DetailEvent {
    data class Message(val text: String) : DetailEvent
    data object Deleted : DetailEvent
}

class CardDetailViewModel(
    private val cardId: Long,
    private val cardRepository: CardRepository,
    private val cardScanner: CardScanner,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val imageExists: (String) -> Boolean = { File(it).isFile },
) : ViewModel() {

    val state: StateFlow<DetailState> =
        cardRepository.observeCard(cardId)
            .map { card ->
                if (card == null) DetailState.Missing else DetailState.Loaded(card, imageStatusOf(card.imagePath))
            }
            .flowOn(ioDispatcher)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailState.Loading)

    private val _reprocessing = MutableStateFlow(false)
    val reprocessing: StateFlow<Boolean> = _reprocessing.asStateFlow()

    private val _deleting = MutableStateFlow(false)
    val deleting: StateFlow<Boolean> = _deleting.asStateFlow()

    /** 지금 떠 있는 확인 다이얼로그. ViewModel에 두어 화면 회전 후에도 유지돼요. */
    private val _confirm = MutableStateFlow<DetailConfirm?>(null)
    val pendingConfirm: StateFlow<DetailConfirm?> = _confirm.asStateFlow()

    private val _events = Channel<DetailEvent>(Channel.BUFFERED)
    val events: Flow<DetailEvent> = _events.receiveAsFlow()

    /** 다시 인식·삭제 중에는 편집·삭제·다시 인식을 막아요. */
    val busy: Boolean get() = _reprocessing.value || _deleting.value

    fun toggleFavorite() {
        val card = (state.value as? DetailState.Loaded)?.card ?: return
        viewModelScope.launch {
            // 다른 열(다시 인식 결과 등)을 덮어쓰지 않도록 즐겨찾기 열만 바꿔요.
            runCatchingNonCancellation { cardRepository.setFavorite(card.id, !card.favorite) }
                .onFailure { _events.send(DetailEvent.Message("즐겨찾기를 바꾸지 못했어요")) }
        }
    }

    /** "맞아요": 확인이 필요한 칸의 표시와 후보를 지워요. 값은 그대로예요. */
    fun confirmReview() {
        val card = (state.value as? DetailState.Loaded)?.card ?: return
        viewModelScope.launch {
            runCatchingNonCancellation { cardRepository.setReview(card.id, CardReview.NONE) }
                .onFailure { _events.send(DetailEvent.Message("확인 표시를 지우지 못했어요")) }
        }
    }

    fun requestReprocess() {
        if (!busy) _confirm.value = DetailConfirm.REPROCESS
    }

    fun requestDelete() {
        if (!busy) _confirm.value = DetailConfirm.DELETE
    }

    fun dismissConfirm() {
        _confirm.value = null
    }

    /** 다이얼로그의 확인 버튼 */
    fun confirm() {
        val which = _confirm.value ?: return
        _confirm.value = null
        when (which) {
            DetailConfirm.REPROCESS -> reprocess()
            DetailConfirm.DELETE -> delete()
        }
    }

    private fun reprocess() {
        if (busy) return
        _reprocessing.value = true
        viewModelScope.launch {
            // Error(예: 파서 초기화 실패)까지 잡아 앱이 종료되지 않고 실패 문구를 보여줘요. 취소는 전파해요.
            val ok = runCatchingNonCancellation { cardScanner.reprocess(cardId) }.getOrDefault(false)
            _reprocessing.value = false
            _events.send(DetailEvent.Message(if (ok) "명함을 다시 인식했어요" else "명함을 다시 인식하지 못했어요"))
        }
    }

    private fun delete() {
        if (busy) return
        _deleting.value = true
        viewModelScope.launch {
            runCatchingNonCancellation { cardRepository.deleteCard(cardId) }
                .onSuccess { _events.send(DetailEvent.Deleted) }
                .onFailure {
                    _deleting.value = false
                    _events.send(DetailEvent.Message("명함을 삭제하지 못했어요"))
                }
        }
    }

    private fun imageStatusOf(path: String?): ImageStatus = when {
        path.isNullOrBlank() -> ImageStatus.NONE
        runCatching { imageExists(path) }.getOrDefault(false) -> ImageStatus.AVAILABLE
        else -> ImageStatus.MISSING
    }

    companion object {
        fun factory(container: AppContainer, cardId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer { CardDetailViewModel(cardId, container.cardRepository, container.cardScanner) }
        }
    }
}
