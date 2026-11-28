package com.jplee.bizcard.ui.cards

import android.net.Uri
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
import com.jplee.bizcard.domain.CardScanner
import com.jplee.bizcard.domain.FolderManager
import com.jplee.bizcard.domain.SettingsRepository
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.ui.common.ScanAnnouncer
import com.jplee.bizcard.ui.common.UiTexts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 목록 결과. query는 이 결과를 만든 검색어예요 (빈 상태 문구 구분용). */
data class CardListResult(val query: String, val cards: List<BusinessCard>)

/** 폴더 상태: 이름(빈 상태 문구용)과 접근 가능 여부 */
data class FolderStatus(val folderUri: String?, val name: String?, val accessible: Boolean)

sealed interface CardListEvent {
    data class Message(val text: String) : CardListEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class CardListViewModel(
    private val cardRepository: CardRepository,
    private val settingsRepository: SettingsRepository,
    private val folderManager: FolderManager,
    private val cardScanner: CardScanner,
) : ViewModel() {

    /** 검색창 입력값. 한글 조합 입력이 끊기지 않도록 Compose 상태로 바로 들고 있어요. */
    var query by mutableStateOf("")
        private set
    private val queryFlow = MutableStateFlow("")

    private val sortOrderFlow: Flow<SortOrder> =
        settingsRepository.settings.map { it.sortOrder }.distinctUntilChanged()

    val sortOrder: StateFlow<SortOrder> =
        sortOrderFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SortOrder.NAME)

    /** null이면 아직 불러오는 중 */
    val result: StateFlow<CardListResult?> =
        combine(queryFlow, sortOrderFlow) { q, order -> q to order }
            .flatMapLatest { (q, order) ->
                cardRepository.observeCards(q, order).map { CardListResult(q, it) }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val totalCount: StateFlow<Int?> =
        cardRepository.observeCards("", SortOrder.NAME)
            .map { it.size }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val scanState: StateFlow<ScanState> = cardScanner.state

    /** 화면 복귀 때마다 늘려서 폴더 접근 권한을 다시 확인해요. */
    private val accessCheckTick = MutableStateFlow(0)

    val folderStatus: StateFlow<FolderStatus?> =
        combine(settingsRepository.settings.map { it.folderUri }.distinctUntilChanged(), accessCheckTick) { uri, _ ->
            FolderStatus(
                folderUri = uri,
                name = folderManager.displayName(uri),
                accessible = uri != null && folderManager.hasAccess(uri),
            )
        }
            // 폴더 이름/권한 확인은 ContentResolver 조회일 수 있어 메인 스레드 밖에서 해요.
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _events = Channel<CardListEvent>(Channel.BUFFERED)
    val events: Flow<CardListEvent> = _events.receiveAsFlow()

    private val announcer = ScanAnnouncer(createdAt = System.currentTimeMillis())

    init {
        // 화면이 다른 곳(상세 등)에 가 있어도 완료 알림을 놓치지 않도록 ViewModel 범위에서 관찰해요.
        viewModelScope.launch {
            cardScanner.state.collect { state ->
                announcer.onState(state)?.let { count ->
                    _events.send(CardListEvent.Message(UiTexts.importedMessage(count)))
                }
            }
        }
    }

    fun onQueryChange(value: String) {
        query = value
        queryFlow.value = value
    }

    fun clearQuery() = onQueryChange("")

    fun setSortOrder(order: SortOrder) {
        viewModelScope.launch { settingsRepository.setSortOrder(order) }
    }

    /** 화면 복귀(ON_RESUME)마다 새 사진을 확인해요. */
    fun onResume() {
        accessCheckTick.value++
        cardScanner.requestScan()
    }

    /** 당겨서 새로고침 */
    fun refresh() {
        if (_isRefreshing.value) return
        _isRefreshing.value = true
        cardScanner.requestScan()
        viewModelScope.launch {
            try {
                // 너무 빨리 끝나도 인디케이터가 잠깐은 보이도록 해요.
                delay(MIN_REFRESH_MILLIS)
                withTimeoutOrNull(MAX_REFRESH_WAIT_MILLIS) {
                    cardScanner.state.first { it !is ScanState.Running }
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun changeFolder(uri: Uri) {
        viewModelScope.launch {
            try {
                folderManager.setFolder(uri)
                accessCheckTick.value++
                cardScanner.requestScan()
                _events.send(CardListEvent.Message("명함 사진 폴더를 다시 지정했어요"))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(CardListEvent.Message("폴더 권한을 얻지 못했어요. 다른 폴더를 선택해 주세요."))
            }
        }
    }

    companion object {
        private const val MIN_REFRESH_MILLIS = 600L
        private const val MAX_REFRESH_WAIT_MILLIS = 120_000L

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                CardListViewModel(
                    cardRepository = container.cardRepository,
                    settingsRepository = container.settingsRepository,
                    folderManager = container.folderManager,
                    cardScanner = container.cardScanner,
                )
            }
        }
    }
}
