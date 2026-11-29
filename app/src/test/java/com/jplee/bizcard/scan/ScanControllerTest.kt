package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.ScanFailure
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** 스캔 흐름의 상태 전환: 끝나면 반드시 Finished/Failed, 처리할 파일이 없으면 Running 없음 */
class ScanControllerTest {

    private val folder = "content://$TEST_AUTHORITY/tree/primary%3APictures%2F%EB%AA%85%ED%95%A8"
    private val settings = FakeSettingsRepository(folderUri = folder)
    private val repository = FakeCardRepository()
    private val images = FakeCardImages()
    private val ocr = FakeOcr()
    private val states = mutableListOf<ScanState>()
    private var files: () -> List<ScanCandidate> = { emptyList() }
    private var access = true

    private fun controller(parser: CardParser = SimpleParser) = ScanController(
        settings = settings,
        hasAccess = { access },
        listFiles = { files() },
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

    @Test
    fun `폴더가 지정되지 않았으면 FOLDER_ACCESS로 실패해요`() = runTest {
        val noFolder = FakeSettingsRepository(folderUri = null)
        val c = ScanController(
            settings = noFolder,
            hasAccess = { true },
            listFiles = { fail("목록을 읽으면 안 돼요"); emptyList() },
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
            listFiles = { emptyList() },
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
}
