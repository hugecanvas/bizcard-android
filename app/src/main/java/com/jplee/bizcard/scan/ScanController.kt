package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.SettingsRepository
import com.jplee.bizcard.domain.model.ScanFailure
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.coroutines.cancellation.CancellationException

/** 스캔 한 번의 결과: 요약 + 실패 종류(성공이면 null). 주기 워커가 결과를 정할 때 써요. */
internal data class ScanRun(val summary: ScanSummary, val failure: ScanFailure?)

/**
 * 스캔 한 번의 흐름과 상태 전환 (Android 의존 없음 → JVM 단위 테스트 대상).
 * - 폴더 미지정·권한 없음 → Failed(FOLDER_ACCESS), 폴더 목록 읽기 오류 → Failed(FOLDER_READ)
 *   (목록에서 SecurityException이면 FOLDER_ACCESS), 그 밖의 모든 Throwable → Failed(UNEXPECTED)
 * - 실제로 처리할 파일이 있을 때만 Running(processed, total)을 내보내요. total은 처리할 파일 수예요.
 * - 끝나면 반드시 Finished 또는 Failed예요(취소면 Idle). finally로 Running에 남지 않게 막아요.
 */
internal class ScanController(
    private val settings: SettingsRepository,
    private val hasAccess: (folderUri: String) -> Boolean,
    /** 폴더(tree URI 문자열)의 대상 이미지 목록 */
    private val listFiles: suspend (folderUri: String) -> List<ScanCandidate>,
    private val processor: ScanProcessor,
    private val messageFor: (ScanFailure) -> String,
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (message: String, error: Throwable?) -> Unit = { _, _ -> },
    /** 상태가 바뀔 때마다 불려요 (테스트에서 전환 기록용) */
    private val onState: (ScanState) -> Unit = {},
) {
    private val _state = MutableStateFlow<ScanState>(ScanState.Idle)
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private fun setState(value: ScanState) {
        _state.value = value
        onState(value)
    }

    suspend fun performScan(force: Boolean): ScanRun {
        try {
            val folder = settings.current().folderUri
            if (folder.isNullOrBlank() || !hasAccess(folder)) return fail(ScanFailure.FOLDER_ACCESS)

            val files = try {
                listFiles(folder)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                log("폴더 권한 없음", e)
                return fail(ScanFailure.FOLDER_ACCESS)
            } catch (e: Throwable) {
                log("폴더 목록 읽기 실패", e)
                return fail(ScanFailure.FOLDER_READ)
            }

            val plan = processor.plan(files, force)
            val summary = if (plan.toProcess.isEmpty()) {
                // 처리할 파일이 없으면 Running을 내보내지 않아요(화면 복귀마다 진행 배너가 깜빡이지 않게).
                ScanSummary(totalFiles = plan.totalFiles, skipped = plan.skipped)
            } else {
                setState(ScanState.Running(processed = 0, total = plan.toProcess.size))
                processor.process(plan) { processed, total ->
                    setState(ScanState.Running(processed = processed, total = total))
                }
            }

            processor.cleanupOrphanImages()
            val finishedAt = now()
            try {
                settings.setLastScanAt(finishedAt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                log("마지막 스캔 시각 저장 실패", e)
            }
            setState(ScanState.Finished(summary, finishedAt))
            return ScanRun(summary, failure = null)
        } catch (e: CancellationException) {
            setState(ScanState.Idle)
            throw e
        } catch (e: Throwable) {
            log("스캔 실패", e)
            return fail(ScanFailure.UNEXPECTED)
        } finally {
            // 어떤 경로로 끝나도 Running에 남지 않게 해요.
            if (_state.value is ScanState.Running) {
                setState(ScanState.Failed(safeMessage(ScanFailure.UNEXPECTED), ScanFailure.UNEXPECTED))
            }
        }
    }

    private fun fail(kind: ScanFailure): ScanRun {
        setState(ScanState.Failed(safeMessage(kind), kind))
        return ScanRun(ScanSummary(), failure = kind)
    }

    private fun safeMessage(kind: ScanFailure): String = try {
        messageFor(kind)
    } catch (e: Throwable) {
        // 문구를 못 만들어도 상태 전환은 막히지 않게 해요.
        FALLBACK_MESSAGE
    }

    private companion object {
        const val FALLBACK_MESSAGE = "명함을 스캔하지 못했어요."
    }
}
