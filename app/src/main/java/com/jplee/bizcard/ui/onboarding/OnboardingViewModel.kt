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
import kotlinx.coroutines.CancellationException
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

    fun onFolderPicked(uri: Uri) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            try {
                folderManager.setFolder(uri)
                cardScanner.requestScan()
                _events.send(OnboardingEvent.FolderReady)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.send(OnboardingEvent.Message("폴더 권한을 얻지 못했어요. 다른 폴더를 선택해 주세요."))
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
