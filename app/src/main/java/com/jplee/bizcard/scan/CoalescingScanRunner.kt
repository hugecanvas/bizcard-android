package com.jplee.bizcard.scan

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * 스캔 요청을 합쳐서 실행해요.
 * - [Mutex]로 스캔은 동시에 하나만 돌아요.
 * - 스캔이 도는 동안 들어온 요청은 "다음 1회"로 합쳐요. (진행 중인 스캔이 이미 폴더 목록을 읽었을 수
 *   있으니, 그 뒤에 들어온 새 사진도 빠지지 않도록 한 번 더 돌려요.) force는 OR로 합쳐요.
 * - 실제 스캔은 [scope](앱 범위)에서 돌아서, 기다리던 호출자가 취소돼도 스캔은 끝까지 진행돼요.
 * - 스캔이 실패하면(취소 제외) [onError]로 알려요. 화면 경로(requestScan)는 결과를 기다리지 않으므로
 *   여기서 로그를 남기지 않으면 실패가 어디에도 남지 않아요.
 */
internal class CoalescingScanRunner<T>(
    private val scope: CoroutineScope,
    private val onError: (Throwable) -> Unit = {},
    private val block: suspend (force: Boolean) -> T,
) {
    private val mutex = Mutex()
    private val lock = Any()

    /** 아직 시작 전(잠금 대기 중)인 다음 스캔. 새 요청은 여기에 합쳐져요. */
    private var queued: Deferred<T>? = null
    private var queuedForce = false

    fun submit(force: Boolean): Deferred<T> = synchronized(lock) {
        queued?.let { pending ->
            queuedForce = queuedForce || force
            return pending
        }
        queuedForce = force
        val next = scope.async(start = CoroutineStart.LAZY) {
            mutex.withLock {
                // 잠금을 얻은 순간 이 스캔이 대기열을 비우고, 그때까지 합쳐진 force 값을 가져가요.
                val runForce = synchronized(lock) {
                    queued = null
                    queuedForce
                }
                try {
                    block(runForce)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    runCatching { onError(e) }
                    throw e
                }
            }
        }
        queued = next
        next.start()
        next
    }

    suspend fun run(force: Boolean): T = submit(force).await()
}
