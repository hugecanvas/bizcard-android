package com.jplee.bizcard.ui.onboarding

import com.jplee.bizcard.ui.common.FolderChange
import com.jplee.bizcard.ui.common.FolderFailure
import com.jplee.bizcard.ui.testing.FakeCardScanner
import com.jplee.bizcard.ui.testing.FakeFolderManager
import com.jplee.bizcard.ui.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val scanner = FakeCardScanner()

    @Test
    fun `폴더 지정이 실패하면 온보딩에 남아 다시 고르게 한다`() = runTest(main.dispatcher) {
        val vm = OnboardingViewModel(FakeFolderManager(), scanner)
        val events = mutableListOf<OnboardingEvent>()
        backgroundScope.launch { vm.events.collect { events += it } }

        vm.applyFolder { throw SecurityException("no permission") }
        runCurrent()

        assertEquals(
            listOf(OnboardingEvent.Message(FolderChange.failureMessage(FolderFailure.PERMISSION, keepsPrevious = false))),
            events,
        )
        assertTrue(scanner.requests.isEmpty())
        assertFalse(vm.busy.value)
    }

    @Test
    fun `폴더 지정이 성공하면 스캔을 시작하고 목록으로 넘어간다`() = runTest(main.dispatcher) {
        val vm = OnboardingViewModel(FakeFolderManager(), scanner)
        val events = mutableListOf<OnboardingEvent>()
        backgroundScope.launch { vm.events.collect { events += it } }

        vm.applyFolder { }
        runCurrent()

        assertEquals(listOf<OnboardingEvent>(OnboardingEvent.FolderReady), events)
        assertEquals(listOf(false), scanner.requests)
        assertFalse(vm.busy.value)
    }
}
