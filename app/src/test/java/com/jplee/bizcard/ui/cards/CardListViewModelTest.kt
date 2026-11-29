package com.jplee.bizcard.ui.cards

import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.ui.common.BannerAction
import com.jplee.bizcard.ui.common.FolderChange
import com.jplee.bizcard.ui.common.FolderFailure
import com.jplee.bizcard.ui.common.UiTexts
import com.jplee.bizcard.ui.testing.FakeCardRepository
import com.jplee.bizcard.ui.testing.FakeCardScanner
import com.jplee.bizcard.ui.testing.FakeFolderManager
import com.jplee.bizcard.ui.testing.FakeSettingsRepository
import com.jplee.bizcard.ui.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class CardListViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val scanner = FakeCardScanner()
    private val settings = FakeSettingsRepository()
    private val clock = 1_000L

    private fun viewModel() = CardListViewModel(
        cardRepository = FakeCardRepository(),
        settingsRepository = settings,
        folderManager = FakeFolderManager(),
        cardScanner = scanner,
        ioDispatcher = main.dispatcher,
        now = { clock },
    )

    private fun TestScope.collectEvents(vm: CardListViewModel): MutableList<CardListEvent> {
        val events = mutableListOf<CardListEvent>()
        backgroundScope.launch { vm.events.collect { events += it } }
        return events
    }

    private fun messages(events: List<CardListEvent>) = events.map { (it as CardListEvent.Message).text }

    @Test
    fun `새 명함이 등록되면 보기 동작과 함께 알린다`() = runTest(main.dispatcher) {
        val vm = viewModel()
        val events = collectEvents(vm)
        scanner.mutableState.value = ScanState.Finished(ScanSummary(imported = 2, notCard = 1), finishedAt = 2_000L)
        runCurrent()
        assertEquals(
            listOf(CardListEvent.Message("새 명함 2장을 등록했어요. 1장은 명함으로 인식하지 못했어요", SnackAction.SHOW_NEWEST)),
            events,
        )
    }

    @Test
    fun `새 명함 없이 명함 아님만 있어도 자세히 동작과 함께 알린다`() = runTest(main.dispatcher) {
        val vm = viewModel()
        val events = collectEvents(vm)
        scanner.mutableState.value = ScanState.Finished(ScanSummary(notCard = 2), finishedAt = 2_000L)
        runCurrent()
        assertEquals(
            listOf(CardListEvent.Message("사진 2장을 명함으로 인식하지 못했어요", SnackAction.OPEN_SETTINGS)),
            events,
        )
    }

    @Test
    fun `보기는 검색어를 지우고 최근순으로 바꾼 뒤 맨 위로 이동을 요청한다`() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onQueryChange("김")
        vm.showNewest()
        runCurrent()
        assertEquals("", vm.query)
        assertEquals(SortOrder.RECENT, settings.state.value.sortOrder)
        assertTrue(vm.scrollToTopRequested.value)
        vm.onScrolledToTop()
        assertFalse(vm.scrollToTopRequested.value)
    }

    @Test
    fun `당겨서 새로고침에 새로 들어온 것이 없으면 새 명함이 없어요`() = runTest(main.dispatcher) {
        val vm = viewModel()
        val events = collectEvents(vm)

        vm.refresh()
        assertTrue(vm.isRefreshing.value)
        assertEquals(listOf(false), scanner.requests)

        scanner.mutableState.value = ScanState.Running(0, 0)
        advanceTimeBy(CardListViewModel.MIN_REFRESH_MILLIS + 100)
        assertTrue("확인 단계에서는 인디케이터가 남아요", vm.isRefreshing.value)

        scanner.mutableState.value = ScanState.Finished(ScanSummary(totalFiles = 3, skipped = 3), finishedAt = clock + 500)
        runCurrent()
        assertFalse(vm.isRefreshing.value)
        assertEquals(listOf(UiTexts.NOTHING_NEW), messages(events))
    }

    @Test
    fun `새로고침 전에 끝난 스캔 결과로는 새 명함이 없어요를 띄우지 않는다`() = runTest(main.dispatcher) {
        scanner.mutableState.value = ScanState.Finished(ScanSummary(), finishedAt = clock - 500)
        val vm = viewModel()
        val events = collectEvents(vm)
        vm.refresh()
        advanceTimeBy(CardListViewModel.MIN_REFRESH_MILLIS + 100)
        assertFalse(vm.isRefreshing.value)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `처리할 파일이 있으면 진행 배너가 이어받아 새로고침 표시를 내린다`() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.refresh()
        scanner.mutableState.value = ScanState.Running(1, 5)
        advanceTimeBy(CardListViewModel.MIN_REFRESH_MILLIS + 100)
        assertFalse(vm.isRefreshing.value)
    }

    @Test
    fun `스캔 상태가 Running에 남아도 새로고침 표시는 제한 시간 뒤 내려간다`() = runTest(main.dispatcher) {
        val vm = viewModel()
        scanner.mutableState.value = ScanState.Running(0, 0)
        vm.refresh()
        advanceTimeBy(CardListViewModel.MIN_REFRESH_MILLIS + CardListViewModel.MAX_INDICATOR_MILLIS - 1_000)
        assertTrue(vm.isRefreshing.value)
        advanceTimeBy(2_000)
        assertFalse(vm.isRefreshing.value)
    }

    @Test
    fun `폴더 지정이 실패하면 실패 문구만 보내고 스캔하지 않는다`() = runTest(main.dispatcher) {
        val vm = viewModel()
        val events = collectEvents(vm)
        vm.applyFolder { throw SecurityException("no permission") }
        runCurrent()
        assertEquals(listOf(FolderChange.failureMessage(FolderFailure.PERMISSION, keepsPrevious = true)), messages(events))
        assertTrue(scanner.requests.isEmpty())

        vm.applyFolder { throw IOException("disk") }
        runCurrent()
        assertEquals(FolderChange.failureMessage(FolderFailure.SAVE, keepsPrevious = true), messages(events).last())
    }

    @Test
    fun `폴더 지정이 성공했을 때만 성공 문구와 스캔`() = runTest(main.dispatcher) {
        val vm = viewModel()
        val events = collectEvents(vm)
        vm.applyFolder { }
        runCurrent()
        assertEquals(listOf("명함 사진 폴더를 다시 지정했어요"), messages(events))
        assertEquals(listOf(false), scanner.requests)
    }

    @Test
    fun `다시 시도 버튼만 스캔을 요청한다`() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onBannerAction(BannerAction.RETRY)
        assertEquals(listOf(false), scanner.requests)
        vm.onBannerAction(BannerAction.REPICK_FOLDER)
        assertEquals(listOf(false), scanner.requests)
    }
}
