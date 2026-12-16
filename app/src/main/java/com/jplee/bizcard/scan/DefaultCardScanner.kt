package com.jplee.bizcard.scan

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.sync.withLock
import android.provider.DocumentsContract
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
import com.jplee.bizcard.domain.model.RecheckState
import com.jplee.bizcard.domain.model.ScanFailure
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * 폴더 스캔 → OCR → 파싱 → 저장 파이프라인 (Android 연결 부분).
 * - 앱 범위 코루틴에서 돌고, 동시 스캔은 1개만 (진행 중 요청은 합쳐요: [CoalescingScanRunner])
 * - 스캔 흐름·상태 전환은 [ScanController], 파일별 처리 규칙은 [ScanProcessor] / [ScanRules]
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

    private val processor = ScanProcessor(
        cardRepository = cardRepository,
        cardParser = cardParser,
        images = imageStore,
        // ML Kit 엔진이면 같은 비트맵으로 2단계(중국어 후보)까지, 다른 엔진이면 한 번 인식만 해요.
        ocr = (ocrEngine as? MlKitOcrEngine)?.staged ?: SinglePassOcr { uri -> ocrEngine.recognize(Uri.parse(uri)) },
        resolveOriginal = { key -> originalUriFor(key) },
        log = { message, error -> Log.w(TAG, message, error) },
        info = { message -> Log.i(TAG, message) },
    )

    private val controller = ScanController(
        settings = settingsRepository,
        hasAccess = { folder -> folderManager.hasAccess(folder) },
        listFiles = { folder ->
            CameraStorage.folderLock.withLock { lister.listImages(Uri.parse(folder)) }
        },
        processor = processor,
        messageFor = ::messageFor,
        log = { message, error -> Log.w(TAG, message, error) },
    )

    /** 파서 규칙이 바뀌었을 때 기존 명함을 한 번 정리해요(v1.1). 첫 스캔 전에, 스캔과 겹치지 않게 돌아요. */
    private val refresher = ExistingCardRefresher(
        cardRepository = cardRepository,
        settings = settingsRepository,
        parser = cardParser,
        log = { message, error -> if (error == null) Log.i(TAG, message) else Log.w(TAG, message, error) },
    )

    private val runner = CoalescingScanRunner(
        scope = scope,
        onError = { error -> Log.e(TAG, "스캔 실행 실패", error) },
        block = { force ->
            // 스캔 잠금 안에서 돌아서 정리와 스캔이 동시에 돌지 않아요. 두 번째 스캔부터는 바로 돌아와요.
            refresher.runOnce()
            controller.performScan(force)
        },
    )

    /** 저장된 명함 다시 확인(v1.2). 사용자가 시작할 때만 돌아요. */
    private val rechecker = CardRechecker(
        scope = scope,
        cards = cardRepository,
        recheck = { id -> processor.recheck(id) },
        prepare = { refresher.runOnce() },
        log = { message, error -> Log.w(TAG, message, error) },
    )

    override val recheckState: StateFlow<RecheckState> = rechecker.state

    override fun startRecheck() = rechecker.start()

    override fun stopRecheck() = rechecker.stop()

    override val state: StateFlow<ScanState> = controller.state

    override suspend fun scanNow(force: Boolean): ScanSummary = runner.run(force).summary

    /** 주기 워커용: 요약과 실패 종류를 함께 돌려줘요. */
    suspend fun scanWithResult(force: Boolean = false): ScanRun = runner.run(force)

    override fun requestScan(force: Boolean) {
        // 결과는 state로 전달돼요. 실패는 ScanController가 state로 바꾸고, 그래도 새는 예외는 runner가 로그로 남겨요.
        runner.submit(force)
    }

    override suspend fun reprocess(cardId: Long): Boolean = withContext(Dispatchers.IO) {
        // 앱을 켜자마자 다시 인식하면 기존 명함 정리와 같은 명함을 동시에 고칠 수 있어, 정리가 끝난 뒤에 해요.
        refresher.runOnce()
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

    private fun messageFor(kind: ScanFailure): String = appContext.getString(
        when (kind) {
            ScanFailure.FOLDER_ACCESS -> R.string.scan_error_folder_access
            ScanFailure.FOLDER_READ -> R.string.scan_error_folder_read
            ScanFailure.UNEXPECTED -> R.string.scan_error_unexpected
        },
    )

    /**
     * 정규화 키 → 현재 폴더에서 열 수 있는 원본 URI. 폴더 권한이 없거나, 다른 저장소이거나,
     * 원본이 지금 폴더 밖이거나 지워졌으면 null이에요(그때는 사본으로 다시 인식해요).
     */
    private suspend fun originalUriFor(key: String): String? {
        val folder = settingsRepository.current().folderUri
        if (folder.isNullOrBlank() || !folderManager.hasAccess(folder)) return null
        val treeUri = Uri.parse(folder)
        val authority = DocumentKeys.authorityOf(key) ?: return null
        if (authority != treeUri.authority) return null
        val documentId = DocumentKeys.documentIdOf(key) ?: return null
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        // 트리 밖 문서면 제공자가 SecurityException을 던져요. 지워졌으면 결과가 비어 있어요.
        val exists = try {
            appContext.contentResolver
                .query(documentUri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
                ?.use { it.moveToFirst() } == true
        } catch (e: Exception) {
            false
        }
        return if (exists) documentUri.toString() else null
    }

    companion object {
        private const val TAG = "BizCardScan"
        const val PERIODIC_WORK_NAME = "bizcard-periodic-scan"
        private const val PERIODIC_MINUTES = 15L
    }
}
