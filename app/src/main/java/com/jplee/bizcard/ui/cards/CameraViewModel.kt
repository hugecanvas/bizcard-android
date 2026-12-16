package com.jplee.bizcard.ui.cards

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.scan.CameraStorage
import com.jplee.bizcard.scan.DocumentKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal sealed interface CameraState {
    data object Idle : CameraState
    data object Waiting : CameraState
    data class Take(val output: Uri) : CameraState
    data class ChooseFolder(val initial: Uri?, val name: String?) : CameraState
    class Busy(val message: String, val saved: Boolean = false) : CameraState
    data class Notice(val message: String) : CameraState
    data class Retry(val folder: String?) : CameraState
    data class OpenCard(val id: Long) : CameraState
}

internal class CameraViewModel(
    context: Context,
    private val container: AppContainer,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val storage = CameraStorage(context.applicationContext)
    private val state = MutableStateFlow<CameraState>(CameraState.Idle)
    val ui = state.asStateFlow()

    // 카메라가 떠 있는 동안 Android가 앱 프로세스를 다시 만들 수 있어요.
    private var active: String?
        get() = saved["activePhoto"]
        set(value) { saved["activePhoto"] = value }

    init {
        if (active != null) {
            state.value = CameraState.Waiting
        } else {
            viewModelScope.launch {
                val pending = withContext(Dispatchers.IO) { storage.pending() }
                if (pending != null && state.value == CameraState.Idle) work { offerRetry() }
            }
        }
    }

    fun dismiss() { state.value = CameraState.Idle }
    fun launched() { state.value = CameraState.Waiting }

    fun start() {
        if (state.value != CameraState.Idle) return
        work {
            if (storage.pending() != null) offerRetry() else checkFolder()
        }
    }

    fun retry() = work { checkFolder() }

    fun discard() = work {
        if (storage.pending()?.delete() == false) error("delete")
        dismiss()
    }

    fun folderResult(uri: Uri?) {
        if (uri == null) return dismiss()
        work { checkFolder(uri) }
    }

    private suspend fun checkFolder(selected: Uri? = null) {
        val current = container.settingsRepository.current().folderUri?.takeIf { it.isNotBlank() }
        if (selected != null) {
            if (current != null && current != selected.toString()) {
                state.value = CameraState.Notice("지정된 명함 사진 폴더와 달라요. 저장 위치는 설정에서 변경할 수 있어요.")
                return
            }
            container.folderManager.setFolder(selected)
        }
        val tree = selected ?: current?.let(Uri::parse)
        if (tree == null || !storage.canSave(tree)) {
            state.value = if (selected == null) {
                CameraState.ChooseFolder(
                    tree?.let { runCatching { CameraStorage.root(it) }.getOrNull() },
                    container.folderManager.displayName(current),
                )
            } else {
                CameraState.Notice("이 폴더에 사진을 저장할 수 없어요. 설정에서 쓰기 가능한 명함 사진 폴더를 선택해 주세요.")
            }
            return
        }
        val pending = storage.pending()
        if (pending != null) {
            storeAndScan(tree, pending, retry = true)
        } else {
            val (name, output) = storage.prepare()
            withContext(Dispatchers.Main.immediate) {
                active = name
                saved["photoFolder"] = tree.toString()
                state.value = CameraState.Take(output)
            }
        }
    }

    fun cameraResult(confirmed: Boolean, unavailable: Boolean = false) {
        val name = active ?: return dismiss()
        val folder = saved.get<String>("photoFolder")
        active = null
        saved.remove<String>("photoFolder")
        work("촬영한 사진을 확인할 수 없어요. 다시 촬영해 주세요.") {
            if (!confirmed) {
                storage.cancel(name)
                state.value = if (unavailable) CameraState.Notice("기본 카메라 앱을 실행할 수 없어요.") else CameraState.Idle
                return@work
            }
            val photo = storage.confirm(name)
            if (folder == null || folder != container.settingsRepository.current().folderUri) {
                offerRetry()
            } else {
                storeAndScan(Uri.parse(folder), photo, retry = false)
            }
        }
    }

    private suspend fun storeAndScan(tree: Uri, photo: File, retry: Boolean) {
        state.value = CameraState.Busy("명함 사진 폴더에 원본을 저장하고 있어요.")
        val uri = storage.save(tree, photo, retry)
        // 화면 복귀·백그라운드 감시와 동일한 경로로 처리해 한 파일이 두 번 등록되지 않게 해요.
        val scanning = CameraState.Busy("원본을 저장했어요. 명함을 인식하고 있어요.", saved = true)
        state.value = scanning
        val id = try {
            container.cardScanner.scanNow()
            DocumentKeys.normalize(uri.toString())?.let { container.cardRepository.findImport(it)?.cardId }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        state.compareAndSet(scanning, id?.let { CameraState.OpenCard(it) } ?: CameraState.Notice(
            "명함 사진 폴더에 원본을 저장했어요. 명함으로 등록되지 않아 사진을 확인해 주세요.",
        ))
    }

    private suspend fun offerRetry() {
        val name = runCatching {
            container.folderManager.displayName(container.settingsRepository.current().folderUri)
        }.getOrNull()
        state.value = CameraState.Retry(name)
    }

    private fun work(
        message: String = "명함 사진 폴더와 저장 공간을 확인한 뒤 다시 시도해 주세요.",
        block: suspend () -> Unit,
    ) {
        state.value = CameraState.Busy("촬영을 준비하고 있어요.")
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (storage.pending() != null) offerRetry() else state.value = CameraState.Notice(message)
            }
        }
    }
}
