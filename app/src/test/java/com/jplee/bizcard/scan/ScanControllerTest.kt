package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.ScanFailure
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import com.jplee.bizcard.ui.common.FolderStatus
import com.jplee.bizcard.ui.common.StatusBanners
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** 스캔 흐름의 상태 전환: 끝나면 반드시 Finished/Failed, 처리할 파일이 없으면 Running 없음 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScanControllerTest {

    private val folder = "content://$TEST_AUTHORITY/tree/primary%3APictures%2F%EB%AA%85%ED%95%A8"
    private val otherFolder = "content://$TEST_AUTHORITY/tree/primary%3APictures%2Fother"
    private val settings = FakeSettingsRepository(folderUri = folder)
    private val repository = FakeCardRepository()
    private val images = FakeCardImages()
    private val ocr = FakeOcr()
    private val states = mutableListOf<ScanState>()
    private var files: suspend (folder: String) -> List<ScanCandidate> = { emptyList() }
    private var listingComplete = true
    private var access = true

    private fun controller(
        parser: CardParser = SimpleParser,
        settingsRepository: FakeSettingsRepository = settings,
    ) = ScanController(
        settings = settingsRepository,
        hasAccess = { access },
        listFiles = { folder -> FolderListing(files(folder), complete = listingComplete) },
        processor = ScanProcessor(
            cardRepository = repository,
            cardParser = parser,
            images = images,
            recognize = { uri -> ocr.recognize(uri) },
            now = { 50_000L },
        ),
        messageFor = { kind -> "문구:$kind" },
        now = { 77_000L },
        onState = { states += it },
    )

    private fun record(file: ScanCandidate, status: ImportStatus, cardId: Long? = null) =
        ImportRecord(file.key, file.lastModified, file.size, cardId, status, importedAt = 49_000L, displayName = file.name)

    @Test
    fun `폴더가 지정되지 않았으면 FOLDER_ACCESS로 실패해요`() = runTest {
        val noFolder = FakeSettingsRepository(folderUri = null)
        val c = ScanController(
            settings = noFolder,
            hasAccess = { true },
            listFiles = { fail("목록을 읽으면 안 돼요"); FolderListing(emptyList()) },
            processor = ScanProcessor(repository, SimpleParser, images, { ocr.recognize(it) }),
            messageFor = { kind -> "문구:$kind" },
        )

        val run = c.performScan(force = false)

        assertEquals(ScanFailure.FOLDER_ACCESS, run.failure)
        assertEquals(ScanState.Failed("문구:FOLDER_ACCESS", ScanFailure.FOLDER_ACCESS), c.state.value)
    }

    @Test
    fun `폴더 권한이 없으면 FOLDER_ACCESS예요`() = runTest {
        access = false
        val c = controller()

        assertEquals(ScanFailure.FOLDER_ACCESS, c.performScan(false).failure)
        assertEquals(listOf<ScanState>(ScanState.Failed("문구:FOLDER_ACCESS", ScanFailure.FOLDER_ACCESS)), states)
    }

    @Test
    fun `목록 읽기에서 SecurityException이면 FOLDER_ACCESS 그 밖은 FOLDER_READ예요`() = runTest {
        val cases = listOf<Pair<Throwable, ScanFailure>>(
            SecurityException("권한 해제됨") to ScanFailure.FOLDER_ACCESS,
            IOException("제공자 오류") to ScanFailure.FOLDER_READ,
            IllegalArgumentException("tree URI 아님") to ScanFailure.FOLDER_READ,
            NoClassDefFoundError("테스트") to ScanFailure.FOLDER_READ,
        )
        for ((error, kind) in cases) {
            files = { throw error }
            val c = controller()

            val run = c.performScan(false)

            assertEquals(error::class.simpleName, kind, run.failure)
            assertEquals(error::class.simpleName, ScanState.Failed("문구:$kind", kind), c.state.value)
        }
    }

    @Test
    fun `설정을 읽다 Error가 나도 UNEXPECTED로 실패해요`() = runTest {
        settings.currentError = { ExceptionInInitializerError(IllegalStateException("테스트")) }
        val c = controller()

        assertEquals(ScanFailure.UNEXPECTED, c.performScan(false).failure)
        assertEquals(ScanState.Failed("문구:UNEXPECTED", ScanFailure.UNEXPECTED), c.state.value)
    }

    @Test
    fun `파서 Error가 나도 FAILED로 기록하고 Finished로 끝나요`() = runTest {
        val a = candidate("primary:Pictures/명함/card.png")
        ocr.texts[a.uri] = CARD_TEXT
        files = { listOf(a) }
        val c = controller(ThrowingParser { ExceptionInInitializerError(IllegalArgumentException("정규식")) })

        val run = c.performScan(false)

        val expected = ScanSummary(totalFiles = 1, failed = 1)
        assertEquals(ScanRun(expected, failure = null), run)
        assertEquals(
            listOf(ScanState.Running(0, 1), ScanState.Running(1, 1), ScanState.Finished(expected, 77_000L)),
            states,
        )
        assertEquals(ImportStatus.FAILED, repository.imports.getValue(a.key).status)
        assertEquals(77_000L, settings.value.lastScanAt)
    }

    @Test
    fun `처리할 파일이 없으면 Running 없이 바로 Finished예요`() = runTest {
        val a = candidate("primary:Pictures/명함/done.jpg")
        ocr.texts[a.uri] = CARD_TEXT
        files = { listOf(a) }
        controller().performScan(false)
        states.clear()

        val c = controller()
        val run = c.performScan(false)

        assertEquals(ScanSummary(totalFiles = 1, skipped = 1), run.summary)
        assertEquals(listOf<ScanState>(ScanState.Finished(ScanSummary(totalFiles = 1, skipped = 1), 77_000L)), states)
    }

    @Test
    fun `Running의 전체 수는 실제로 처리할 파일 수예요`() = runTest {
        val done = candidate("primary:Pictures/명함/done.jpg")
        val fresh = candidate("primary:Pictures/명함/new.jpg")
        ocr.texts[done.uri] = CARD_TEXT
        ocr.texts[fresh.uri] = CARD_TEXT
        files = { listOf(done) }
        controller().performScan(false)
        states.clear()
        files = { listOf(done, fresh) }

        controller().performScan(false)

        assertEquals(ScanState.Running(0, 1), states.first())
        assertTrue(states.none { it is ScanState.Running && it.total != 1 })
        assertTrue(states.last() is ScanState.Finished)
    }

    @Test
    fun `스캔이 끝나면 사본 정리를 해요`() = runTest {
        images.existing += "/data/cards/orphan.jpg"
        files = { emptyList() }

        controller().performScan(false)

        assertEquals(listOf("/data/cards/orphan.jpg"), images.deleted)
    }

    @Test
    fun `마지막 스캔 시각 저장이 실패해도 Finished예요`() = runTest {
        val failingSettings = object : com.jplee.bizcard.domain.SettingsRepository by settings {
            override suspend fun setLastScanAt(timestamp: Long) {
                throw IOException("디스크 가득 참")
            }
        }
        val c = ScanController(
            settings = failingSettings,
            hasAccess = { true },
            listFiles = { FolderListing(emptyList()) },
            processor = ScanProcessor(repository, SimpleParser, images, { ocr.recognize(it) }),
            messageFor = { kind -> "문구:$kind" },
            now = { 1L },
        )

        assertEquals(null, c.performScan(false).failure)
        assertEquals(ScanState.Finished(ScanSummary(), 1L), c.state.value)
    }

    @Test
    fun `취소되면 Idle로 돌아가고 취소를 다시 던져요`() = runTest {
        files = { throw CancellationException("취소") }
        val c = controller()

        try {
            c.performScan(false)
            fail("취소가 전파되어야 해요")
        } catch (e: CancellationException) {
            // 기대한 동작
        }
        assertEquals(ScanState.Idle, c.state.value)
    }

    // ---------- 스캔 중 폴더 변경 (Producer#2 N1) ----------

    @Test
    fun `스캔 중 폴더가 바뀌면 남은 파일은 처리도 기록도 하지 않고 그때까지의 결과로 Finished예요`() = runTest {
        val a = candidate("primary:Pictures/명함/a.jpg")
        val b = candidate("primary:Pictures/명함/b.jpg")
        val c = candidate("primary:Pictures/명함/c.jpg")
        listOf(a, b, c).forEach { ocr.texts[it.uri] = CARD_TEXT }
        // a를 읽는 동안 사용자가 설정에서 폴더를 바꿔요(a는 이미 읽었으므로 등록돼요).
        ocr.onRecognize[a.uri] = { settings.setFolderUri(otherFolder) }
        files = { listOf(a, b, c) }

        val run = controller().performScan(false)

        val expected = ScanSummary(totalFiles = 3, imported = 1)
        assertEquals(ScanRun(expected, failure = null), run)
        assertEquals(listOf(a.uri), ocr.calls)
        assertEquals(setOf(a.key), repository.imports.keys)
        assertEquals(1, repository.cards.size)
        assertEquals(
            listOf(ScanState.Running(0, 3), ScanState.Running(1, 3), ScanState.Finished(expected, 77_000L)),
            states,
        )
    }

    @Test
    fun `처리 중 이전 폴더 권한이 해제돼 읽기가 실패해도 FAILED로 기록하지 않아요`() = runTest {
        val a = candidate("primary:Pictures/명함/a.jpg")
        val b = candidate("primary:Pictures/명함/b.jpg")
        // a를 읽는 중에 폴더가 바뀌고 이전 폴더 권한이 해제돼 a 읽기가 실패해요. b도 이제 읽을 수 없어요.
        ocr.onRecognize[a.uri] = { settings.setFolderUri(otherFolder) }
        ocr.errors[a.uri] = SecurityException("권한 해제됨")
        ocr.errors[b.uri] = SecurityException("권한 해제됨")
        files = { listOf(a, b) }

        val run = controller().performScan(false)

        val expected = ScanSummary(totalFiles = 2)
        assertEquals(ScanRun(expected, failure = null), run)
        assertTrue("실패 기록이 남으면 안 돼요: ${repository.imports}", repository.imports.isEmpty())
        assertEquals(listOf(a.uri), ocr.calls)
        assertEquals(listOf(ScanState.Running(0, 2), ScanState.Finished(expected, 77_000L)), states)
    }

    @Test
    fun `폴더를 바꾼 뒤 들어온 요청은 멈춘 스캔 다음에 새 폴더를 스캔해요`() = runTest {
        val a = candidate("primary:Pictures/명함/a.jpg")
        val b = candidate("primary:Pictures/명함/b.jpg")
        val x = candidate("primary:Pictures/other/x.jpg", treeDocumentId = "primary:Pictures/other")
        listOf(a, b, x).forEach { ocr.texts[it.uri] = CARD_TEXT }
        files = { current -> if (current == folder) listOf(a, b) else listOf(x) }
        val c = controller()
        val appScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        lateinit var runner: CoalescingScanRunner<ScanRun>
        runner = CoalescingScanRunner(appScope) { force -> c.performScan(force) }
        // 설정 화면의 폴더 변경: 저장 → requestScan
        ocr.onRecognize[a.uri] = {
            settings.setFolderUri(otherFolder)
            runner.submit(force = false)
        }

        val first = runner.submit(force = false)
        advanceUntilIdle()

        assertEquals(ScanSummary(totalFiles = 2, imported = 1), first.await().summary)
        assertEquals(listOf(a.uri, x.uri), ocr.calls)
        assertEquals(setOf(a.key, x.key), repository.imports.keys)
        assertEquals(ScanState.Finished(ScanSummary(totalFiles = 1, imported = 1), 77_000L), c.state.value)
    }

    // ---------- 지운 사진의 인식 실패 기록 정리 (Checker#2b P3-5) ----------

    @Test
    fun `끝까지 읽고 처리한 스캔은 목록에 없는 명함 아님과 실패 기록만 지우고 지운 명함 기록은 남겨요`() = runTest {
        val present = candidate("primary:Pictures/명함/blank.png")
        val goneNotCard = candidate("primary:Pictures/명함/gone-blank.png")
        val goneFailed = candidate("primary:Pictures/명함/broken2.jpg")
        val goneDeletedCard = candidate("primary:Pictures/명함/deleted.jpg")
        val goneLinkedCard = candidate("primary:Pictures/명함/moved.jpg")
        repository.imports[present.key] = record(present, ImportStatus.NOT_A_CARD)
        repository.imports[goneNotCard.key] = record(goneNotCard, ImportStatus.NOT_A_CARD)
        repository.imports[goneFailed.key] = record(goneFailed, ImportStatus.FAILED)
        repository.imports[goneDeletedCard.key] = record(goneDeletedCard, ImportStatus.IMPORTED, cardId = null)
        repository.imports[goneLinkedCard.key] = record(goneLinkedCard, ImportStatus.IMPORTED, cardId = 7)
        files = { listOf(present) }

        val run = controller().performScan(false)

        assertEquals(ScanSummary(totalFiles = 1, skipped = 1), run.summary)
        assertEquals(listOf(setOf(present.key)), repository.pruneCalls)
        assertEquals(setOf(present.key, goneDeletedCard.key, goneLinkedCard.key), repository.imports.keys)
    }

    @Test
    fun `정리에는 처리한 파일이 아니라 폴더 목록 전체의 키를 넘겨요`() = runTest {
        val done = candidate("primary:Pictures/명함/done.jpg")
        val fresh = candidate("primary:Pictures/명함/fresh.jpg")
        repository.imports[done.key] = record(done, ImportStatus.NOT_A_CARD)
        ocr.texts[fresh.uri] = CARD_TEXT
        files = { listOf(done, fresh) }

        val run = controller().performScan(force = false)

        assertEquals(ScanSummary(totalFiles = 2, imported = 1, skipped = 1), run.summary)
        assertEquals(listOf(setOf(done.key, fresh.key)), repository.pruneCalls)
    }

    @Test
    fun `폴더가 바뀌어 멈춘 스캔은 기록을 정리하지 않아요`() = runTest {
        val a = candidate("primary:Pictures/명함/a.jpg")
        val b = candidate("primary:Pictures/명함/b.jpg")
        val gone = candidate("primary:Pictures/명함/gone.jpg")
        repository.imports[gone.key] = record(gone, ImportStatus.FAILED)
        ocr.texts[a.uri] = CARD_TEXT
        ocr.onRecognize[a.uri] = { settings.setFolderUri(otherFolder) }
        files = { listOf(a, b) }

        controller().performScan(false)

        assertTrue(repository.pruneCalls.isEmpty())
        assertTrue(gone.key in repository.imports)
    }

    @Test
    fun `처리할 파일이 없어도 그 사이 폴더가 바뀌었으면 정리하지 않아요`() = runTest {
        val gone = candidate("primary:Pictures/명함/gone.jpg")
        repository.imports[gone.key] = record(gone, ImportStatus.NOT_A_CARD)
        files = {
            settings.setFolderUri(otherFolder)
            emptyList()
        }

        val run = controller().performScan(false)

        assertNull(run.failure)
        assertTrue(repository.pruneCalls.isEmpty())
        assertTrue(gone.key in repository.imports)
    }

    @Test
    fun `목록 읽기에 실패했거나 하위 폴더를 다 읽지 못했으면 정리하지 않아요`() = runTest {
        val gone = candidate("primary:Pictures/명함/gone.jpg")
        repository.imports[gone.key] = record(gone, ImportStatus.FAILED)

        files = { throw IOException("제공자 오류") }
        assertEquals(ScanFailure.FOLDER_READ, controller().performScan(false).failure)
        files = { throw SecurityException("권한 해제됨") }
        assertEquals(ScanFailure.FOLDER_ACCESS, controller().performScan(false).failure)

        files = { emptyList() }
        listingComplete = false
        val partial = controller().performScan(false)

        assertNull(partial.failure)
        assertTrue(repository.pruneCalls.isEmpty())
        assertTrue(gone.key in repository.imports)
    }

    @Test
    fun `기록 정리가 실패해도 Finished예요`() = runTest {
        repository.pruneError = { IllegalStateException("DB 오류") }
        files = { emptyList() }
        val c = controller()

        assertNull(c.performScan(false).failure)
        assertEquals(ScanState.Finished(ScanSummary(), 77_000L), c.state.value)
    }

    // ---------- 폴더를 고른 직후 이전 실패 배너 (Producer#2 N3) ----------

    @Test
    fun `폴더를 고른 뒤 스캔이 시작되면 폴더 지정 전에 남은 FOLDER_ACCESS 실패를 먼저 지워요`() = runTest {
        val onboarding = FakeSettingsRepository(folderUri = null)
        val c = controller(settingsRepository = onboarding)
        // 설치 직후 주기 스캔이 폴더를 고르기 전에 돌아 실패를 남겨요.
        assertEquals(ScanFailure.FOLDER_ACCESS, c.performScan(false).failure)

        onboarding.setFolderUri(folder)
        var stateWhileListing: ScanState? = null
        files = {
            stateWhileListing = c.state.value
            emptyList()
        }
        c.performScan(false)

        assertEquals(ScanState.Idle, stateWhileListing)
        val accessible = FolderStatus(folderUri = folder, name = "명함", accessible = true)
        assertNull("목록 화면에 오류 배너가 없어야 해요", StatusBanners.from(stateWhileListing!!, accessible))
        assertTrue(c.state.value is ScanState.Finished)
    }

    @Test
    fun `폴더를 다시 지정한 뒤에도 이전 FOLDER_ACCESS 실패를 지우고 정말 접근할 수 없으면 다시 FOLDER_ACCESS예요`() = runTest {
        access = false
        val c = controller()
        c.performScan(false)
        states.clear()

        // 다시 지정했는데도 여전히 접근할 수 없으면 Idle을 거치지 않고 바로 실패예요(배너가 깜빡이지 않게).
        c.performScan(false)
        assertEquals(listOf<ScanState>(ScanState.Failed("문구:FOLDER_ACCESS", ScanFailure.FOLDER_ACCESS)), states)

        // 권한을 다시 얻으면 목록을 읽기 전에 Idle로 돌아가요. 목록에서 권한이 거부되면 다시 FOLDER_ACCESS예요.
        access = true
        states.clear()
        files = { throw SecurityException("권한 해제됨") }
        c.performScan(false)
        assertEquals(
            listOf(ScanState.Idle, ScanState.Failed("문구:FOLDER_ACCESS", ScanFailure.FOLDER_ACCESS)),
            states,
        )
    }

    @Test
    fun `같은 폴더의 읽기 실패는 결과가 나올 때까지 두고 폴더가 바뀌면 지워요`() = runTest {
        val c = controller()
        files = { throw IOException("제공자 오류") }
        c.performScan(false)
        val readFailure = ScanState.Failed("문구:FOLDER_READ", ScanFailure.FOLDER_READ)
        assertEquals(readFailure, c.state.value)

        val seen = mutableListOf<ScanState>()
        files = {
            seen += c.state.value
            emptyList()
        }
        c.performScan(false)
        assertEquals("같은 폴더의 다시 시도 중에는 그대로예요", listOf<ScanState>(readFailure), seen)

        files = { throw IOException("제공자 오류") }
        c.performScan(false)
        settings.setFolderUri(otherFolder)
        seen.clear()
        files = {
            seen += c.state.value
            emptyList()
        }
        c.performScan(false)
        assertEquals("다른 폴더에서 난 실패는 지워요", listOf<ScanState>(ScanState.Idle), seen)
    }
}
