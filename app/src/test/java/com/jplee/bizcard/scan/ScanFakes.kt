package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.SettingsRepository
import com.jplee.bizcard.domain.model.AppSettings
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardAnalysis
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.CardSuggestion
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.domain.model.SuggestedField
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

/*
 * scan 단위 테스트용 가짜 구현. 가상의 데이터만 써요 (010-0000-xxxx, example.com).
 */

internal const val TEST_AUTHORITY = "com.android.externalstorage.documents"

/** documentId(예: "primary:Pictures/명함/a.jpg")와 선택한 폴더(tree documentId)로 스캔 후보를 만들어요. */
internal fun candidate(
    documentId: String,
    treeDocumentId: String = "primary:Pictures/명함",
    lastModified: Long = 1_000L,
    size: Long = 2_000L,
): ScanCandidate {
    val treeUri = "content://$TEST_AUTHORITY/tree/${DocumentKeys.encode(treeDocumentId)}"
    return ScanCandidate(
        uri = "$treeUri/document/${DocumentKeys.encode(documentId)}",
        key = DocumentKeys.documentKey(TEST_AUTHORITY, documentId),
        name = documentId.substringAfterLast('/'),
        mimeType = "image/jpeg",
        lastModified = lastModified,
        size = size,
    )
}

/** 첫 한글 2~4자 줄 = 이름, "(주)" 포함 = 회사, 010 시작 = 휴대폰, @ 포함 = 이메일 */
internal object SimpleParser : CardParser {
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

/** 파싱할 때마다 주어진 Error를 던지는 파서 (기기에서 본 ExceptionInInitializerError 재현용) */
internal class ThrowingParser(private val error: () -> Throwable) : CardParser {
    override fun parse(result: OcrResult): ParsedCardFields = throw error()
}

internal class FakeCardImages : CardImages {
    val saved = mutableListOf<Pair<String, String>>()
    val deleted = mutableListOf<String>()
    val existing = mutableSetOf<String>()
    val orphanCalls = mutableListOf<Set<String>>()
    /** 설정하면 save가 이 오류를 던져요 (디코드 실패, 저장 공간 부족 등). */
    var saveError: (() -> Throwable)? = null

    override suspend fun save(sourceUri: String): String {
        saveError?.let { throw it() }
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

    override suspend fun deleteOrphans(referencedPaths: Set<String>): Int {
        orphanCalls += referencedPaths
        val orphans = existing.filter { it !in referencedPaths }
        orphans.forEach(::delete)
        return orphans.size
    }
}

/**
 * Room 구현과 같은 약속을 지키는 메모리 저장소:
 * registerScannedCard는 한 번에(같은 sourceUri 명함 재사용), updateOcrFields/setFavorite는 해당 열만 바꿔요.
 */
internal class FakeCardRepository : CardRepository {
    val cards = linkedMapOf<Long, BusinessCard>()
    val archiveImages = mutableSetOf<String>()
    override suspend fun referencedImagePaths(): Set<String> =
        cards.values.mapNotNull { it.imagePath }.toSet() + archiveImages
    val imports = linkedMapOf<String, ImportRecord>()
    var failRegister = false
    var failUpdateOcr = false
    var failRecordStatus: ImportStatus? = null
    val updateCardCalls = mutableListOf<BusinessCard>()
    /** updateOcrFields 호출 기록(명함 id) */
    val updateOcrCalls = mutableListOf<Long>()
    /** 이 id의 updateOcrFields·getCard는 실패해요(명함 하나의 저장 실패 재현용). */
    val failUpdateOcrIds = mutableSetOf<Long>()
    val failGetCardIds = mutableSetOf<Long>()
    private var nextId = 1L

    override fun observeCards(query: String, sortOrder: SortOrder, favoritesFirst: Boolean): Flow<List<BusinessCard>> =
        flowOf(cards.values.toList())

    override fun observeCard(id: Long): Flow<BusinessCard?> = flowOf(cards[id])

    override suspend fun getCard(id: Long): BusinessCard? {
        if (id in failGetCardIds) throw IllegalStateException("DB 읽기 오류")
        return cards[id]
    }

    override suspend fun insertCard(card: BusinessCard): Long {
        val id = nextId++
        cards[id] = card.copy(id = id)
        return id
    }

    override suspend fun updateCard(card: BusinessCard) {
        updateCardCalls += card
        cards[card.id] = card
    }

    override suspend fun deleteCard(id: Long) {
        cards.remove(id)
        imports.replaceAll { _, record -> if (record.cardId == id) record.copy(cardId = null) else record }
    }

    override suspend fun cardCount(): Int = cards.size

    override suspend fun findImport(sourceUri: String): ImportRecord? = imports[sourceUri]

    override suspend fun recordImport(record: ImportRecord) {
        if (record.status == failRecordStatus) throw IllegalStateException("기록 저장 오류")
        imports[record.sourceUri] = record
    }

    override suspend fun allImports(): List<ImportRecord> = imports.values.toList()

    override suspend fun registerScannedCard(card: BusinessCard, record: ImportRecord): Long {
        if (failRegister) throw IllegalStateException("DB 오류")
        val existing = cards.values.firstOrNull { it.sourceUri == card.sourceUri && card.sourceUri != null }?.id
        val id = existing ?: insertCard(card)
        imports[record.sourceUri] = record.copy(cardId = id, status = ImportStatus.IMPORTED)
        return id
    }

    override suspend fun updateOcrFields(
        id: Long,
        fields: ParsedCardFields,
        rawText: String,
        imagePath: String?,
        updatedAt: Long,
        review: CardReview?,
        readVersion: Int?,
    ) {
        if (failUpdateOcr || id in failUpdateOcrIds) throw IllegalStateException("DB 오류")
        updateOcrCalls += id
        val card = cards[id] ?: return
        cards[id] = card.copy(
            name = fields.name, nameEn = fields.nameEn, company = fields.company, department = fields.department,
            jobTitle = fields.jobTitle, mobile = fields.mobile, phone = fields.phone, fax = fields.fax,
            email = fields.email, website = fields.website, address = fields.address,
            rawText = rawText, imagePath = imagePath, updatedAt = updatedAt,
            review = review ?: card.review, readVersion = readVersion ?: card.readVersion,
        )
    }

    /** saveRecheck로 저장한 제안(명함 id → 바뀔 값) */
    val suggestions = linkedMapOf<Long, Map<SuggestedField, String>>()
    /** 이 id의 saveRecheck는 실패해요. */
    val failRecheckIds = mutableSetOf<Long>()

    override fun observeSuggestions(): Flow<List<CardSuggestion>> = flowOf(
        suggestions.mapNotNull { (id, changes) -> cards[id]?.let { CardSuggestion(it, changes) } },
    )

    override suspend fun cardIdsToRecheck(): List<Long> = cards.values
        .filter { it.readVersion < BusinessCard.READING_VERSION && (it.imagePath != null || it.sourceUri != null) }
        .map { it.id }

    override suspend fun saveRecheck(cardId: Long, changes: Map<SuggestedField, String>) {
        if (cardId in failRecheckIds) throw IllegalStateException("DB 오류")
        val card = cards[cardId] ?: return
        cards[cardId] = card.copy(readVersion = BusinessCard.READING_VERSION)
        if (changes.isEmpty()) suggestions.remove(cardId) else suggestions[cardId] = changes
    }

    override suspend fun setFavorite(id: Long, favorite: Boolean) {
        cards[id]?.let { cards[id] = it.copy(favorite = favorite) }
    }

    /** pruneUnrecognizedImports 호출 기록(넘겨받은 키 집합) */
    val pruneCalls = mutableListOf<Set<String>>()
    var pruneError: (() -> Throwable)? = null

    /** Room 구현과 같은 약속: 목록에 없는 NOT_A_CARD·FAILED(cardId 없음)만 지우고 IMPORTED는 남겨요. */
    override suspend fun pruneUnrecognizedImports(presentKeys: Set<String>): Int {
        pruneCalls += presentKeys
        pruneError?.let { throw it() }
        val stale = imports.values.filter {
            it.cardId == null &&
                (it.status == ImportStatus.NOT_A_CARD || it.status == ImportStatus.FAILED) &&
                it.sourceUri !in presentKeys
        }
        stale.forEach { imports.remove(it.sourceUri) }
        return stale.size
    }
}

internal class FakeSettingsRepository(folderUri: String? = null, parserVersion: Int = 0) : SettingsRepository {
    private val state = MutableStateFlow(AppSettings(folderUri = folderUri, parserVersion = parserVersion))
    var currentError: (() -> Throwable)? = null
    var saveError: (() -> Throwable)? = null
    val savedFolders = mutableListOf<String?>()
    val savedParserVersions = mutableListOf<Int>()
    var parserVersionSaveError: (() -> Throwable)? = null

    override suspend fun setCallerIdEnabled(enabled: Boolean) {
        state.value = state.value.copy(callerIdEnabled = enabled)
    }

    override suspend fun setParserVersion(version: Int) {
        parserVersionSaveError?.let { throw it() }
        savedParserVersions += version
        state.value = state.value.copy(parserVersion = version)
    }

    override val settings: Flow<AppSettings> = state

    override suspend fun current(): AppSettings {
        currentError?.let { throw it() }
        return state.value
    }

    override suspend fun setFolderUri(uri: String?) {
        saveError?.let { throw it() }
        savedFolders += uri
        state.value = state.value.copy(folderUri = uri)
    }

    override suspend fun setSortOrder(order: SortOrder) {
        state.value = state.value.copy(sortOrder = order)
    }

    override suspend fun setLastScanAt(timestamp: Long) {
        state.value = state.value.copy(lastScanAt = timestamp)
    }

    val value: AppSettings get() = state.value
}

/**
 * 정해 둔 URI별 OCR 텍스트를 돌려주는 가짜 인식기(1단계 한국어). 없는 URI는 디코드 실패로 봐요.
 * 2단계(중국어 후보)는 [alternatives]에 URI별 결과를 넣으면 그 결과를, 없으면 실패를 돌려줘요.
 */
internal class FakeOcr : StagedOcr {
    val texts = mutableMapOf<String, String>()
    val errors = mutableMapOf<String, Throwable>()
    val calls = mutableListOf<String>()
    /** 이 URI를 인식하기 시작할 때 실행할 일 (스캔 중 폴더 변경 재현용) */
    val onRecognize = mutableMapOf<String, suspend () -> Unit>()
    /** URI별 2단계 결과(후보를 붙인 결과). 없으면 2단계가 실패해요. */
    val alternatives = mutableMapOf<String, OcrResult>()
    /** 2단계를 부른 URI */
    val alternativeCalls = mutableListOf<String>()
    /** URI별로 다른 크기로 다시 읽은 글자. 없으면 다시 읽기가 실패해요. */
    val rereads = mutableMapOf<String, String>()
    val rereadCalls = mutableListOf<RereadVariant>()
    /** 닫은 이미지 수 */
    var closed = 0

    suspend fun recognize(uri: String): OcrResult {
        calls += uri
        onRecognize[uri]?.invoke()
        errors[uri]?.let { throw it }
        val text = texts[uri] ?: throw java.io.IOException("디코드 실패: $uri")
        return OcrResult(text = text, lines = text.lines().map { com.jplee.bizcard.domain.model.OcrLine(it) })
    }

    override suspend fun readKorean(imageUri: String): KoreanPass {
        val first = recognize(imageUri)
        return object : KoreanPass {
            override val result: OcrResult = first
            override val elapsedMs: Long = 0
            override suspend fun readAlternatives(): AlternativePass {
                alternativeCalls += imageUri
                val second = alternatives[imageUri] ?: throw IllegalStateException("중국어 인식 실패")
                return AlternativePass(second, chineseMs = 0, stats = AlternativeReadings.Stats())
            }
            override suspend fun reread(variant: RereadVariant): OcrResult {
                rereadCalls += variant
                val text = rereads[imageUri] ?: throw IllegalStateException("다시 읽기 실패")
                return OcrResult(text = text, lines = text.lines().map { com.jplee.bizcard.domain.model.OcrLine(it) })
            }
            override fun close() {
                closed++
            }
        }
    }
}

/**
 * 한자 주소 후보를 쓰는 가짜 파서: [SimpleParser] 필드에, 줄 후보 중 "特別市"가 든 첫 후보를 주소로 더해요.
 * [wants]가 true면 늘 후보를 달라고 해요. 받은 OCR 결과와 질문 횟수를 기록해요.
 */
internal class AlternativeAwareParser(private val wants: Boolean = true) : CardParser {
    val parsed = mutableListOf<OcrResult>()
    var asked = 0

    override fun parse(result: OcrResult): ParsedCardFields {
        parsed += result
        val address = result.lines.flatMap { it.alternatives }.firstOrNull { "特別市" in it }.orEmpty()
        return SimpleParser.parse(result).copy(address = address)
    }

    override fun wantsAlternativeReadings(result: OcrResult, parsed: ParsedCardFields): Boolean {
        asked++
        return wants
    }
}

/** 값은 [SimpleParser]와 같지만 [unsure]의 칸을 확실하게 읽지 못했다고 하는 파서 */
internal class UnsureParser(private vararg val unsure: ReviewField) : CardParser {
    override fun parse(result: OcrResult): ParsedCardFields = SimpleParser.parse(result)
    override fun analyze(result: OcrResult) = CardAnalysis(parse(result), rereadFields = unsure.toSet())
}

internal const val CARD_TEXT = "김가상\n(주)샘플테크\n010 0000 1234\nsample@example.com"
