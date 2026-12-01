package com.jplee.bizcard.ui.cards

import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.ui.common.BannerAction
import com.jplee.bizcard.ui.common.FolderChange
import com.jplee.bizcard.ui.common.FolderFailure
import com.jplee.bizcard.ui.common.RescanPreview
import com.jplee.bizcard.ui.common.RescanPrompt
import com.jplee.bizcard.ui.common.UiTexts
import com.jplee.bizcard.ui.testing.FakeCardRepository
import com.jplee.bizcard.ui.testing.FakeCardScanner
import com.jplee.bizcard.ui.testing.FakeFolderManager
import com.jplee.bizcard.ui.testing.FakeSettingsRepository
import com.jplee.bizcard.ui.testing.MainDispatcherRule
import com.jplee.bizcard.ui.testing.importRecord
import com.jplee.bizcard.ui.testing.sampleCard
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    private val repo = FakeCardRepository()
    private val clock = 1_000L

    private fun viewModel() = CardListViewModel(
        cardRepository = repo,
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
            listOf(CardListEvent.Message("사진 2장을 명함으로 인식하지 못했어요", SnackAction.OPEN_UNRECOGNIZED)),
            events,
        )
    }

    // ---------- 인식하지 못한 사진으로 가는 길 (Producer#2 N4) ----------

    @Test
    fun `인식하지 못한 사진이 있으면 목록 위 한 줄을 보이고 누르면 그 목록 시트를 연다`() = runTest(main.dispatcher) {
        repo.imports.value = listOf(
            importRecord("a", ImportStatus.IMPORTED, cardId = 1),
            importRecord("b", ImportStatus.NOT_A_CARD, displayName = "IMG_0001.jpg"),
            importRecord("c", ImportStatus.FAILED, displayName = "IMG_0002.jpg"),
        )
        val vm = viewModel()
        backgroundScope.launch { vm.unrecognized.collect {} }
        runCurrent()

        assertEquals(setOf("b", "c"), vm.unrecognized.value.map { it.sourceUri }.toSet())
        assertEquals("인식하지 못한 사진 2장", UiTexts.unrecognizedLabel(vm.unrecognized.value.size))
        assertFalse(vm.showUnrecognized.value)

        vm.openUnrecognized()
        assertTrue(vm.showUnrecognized.value)
        vm.closeUnrecognized()
        assertFalse(vm.showUnrecognized.value)
    }

    @Test
    fun `인식하지 못한 사진이 없으면 한 줄을 두지 않고 시트도 열지 않는다`() = runTest(main.dispatcher) {
        repo.imports.value = listOf(importRecord("a", ImportStatus.IMPORTED, cardId = 1))
        val vm = viewModel()
        backgroundScope.launch { vm.unrecognized.collect {} }
        runCurrent()

        assertTrue(vm.unrecognized.value.isEmpty())
        assertTrue(vm.unrecognized.value.isEmpty())
        vm.openUnrecognized()
        assertFalse(vm.showUnrecognized.value)
    }

    @Test
    fun `완료 스낵바의 자세히는 인식하지 못한 사진 목록 시트를 바로 연다`() = runTest(main.dispatcher) {
        val vm = viewModel()
        val events = collectEvents(vm)
        backgroundScope.launch { vm.unrecognized.collect {} }
        runCurrent()

        repo.imports.value = listOf(importRecord("b", ImportStatus.NOT_A_CARD), importRecord("c", ImportStatus.NOT_A_CARD))
        scanner.mutableState.value = ScanState.Finished(ScanSummary(notCard = 2), finishedAt = 2_000L)
        runCurrent()
        val action = (events.single() as CardListEvent.Message).action!!

        vm.onSnackAction(action)

        assertEquals(SnackAction.OPEN_UNRECOGNIZED, action)
        assertTrue(vm.showUnrecognized.value)
        assertEquals(2, vm.unrecognized.value.size)
    }

    @Test
    fun `시트의 전체 다시 스캔은 시트를 닫고 건수를 확인한 뒤에만 강제 스캔한다`() = runTest(main.dispatcher) {
        repo.imports.value = listOf(importRecord("b", ImportStatus.NOT_A_CARD), importRecord("d", ImportStatus.IMPORTED))
        val vm = viewModel()
        val events = collectEvents(vm)
        backgroundScope.launch { vm.unrecognized.collect {} }
        runCurrent()
        vm.openUnrecognized()

        vm.requestRescan()
        runCurrent()
        assertFalse(vm.showUnrecognized.value)
        assertEquals(RescanPreview(deleted = 1, notCard = 1, failed = 0), vm.rescanPreview.value)
        assertTrue("확인 전에는 스캔하지 않아요", scanner.requests.isEmpty())

        vm.confirmRescan()
        runCurrent()
        assertNull(vm.rescanPreview.value)
        assertEquals(listOf(true), scanner.requests)
        assertEquals(listOf(RescanPrompt.STARTED_MESSAGE), messages(events))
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

    private fun TestScope.collectLists(vm: CardListViewModel) {
        backgroundScope.launch { vm.result.collect {} }
        backgroundScope.launch { vm.summary.collect {} }
        runCurrent()
    }

    private val unsure = CardReview(setOf(ReviewField.COMPANY))

    @Test
    fun `전체 목록은 즐겨찾기를 따로 보여 주므로 섞어서 정렬하고 검색에서는 즐겨찾기가 먼저다`() = runTest(main.dispatcher) {
        repo.cards.value = listOf(sampleCard(1), sampleCard(2, favorite = true), sampleCard(3))
        val vm = viewModel()
        collectLists(vm)
        assertEquals(CardSummary(total = 3, favorites = listOf(sampleCard(2, favorite = true)), reviewCount = 0), vm.summary.value)
        assertTrue(vm.result.value!!.isFullList)
        assertEquals(listOf(1L, 2L, 3L), vm.result.value!!.cards.map { it.id })

        vm.onQueryChange("김")
        runCurrent()
        assertFalse(vm.result.value!!.isFullList)
        assertEquals(listOf(2L, 1L, 3L), vm.result.value!!.cards.map { it.id })
    }

    @Test
    fun `확인이 필요한 명함만 보고 모두 확인하면 전체 목록으로 돌아간다`() = runTest(main.dispatcher) {
        repo.cards.value = listOf(sampleCard(1).copy(review = unsure), sampleCard(2))
        val vm = viewModel()
        vm.onQueryChange("김")
        collectLists(vm)
        assertEquals(1, vm.summary.value!!.reviewCount)

        vm.showReviewOnly()
        runCurrent()
        assertEquals("검색어를 지우고 보여준다", "", vm.query)
        assertTrue(vm.result.value!!.reviewOnly)
        assertEquals(listOf(1L), vm.result.value!!.cards.map { it.id })

        repo.cards.value = listOf(sampleCard(1), sampleCard(2))
        runCurrent()
        assertTrue(vm.result.value!!.isFullList)
        assertEquals(2, vm.result.value!!.cards.size)
    }

    @Test
    fun `확인 필요 목록에서 검색하거나 전체 보기를 누르면 전체에서 찾는다`() = runTest(main.dispatcher) {
        repo.cards.value = listOf(sampleCard(1).copy(review = unsure), sampleCard(2))
        val vm = viewModel()
        collectLists(vm)
        vm.showReviewOnly()
        vm.onQueryChange("김")
        runCurrent()
        assertEquals(2, vm.result.value!!.cards.size)

        vm.showReviewOnly()
        vm.showAll()
        runCurrent()
        assertTrue(vm.result.value!!.isFullList)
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
