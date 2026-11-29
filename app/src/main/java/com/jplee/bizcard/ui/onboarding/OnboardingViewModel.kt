package com.jplee.bizcard.ui.onboarding

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.CardScanner
import com.jplee.bizcard.domain.FolderManager
import com.jplee.bizcard.ui.common.FolderChange
import com.jplee.bizcard.ui.common.FolderChangeResult
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

sealed interface OnboardingEvent {
    data object FolderReady : OnboardingEvent
    data class Message(val text: String) : OnboardingEvent
}

class OnboardingViewModel(
    private val folderManager: FolderManager,
    private val cardScanner: CardScanner,
) : ViewModel() {

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _events = Channel<OnboardingEvent>(Channel.BUFFERED)
    val events: Flow<OnboardingEvent> = _events.receiveAsFlow()

    fun onFolderPicked(uri: Uri) = applyFolder { folderManager.setFolder(uri) }

    /** setFolder가 예외 없이 끝났을 때만 스캔을 시작하고 목록으로 넘어가요. 실패하면 온보딩에 남아 다시 고르게 해요. */
    internal fun applyFolder(setFolder: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            try {
                when (val result = FolderChange.run(setFolder)) {
                    FolderChangeResult.Success -> {
                        cardScanner.requestScan()
                        _events.send(OnboardingEvent.FolderReady)
                    }
                    is FolderChangeResult.Failure -> _events.send(
                        OnboardingEvent.Message(FolderChange.failureMessage(result.reason, keepsPrevious = false)),
                    )
                }
            } finally {
                _busy.value = false
            }
        }
    }

    fun onPickCancelled() {
        _events.trySend(OnboardingEvent.Message("명함 사진 폴더를 선택해야 시작할 수 있어요"))
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { OnboardingViewModel(container.folderManager, container.cardScanner) }
        }
    }
}
