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
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.ui.common.FolderChange
import com.jplee.bizcard.ui.common.FolderChangeResult
import com.jplee.bizcard.ui.common.RescanPreview
import com.jplee.bizcard.ui.common.runCatchingNonCancellation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 설정 화면에 보여줄 폴더 정보 */
data class FolderInfo(val folderUri: String?, val name: String?)

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    settingsRepository: SettingsRepository,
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

    /**
     * 명함으로 등록되지 않은 사진(명함 아님, 처리 실패). 스캔이 새로 끝날 때마다 다시 구독해서,
     * 저장소가 한 번만 내보내는 구현이어도 최신 목록을 보여줘요.
     */
    val unrecognized: StateFlow<List<ImportRecord>> =
        cardScanner.state
            .map { (it as? ScanState.Finished)?.finishedAt ?: 0L }
            .distinctUntilChanged()
            .flatMapLatest {
                // 한 번 실패해도 다음 스캔 완료 때 다시 구독하도록 안쪽에서 잡아요.
                cardRepository.observeUnrecognizedImports().catch { emit(emptyList()) }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** "전체 다시 스캔" 확인 다이얼로그. null이면 닫힘. ViewModel에 두어 회전해도 유지돼요. */
    private val _rescanPreview = MutableStateFlow<RescanPreview?>(null)
    val rescanPreview: StateFlow<RescanPreview?> = _rescanPreview.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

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
    fun requestRescan() {
        if (_rescanPreview.value != null || loadingPreview) return
        loadingPreview = true
        viewModelScope.launch {
            val records = runCatchingNonCancellation { cardRepository.allImports() }.getOrDefault(emptyList())
            _rescanPreview.value = RescanPreview.from(records)
            loadingPreview = false
        }
    }

    private var loadingPreview = false

    fun confirmRescan() {
        if (_rescanPreview.value == null) return
        _rescanPreview.value = null
        cardScanner.requestScan(force = true)
        _messages.trySend("전체 다시 스캔을 시작했어요")
    }

    fun dismissRescan() {
        _rescanPreview.value = null
    }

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
