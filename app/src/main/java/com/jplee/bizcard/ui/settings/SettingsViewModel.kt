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
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.SortOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 설정 화면에 보여줄 폴더 정보 */
data class FolderInfo(val folderUri: String?, val name: String?)

class SettingsViewModel(
    settingsRepository: SettingsRepository,
    cardRepository: CardRepository,
    private val folderManager: FolderManager,
    private val cardScanner: CardScanner,
) : ViewModel() {

    val settings: StateFlow<AppSettings?> =
        settingsRepository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val folder: StateFlow<FolderInfo?> =
        settingsRepository.settings
            .map { it.folderUri }
            .distinctUntilChanged()
            .map { uri -> FolderInfo(uri, folderManager.displayName(uri)) }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val cardCount: StateFlow<Int?> =
        cardRepository.observeCards("", SortOrder.NAME)
            .map { it.size }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val scanState: StateFlow<ScanState> = cardScanner.state

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    fun changeFolder(uri: Uri) {
        viewModelScope.launch {
            try {
                folderManager.setFolder(uri)
                cardScanner.requestScan()
                _messages.send("명함 사진 폴더를 바꿨어요. 새 폴더를 확인하고 있어요.")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _messages.send("폴더 권한을 얻지 못했어요. 다른 폴더를 선택해 주세요.")
            }
        }
    }

    fun rescanAll() {
        cardScanner.requestScan(force = true)
        _messages.trySend("전체 다시 스캔을 시작했어요")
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
