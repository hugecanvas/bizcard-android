package com.jplee.bizcard.ui.settings

import com.jplee.bizcard.domain.model.CardSuggestion
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.RecheckState
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import com.jplee.bizcard.domain.model.SuggestedField
import com.jplee.bizcard.ui.common.FolderChange
import com.jplee.bizcard.ui.common.FolderFailure
import com.jplee.bizcard.ui.common.RescanPreview
import com.jplee.bizcard.ui.testing.FakeCardRepository
import com.jplee.bizcard.ui.testing.FakeCardScanner
import com.jplee.bizcard.ui.testing.FakeFolderManager
import com.jplee.bizcard.ui.testing.FakeSettingsRepository
import com.jplee.bizcard.ui.testing.MainDispatcherRule
import com.jplee.bizcard.ui.testing.importRecord
import com.jplee.bizcard.ui.testing.sampleCard
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val scanner = FakeCardScanner()
    private val repo = FakeCardRepository()

    @Test
    fun callerIdToggleDoesNotChangeOtherSettings() = runTest(main.dispatcher) {
        val prefs = FakeSettingsRepository()
        val vm = SettingsViewModel(prefs, repo, FakeFolderManager(), scanner, main.dispatcher)
        val before = prefs.current()
        vm.setCallerIdEnabled(true)
        runCurrent()
        assertEquals(before.copy(callerIdEnabled = true), prefs.current())
        vm.setCallerIdEnabled(false)
        runCurrent()
        assertEquals(before, prefs.current())
    }

    private fun viewModel() = SettingsViewModel(
        settingsRepository = FakeSettingsRepository(),
        cardRepository = repo,
        folderManager = FakeFolderManager(),
        cardScanner = scanner,
        ioDispatcher = main.dispatcher,
    )

    @Test
    fun `전체 다시 스캔은 다시 처리될 기록 수를 보여준 뒤 확인해야 시작한다`() = runTest(main.dispatcher) {
        repo.imports.value = listOf(
            importRecord("a", ImportStatus.IMPORTED, cardId = 1),
            importRecord("b", ImportStatus.IMPORTED, cardId = null),
            importRecord("c", ImportStatus.NOT_A_CARD),
            importRecord("d", ImportStatus.FAILED),
        )
        val vm = viewModel()

        vm.requestRescan()
        runCurrent()
        assertEquals(RescanPreview(deleted = 1, notCard = 1, failed = 1), vm.rescanPreview.value)
        assertTrue("확인 전에는 스캔하지 않아요", scanner.requests.isEmpty())

        vm.dismissRescan()
        assertNull(vm.rescanPreview.value)
        assertTrue(scanner.requests.isEmpty())

        vm.requestRescan()
        runCurrent()
        vm.confirmRescan()
        assertNull(vm.rescanPreview.value)
        assertEquals(listOf(true), scanner.requests)
    }

    @Test
    fun `저장된 명함 다시 확인은 할 일이나 결과가 있을 때만 보이고 사용자가 시작한다`() = runTest(main.dispatcher) {
        val vm = viewModel()
        backgroundScope.launch { vm.recheck.collect {} }
        runCurrent()
        assertFalse("새로 설치한 앱에는 보이지 않아요", vm.recheck.value.isVisible)

        repo.recheckCount.value = 12
        runCurrent()
        assertEquals(RecheckInfo(remaining = 12), vm.recheck.value)
        assertTrue(vm.recheck.value.isVisible)
        assertEquals("스스로 시작하지 않아요", 0, scanner.recheckStarts)

        vm.startRecheck()
        scanner.recheckState.value = RecheckState.Running(3, 12)
        runCurrent()
        assertEquals(1, scanner.recheckStarts)
        assertEquals(RecheckState.Running(3, 12), vm.recheck.value.state)
        vm.stopRecheck()
        assertEquals(1, scanner.recheckStops)

        repo.recheckCount.value = 0
        scanner.recheckState.value = RecheckState.Idle
        repo.suggestions.value = listOf(CardSuggestion(sampleCard(1), mapOf(SuggestedField.NAME to "김가산")))
        runCurrent()
        assertEquals(RecheckInfo(suggestions = 1), vm.recheck.value)
        assertTrue(vm.recheck.value.isVisible)
    }

    @Test
    fun `인식하지 못한 사진 목록은 스캔이 끝날 때마다 새로 읽는다`() = runTest(main.dispatcher) {
        repo.imports.value = listOf(
            importRecord("a", ImportStatus.IMPORTED, cardId = 1),
            importRecord("c", ImportStatus.NOT_A_CARD, displayName = "IMG_0001.jpg"),
        )
        val vm = viewModel()
        backgroundScope.launch { vm.unrecognized.collect {} }
        runCurrent()
        assertEquals(listOf("c"), vm.unrecognized.value.map { it.sourceUri })

        repo.imports.value = repo.imports.value + importRecord("d", ImportStatus.FAILED)
        scanner.mutableState.value = ScanState.Finished(ScanSummary(failed = 1), finishedAt = 5L)
        runCurrent()
        assertEquals(setOf("c", "d"), vm.unrecognized.value.map { it.sourceUri }.toSet())
    }

    @Test
    fun `폴더 변경 실패는 기존 폴더 유지 문구, 성공만 스캔`() = runTest(main.dispatcher) {
        val vm = viewModel()
        val messages = mutableListOf<String>()
        backgroundScope.launch { vm.messages.collect { messages += it } }

        vm.applyFolder { throw SecurityException("no") }
        runCurrent()
        assertEquals(listOf(FolderChange.failureMessage(FolderFailure.PERMISSION, keepsPrevious = true)), messages)
        assertTrue(scanner.requests.isEmpty())

        vm.applyFolder { }
        runCurrent()
        assertEquals("명함 사진 폴더를 바꿨어요. 새 폴더를 확인하고 있어요.", messages.last())
        assertEquals(listOf(false), scanner.requests)
    }
}
