package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ScanSummary
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.scan.ScanProcessor.Outcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** 가상의 명함 데이터만 써요 (010-0000-xxxx, example.com). */
class ScanProcessorTest {

    private val repository = FakeCardRepository()
    private val images = FakeCardImages()
    private val ocrTexts = mutableMapOf<String, String>()
    private val ocrCalls = mutableListOf<String>()
    private var clock = 10_000L

    private val processor = ScanProcessor(
        cardRepository = repository,
        cardParser = SimpleParser,
        images = images,
        recognize = { uri ->
            ocrCalls += uri
            val text = ocrTexts[uri] ?: throw IOException("디코드 실패: $uri")
            OcrResult(text = text, lines = text.lines().map { OcrLine(it) })
        },
        now = { clock },
    )

    private fun file(name: String, lastModified: Long = 1_000L, size: Long = 2_000L) = ScanCandidate(
        uri = "content://com.android.externalstorage.documents/tree/primary%3A명함/document/primary%3A명함%2F$name",
        name = name,
        mimeType = "image/jpeg",
        lastModified = lastModified,
        size = size,
    )

    private val cardText = "김가상\n(주)샘플테크\n010 0000 1234\nsample@example.com"

    @Test
    fun `새 명함은 사본을 저장하고 등록한 뒤 IMPORTED로 기록해요`() = runTest {
        val a = file("a.jpg", lastModified = 111L, size = 222L)
        ocrTexts[a.uri] = cardText

        assertEquals(Outcome.IMPORTED, processor.processFile(a, force = false))

        val card = repository.cards.values.single()
        assertEquals("김가상", card.name)
        assertEquals("(주)샘플테크", card.company)
        assertEquals("010-0000-1234", card.mobile) // PhoneNumbers.format 적용
        assertEquals("sample@example.com", card.email)
        assertEquals(cardText, card.rawText)
        assertEquals(a.uri, card.sourceUri)
        assertEquals(images.saved.single().second, card.imagePath)
        assertEquals(10_000L, card.createdAt)

        val record = repository.imports.getValue(a.uri)
        assertEquals(ImportStatus.IMPORTED, record.status)
        assertEquals(card.id, record.cardId)
        assertEquals(111L, record.lastModified)
        assertEquals(222L, record.size)
    }

    @Test
    fun `글자가 거의 없으면 NOT_A_CARD로 기록하고 사본을 만들지 않아요`() = runTest {
        val a = file("landscape.jpg")
        ocrTexts[a.uri] = "abc"

        assertEquals(Outcome.NOT_A_CARD, processor.processFile(a, force = false))

        assertTrue(repository.cards.isEmpty())
        assertTrue(images.saved.isEmpty())
        val record = repository.imports.getValue(a.uri)
        assertEquals(ImportStatus.NOT_A_CARD, record.status)
        assertNull(record.cardId)
    }

    @Test
    fun `핵심 필드가 없으면 NOT_A_CARD예요`() = runTest {
        val a = file("menu.jpg")
        ocrTexts[a.uri] = "오늘의 메뉴\n김치찌개 된장찌개"
        val noFieldProcessor = ScanProcessor(
            cardRepository = repository,
            cardParser = object : CardParser {
                override fun parse(result: OcrResult) = ParsedCardFields(address = "서울특별시 중구 예시로 1")
            },
            images = images,
            recognize = { uri -> OcrResult(ocrTexts.getValue(uri), emptyList()) },
            now = { clock },
        )

        assertEquals(Outcome.NOT_A_CARD, noFieldProcessor.processFile(a, force = false))
        assertTrue(repository.cards.isEmpty())
    }

    @Test
    fun `OCR 오류는 FAILED로 기록하고 다음 파일을 계속 처리해요`() = runTest {
        val bad = file("broken.jpg")
        val good = file("good.jpg")
        ocrTexts[good.uri] = cardText

        val summary = processor.processAll(listOf(bad, good), force = false)

        assertEquals(ScanSummary(totalFiles = 2, imported = 1, skipped = 0, failed = 1), summary)
        assertEquals(ImportStatus.FAILED, repository.imports.getValue(bad.uri).status)
        assertEquals(ImportStatus.IMPORTED, repository.imports.getValue(good.uri).status)
    }

    @Test
    fun `FAILED 기록은 다음 일반 스캔에서 다시 시도해요`() = runTest {
        val a = file("retry.jpg")
        assertEquals(Outcome.FAILED, processor.processFile(a, force = false))

        ocrTexts[a.uri] = cardText
        assertEquals(Outcome.IMPORTED, processor.processFile(a, force = false))
        assertEquals(1, repository.cards.size)
    }

    @Test
    fun `이미 처리한 파일은 일반 스캔에서 OCR 없이 건너뛰어요`() = runTest {
        val a = file("done.jpg")
        val b = file("not-card.jpg")
        ocrTexts[a.uri] = cardText
        ocrTexts[b.uri] = "abc"
        processor.processAll(listOf(a, b), force = false)
        ocrCalls.clear()

        val summary = processor.processAll(listOf(a, b), force = false)

        assertEquals(ScanSummary(totalFiles = 2, imported = 0, skipped = 2, failed = 0), summary)
        assertTrue(ocrCalls.isEmpty())
        assertEquals(1, repository.cards.size)
    }

    @Test
    fun `지운 명함은 일반 스캔으로 되살아나지 않고 강제 스캔에서만 다시 등록돼요`() = runTest {
        val a = file("deleted.jpg")
        ocrTexts[a.uri] = cardText
        processor.processFile(a, force = false)
        val firstId = repository.cards.keys.single()
        repository.deleteCard(firstId)

        assertEquals(Outcome.SKIPPED, processor.processFile(a, force = false))
        assertTrue(repository.cards.isEmpty())

        assertEquals(Outcome.IMPORTED, processor.processFile(a, force = true))
        val newId = repository.cards.keys.single()
        assertEquals(newId, repository.imports.getValue(a.uri).cardId)
    }

    @Test
    fun `강제 스캔이어도 명함이 남아 있으면 건너뛰어요`() = runTest {
        val a = file("kept.jpg")
        ocrTexts[a.uri] = cardText
        processor.processFile(a, force = false)
        ocrCalls.clear()

        assertEquals(Outcome.SKIPPED, processor.processFile(a, force = true))
        assertTrue(ocrCalls.isEmpty())
        assertEquals(1, repository.cards.size)
    }

    @Test
    fun `강제 스캔은 명함 아님으로 기록된 파일도 다시 판정해요`() = runTest {
        val a = file("dark.jpg")
        ocrTexts[a.uri] = "abc"
        processor.processFile(a, force = false)

        ocrTexts[a.uri] = cardText
        assertEquals(Outcome.SKIPPED, processor.processFile(a, force = false))
        assertEquals(Outcome.IMPORTED, processor.processFile(a, force = true))
    }

    @Test
    fun `등록 실패 시 사본을 지우고 FAILED로 기록해요`() = runTest {
        val a = file("db-error.jpg")
        ocrTexts[a.uri] = cardText
        repository.failInsert = true

        assertEquals(Outcome.FAILED, processor.processFile(a, force = false))

        assertEquals(images.saved.map { it.second }, images.deleted)
        assertEquals(ImportStatus.FAILED, repository.imports.getValue(a.uri).status)
    }

    @Test
    fun `처리 기록 저장에 실패하면 등록한 명함을 되돌려요`() = runTest {
        val a = file("record-error.jpg")
        ocrTexts[a.uri] = cardText
        repository.failRecordStatus = ImportStatus.IMPORTED

        assertEquals(Outcome.FAILED, processor.processFile(a, force = false))

        assertTrue(repository.cards.isEmpty())
        assertEquals(ImportStatus.FAILED, repository.imports.getValue(a.uri).status)
    }

    @Test
    fun `진행 상황을 파일마다 알려요`() = runTest {
        val files = listOf(file("1.jpg"), file("2.jpg"), file("3.jpg"))
        files.forEach { ocrTexts[it.uri] = cardText }
        val progress = mutableListOf<Pair<Int, Int>>()

        processor.processAll(files, force = false) { done, total -> progress += done to total }

        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), progress)
    }

    @Test
    fun `빈 목록이면 빈 요약이에요`() = runTest {
        assertEquals(ScanSummary(), processor.processAll(emptyList(), force = true))
    }

    // ---------- reprocess ----------

    @Test
    fun `reprocess는 필드와 rawText만 덮어쓰고 메모 즐겨찾기 생성시각은 유지해요`() = runTest {
        val path = "/data/cards/old.jpg"
        images.existing += path
        val id = repository.insertCard(
            BusinessCard(
                name = "옛이름",
                company = "옛회사",
                memo = "지난주 미팅",
                favorite = true,
                imagePath = path,
                sourceUri = "content://test/doc/1",
                rawText = "옛 원문",
                createdAt = 500L,
                updatedAt = 600L,
            ),
        )
        ocrTexts["file://$path"] = cardText
        clock = 99_000L

        assertTrue(processor.reprocess(id))

        val card = repository.cards.getValue(id)
        assertEquals("김가상", card.name)
        assertEquals("(주)샘플테크", card.company)
        assertEquals("010-0000-1234", card.mobile)
        assertEquals(cardText, card.rawText)
        assertEquals("지난주 미팅", card.memo)
        assertTrue(card.favorite)
        assertEquals(500L, card.createdAt)
        assertEquals(99_000L, card.updatedAt)
        assertEquals(path, card.imagePath)
        assertEquals("content://test/doc/1", card.sourceUri)
    }

    @Test
    fun `reprocess는 명함이나 이미지가 없으면 false예요`() = runTest {
        assertFalse(processor.reprocess(404L))

        val noImage = repository.insertCard(BusinessCard(name = "김가상"))
        assertFalse(processor.reprocess(noImage))

        val missingFile = repository.insertCard(BusinessCard(name = "김가상", imagePath = "/data/cards/gone.jpg"))
        assertFalse(processor.reprocess(missingFile))
    }

    @Test
    fun `reprocess 인식 결과가 비면 기존 값을 지키고 false예요`() = runTest {
        val path = "/data/cards/blank.jpg"
        images.existing += path
        val original = BusinessCard(name = "김가상", mobile = "010-0000-1234", imagePath = path, updatedAt = 1L)
        val id = repository.insertCard(original)
        ocrTexts["file://$path"] = ""

        assertFalse(processor.reprocess(id))
        assertEquals(original.copy(id = id), repository.cards[id])
    }

    @Test
    fun `reprocess OCR 오류는 false예요`() = runTest {
        val path = "/data/cards/error.jpg"
        images.existing += path
        val id = repository.insertCard(BusinessCard(name = "김가상", imagePath = path))

        assertFalse(processor.reprocess(id))
    }

    // ---------- 가짜 구현 ----------

    /** 첫 줄 = 이름, "(주)" 포함 = 회사, 010 시작 = 휴대폰, @ 포함 = 이메일 */
    private object SimpleParser : CardParser {
        override fun parse(result: OcrResult): ParsedCardFields {
            val lines = result.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            return ParsedCardFields(
                name = lines.firstOrNull { it.length in 2..4 && it.all { c -> c in '가'..'힣' } }.orEmpty(),
                company = lines.firstOrNull { "(주)" in it }.orEmpty(),
                mobile = lines.firstOrNull { it.startsWith("010") }.orEmpty(),
                email = lines.firstOrNull { "@" in it }.orEmpty(),
            )
        }
    }

    private class FakeCardImages : CardImages {
        val saved = mutableListOf<Pair<String, String>>()
        val deleted = mutableListOf<String>()
        val existing = mutableSetOf<String>()

        override suspend fun save(sourceUri: String): String {
            val path = "/data/cards/${saved.size + 1}.jpg"
            saved += sourceUri to path
            existing += path
            return path
        }

        override fun delete(path: String) {
            deleted += path
            existing -= path
        }

        override fun fileUriOf(path: String): String? = if (path in existing) "file://$path" else null
    }

    private class FakeCardRepository : CardRepository {
        val cards = linkedMapOf<Long, BusinessCard>()
        val imports = linkedMapOf<String, ImportRecord>()
        var failInsert = false
        var failRecordStatus: ImportStatus? = null
        private var nextId = 1L

        override fun observeCards(query: String, sortOrder: SortOrder): Flow<List<BusinessCard>> =
            flowOf(cards.values.toList())

        override fun observeCard(id: Long): Flow<BusinessCard?> = flowOf(cards[id])

        override suspend fun getCard(id: Long): BusinessCard? = cards[id]

        override suspend fun insertCard(card: BusinessCard): Long {
            if (failInsert) throw IllegalStateException("DB 오류")
            val id = nextId++
            cards[id] = card.copy(id = id)
            return id
        }

        override suspend fun updateCard(card: BusinessCard) {
            cards[card.id] = card
        }

        override suspend fun deleteCard(id: Long) {
            cards.remove(id)
        }

        override suspend fun cardCount(): Int = cards.size

        override suspend fun findImport(sourceUri: String): ImportRecord? = imports[sourceUri]

        override suspend fun recordImport(record: ImportRecord) {
            if (record.status == failRecordStatus) throw IllegalStateException("기록 저장 오류")
            imports[record.sourceUri] = record
        }

        override suspend fun allImports(): List<ImportRecord> = imports.values.toList()
    }
}
