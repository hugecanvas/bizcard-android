package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ScanSummary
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

    private fun processor(parser: CardParser = SimpleParser) = ScanProcessor(
        cardRepository = repository,
        cardParser = parser,
        images = images,
        recognize = { uri -> ocr.recognize(uri) },
        resolveOriginal = { key -> originals[key] },
        now = { clock },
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
                recognize = { uri -> ocr.recognize(uri) },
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
            recognize = { uri -> ocr.recognize(uri) },
        )

        assertEquals(listOf(a), failing.plan(listOf(a), force = false).toProcess)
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
        assertEquals("/data/cards/old.jpg", card.imagePath)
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

    // ---------- 사본 정리 ----------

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
