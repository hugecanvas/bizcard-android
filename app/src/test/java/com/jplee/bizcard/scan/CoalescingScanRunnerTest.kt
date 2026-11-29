package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.model.ScanSummary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoalescingScanRunnerTest {

    /** 운영 코드처럼 SupervisorJob 앱 범위 스코프 (테스트 스케줄러 공유) */
    private fun TestScope.appScope() = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))

    @Test
    fun `진행 중에 들어온 요청은 다음 1회로 합치고 force는 OR로 합쳐요`() = runTest {
        val firstGate = CompletableDeferred<Unit>()
        val runs = mutableListOf<Boolean>()
        var active = 0
        var maxActive = 0
        val runner = CoalescingScanRunner(appScope()) { force ->
            runs += force
            active++
            maxActive = maxOf(maxActive, active)
            if (runs.size == 1) firstGate.await()
            active--
            ScanSummary(totalFiles = runs.size)
        }

        val first = runner.submit(force = false)
        runCurrent() // 첫 스캔이 시작되어 게이트에서 멈춰요.
        val second = runner.submit(force = false)
        val third = runner.submit(force = true)
        val fourth = runner.submit(force = false)
        runCurrent()

        assertNotSame(first, second)
        assertSame(second, third)
        assertSame(second, fourth)
        assertEquals(listOf(false), runs) // 두 번째 스캔은 첫 스캔이 끝날 때까지 기다려요.

        firstGate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(false, true), runs)
        assertEquals(1, maxActive)
        assertEquals(1, first.await().totalFiles)
        assertEquals(2, fourth.await().totalFiles)
    }

    @Test
    fun `끝난 뒤의 요청은 새로 실행해요`() = runTest {
        var count = 0
        val runner = CoalescingScanRunner(appScope()) { ScanSummary(totalFiles = ++count) }

        assertEquals(1, runner.run(force = false).totalFiles)
        assertEquals(2, runner.run(force = true).totalFiles)
        assertEquals(2, count)
    }

    @Test
    fun `아직 시작 전인 요청끼리도 하나로 합쳐요`() = runTest {
        val forces = mutableListOf<Boolean>()
        val runner = CoalescingScanRunner(appScope()) { force ->
            forces += force
            ScanSummary()
        }

        val a = runner.submit(force = false)
        val b = runner.submit(force = true)
        assertSame(a, b)
        advanceUntilIdle()

        assertEquals(listOf(true), forces)
    }

    @Test
    fun `스캔이 실패해도 다음 요청은 정상 실행돼요`() = runTest {
        var attempt = 0
        val runner = CoalescingScanRunner(appScope()) {
            attempt++
            if (attempt == 1) throw IllegalStateException("첫 시도 실패")
            ScanSummary(imported = 1)
        }

        val failed = runCatching { runner.run(force = false) }
        assertTrue(failed.exceptionOrNull() is IllegalStateException)
        assertEquals(1, runner.run(force = false).imported)
    }

    @Test
    fun `기다리는 사람이 없는 스캔의 실패도 onError로 남겨요`() = runTest {
        val errors = mutableListOf<Throwable>()
        val runner = CoalescingScanRunner<ScanSummary>(appScope(), onError = { errors += it }) { _: Boolean ->
            throw NoClassDefFoundError("KoreanCardParserKt")
        }

        runner.submit(force = false) // requestScan처럼 결과를 기다리지 않아요.
        advanceUntilIdle()

        assertTrue(errors.single() is NoClassDefFoundError)
    }

    @Test
    fun `취소는 onError로 보내지 않아요`() = runTest {
        val errors = mutableListOf<Throwable>()
        val runner = CoalescingScanRunner<ScanSummary>(appScope(), onError = { errors += it }) { _: Boolean ->
            throw kotlinx.coroutines.CancellationException("취소")
        }

        runner.submit(force = false)
        advanceUntilIdle()

        assertTrue(errors.isEmpty())
    }
}
