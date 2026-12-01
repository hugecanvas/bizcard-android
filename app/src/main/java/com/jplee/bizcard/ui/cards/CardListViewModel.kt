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
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.ui.common.BannerAction
import com.jplee.bizcard.ui.common.FolderChange
import com.jplee.bizcard.ui.common.FolderChangeResult
import com.jplee.bizcard.ui.common.FolderStatus
import com.jplee.bizcard.ui.common.RescanPreview
import com.jplee.bizcard.ui.common.RescanPrompt
import com.jplee.bizcard.ui.common.ScanAnnouncer
import com.jplee.bizcard.ui.common.UiTexts
import com.jplee.bizcard.ui.common.UnrecognizedImports
import kotlinx.coroutines.CoroutineDispatcher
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
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 목록 결과. query/sortOrder/reviewOnly는 이 결과를 만든 조건이에요 (빈 상태 문구 구분, 맨 위로 이동 판단).
 * @param reviewOnly 확인이 필요한 명함만 보는 중인지
 */
data class CardListResult(
    val query: String,
    val sortOrder: SortOrder,
    val cards: List<BusinessCard>,
    val reviewOnly: Boolean = false,
) {
    /** 검색하거나 거르지 않은 전체 목록인지. 이때만 즐겨찾기를 위에 따로 보여줘요. */
    val isFullList: Boolean get() = query.isBlank() && !reviewOnly
}

/**
 * 조건과 상관없는 전체 요약
 * @param favorites 이름순 즐겨찾기
 */
data class CardSummary(val total: Int, val favorites: List<BusinessCard>, val reviewCount: Int) {
    companion object {
        fun of(cards: List<BusinessCard>) =
            CardSummary(cards.size, cards.filter { it.favorite }, cards.count { it.review.isNeeded })
    }
}

/** 스낵바 동작 */
enum class SnackAction(val label: String) {
    /** 최근순으로 바꾸고 목록 맨 위로 */
    SHOW_NEWEST("보기"),

    /** "인식하지 못한 사진" 목록 시트를 바로 열어요 */
    OPEN_UNRECOGNIZED("자세히"),
}

sealed interface CardListEvent {
    data class Message(val text: String, val action: SnackAction? = null) : CardListEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class CardListViewModel(
    private val cardRepository: CardRepository,
    private val settingsRepository: SettingsRepository,
    private val folderManager: FolderManager,
    private val cardScanner: CardScanner,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    /** 검색창 입력값. 한글 조합 입력이 끊기지 않도록 Compose 상태로 바로 들고 있어요. */
    var query by mutableStateOf("")
        private set
    private val queryFlow = MutableStateFlow("")

    private val sortOrderFlow: Flow<SortOrder> =
        settingsRepository.settings.map { it.sortOrder }.distinctUntilChanged()

    val sortOrder: StateFlow<SortOrder> =
        sortOrderFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SortOrder.NAME)

    private val reviewOnly = MutableStateFlow(false)

    /** 전체 명함 수, 즐겨찾기, 확인이 필요한 명함 수. null이면 아직 불러오는 중 */
    val summary: StateFlow<CardSummary?> =
        cardRepository.observeCards("", SortOrder.NAME)
            .map(CardSummary::of)
            // 확인할 명함이 없어지면 "확인 필요" 목록에서 전체 목록으로 돌아가요.
            .onEach { if (it.reviewCount == 0) reviewOnly.value = false }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * null이면 아직 불러오는 중.
     * 전체 목록에서는 즐겨찾기가 위에 따로 보이므로 섞어서 정렬하고, 검색·확인 필요 목록에서는 즐겨찾기가 먼저예요.
     */
    val result: StateFlow<CardListResult?> =
        combine(queryFlow, sortOrderFlow, reviewOnly) { q, order, review -> Triple(q, order, review) }
            .flatMapLatest { (q, order, review) ->
                cardRepository.observeCards(q, order, favoritesFirst = q.isNotBlank() || review).map { cards ->
                    CardListResult(q, order, if (review) cards.filter { it.review.isNeeded } else cards, review)
                }
            }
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
            .flowOn(ioDispatcher)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    /** "보기"를 누른 뒤 최근순 결과가 오면 목록 맨 위로 옮겨요. */
    private val _scrollToTopRequested = MutableStateFlow(false)
    val scrollToTopRequested: StateFlow<Boolean> = _scrollToTopRequested.asStateFlow()

    private val _events = Channel<CardListEvent>(Channel.BUFFERED)
    val events: Flow<CardListEvent> = _events.receiveAsFlow()

    private val announcer = ScanAnnouncer(createdAt = now())

    /** 명함으로 등록되지 않은 사진(명함 아님, 처리 실패). 1장 이상이면 목록 위에 한 줄로 알려요. */
    val unrecognized: StateFlow<List<ImportRecord>> =
        UnrecognizedImports.observe(cardScanner, cardRepository)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** "인식하지 못한 사진" 목록 시트를 열었는지. ViewModel에 두어 회전해도 유지돼요. */
    private val _showUnrecognized = MutableStateFlow(false)
    val showUnrecognized: StateFlow<Boolean> = _showUnrecognized.asStateFlow()

    private val rescan = RescanPrompt(viewModelScope, cardRepository, cardScanner)

    /** 시트의 "전체 다시 스캔" 확인 다이얼로그. null이면 닫힘 */
    val rescanPreview: StateFlow<RescanPreview?> = rescan.preview

    init {
        // 화면이 다른 곳(상세 등)에 가 있어도 완료 알림을 놓치지 않도록 ViewModel 범위에서 관찰해요.
        viewModelScope.launch {
            cardScanner.state.collect { state ->
                announcer.onState(state)?.let { summary ->
                    val message = UiTexts.scanResultMessage(summary) ?: return@let
                    val action = when {
                        summary.imported > 0 -> SnackAction.SHOW_NEWEST
                        else -> SnackAction.OPEN_UNRECOGNIZED
                    }
                    _events.send(CardListEvent.Message(message, action))
                }
            }
        }
    }

    /** 스낵바 동작 버튼을 눌렀을 때 */
    fun onSnackAction(action: SnackAction) {
        when (action) {
            SnackAction.SHOW_NEWEST -> showNewest()
            SnackAction.OPEN_UNRECOGNIZED -> openUnrecognized()
        }
    }

    /**
     * "인식하지 못한 사진 N장 · 보기" 또는 스낵바 "자세히": 목록 시트를 바로 열어요.
     * 보여줄 사진이 없으면 열지 않아요(빈 시트가 뜨거나, 나중에 사진이 생겼을 때 갑자기 열리지 않게).
     */
    fun openUnrecognized() {
        if (unrecognized.value.isNotEmpty()) _showUnrecognized.value = true
    }

    fun closeUnrecognized() {
        _showUnrecognized.value = false
    }

    /** 시트의 "전체 다시 스캔": 시트를 닫고 다시 처리될 건수를 보여주는 확인 다이얼로그를 띄워요. */
    fun requestRescan() {
        closeUnrecognized()
        rescan.request()
    }

    fun confirmRescan() {
        if (rescan.confirm()) _events.trySend(CardListEvent.Message(RescanPrompt.STARTED_MESSAGE))
    }

    fun dismissRescan() = rescan.dismiss()

    /** 검색하면 "확인 필요" 목록이 아니라 전체에서 찾아요. */
    fun onQueryChange(value: String) {
        query = value
        queryFlow.value = value
        if (value.isNotBlank()) reviewOnly.value = false
    }

    fun clearQuery() = onQueryChange("")

    /** 확인이 필요한 명함만 보기 */
    fun showReviewOnly() {
        onQueryChange("")
        reviewOnly.value = true
    }

    fun showAll() {
        reviewOnly.value = false
    }

    fun setSortOrder(order: SortOrder) {
        viewModelScope.launch { settingsRepository.setSortOrder(order) }
    }

    /** 새 명함 스낵바의 "보기": 검색어를 지우고 최근순으로 바꾼 뒤 맨 위로 */
    fun showNewest() {
        onQueryChange("")
        showAll()
        _scrollToTopRequested.value = true
        setSortOrder(SortOrder.RECENT)
    }

    fun onScrolledToTop() {
        _scrollToTopRequested.value = false
    }

    /** 화면 복귀(ON_RESUME)마다 새 사진을 확인해요. */
    fun onResume() {
        accessCheckTick.value++
        cardScanner.requestScan()
    }

    /** 오류 배너 버튼 중 "다시 시도" (폴더 다시 지정은 화면이 선택기를 띄워요) */
    fun onBannerAction(action: BannerAction) {
        if (action == BannerAction.RETRY) {
            accessCheckTick.value++
            cardScanner.requestScan()
        }
    }

    /**
     * 당겨서 새로고침.
     * - 인디케이터는 스캔이 끝나거나, 처리할 파일이 있어 진행 배너가 보이기 시작하면 내려요(배너가 이어서 보여줘요).
     *   스캔 상태가 비정상적으로 남아도 [MAX_INDICATOR_MILLIS]를 넘기지 않아요.
     * - 이번 새로고침으로 끝난 스캔에 새로 들어온 것이 없으면 "새 명함이 없어요"를 알려요.
     */
    fun refresh() {
        if (_isRefreshing.value) return
        _isRefreshing.value = true
        val startedAt = now()
        cardScanner.requestScan()
        viewModelScope.launch {
            try {
                delay(MIN_REFRESH_MILLIS)
                withTimeoutOrNull(MAX_INDICATOR_MILLIS) {
                    cardScanner.state.first { it !is ScanState.Running || it.total > 0 }
                }
            } finally {
                _isRefreshing.value = false
            }
        }
        viewModelScope.launch {
            val finished = withTimeoutOrNull(MAX_RESULT_WAIT_MILLIS) {
                cardScanner.state.first {
                    (it is ScanState.Finished && it.finishedAt >= startedAt) || it is ScanState.Failed
                }
            }
            if (finished is ScanState.Finished && UiTexts.isNothingNew(finished.summary)) {
                _events.send(CardListEvent.Message(UiTexts.NOTHING_NEW))
            }
        }
    }

    fun changeFolder(uri: Uri) = applyFolder { folderManager.setFolder(uri) }

    /** 성공했을 때만 성공 문구와 스캔. 실패하면 기존 폴더가 그대로라는 문구를 보여줘요. */
    internal fun applyFolder(setFolder: suspend () -> Unit) {
        viewModelScope.launch {
            when (val result = FolderChange.run(setFolder)) {
                FolderChangeResult.Success -> {
                    accessCheckTick.value++
                    cardScanner.requestScan()
                    _events.send(CardListEvent.Message("명함 사진 폴더를 다시 지정했어요"))
                }
                is FolderChangeResult.Failure -> {
                    accessCheckTick.value++
                    _events.send(
                        CardListEvent.Message(FolderChange.failureMessage(result.reason, keepsPrevious = true)),
                    )
                }
            }
        }
    }

    companion object {
        internal const val MIN_REFRESH_MILLIS = 600L
        internal const val MAX_INDICATOR_MILLIS = 15_000L
        internal const val MAX_RESULT_WAIT_MILLIS = 10 * 60_000L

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
