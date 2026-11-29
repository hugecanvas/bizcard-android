package com.jplee.bizcard.ui.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class FolderChangeTest {

    @Test
    fun `예외 없이 끝나면 성공`() = runTest {
        assertEquals(FolderChangeResult.Success, FolderChange.run { })
    }

    @Test
    fun `예외 종류에 따라 실패 사유를 나눈다`() = runTest {
        assertEquals(FolderChangeResult.Failure(FolderFailure.PERMISSION), FolderChange.run { throw SecurityException("no") })
        assertEquals(FolderChangeResult.Failure(FolderFailure.SAVE), FolderChange.run { throw IOException("disk") })
        assertEquals(FolderChangeResult.Failure(FolderFailure.UNKNOWN), FolderChange.run { throw IllegalStateException() })
        // Error도 앱을 끝내지 않고 실패로 바꿔요.
        assertEquals(FolderChangeResult.Failure(FolderFailure.UNKNOWN), FolderChange.run { throw NoClassDefFoundError("x") })
    }

    @Test
    fun `취소는 그대로 전파한다`() = runTest {
        try {
            FolderChange.run { throw CancellationException("cancel") }
            fail("취소가 전파되지 않았어요")
        } catch (_: CancellationException) {
            // 기대한 동작
        }
    }

    @Test
    fun `기존 폴더가 있는 화면은 기존 폴더 유지를 알린다`() {
        val settings = FolderChange.failureMessage(FolderFailure.PERMISSION, keepsPrevious = true)
        assertTrue(settings.contains("기존 폴더를 그대로 써요"))
        val onboarding = FolderChange.failureMessage(FolderFailure.PERMISSION, keepsPrevious = false)
        assertFalse(onboarding.contains("기존 폴더"))
        assertTrue(onboarding.contains("다른 폴더를 선택해 주세요"))
    }

    @Test
    fun `runCatchingNonCancellation은 Error를 잡고 취소는 전파한다`() = runTest {
        assertTrue(runCatchingNonCancellation { throw ExceptionInInitializerError("x") }.isFailure)
        assertEquals(3, runCatchingNonCancellation { 3 }.getOrNull())
        try {
            runCatchingNonCancellation { throw CancellationException("cancel") }
            fail("취소가 전파되지 않았어요")
        } catch (_: CancellationException) {
            // 기대한 동작
        }
    }
}
