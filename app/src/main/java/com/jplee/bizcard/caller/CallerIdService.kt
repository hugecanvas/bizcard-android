package com.jplee.bizcard.caller

import android.content.Context
import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.annotation.RequiresApi
import com.jplee.bizcard.BizCardApplication
import com.jplee.bizcard.data.DataModule
import com.jplee.bizcard.domain.CallerId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 수신을 허용하는 응답은 설정, DB, 알림 작업보다 항상 먼저 보낸다. */
@RequiresApi(Build.VERSION_CODES.Q)
class CallerIdService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        if (callDetails.callDirection != Call.Details.DIRECTION_INCOMING) return
        respondToCall(callDetails, CallResponse.Builder().build())
        val number = callDetails.handle?.takeIf { it.scheme == "tel" }?.schemeSpecificPart
        IncomingCaller.receive(application as BizCardApplication, number)
    }
}

/**
 * 응답 직후 시스템이 서비스를 해제할 수 있다. 앱 컨텍스트로 짧게 조회하고
 * 새 수신 또는 옵션 해제 시 이전 작업과 이전 알림을 함께 취소한다.
 */
internal object IncomingCaller {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pending: Job? = null

    fun clear(app: Context) {
        pending?.cancel()
        pending = null
        CallerNotifications.cancel(app)
    }

    fun receive(app: BizCardApplication, number: String?) {
        clear(app)
        if (number.isNullOrBlank()) return
        pending = scope.launch {
            try {
                withTimeoutOrNull(2_500L) {
                    val settings = app.container.settingsRepository
                    if (!settings.current().callerIdEnabled || !CallerAccess.read(app).ready) return@withTimeoutOrNull
                    val label = withContext(Dispatchers.IO) {
                        CallerId.lookup(number, DataModule.database(app).cardDao()::callerCandidates)
                    } ?: return@withTimeoutOrNull
                    if (settings.current().callerIdEnabled && CallerAccess.read(app).ready) {
                        CallerNotifications.show(app, label)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 조회 실패나 권한 변경 시 알리지 않는다. 전화번호와 명함 내용은 로그에 남기지 않는다.
            }
        }
    }
}
