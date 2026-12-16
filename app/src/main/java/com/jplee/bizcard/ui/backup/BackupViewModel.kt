package com.jplee.bizcard.ui.backup

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jplee.bizcard.data.CardImageFiles
import com.jplee.bizcard.data.DataModule
import com.jplee.bizcard.data.backup.BackupCounts
import com.jplee.bizcard.data.backup.BackupTooLarge
import com.jplee.bizcard.data.backup.CardBackups
import com.jplee.bizcard.data.backup.EmptyLibrary
import com.jplee.bizcard.data.backup.InvalidBackup
import com.jplee.bizcard.data.backup.MissingPhoto
import com.jplee.bizcard.data.backup.RestorePreview
import com.jplee.bizcard.data.backup.TransferFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal sealed interface BackupState {
    data object Idle : BackupState
    data class Password(val source: Uri?) : BackupState
    data class Working(val message: String, val done: Int = 0, val total: Int = 0) : BackupState
    data class SaveAs(val name: String, val counts: BackupCounts) : BackupState
    data class Confirm(val counts: BackupCounts) : BackupState
    data class Result(val title: String, val message: String, val restored: Boolean = false) : BackupState
}

/** 비밀번호와 명함을 SavedState/Bundle에 저장하지 않는다. 화면 회전 중에는 작업을 이어 간다. */
internal class BackupViewModel(private val app: Context) : ViewModel() {
    private val workDir by lazy { TransferFiles.folder(app.cacheDir) }
    private val backups by lazy {
        CardBackups(DataModule.database(app), File(app.filesDir, CardImageFiles.DIR_NAME), workDir)
    }
    private val current = MutableStateFlow<BackupState>(BackupState.Idle)
    val state = current.asStateFlow()

    private var task: Job? = null
    private var prepared: File? = null
    private var preview: RestorePreview? = null

    fun askPassword(source: Uri?) {
        if (current.value == BackupState.Idle) current.value = BackupState.Password(source)
    }

    fun prepare(password: CharArray) {
        val request = current.value as? BackupState.Password ?: return
        val source = request.source
        val message = if (source == null) "백업 파일을 만드는 중" else "백업 파일을 확인하는 중"
        runTask(message) {
            try {
                if (!workDir.isDirectory && !workDir.mkdirs()) throw IOException()
                val progress = { done: Int, total: Int ->
                    current.value = BackupState.Working(message, done, total)
                }
                if (source == null) {
                    val file = File.createTempFile("export-", ".tmp", workDir)
                    prepared = file
                    val counts = file.outputStream().buffered().use { backups.export(it, password, progress) }
                    val date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                    BackupState.SaveAs("명함서랍-$date.bizcard", counts)
                } else {
                    val input = app.contentResolver.openInputStream(source) ?: throw IOException()
                    input.buffered().use { preview = backups.preview(it, password, progress) }
                    BackupState.Confirm(checkNotNull(preview).counts)
                }
            } finally {
                password.fill('\u0000')
            }
        }
    }

    fun save(destination: Uri?) {
        val pending = current.value as? BackupState.SaveAs ?: return
        if (destination == null) return cancel()
        runTask("선택한 위치에 저장하는 중") {
            val file = checkNotNull(prepared)
            try {
                file.inputStream().use { input ->
                    val output = app.contentResolver.openOutputStream(destination, "wt") ?: throw IOException()
                    output.use {
                        if (input.copyTo(it) != file.length()) throw IOException()
                    }
                }
                BackupState.Result("백업 완료", "${pending.counts.label}을 저장했어요. 복원할 때 방금 정한 비밀번호가 필요해요.")
            } finally {
                discard()
            }
        }
    }

    fun restore() {
        if (current.value !is BackupState.Confirm) return
        runTask("명함과 사진을 복원하는 중") {
            val counts = backups.restore(checkNotNull(preview))
            preview = null
            val message = buildString {
                append("명함 ${counts.added}장을 추가했어요.")
                if (counts.archived > 0) append("\n병합 보관본 ${counts.archived}장을 추가했어요.")
                if (counts.repaired > 0) append("\n누락된 사진 ${counts.repaired}장을 복원했어요.")
                if (counts.skipped > 0) append("\n기존 명함 ${counts.skipped}장은 그대로 두었어요.")
            }
            BackupState.Result("복원 완료", message, restored = true)
        }
    }

    fun pickerFailed() {
        runTask("정리하는 중") {
            discard()
            BackupState.Result("파일 선택 오류", "시스템 파일 선택기를 열 수 없어요. 파일 앱을 확인해 주세요.")
        }
    }

    fun cancel() {
        if (current.value is BackupState.Working) return
        if (current.value is BackupState.Confirm || current.value is BackupState.SaveAs) {
            runTask("임시 파일을 지우는 중") {
                discard()
                BackupState.Idle
            }
        } else current.value = BackupState.Idle
    }

    private fun runTask(message: String, block: suspend () -> BackupState) {
        current.value = BackupState.Working(message)
        task = viewModelScope.launch(Dispatchers.IO) {
            try {
                current.value = block()
            } catch (error: CancellationException) {
                discard()
                throw error
            } catch (error: Throwable) {
                discard()
                val reason = when (error) {
                    is EmptyLibrary -> "백업할 명함이 없어요."
                    is MissingPhoto -> "앱에 저장된 사진을 찾지 못했어요. 사진이 없는 명함을 다시 인식한 뒤 백업해 주세요."
                    is BackupTooLarge -> "명함이나 사진이 백업 가능한 크기를 초과했어요."
                    is InvalidBackup, is EOFException, is GeneralSecurityException ->
                        "비밀번호가 다르거나 올바른 명함서랍 백업 파일이 아니에요. 파일과 비밀번호를 확인해 주세요."
                    else -> "파일에 접근할 수 없거나 저장 공간이 부족해요. 위치와 여유 공간을 확인한 뒤 다시 시도해 주세요."
                }
                current.value = BackupState.Result("작업을 완료하지 못했어요", reason)
            }
        }
    }

    private fun discard() {
        prepared?.delete()
        prepared = null
        preview?.close()
        preview = null
    }

    override fun onCleared() {
        task?.invokeOnCompletion { discard() }
    }
}

internal val BackupCounts.label: String get() =
    if (archived == 0) "명함 ${cards}장과 사진 ${photos}장"
    else "명함 ${cards}장, 병합 보관본 ${archived}장과 사진 ${photos}장"
