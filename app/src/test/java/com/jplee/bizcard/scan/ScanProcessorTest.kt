package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.domain.model.ScanSummary
import com.jplee.bizcard.domain.model.SuggestedField
import com.jplee.bizcard.scan.ScanProcessor.Outcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.coroutines.cancellation.CancellationException

/** 가상의 명함 데이터만 써요 (010-0000-xxxx, example.com). */
class ScanProcessorTest {

    private val repository = FakeCardRepository()
    private val images = FakeCardImages()
    private val ocr = FakeOcr()
    private val originals = mutableMapOf<String, String>()
    private var clock = 10_000L
    private val logs = mutableListOf<String>()

    private fun processor(parser: CardParser = SimpleParser) = ScanProcessor(
        cardRepository = repository,
        cardParser = parser,
        images = images,
        ocr = ocr,
        resolveOriginal = { key -> originals[key] },
        now = { clock },
        log = { message, _ -> logs += message },
    )

    private val processor = processor()

    // ---------- 등록 ----------

    @Test
    fun `새 명함은 정규화 키로 한 번에 등록하고 파일 이름을 기록해요`() = runTest {
        val a = candidate("primary:Pictures/명함/a.jpg", lastModified = 111L, size = 222L)
        ocr.texts[a.uri] = CARD_TEXT

        assertEquals(Outcome.IMPORTED, processor.processFile(a))

        val card = repository.cards.values.single()
        assertEquals("김가상", card.name)
        assertEquals("(주)샘플테크", card.company)
        assertEquals("010-0000-1234", card.mobile) // PhoneNumbers.format 적용
        assertEquals("sample@example.com", card.email)
        assertEquals(CARD_TEXT, card.rawText)
        assertEquals(a.key, card.sourceUri) // tree가 아닌 정규화 키
        assertEquals(images.saved.single().second, card.imagePath)
        assertEquals(a.uri, images.saved.single().first) // 파일은 tree 기반 URI로 열어요
        assertEquals(10_000L, card.createdAt)

        val record = repository.imports.getValue(a.key)
        assertEquals(ImportStatus.IMPORTED, record.status)
        assertEquals(card.id, record.cardId)
        assertEquals(111L, record.lastModified)
        assertEquals(222L, record.size)
        assertEquals("a.jpg", record.displayName)
    }

    @Test
    fun `글자가 거의 없으면 NOT_A_CARD로 기록하고 notCard로 세요`() = runTest {
        val a = candidate("primary:Pictures/명함/landscape.jpg")
        ocr.texts[a.uri] = "abc"

        val summary = processor.processAll(listOf(a), force = false)

        assertEquals(ScanSummary(totalFiles = 1, imported = 0, skipped = 0, notCard = 1, failed = 0), summary)
        assertTrue(repository.cards.isEmpty())
        assertTrue(images.saved.isEmpty())
        val record = repository.imports.getValue(a.key)
        assertEquals(ImportStatus.NOT_A_CARD, record.status)
        assertNull(record.cardId)
        assertEquals("landscape.jpg", record.displayName)
    }

    @Test
    fun `핵심 필드가 없으면 NOT_A_CARD예요`() = runTest {
        val a = candidate("primary:Pictures/명함/menu.jpg")
        ocr.texts[a.uri] = "오늘의 메뉴\n김치찌개 된장찌개"
        val addressOnly = processor(object : CardParser {
            override fun parse(result: OcrResult) = ParsedCardFields(address = "서울특별시 중구 예시로 1")
        })

        assertEquals(Outcome.NOT_A_CARD, addressOnly.processFile(a))
        assertTrue(repository.cards.isEmpty())
    }

    @Test
    fun `요약은 등록 명함아님 실패 건너뜀을 따로 세요`() = runTest {
        val done = candidate("primary:Pictures/명함/done.jpg")
        val card = candidate("primary:Pictures/명함/card.jpg")
        val blank = candidate("primary:Pictures/명함/blank.jpg")
        val broken = candidate("primary:Pictures/명함/broken.jpg")
        repository.imports[done.key] = ImportRecord(done.key, 1_000L, 2_000L, null, ImportStatus.NOT_A_CARD, 1L)
        ocr.texts[card.uri] = CARD_TEXT
        ocr.texts[blank.uri] = ""

        val summary = processor.processAll(listOf(done, card, blank, broken), force = false)

        assertEquals(ScanSummary(totalFiles = 4, imported = 1, skipped = 1, notCard = 1, failed = 1), summary)
    }

    // ---------- 명함 아님 사진 다시 처리 (Producer#2 N5) ----------

    @Test
    fun `명함 아님 사진은 그대로면 건너뛰고 같은 이름으로 바꿔 넣으면 일반 스캔에서 다시 처리해요`() = runTest {
        val a = candidate("primary:Pictures/명함/IMG_0001.jpg", lastModified = 1_000L, size = 2_000L)
        ocr.texts[a.uri] = "abc"
        assertEquals(ScanSummary(totalFiles = 1, notCard = 1), processor.processAll(listOf(a), force = false))

        assertEquals(ScanSummary(totalFiles = 1, skipped = 1), processor.processAll(listOf(a), force = false))
        assertEquals("바뀌지 않았으면 OCR을 다시 하지 않아요", 1, ocr.calls.size)

        // PC에서 같은 이름으로 덮어써서 수정 시각과 크기가 바뀌었어요.
        val retaken = a.copy(lastModified = 5_000L, size = 3_000L)
        ocr.texts[retaken.uri] = CARD_TEXT
        assertEquals(ScanSummary(totalFiles = 1, imported = 1), processor.processAll(listOf(retaken), force = false))
        assertEquals(ImportStatus.IMPORTED, repository.imports.getValue(a.key).status)
        assertEquals(1, repository.cards.size)
    }

    // ---------- 폴더 변경 시 멈춤 (Producer#2 N1) ----------

    @Test
    fun `파일마다 폴더를 확인하고 바뀌면 남은 파일을 처리하지 않고 멈춰요`() = runTest {
        val a = candidate("primary:Pictures/명함/a.jpg")
        val b = candidate("primary:Pictures/명함/b.jpg")
        ocr.texts[a.uri] = CARD_TEXT
        ocr.texts[b.uri] = CARD_TEXT
        var current = true
        ocr.onRecognize[a.uri] = { current = false }
        val progress = mutableListOf<Pair<Int, Int>>()

        val result = processor.processUntil(processor.plan(listOf(a, b), force = false), { current }) { done, total ->
            progress += done to total
        }

        assertEquals(ProcessResult(ScanSummary(totalFiles = 2, imported = 1), stopped = true), result)
        assertEquals(listOf(1 to 2), progress)
        assertEquals(setOf(a.key), repository.imports.keys)
    }

    @Test
    fun `처리 중 폴더가 바뀌어 실패하면 FAILED로 기록하지 않고 STOPPED예요`() = runTest {
        val a = candidate("primary:Pictures/명함/a.jpg")
        ocr.errors[a.uri] = SecurityException("권한 해제됨")

        assertEquals(Outcome.STOPPED, processor.processFile(a, isStillCurrent = { false }))
        assertTrue(repository.imports.isEmpty())
        // 폴더가 그대로면 지금처럼 FAILED예요.
        assertEquals(Outcome.FAILED, processor.processFile(a, isStillCurrent = { true }))
        assertEquals(ImportStatus.FAILED, repository.imports.getValue(a.key).status)
    }

    @Test
    fun `처리 중 폴더가 바뀌어 비어 보인 사진은 명함 아님으로 기록하지 않아요`() = runTest {
        val blank = candidate("primary:Pictures/명함/blank.jpg")
        ocr.texts[blank.uri] = ""

        assertEquals(Outcome.STOPPED, processor.processFile(blank, isStillCurrent = { false }))
        assertTrue(repository.imports.isEmpty())
        // 폴더 확인이 실패하면 멈추지 않고 지금처럼 기록해요.
        assertEquals(Outcome.NOT_A_CARD, processor.processFile(blank, isStillCurrent = { throw IllegalStateException("설정 오류") }))
        assertEquals(ImportStatus.NOT_A_CARD, repository.imports.getValue(blank.key).status)
    }

    @Test
    fun `처음부터 폴더가 바뀌어 있으면 아무것도 처리하지 않아요`() = runTest {
        val a = candidate("primary:Pictures/명함/a.jpg")
        ocr.texts[a.uri] = CARD_TEXT

        val result = processor.processUntil(processor.plan(listOf(a), force = false), { false })

        assertEquals(ProcessResult(ScanSummary(totalFiles = 1), stopped = true), result)
        assertTrue(ocr.calls.isEmpty())
        assertTrue(repository.imports.isEmpty())
    }

    @Test
    fun `기록 정리가 실패하면 0을 돌려주고 로그만 남겨요`() = runTest {
        repository.pruneError = { IllegalStateException("DB 오류") }

        assertEquals(0, processor.pruneUnrecognized(setOf("k")))
        assertTrue(logs.any { "정리 실패" in it })
    }

    // ---------- 실패 건수 (Checker#2 P3-2: 같은 깨진 파일 알림 반복) ----------

    @Test
    fun `처음 실패는 세고 이미 FAILED였던 파일이 다시 실패하면 세지 않아요`() = runTest {
        val broken = candidate("primary:Pictures/명함/broken.jpg")

        assertEquals(ScanSummary(totalFiles = 1, failed = 1), processor.processAll(listOf(broken), force = false))

        // 1시간 뒤 일반 스캔: 재시도 정책은 그대로라 다시 처리하지만 알림 건수에는 넣지 않아요.
        clock += ScanRules.FAILED_RETRY_INTERVAL_MS
        val plan = processor.plan(listOf(broken), force = false)
        assertEquals(listOf(broken), plan.toProcess)
        assertEquals(setOf(broken.key), plan.previouslyFailedKeys)
        assertEquals(ScanSummary(totalFiles = 1, failed = 0), processor.process(plan))
        assertEquals(listOf(broken.uri, broken.uri), ocr.calls)

        // 기록은 FAILED로 남고 시도 시각이 갱신돼요(설정의 인식하지 못한 사진 목록에 계속 보여요).
        val record = repository.imports.getValue(broken.key)
        assertEquals(ImportStatus.FAILED, record.status)
        assertEquals(clock, record.importedAt)
        assertTrue(processor.plan(listOf(broken), force = false).toProcess.isEmpty()) // 다음 재시도는 다시 1시간 뒤

        // 파일이 바뀐 뒤 다시 실패해도, 전체 다시 스캔(강제)에서 다시 실패해도 세지 않아요.
        val changed = broken.copy(lastModified = broken.lastModified + 1)
        assertEquals(ScanSummary(totalFiles = 1, failed = 0), processor.processAll(listOf(changed), force = false))
        assertEquals(ScanSummary(totalFiles = 1, failed = 0), processor.processAll(listOf(broken), force = true))
        assertEquals(ImportStatus.FAILED, repository.imports.getValue(broken.key).status)
    }

    @Test
    fun `같은 스캔에서도 새로 실패한 파일만 세요`() = runTest {
        val old = candidate("primary:Pictures/명함/old-broken.jpg")
        assertEquals(Outcome.FAILED, processor.processFile(old))
        val fresh = candidate("primary:Pictures/명함/new-broken.jpg")
        val wasNotCard = candidate("primary:Pictures/명함/was-blank.jpg")
        repository.imports[wasNotCard.key] =
            ImportRecord(wasNotCard.key, 1_000L, 2_000L, null, ImportStatus.NOT_A_CARD, 1L)
        val ok = candidate("primary:Pictures/명함/ok.jpg")
        ocr.texts[ok.uri] = CARD_TEXT

        val summary = processor.processAll(listOf(old, fresh, wasNotCard, ok), force = true)

        // fresh(기록 없음)와 wasNotCard(이전 NOT_A_CARD)는 새 실패, old(이전 FAILED)는 빼요.
        assertEquals(ScanSummary(totalFiles = 4, imported = 1, failed = 2), summary)
        listOf(old, fresh, wasNotCard).forEach {
            assertEquals(it.name, ImportStatus.FAILED, repository.imports.getValue(it.key).status)
        }
    }

    @Test
    fun `이미 FAILED였던 파일이 이번에 등록되면 등록으로 세요`() = runTest {
        val a = candidate("primary:Pictures/명함/later-ok.jpg")
        processor.processFile(a)
        ocr.texts[a.uri] = CARD_TEXT

        assertEquals(ScanSummary(totalFiles = 1, imported = 1), processor.processAll(listOf(a), force = true))
        assertEquals(ImportStatus.IMPORTED, repository.imports.getValue(a.key).status)
    }

    // ---------- 오류 전파 (Checker 실측: 파서 클래스 초기화 실패) ----------

    @Test
    fun `파서의 Error도 FAILED로 기록하고 다음 파일을 계속 처리해요`() = runTest {
        val errors = listOf<() -> Throwable>(
            { ExceptionInInitializerError(IllegalArgumentException("정규식 컴파일 실패")) },
            { NoClassDefFoundError("KoreanCardParserKt") },
            { OutOfMemoryError("테스트") },
            { StackOverflowError() },
        )
        for (makeError in errors) {
            val local = FakeCardRepository()
            val files = listOf(candidate("primary:Pictures/명함/1.jpg"), candidate("primary:Pictures/명함/2.jpg"))
            files.forEach { ocr.texts[it.uri] = CARD_TEXT }
            val throwing = ScanProcessor(
                cardRepository = local,
                cardParser = ThrowingParser(makeError),
                images = images,
                ocr = ocr,
                now = { clock },
            )

            val summary = throwing.processAll(files, force = false)

            val name = makeError()::class.simpleName
            assertEquals("$name", ScanSummary(totalFiles = 2, failed = 2), summary)
            files.forEach { assertEquals("$name", ImportStatus.FAILED, local.imports.getValue(it.key).status) }
        }
    }

    @Test
    fun `OCR 단계의 Error도 FAILED예요`() = runTest {
        val a = candidate("primary:Pictures/명함/huge.jpg")
        ocr.errors[a.uri] = OutOfMemoryError("너무 큰 이미지")

        assertEquals(Outcome.FAILED, processor.processFile(a))
        assertEquals(ImportStatus.FAILED, repository.imports.getValue(a.key).status)
    }

    @Test
    fun `취소는 FAILED로 기록하지 않고 다시 던져요`() = runTest {
        val a = candidate("primary:Pictures/명함/cancel.jpg")
        ocr.errors[a.uri] = CancellationException("취소")

        try {
            processor.processFile(a)
            fail("취소가 전파되어야 해요")
        } catch (e: CancellationException) {
            // 기대한 동작
        }
        assertTrue(repository.imports.isEmpty())
    }

    @Test
    fun `등록 실패 시 사본을 지우고 FAILED로 기록해요`() = runTest {
        val a = candidate("primary:Pictures/명함/db-error.jpg")
        ocr.texts[a.uri] = CARD_TEXT
        repository.failRegister = true

        assertEquals(Outcome.FAILED, processor.processFile(a))

        assertEquals(images.saved.map { it.second }, images.deleted)
        assertTrue(repository.cards.isEmpty())
        assertEquals(ImportStatus.FAILED, repository.imports.getValue(a.key).status)
    }

    @Test
    fun `같은 원본의 명함이 이미 있으면 재사용하고 새 사본은 지워요`() = runTest {
        val a = candidate("primary:Pictures/명함/a.jpg")
        val existingId = repository.insertCard(BusinessCard(name = "이예시", sourceUri = a.key, imagePath = "/data/cards/old.jpg"))
        ocr.texts[a.uri] = CARD_TEXT

        assertEquals(Outcome.IMPORTED, processor.processFile(a))

        assertEquals(1, repository.cards.size)
        assertEquals(existingId, repository.imports.getValue(a.key).cardId)
        assertEquals(listOf("/data/cards/1.jpg"), images.deleted)
    }

    // ---------- 처리 여부 (계획) ----------

    @Test
    fun `이미 처리한 파일은 OCR 없이 건너뛰고 진행률은 처리할 파일만 세요`() = runTest {
        val a = candidate("primary:Pictures/명함/done.jpg")
        val b = candidate("primary:Pictures/명함/new1.jpg")
        val c = candidate("primary:Pictures/명함/new2.jpg")
        ocr.texts[a.uri] = CARD_TEXT
        processor.processAll(listOf(a), force = false)
        ocr.calls.clear()
        ocr.texts[b.uri] = CARD_TEXT
        ocr.texts[c.uri] = CARD_TEXT
        val progress = mutableListOf<Pair<Int, Int>>()

        val plan = processor.plan(listOf(a, b, c), force = false)
        val summary = processor.process(plan) { done, total -> progress += done to total }

        assertEquals(listOf(b, c), plan.toProcess)
        assertEquals(listOf(1 to 2, 2 to 2), progress)
        assertEquals(listOf(b.uri, c.uri), ocr.calls)
        assertEquals(ScanSummary(totalFiles = 3, imported = 2, skipped = 1), summary)
    }

    @Test
    fun `폴더를 상위나 하위로 바꿔도 같은 파일은 다시 등록되지 않아요`() = runTest {
        val underCards = candidate("primary:Pictures/명함/a.jpg", treeDocumentId = "primary:Pictures/명함")
        ocr.texts[underCards.uri] = CARD_TEXT
        processor.processAll(listOf(underCards), force = false)
        val deletedId = repository.cards.keys.single()
        val other = candidate("primary:Pictures/명함/b.jpg", treeDocumentId = "primary:Pictures/명함")
        ocr.texts[other.uri] = CARD_TEXT
        processor.processAll(listOf(other), force = false)
        repository.deleteCard(deletedId) // 사용자가 a를 지움

        // 폴더를 Pictures로 바꿈 → 같은 파일이 다른 tree URI로 보여요.
        val parentA = candidate("primary:Pictures/명함/a.jpg", treeDocumentId = "primary:Pictures")
        val parentB = candidate("primary:Pictures/명함/b.jpg", treeDocumentId = "primary:Pictures")
        assertTrue(parentA.uri != underCards.uri)
        ocr.calls.clear()

        val summary = processor.processAll(listOf(parentA, parentB), force = false)

        assertEquals(ScanSummary(totalFiles = 2, skipped = 2), summary)
        assertTrue(ocr.calls.isEmpty())
        assertEquals(1, repository.cards.size) // b만 남아 있고, 지운 a는 되살아나지 않아요.
    }

    @Test
    fun `FAILED 파일은 일반 스캔에서 1시간 안에는 다시 시도하지 않아요`() = runTest {
        val a = candidate("primary:Pictures/명함/retry.jpg")
        assertEquals(Outcome.FAILED, processor.processFile(a)) // importedAt = 10_000
        ocr.texts[a.uri] = CARD_TEXT

        clock = 10_000L + ScanRules.FAILED_RETRY_INTERVAL_MS - 1
        assertTrue(processor.plan(listOf(a), force = false).toProcess.isEmpty())
        assertEquals(listOf(a), processor.plan(listOf(a), force = true).toProcess)

        val changed = a.copy(size = a.size + 1)
        assertEquals(listOf(changed), processor.plan(listOf(changed), force = false).toProcess)

        clock = 10_000L + ScanRules.FAILED_RETRY_INTERVAL_MS
        assertEquals(ScanSummary(totalFiles = 1, imported = 1), processor.processAll(listOf(a), force = false))
    }

    @Test
    fun `지운 명함은 일반 스캔으로 되살아나지 않고 강제 스캔에서만 다시 등록돼요`() = runTest {
        val a = candidate("primary:Pictures/명함/deleted.jpg")
        ocr.texts[a.uri] = CARD_TEXT
        processor.processFile(a)
        repository.deleteCard(repository.cards.keys.single())

        assertTrue(processor.plan(listOf(a), force = false).toProcess.isEmpty())
        assertEquals(ScanSummary(totalFiles = 1, imported = 1), processor.processAll(listOf(a), force = true))
        assertEquals(repository.cards.keys.single(), repository.imports.getValue(a.key).cardId)
    }

    @Test
    fun `강제 스캔이어도 명함이 남아 있으면 건너뛰어요`() = runTest {
        val a = candidate("primary:Pictures/명함/kept.jpg")
        ocr.texts[a.uri] = CARD_TEXT
        processor.processFile(a)

        assertTrue(processor.plan(listOf(a), force = true).toProcess.isEmpty())
    }

    @Test
    fun `기록 조회가 실패한 파일은 처리 대상에 넣어요`() = runTest {
        val a = candidate("primary:Pictures/명함/lookup-error.jpg")
        val failing = ScanProcessor(
            cardRepository = object : com.jplee.bizcard.domain.CardRepository by repository {
                override suspend fun findImport(sourceUri: String): ImportRecord? = throw IllegalStateException("DB")
            },
            cardParser = SimpleParser,
            images = images,
            ocr = ocr,
        )

        val plan = failing.plan(listOf(a), force = false)
        assertEquals(listOf(a), plan.toProcess)
        // 이전 상태를 모르므로 이번에 실패하면 새 실패로 세요.
        assertTrue(plan.previouslyFailedKeys.isEmpty())
        assertEquals(ScanSummary(totalFiles = 1, failed = 1), failing.process(plan))
    }

    // ---------- 다시 인식 ----------

    private suspend fun storedCard(path: String = "/data/cards/old.jpg", key: String? = null): Long {
        images.existing += path
        return repository.insertCard(
            BusinessCard(
                name = "옛이름",
                company = "직접 고친 회사",
                department = "직접 넣은 부서",
                mobile = "010-0000-0001",
                memo = "지난주 미팅",
                favorite = true,
                imagePath = path,
                sourceUri = key,
                rawText = "옛 원문",
                createdAt = 500L,
                updatedAt = 600L,
            ),
        )
    }

    @Test
    fun `다시 인식은 원본을 우선 쓰고 찾은 필드만 바꿔요`() = runTest {
        val key = DocumentKeys.documentKey(TEST_AUTHORITY, "primary:Pictures/명함/a.jpg")
        val originalUri = "content://$TEST_AUTHORITY/tree/x/document/y"
        originals[key] = originalUri
        val id = storedCard(key = key)
        ocr.texts[originalUri] = "김가상\n010 0000 1234\nsample@example.com" // 회사·부서는 못 찾음
        ocr.texts["file:///data/cards/old.jpg"] = "사본은 쓰이면 안 돼요"
        clock = 99_000L

        assertTrue(processor.reprocess(id))

        assertEquals(listOf(originalUri), ocr.calls)
        val card = repository.cards.getValue(id)
        assertEquals("김가상", card.name)
        assertEquals("직접 고친 회사", card.company) // 빈 OCR 필드는 기존 값 유지
        assertEquals("직접 넣은 부서", card.department)
        assertEquals("010-0000-1234", card.mobile)
        assertEquals("sample@example.com", card.email)
        assertEquals("김가상\n010 0000 1234\nsample@example.com", card.rawText)
        assertEquals("지난주 미팅", card.memo)
        assertTrue(card.favorite)
        assertEquals(500L, card.createdAt)
        assertEquals(99_000L, card.updatedAt)
        assertEquals("/data/cards/old.jpg", card.imagePath) // 사본이 있으면 기존 경로를 그대로 둬요.
        assertTrue(images.saved.isEmpty())
        assertEquals(key, card.sourceUri)
        assertTrue(repository.updateCardCalls.isEmpty()) // 전체 행 덮어쓰기를 쓰지 않아요.
    }

    @Test
    fun `원본에 접근할 수 없으면 사본으로 다시 인식해요`() = runTest {
        val key = DocumentKeys.documentKey(TEST_AUTHORITY, "primary:Other/a.jpg")
        val id = storedCard(key = key) // originals에 없음 = 현재 폴더 밖
        ocr.texts["file:///data/cards/old.jpg"] = CARD_TEXT

        assertTrue(processor.reprocess(id))
        assertEquals(listOf("file:///data/cards/old.jpg"), ocr.calls)
    }

    @Test
    fun `원본 인식이 실패하면 사본으로 다시 시도해요`() = runTest {
        val key = DocumentKeys.documentKey(TEST_AUTHORITY, "primary:Pictures/명함/a.heic")
        val originalUri = "content://$TEST_AUTHORITY/tree/x/document/heic"
        originals[key] = originalUri
        val id = storedCard(key = key)
        ocr.errors[originalUri] = java.io.IOException("HEIC 디코드 불가")
        ocr.texts["file:///data/cards/old.jpg"] = CARD_TEXT

        assertTrue(processor.reprocess(id))
        assertEquals(listOf(originalUri, "file:///data/cards/old.jpg"), ocr.calls)
        assertTrue(images.saved.isEmpty()) // 사본으로 인식했으면 사본을 새로 만들지 않아요.
        assertEquals("/data/cards/old.jpg", repository.cards.getValue(id).imagePath)
    }

    // ---------- 다시 인식 사본 복구 (Checker#2 P3-1) ----------

    @Test
    fun `사본 파일이 없는데 원본으로 다시 인식하면 원본으로 새 사본을 만들어 경로를 저장해요`() = runTest {
        val key = DocumentKeys.documentKey(TEST_AUTHORITY, "primary:Pictures/명함/a.jpg")
        val originalUri = "content://$TEST_AUTHORITY/tree/x/document/y"
        originals[key] = originalUri
        val id = storedCard(key = key)
        images.existing -= "/data/cards/old.jpg" // 사본 파일이 지워짐
        ocr.texts[originalUri] = CARD_TEXT
        clock = 99_000L

        assertTrue(processor.reprocess(id))

        assertEquals(listOf(originalUri), ocr.calls)
        assertEquals(listOf(originalUri to "/data/cards/1.jpg"), images.saved) // 원본으로 사본을 만들어요.
        val card = repository.cards.getValue(id)
        assertEquals("/data/cards/1.jpg", card.imagePath)
        assertEquals("file:///data/cards/1.jpg", images.fileUriOf(card.imagePath!!))
        assertEquals("김가상", card.name)
        assertEquals("지난주 미팅", card.memo)
        assertEquals(99_000L, card.updatedAt)
        assertTrue(images.deleted.isEmpty())
    }

    @Test
    fun `imagePath가 없는 명함도 원본으로 다시 인식하면 사본을 만들어요`() = runTest {
        val key = DocumentKeys.documentKey(TEST_AUTHORITY, "primary:Pictures/명함/no-copy.jpg")
        val originalUri = "content://$TEST_AUTHORITY/tree/x/document/no-copy"
        originals[key] = originalUri
        val id = repository.insertCard(BusinessCard(name = "옛이름", sourceUri = key, imagePath = null))
        ocr.texts[originalUri] = CARD_TEXT

        assertTrue(processor.reprocess(id))

        assertEquals(listOf(originalUri to "/data/cards/1.jpg"), images.saved)
        assertEquals("/data/cards/1.jpg", repository.cards.getValue(id).imagePath)
    }

    @Test
    fun `사본을 다시 만들지 못해도 다시 인식 결과는 저장하고 로그를 남겨요`() = runTest {
        val key = DocumentKeys.documentKey(TEST_AUTHORITY, "primary:Pictures/명함/a.jpg")
        val originalUri = "content://$TEST_AUTHORITY/tree/x/document/y"
        originals[key] = originalUri
        val id = storedCard(key = key)
        images.existing -= "/data/cards/old.jpg"
        images.saveError = { java.io.IOException("저장 공간 부족") }
        ocr.texts[originalUri] = CARD_TEXT
        clock = 99_000L

        assertTrue(processor.reprocess(id))

        val card = repository.cards.getValue(id)
        assertEquals("김가상", card.name)
        assertEquals("010-0000-1234", card.mobile)
        assertEquals(CARD_TEXT, card.rawText)
        assertEquals(99_000L, card.updatedAt)
        assertEquals("/data/cards/old.jpg", card.imagePath) // 새 경로가 없으니 기존 값 그대로
        assertTrue(logs.any { "사본 복구 실패" in it })
    }

    @Test
    fun `사본을 다시 만든 뒤 저장이 실패하면 새 사본을 지우고 false예요`() = runTest {
        val key = DocumentKeys.documentKey(TEST_AUTHORITY, "primary:Pictures/명함/a.jpg")
        val originalUri = "content://$TEST_AUTHORITY/tree/x/document/y"
        originals[key] = originalUri
        val id = storedCard(key = key)
        images.existing -= "/data/cards/old.jpg"
        val before = repository.cards.getValue(id)
        ocr.texts[originalUri] = CARD_TEXT
        repository.failUpdateOcr = true

        assertFalse(processor.reprocess(id))

        assertEquals(listOf("/data/cards/1.jpg"), images.deleted)
        assertEquals(before, repository.cards.getValue(id))
    }

    @Test
    fun `사본이 없어도 원본 인식 결과가 명함 아님이면 사본을 만들지 않아요`() = runTest {
        val key = DocumentKeys.documentKey(TEST_AUTHORITY, "primary:Pictures/명함/a.jpg")
        val originalUri = "content://$TEST_AUTHORITY/tree/x/document/y"
        originals[key] = originalUri
        val id = storedCard(key = key)
        images.existing -= "/data/cards/old.jpg"
        ocr.texts[originalUri] = ""

        assertFalse(processor.reprocess(id))
        assertTrue(images.saved.isEmpty())
    }

    @Test
    fun `다시 인식 중 파서 Error는 false이고 아무것도 바꾸지 않아요`() = runTest {
        val id = storedCard()
        val before = repository.cards.getValue(id)
        ocr.texts["file:///data/cards/old.jpg"] = CARD_TEXT
        val throwing = processor(ThrowingParser { ExceptionInInitializerError(IllegalArgumentException("정규식")) })

        assertFalse(throwing.reprocess(id))
        assertEquals(before, repository.cards.getValue(id))
    }

    @Test
    fun `다시 인식 결과가 명함 아님이면 false이고 기존 값을 지켜요`() = runTest {
        val id = storedCard()
        val before = repository.cards.getValue(id)
        ocr.texts["file:///data/cards/old.jpg"] = ""

        assertFalse(processor.reprocess(id))
        assertEquals(before, repository.cards.getValue(id))
    }

    @Test
    fun `다시 인식할 이미지가 없으면 false예요`() = runTest {
        assertFalse(processor.reprocess(404L))
        val noImage = repository.insertCard(BusinessCard(name = "김가상"))
        assertFalse(processor.reprocess(noImage))
        val missingFile = repository.insertCard(BusinessCard(name = "김가상", imagePath = "/data/cards/gone.jpg"))
        assertFalse(processor.reprocess(missingFile))
        assertTrue(ocr.calls.isEmpty())
    }

    // ---------- 2단계(한자 주소 후보, v1.1) ----------

    /** CARD_TEXT 줄에 주소 후보를 붙이고, 한국어가 빠뜨린 자리에 새 줄을 더한 2단계 결과 */
    private val withAlternatives = OcrResult(
        text = CARD_TEXT,
        lines = CARD_TEXT.lines().map { com.jplee.bizcard.domain.model.OcrLine(it) } +
            com.jplee.bizcard.domain.model.OcrLine("", alternatives = listOf("서울特別市 江南區 論峴洞 45")),
    )

    private fun processorWith(parser: CardParser, alternativesEnabled: Boolean = true) = ScanProcessor(
        cardRepository = repository,
        cardParser = parser,
        images = images,
        ocr = ocr,
        resolveOriginal = { key -> originals[key] },
        now = { clock },
        log = { message, _ -> logs += message },
        info = { message -> logs += message },
        alternativesEnabled = alternativesEnabled,
    )

    @Test
    fun `등록 스캔 - 파서가 원하면 2단계 후보로 다시 파싱한 값을 저장하고 원문은 한국어 결과예요`() = runTest {
        val a = candidate("primary:Pictures/명함/hanja.jpg")
        ocr.texts[a.uri] = CARD_TEXT
        ocr.alternatives[a.uri] = withAlternatives
        val parser = AlternativeAwareParser(wants = true)

        assertEquals(Outcome.IMPORTED, processorWith(parser).processFile(a))

        val card = repository.cards.values.single()
        assertEquals("서울特別市 江南區 論峴洞 45", card.address) // 가짜 파서가 후보를 그대로 써요(한글 변환은 파서 몫).
        assertEquals("김가상", card.name)
        assertEquals(CARD_TEXT, card.rawText)
        assertEquals(listOf(a.uri), ocr.alternativeCalls)
        assertEquals(2, parser.parsed.size)
        assertEquals(1, ocr.closed) // 비트맵을 놓아요.
    }

    @Test
    fun `등록 스캔 - 파서가 원하지 않으면 중국어로 읽지 않아요`() = runTest {
        val a = candidate("primary:Pictures/명함/normal.jpg")
        ocr.texts[a.uri] = CARD_TEXT
        ocr.alternatives[a.uri] = withAlternatives

        assertEquals(Outcome.IMPORTED, processorWith(AlternativeAwareParser(wants = false)).processFile(a))

        assertTrue(ocr.alternativeCalls.isEmpty())
        assertEquals("", repository.cards.values.single().address)
    }

    @Test
    fun `등록 스캔 - 중국어 인식이 실패해도 1단계 결과로 등록하고 FAILED가 아니에요`() = runTest {
        val a = candidate("primary:Pictures/명함/chinese-fails.jpg")
        ocr.texts[a.uri] = CARD_TEXT // alternatives 없음 = 중국어 인식 실패

        assertEquals(Outcome.IMPORTED, processorWith(AlternativeAwareParser(wants = true)).processFile(a))

        val card = repository.cards.values.single()
        assertEquals("김가상", card.name)
        assertEquals("", card.address)
        assertEquals(CARD_TEXT, card.rawText)
        assertEquals(ImportStatus.IMPORTED, repository.imports.getValue(a.key).status)
        assertTrue(logs.any { "중국어 인식 실패" in it })
    }

    @Test
    fun `스위치를 끄면 등록 스캔도 다시 인식도 한 번만 인식해요`() = runTest {
        val a = candidate("primary:Pictures/명함/off.jpg")
        ocr.texts[a.uri] = CARD_TEXT
        ocr.alternatives[a.uri] = withAlternatives
        val parser = AlternativeAwareParser(wants = true)
        val off = processorWith(parser, alternativesEnabled = false)

        assertEquals(Outcome.IMPORTED, off.processFile(a))
        val id = repository.cards.keys.single()
        ocr.texts["file:///data/cards/1.jpg"] = CARD_TEXT
        assertTrue(off.reprocess(id))

        assertTrue(ocr.alternativeCalls.isEmpty())
        assertEquals(0, parser.asked)
        assertEquals("", repository.cards.getValue(id).address)
    }

    @Test
    fun `다시 인식도 2단계를 거쳐 후보로 찾은 주소를 저장하고 메모는 그대로예요`() = runTest {
        val id = storedCard()
        val copyUri = "file:///data/cards/old.jpg"
        ocr.texts[copyUri] = CARD_TEXT
        ocr.alternatives[copyUri] = withAlternatives

        assertTrue(processorWith(AlternativeAwareParser(wants = true)).reprocess(id))

        val card = repository.cards.getValue(id)
        assertEquals("서울特別市 江南區 論峴洞 45", card.address)
        assertEquals(CARD_TEXT, card.rawText)
        assertEquals("지난주 미팅", card.memo)
        assertEquals(listOf(copyUri), ocr.alternativeCalls)
        assertEquals(1, ocr.closed)
    }

    @Test
    fun `다시 인식 - 원본 읽기가 실패하면 사본으로 2단계까지 해요`() = runTest {
        val key = DocumentKeys.documentKey(TEST_AUTHORITY, "primary:Pictures/명함/a.heic")
        val originalUri = "content://$TEST_AUTHORITY/tree/x/document/heic"
        originals[key] = originalUri
        val id = storedCard(key = key)
        ocr.errors[originalUri] = java.io.IOException("HEIC 디코드 불가")
        val copyUri = "file:///data/cards/old.jpg"
        ocr.texts[copyUri] = CARD_TEXT
        ocr.alternatives[copyUri] = withAlternatives

        assertTrue(processorWith(AlternativeAwareParser(wants = true)).reprocess(id))

        assertEquals(listOf(originalUri, copyUri), ocr.calls)
        assertEquals(listOf(copyUri), ocr.alternativeCalls)
        assertEquals("서울特別市 江南區 論峴洞 45", repository.cards.getValue(id).address)
    }

    // ---------- 다시 읽기와 확인이 필요한 칸(v1.2) ----------

    @Test
    fun `등록 스캔 - 확실하지 않으면 다시 읽어 두 번 이상 같은 값을 저장하고 읽은 버전을 남겨요`() = runTest {
        val a = candidate("primary:Pictures/명함/unsure.jpg")
        ocr.texts[a.uri] = CARD_TEXT.replace("김가상", "김가")
        ocr.rereads[a.uri] = CARD_TEXT

        assertEquals(Outcome.IMPORTED, processor(UnsureParser(ReviewField.NAME)).processFile(a))

        val card = repository.cards.values.single()
        assertEquals("김가상", card.name)
        assertEquals(CardReview(nameCandidates = listOf("김가")), card.review)
        assertEquals(BusinessCard.READING_VERSION, card.readVersion)
        assertEquals("원문은 기본 읽기 그대로예요", CARD_TEXT.replace("김가상", "김가"), card.rawText)
        assertEquals(RereadVariant.entries, ocr.rereadCalls)
        assertEquals(1, ocr.closed)
    }

    @Test
    fun `등록 스캔 - 다시 읽기가 실패하면 기본 읽기로 등록하고 확인이 필요하다고 표시해요`() = runTest {
        val a = candidate("primary:Pictures/명함/reread-fails.jpg")
        ocr.texts[a.uri] = CARD_TEXT // rereads 없음 = 다시 읽기 실패

        assertEquals(Outcome.IMPORTED, processor(UnsureParser(ReviewField.COMPANY)).processFile(a))

        val card = repository.cards.values.single()
        assertEquals("(주)샘플테크", card.company)
        assertEquals(setOf(ReviewField.COMPANY), card.review.fields)
        assertEquals(1, ocr.closed)
    }

    @Test
    fun `등록 스캔 - 확실하면 한 번만 읽어요`() = runTest {
        val a = candidate("primary:Pictures/명함/sure.jpg")
        ocr.texts[a.uri] = CARD_TEXT
        ocr.rereads[a.uri] = CARD_TEXT

        assertEquals(Outcome.IMPORTED, processor.processFile(a))

        assertTrue(ocr.rereadCalls.isEmpty())
        assertEquals(CardReview.NONE, repository.cards.values.single().review)
    }

    @Test
    fun `등록 스캔 - 같은 회사 명함에 더 많은 회사 이름으로 맞춰요`() = runTest {
        for (i in 1..2) repository.insertCard(BusinessCard(company = "(주)샘플테그", email = "a$i@sample.example.com", createdAt = 1, updatedAt = 1))
        val a = candidate("primary:Pictures/명함/peer.jpg")
        ocr.texts[a.uri] = CARD_TEXT.replace("sample@example.com", "kim@sample.example.com")

        processor.processAll(listOf(a), force = false)

        val card = repository.cards.values.last()
        assertEquals("(주)샘플테그", card.company)
        assertEquals(listOf("(주)샘플테크"), card.review.companyCandidates)
        assertEquals(2, repository.cards.values.count { it.company == "(주)샘플테그" && it.review == CardReview.NONE })
    }

    @Test
    fun `다시 인식 - 확인 표시와 읽은 버전을 저장하고 읽지 못해 남겨 둔 칸은 표시하지 않아요`() = runTest {
        val id = storedCard()
        repository.cards[id] = repository.cards.getValue(id).copy(review = CardReview(setOf(ReviewField.COMPANY), emptyList(), listOf("옛 후보")))
        ocr.texts["file:///data/cards/old.jpg"] = "김가상\n010 0000 1234" // 회사는 못 찾음

        assertTrue(processor(UnsureParser(ReviewField.NAME, ReviewField.COMPANY)).reprocess(id))

        val card = repository.cards.getValue(id)
        assertEquals("직접 고친 회사", card.company)
        assertEquals(setOf(ReviewField.NAME), card.review.fields)
        assertEquals(emptyList<String>(), card.review.companyCandidates)
        assertEquals(BusinessCard.READING_VERSION, card.readVersion)
    }

    @Test
    fun `저장된 명함 다시 확인은 제안만 저장하고 명함과 사본은 바꾸지 않아요`() = runTest {
        val id = storedCard()
        val before = repository.cards.getValue(id)
        ocr.texts["file:///data/cards/old.jpg"] = CARD_TEXT

        assertEquals(CardRechecker.Outcome.SUGGESTED, processor.recheck(id))

        assertEquals(before.copy(readVersion = BusinessCard.READING_VERSION), repository.cards.getValue(id))
        assertEquals(
            mapOf(SuggestedField.NAME to "김가상", SuggestedField.COMPANY to "(주)샘플테크"),
            repository.suggestions.getValue(id),
        )
        assertTrue(images.saved.isEmpty() && repository.updateCardCalls.isEmpty() && repository.updateOcrCalls.isEmpty())
    }

    @Test
    fun `저장된 명함 다시 확인 - 읽는 동안 사용자가 고친 칸은 제안하지 않아요`() = runTest {
        val id = storedCard()
        val uri = "file:///data/cards/old.jpg"
        ocr.texts[uri] = CARD_TEXT
        ocr.onRecognize[uri] = { repository.cards[id] = repository.cards.getValue(id).copy(name = "방금 고친 이름") }

        assertEquals(CardRechecker.Outcome.SUGGESTED, processor.recheck(id))

        assertEquals(mapOf(SuggestedField.COMPANY to "(주)샘플테크"), repository.suggestions.getValue(id))
        assertEquals("방금 고친 이름", repository.cards.getValue(id).name)
    }

    @Test
    fun `저장된 명함 다시 확인 - 명함이 아니면 제안하지 않고, 읽거나 저장하지 못하면 다음에 다시 해요`() = runTest {
        val notCard = storedCard("/data/cards/a.jpg")
        ocr.texts["file:///data/cards/a.jpg"] = "..."
        assertEquals(CardRechecker.Outcome.UNCHANGED, processor.recheck(notCard))
        assertEquals(BusinessCard.READING_VERSION, repository.cards.getValue(notCard).readVersion)

        val unreadable = storedCard("/data/cards/b.jpg")
        assertEquals(CardRechecker.Outcome.FAILED, processor.recheck(unreadable))

        val unsaved = storedCard("/data/cards/c.jpg")
        ocr.texts["file:///data/cards/c.jpg"] = CARD_TEXT
        repository.failRecheckIds += unsaved
        assertEquals(CardRechecker.Outcome.FAILED, processor.recheck(unsaved))

        assertEquals(listOf(unreadable, unsaved), repository.cardIdsToRecheck())
        assertTrue(repository.suggestions.isEmpty())
        assertEquals(CardRechecker.Outcome.UNCHANGED, processor.recheck(999L)) // 그 사이 지워진 명함
    }

    @Test
    fun `파싱이 실패해도 읽은 이미지는 닫아요`() = runTest {
        val a = candidate("primary:Pictures/명함/parse-error.jpg")
        ocr.texts[a.uri] = CARD_TEXT

        assertEquals(Outcome.FAILED, processor(ThrowingParser { IllegalStateException("파서") }).processFile(a))
        assertEquals(1, ocr.closed)
    }

    // ---------- 사본 정리 ----------

    @Test
    fun cleanupPreservesArchivedImageOutsideVisibleList() = runTest {
        val archived = "/data/cards/archived.jpg"
        repository.archiveImages.add(archived)
        images.existing += archived
        images.existing += "/data/cards/unreferenced.jpg"
        assertEquals(1, processor.cleanupOrphanImages())
        assertEquals(listOf("/data/cards/unreferenced.jpg"), images.deleted)
        assertTrue(archived in images.existing)
    }

    @Test
    fun `사본 정리는 명함이 참조하는 경로를 넘겨요`() = runTest {
        val keep = storedCard(path = "/data/cards/keep.jpg")
        images.existing += "/data/cards/orphan.jpg"

        assertEquals(1, processor.cleanupOrphanImages())

        assertEquals(setOf("/data/cards/keep.jpg"), images.orphanCalls.single())
        assertEquals(listOf("/data/cards/orphan.jpg"), images.deleted)
        assertTrue(repository.cards.containsKey(keep))
    }
}
