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
 * 폴더 목록 읽기 결과.
 * @param complete 하위 폴더까지 빠짐없이 읽었는지. false면 이 목록으로 지운 사진의 기록을 정리하지 않아요.
 */
internal data class FolderListing(val files: List<ScanCandidate>, val complete: Boolean = true)

/**
 * 스캔 한 번의 흐름과 상태 전환 (Android 의존 없음 → JVM 단위 테스트 대상).
 * - 폴더 미지정·권한 없음 → Failed(FOLDER_ACCESS), 폴더 목록 읽기 오류 → Failed(FOLDER_READ)
 *   (목록에서 SecurityException이면 FOLDER_ACCESS), 그 밖의 모든 Throwable → Failed(UNEXPECTED)
 * - 실제로 처리할 파일이 있을 때만 Running(processed, total)을 내보내요. total은 처리할 파일 수예요.
 * - 끝나면 반드시 Finished 또는 Failed예요(취소면 Idle). finally로 Running에 남지 않게 막아요.
 * - 파일 하나를 처리하기 전마다 설정의 폴더가 스캔을 시작한 폴더와 같은지 봐요. 바뀌었으면 그 자리에서
 *   멈추고 그때까지의 결과로 Finished를 내요(남은 파일은 처리·기록하지 않음). 새 폴더는 이어서 들어온
 *   요청([CoalescingScanRunner]가 다음 1회로 합친 것)이 스캔해요.
 * - 폴더를 끝까지 읽고 끝까지 처리한 스캔에서만 이번 목록에 없는 파일의 "명함 아님·처리 실패" 기록을 지워요.
 * - 이번 폴더에 접근할 수 있으면, 남아 있던 FOLDER_ACCESS 실패(또는 다른 폴더에서 난 실패)를 먼저 지워요
 *   (폴더를 고른 직후 이전 실패 배너가 잠깐 보이지 않게).
 */
internal class ScanController(
    private val settings: SettingsRepository,
    private val hasAccess: (folderUri: String) -> Boolean,
    /** 폴더(tree URI 문자열)의 대상 이미지 목록 */
    private val listFiles: suspend (folderUri: String) -> FolderListing,
    private val processor: ScanProcessor,
    private val messageFor: (ScanFailure) -> String,
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (message: String, error: Throwable?) -> Unit = { _, _ -> },
    /** 상태가 바뀔 때마다 불려요 (테스트에서 전환 기록용) */
    private val onState: (ScanState) -> Unit = {},
) {
    private val _state = MutableStateFlow<ScanState>(ScanState.Idle)
    val state: StateFlow<ScanState> = _state.asStateFlow()

    /** 지금 state가 Failed라면 그 실패가 난 폴더(미지정이면 null) */
    private var failedFolder: String? = null

    private fun setState(value: ScanState) {
        _state.value = value
        onState(value)
    }

    suspend fun performScan(force: Boolean): ScanRun {
        var folder: String? = null
        try {
            folder = settings.current().folderUri
            if (folder.isNullOrBlank() || !hasAccess(folder)) return fail(ScanFailure.FOLDER_ACCESS, folder)
            clearStaleFailure(folder)

            val listing = try {
                listFiles(folder)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                log("폴더 권한 없음", e)
                return fail(ScanFailure.FOLDER_ACCESS, folder)
            } catch (e: Throwable) {
                log("폴더 목록 읽기 실패", e)
                return fail(ScanFailure.FOLDER_READ, folder)
            }

            val startedFolder: String = folder
            val isStillCurrent: suspend () -> Boolean = { isCurrentFolder(startedFolder) }
            val plan = processor.plan(listing.files, force)
            val result = if (plan.toProcess.isEmpty()) {
                // 처리할 파일이 없으면 Running을 내보내지 않아요(화면 복귀마다 진행 배너가 깜빡이지 않게).
                ProcessResult(ScanSummary(totalFiles = plan.totalFiles, skipped = plan.skipped), stopped = false)
            } else {
                setState(ScanState.Running(processed = 0, total = plan.toProcess.size))
                processor.processUntil(plan, isStillCurrent) { processed, total ->
                    setState(ScanState.Running(processed = processed, total = total))
                }
            }
            if (result.stopped) log("스캔 중 폴더가 바뀌어 멈췄어요", null)

            // 끝까지 읽고 끝까지 처리했고, 그 사이 폴더도 그대로일 때만 지운 사진의 기록을 정리해요.
            if (!result.stopped && listing.complete && isStillCurrent()) {
                processor.pruneUnrecognized(listing.files.mapTo(HashSet()) { it.key })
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
            setState(ScanState.Finished(result.summary, finishedAt))
            return ScanRun(result.summary, failure = null)
        } catch (e: CancellationException) {
            setState(ScanState.Idle)
            throw e
        } catch (e: Throwable) {
            log("스캔 실패", e)
            return fail(ScanFailure.UNEXPECTED, folder)
        } finally {
            // 어떤 경로로 끝나도 Running에 남지 않게 해요.
            if (_state.value is ScanState.Running) {
                failedFolder = folder
                setState(ScanState.Failed(safeMessage(ScanFailure.UNEXPECTED), ScanFailure.UNEXPECTED))
            }
        }
    }

    /**
     * 이번 폴더에 접근할 수 있음을 확인한 뒤 불러요. 남은 실패가 FOLDER_ACCESS이거나 다른 폴더에서 난 것이면
     * 이미 맞지 않는 안내라서 Idle로 돌려요. 정말 읽을 수 없으면 이어지는 목록 읽기가 다시 실패를 내요.
     * 같은 폴더의 일시적 실패(FOLDER_READ, UNEXPECTED)는 결과가 나올 때까지 그대로 둬요.
     */
    private fun clearStaleFailure(folder: String) {
        val current = _state.value as? ScanState.Failed ?: return
        if (current.kind == ScanFailure.FOLDER_ACCESS || failedFolder != folder) {
            setState(ScanState.Idle)
        }
    }

    /** 설정의 폴더가 아직 [folder]인지. 설정을 읽지 못하면 멈추지 않고 계속해요. */
    private suspend fun isCurrentFolder(folder: String): Boolean = try {
        settings.current().folderUri == folder
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        log("폴더 변경 확인 실패, 스캔을 계속해요", e)
        true
    }

    private fun fail(kind: ScanFailure, folder: String?): ScanRun {
        failedFolder = folder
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
