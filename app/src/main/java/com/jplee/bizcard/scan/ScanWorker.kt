package com.jplee.bizcard.scan

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.jplee.bizcard.BizCardApplication
import kotlin.coroutines.cancellation.CancellationException

/** WorkManager 15분 주기 스캔. 앱이 떠 있지 않아도 새 명함 사진을 등록해요. */
class ScanWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        val app = applicationContext as BizCardApplication
        app.container.cardScanner.scanNow()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "주기 스캔 실패, 다시 시도해요", e)
        Result.retry()
    }

    private companion object {
        const val TAG = "BizCardScan"
    }
}
