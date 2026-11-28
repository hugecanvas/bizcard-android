package com.jplee.bizcard.scan

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.jplee.bizcard.R
import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.CardScanner
import com.jplee.bizcard.domain.FolderManager
import com.jplee.bizcard.domain.OcrEngine
import com.jplee.bizcard.domain.SettingsRepository
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * 폴더 스캔 → OCR → 파싱 → 저장 파이프라인.
 * - 앱 범위 코루틴에서 돌고, 동시 스캔은 1개만 (진행 중 요청은 합쳐요: [CoalescingScanRunner])
 * - 파일별 처리 규칙/명함 아님 판정은 [ScanProcessor] / [ScanRules]
 */
internal class DefaultCardScanner(
    context: Context,
    private val settingsRepository: SettingsRepository,
    private val folderManager: FolderManager,
    cardRepository: CardRepository,
    cardParser: CardParser,
    ocrEngine: OcrEngine,
    imageStore: CardImages = CardImageStore(context),
) : CardScanner {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lister = DocumentTreeLister(appContext)

    private val _state = MutableStateFlow<ScanState>(ScanState.Idle)
    override val state: StateFlow<ScanState> = _state.asStateFlow()

    private val processor = ScanProcessor(
        cardRepository = cardRepository,
        cardParser = cardParser,
        images = imageStore,
        recognize = { uri -> ocrEngine.recognize(Uri.parse(uri)) },
        log = { message, error -> Log.w(TAG, message, error) },
    )

    private val runner = CoalescingScanRunner(scope) { force -> performScan(force) }

    override suspend fun scanNow(force: Boolean): ScanSummary = runner.run(force)

    override fun requestScan(force: Boolean) {
        // 결과는 state로 전달돼요. 실패도 performScan 안에서 state로 바꿔 두므로 여기서는 기다리지 않아요.
        runner.submit(force)
    }

    override suspend fun reprocess(cardId: Long): Boolean = withContext(Dispatchers.IO) {
        processor.reprocess(cardId)
    }

    override fun schedulePeriodicScan() {
        try {
            val request = PeriodicWorkRequestBuilder<ScanWorker>(PERIODIC_MINUTES, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(appContext)
                .enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        } catch (e: Exception) {
            Log.w(TAG, "주기 스캔 등록 실패", e)
        }
    }

    private suspend fun performScan(force: Boolean): ScanSummary {
        try {
            val folder = settingsRepository.current().folderUri
            if (folder.isNullOrBlank() || !folderManager.hasAccess(folder)) {
                return fail(R.string.scan_error_folder_access)
            }
            _state.value = ScanState.Running(processed = 0, total = 0)

            val files = try {
                lister.listImages(Uri.parse(folder))
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                Log.w(TAG, "폴더 권한 없음", e)
                return fail(R.string.scan_error_folder_access)
            } catch (e: Exception) {
                Log.w(TAG, "폴더 목록 읽기 실패", e)
                return fail(R.string.scan_error_folder_read)
            }
            _state.value = ScanState.Running(processed = 0, total = files.size)

            val summary = processor.processAll(files, force) { processed, total ->
                _state.value = ScanState.Running(processed = processed, total = total)
            }
            val finishedAt = System.currentTimeMillis()
            try {
                settingsRepository.setLastScanAt(finishedAt)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "마지막 스캔 시각 저장 실패", e)
            }
            _state.value = ScanState.Finished(summary, finishedAt)
            return summary
        } catch (e: CancellationException) {
            _state.value = ScanState.Idle
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "스캔 실패", e)
            return fail(R.string.scan_error_unexpected)
        }
    }

    private fun fail(messageRes: Int): ScanSummary {
        _state.value = ScanState.Failed(appContext.getString(messageRes))
        return ScanSummary()
    }

    companion object {
        private const val TAG = "BizCardScan"
        const val PERIODIC_WORK_NAME = "bizcard-periodic-scan"
        private const val PERIODIC_MINUTES = 15L
    }
}
