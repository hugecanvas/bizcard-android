package com.jplee.bizcard.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.SettingsRepository
import com.jplee.bizcard.ui.navigation.Routes
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn

/**
 * 시작 화면을 한 번만 정해요. 설정을 읽는 동안에는 null(빈 화면)이에요.
 * ViewModel이라 화면 회전 후에도 같은 시작 화면을 유지해요.
 */
class RootViewModel(settingsRepository: SettingsRepository, cards: CardRepository) : ViewModel() {

    val startRoute: StateFlow<String?> = flow {
        val folder = settingsRepository.settings.first().folderUri
        // 새 기기에서 사진 폴더를 고르기 전에도 복원한 명함을 계속 볼 수 있다.
        emit(if (folder == null && cards.cardCount() > 0) Routes.CARDS else Routes.startRoute(folder))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { RootViewModel(container.settingsRepository, container.cardRepository) }
        }
    }
}
