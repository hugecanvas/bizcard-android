package com.jplee.bizcard.ui.settings

import android.net.Uri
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
import com.jplee.bizcard.domain.model.AppSettings
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.RecheckState
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.ui.common.FolderChange
import com.jplee.bizcard.ui.common.FolderChangeResult
import com.jplee.bizcard.ui.common.RescanPreview
import com.jplee.bizcard.ui.common.RescanPrompt
import com.jplee.bizcard.ui.common.UnrecognizedImports
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 설정 화면에 보여줄 폴더 정보 */
data class FolderInfo(val folderUri: String?, val name: String?)

/**
 * 저장된 명함 다시 확인(v1.2)
 * @param remaining 예전 방식으로 읽어서 다시 확인할 수 있는 명함 수
 * @param suggestions 바뀔 값이 있는 명함 수
 */
data class RecheckInfo(val state: RecheckState = RecheckState.Idle, val remaining: Int = 0, val suggestions: Int = 0) {
    /** 할 일도 결과도 없으면 보여주지 않아요(새로 설치한 앱 등). */
    val isVisible: Boolean get() = remaining > 0 || suggestions > 0 || state != RecheckState.Idle
}

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val cardRepository: CardRepository,
    private val folderManager: FolderManager,
    private val cardScanner: CardScanner,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    val settings: StateFlow<AppSettings?> =
        settingsRepository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val folder: StateFlow<FolderInfo?> =
        settingsRepository.settings
            .map { it.folderUri }
            .distinctUntilChanged()
            .map { uri -> FolderInfo(uri, folderManager.displayName(uri)) }
            .flowOn(ioDispatcher)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val cardCount: StateFlow<Int?> =
        cardRepository.observeCards("", SortOrder.NAME)
            .map { it.size }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val scanState: StateFlow<ScanState> = cardScanner.state

    /** 명함으로 등록되지 않은 사진(명함 아님, 처리 실패). 스캔이 새로 끝날 때마다 다시 읽어요. */
    val unrecognized: StateFlow<List<ImportRecord>> =
        UnrecognizedImports.observe(cardScanner, cardRepository)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recheck: StateFlow<RecheckInfo> =
        combine(
            cardScanner.recheckState,
            cardRepository.observeRecheckCount(),
            cardRepository.observeSuggestions().map { it.size }.distinctUntilChanged(),
        ) { state, remaining, suggestions -> RecheckInfo(state, remaining, suggestions) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecheckInfo())

    fun startRecheck() = cardScanner.startRecheck()

    fun stopRecheck() = cardScanner.stopRecheck()

    private val rescan = RescanPrompt(viewModelScope, cardRepository, cardScanner)

    /** "전체 다시 스캔" 확인 다이얼로그. null이면 닫힘. ViewModel에 두어 회전해도 유지돼요. */
    val rescanPreview: StateFlow<RescanPreview?> = rescan.preview

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    fun setCallerIdEnabled(enabled: Boolean) {
        viewModelScope.launch {
            try {
                settingsRepository.setCallerIdEnabled(enabled)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _messages.send("수신 명함 설정을 저장하지 못했어요. 다시 시도해 주세요.")
            }
        }
    }

    fun changeFolder(uri: Uri) = applyFolder { folderManager.setFolder(uri) }

    /** 성공했을 때만 성공 문구와 스캔. 실패하면 기존 폴더가 그대로라는 문구를 보여줘요. */
    internal fun applyFolder(setFolder: suspend () -> Unit) {
        viewModelScope.launch {
            when (val result = FolderChange.run(setFolder)) {
                FolderChangeResult.Success -> {
                    cardScanner.requestScan()
                    _messages.send("명함 사진 폴더를 바꿨어요. 새 폴더를 확인하고 있어요.")
                }
                is FolderChangeResult.Failure ->
                    _messages.send(FolderChange.failureMessage(result.reason, keepsPrevious = true))
            }
        }
    }

    /** "전체 다시 스캔"을 누르면 다시 처리될 수 있는 기록 수를 세어 확인 다이얼로그를 띄워요. */
    fun requestRescan() = rescan.request()

    fun confirmRescan() {
        if (rescan.confirm()) _messages.trySend(RescanPrompt.STARTED_MESSAGE)
    }

    fun dismissRescan() = rescan.dismiss()

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingsViewModel(
                    settingsRepository = container.settingsRepository,
                    cardRepository = container.cardRepository,
                    folderManager = container.folderManager,
                    cardScanner = container.cardScanner,
                )
            }
        }
    }
}
