package com.jplee.bizcard.scan

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.jplee.bizcard.BizCardApplication
import com.jplee.bizcard.domain.model.ScanState
import kotlin.coroutines.cancellation.CancellationException

/**
 * WorkManager 15분 주기 스캔. 앱이 떠 있지 않아도 새 명함 사진을 등록해요.
 * 결과([ScanRules.workerDecision]):
 * - 폴더 권한 없음/폴더 없음(FOLDER_ACCESS) → failure: 사용자가 폴더를 다시 지정해야 하므로 백오프 재시도를 하지 않아요.
 *   주기 작업은 failure여도 WorkManager가 다음 주기로 다시 잡아요(WorkerWrapper가 주기 작업이면 resetPeriodic).
 * - 폴더 읽기 오류(FOLDER_READ)·예상 못 한 오류(UNEXPECTED) → retry (백오프)
 * - 그 밖 → success
 */
class ScanWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        val scanner = (applicationContext as BizCardApplication).container.cardScanner
        val failure = if (scanner is DefaultCardScanner) {
            scanner.scanWithResult(force = false).failure
        } else {
            scanner.scanNow()
            (scanner.state.value as? ScanState.Failed)?.kind
        }
        when (ScanRules.workerDecision(failure)) {
            ScanRules.WorkerDecision.SUCCESS -> Result.success()
            ScanRules.WorkerDecision.RETRY -> Result.retry()
            ScanRules.WorkerDecision.FAILURE -> Result.failure()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Log.w(TAG, "주기 스캔 실패, 다시 시도해요", e)
        Result.retry()
    }

    private companion object {
        const val TAG = "BizCardScan"
    }
}
