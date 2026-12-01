package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.domain.model.ScanSummary
import com.jplee.bizcard.domain.model.valueOf
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/** 명함 폴더에서 찾은 이미지 파일 하나 (SAF document) */
internal data class ScanCandidate(
    /** 파일을 열 때 쓰는 URI: 현재 폴더 tree 기반 document URI */
    val uri: String,
    /** 중복 방지 키: tree와 무관한 정규화 document URI ([DocumentKeys]) */
    val key: String,
    val name: String,
    val mimeType: String,
    val lastModified: Long,
    val size: Long,
)

/** 처리 계획: 실제로 처리할 파일과 기록이 있어 건너뛸 파일 수 */
internal data class ScanPlan(
    val totalFiles: Int,
    val toProcess: List<ScanCandidate>,
    /**
     * [toProcess] 중 처리 기록이 이미 FAILED인 파일의 키. 이 파일이 다시 실패하면
     * [ScanSummary.failed]에 세지 않아요(같은 깨진 파일 때문에 알림이 반복되지 않게).
     */
    val previouslyFailedKeys: Set<String> = emptySet(),
) {
    val skipped: Int get() = totalFiles - toProcess.size
}

/** 계획을 처리한 결과. [stopped]면 폴더가 바뀌어 중간에 멈췄고, 남은 파일은 처리·기록하지 않았어요. */
internal data class ProcessResult(val summary: ScanSummary, val stopped: Boolean)

/** 명함 이미지 사본 저장소 (Android 구현: [CardImageStore]) */
internal interface CardImages {
    /** 원본을 앱 내부 cards 폴더에 복사하고 절대 경로를 돌려줘요. */
    suspend fun save(sourceUri: String): String

    /** [save]로 만든 사본을 지워요 (등록 실패 시 정리용). */
    fun delete(path: String)

    /** 저장된 사본을 OCR에 넘길 file:// URI 문자열. 파일이 없으면 null. */
    fun fileUriOf(path: String): String?

    /** 어떤 명함도 참조하지 않는 사본을 지워요 (쓰는 중인 파일 제외). @return 지운 파일 수 */
    suspend fun deleteOrphans(referencedPaths: Set<String>): Int
}

/**
 * 파일 목록 → 처리 계획(처리 기록 규칙) → OCR·파싱(2단계, [TwoStageReader]) → "명함 아님" 판정 → 사본 저장
 * → 등록+기록(한 트랜잭션). Android 의존이 없어 가짜 저장소/OCR로 단위 테스트해요.
 *
 * 파일 하나의 실패는 Exception뿐 아니라 Error(ExceptionInInitializerError, NoClassDefFoundError,
 * OutOfMemoryError 등)도 FAILED로 기록하고 다음 파일로 넘어가요. 취소(CancellationException)만 다시 던져요.
 * 2단계(중국어 후보)의 실패는 1단계 결과로 이어 가서 FAILED가 되지 않아요.
 */
internal class ScanProcessor(
    private val cardRepository: CardRepository,
    cardParser: CardParser,
    private val images: CardImages,
    /** 이미지(content:// 또는 file:// URI 문자열)를 한국어로 읽고, 필요하면 같은 비트맵을 중국어로 한 번 더 읽어요. */
    private val ocr: StagedOcr,
    /** 정규화 키 → 현재 폴더에서 열 수 있는 원본 URI. 접근할 수 없으면 null */
    private val resolveOriginal: suspend (key: String) -> String? = { null },
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (message: String, error: Throwable?) -> Unit = { _, _ -> },
    /** 장마다 남기는 OCR 요약(숫자만) */
    info: (message: String) -> Unit = {},
    /** 한자 주소용 2단계 인식 스위치 */
    alternativesEnabled: Boolean = ScanConfig.HANJA_ALTERNATIVES_ENABLED,
) {

    private val reader = TwoStageReader(cardParser, alternativesEnabled, info = info, warn = log)
    private val companyChecker = CompanyChecker(cardRepository, log)

    /** 스캔·다시 인식·다시 확인이 겹쳐도 사진은 한 번에 한 장만 읽어요(메모리와 속도). */
    private val imageLock = Mutex()

    enum class Outcome {
        IMPORTED,
        NOT_A_CARD,
        FAILED,

        /** 처리 중 폴더가 바뀌어 실패를 기록하지 않고 멈춤 (이전 폴더 권한 해제로 읽기가 실패한 경우 등) */
        STOPPED,
    }

    /**
     * 처리 기록을 보고 실제로 처리할 파일만 골라요. 기록 조회가 실패한 파일은 처리 대상에 넣어요
     * (등록은 같은 sourceUri 명함을 재사용하므로 중복되지 않아요). 이전 상태를 모르므로 그 파일이 실패하면 새 실패로 세요.
     */
    suspend fun plan(files: List<ScanCandidate>, force: Boolean): ScanPlan {
        val timestamp = now()
        val toProcess = mutableListOf<ScanCandidate>()
        val previouslyFailed = mutableSetOf<String>()
        for (file in files) {
            currentCoroutineContext().ensureActive()
            try {
                val record = cardRepository.findImport(file.key)
                if (shouldProcess(record, file, force, timestamp)) {
                    toProcess += file
                    if (record?.status == ImportStatus.FAILED) previouslyFailed += file.key
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                log("처리 기록 확인 실패: ${file.name}", e)
                toProcess += file
            }
        }
        return ScanPlan(totalFiles = files.size, toProcess = toProcess, previouslyFailedKeys = previouslyFailed)
    }

    private suspend fun shouldProcess(
        record: ImportRecord?,
        file: ScanCandidate,
        force: Boolean,
        timestamp: Long,
    ): Boolean {
        return when (ScanRules.decide(record, force, file.lastModified, file.size, timestamp)) {
            ScanRules.Decision.PROCESS -> true
            ScanRules.Decision.SKIP -> false
            ScanRules.Decision.PROCESS_IF_CARD_MISSING ->
                record?.cardId?.let { cardRepository.getCard(it) } == null
        }
    }

    /**
     * 계획의 파일을 순서대로 처리해요. 한 파일이 실패해도 다음 파일을 계속 처리해요.
     * 실패는 모두 FAILED로 기록하지만(importedAt 갱신, 재시도 정책 그대로), 요약의 failed에는
     * 이번 스캔에서 새로 실패한 파일만 세요([ScanPlan.previouslyFailedKeys]는 빼요).
     * @param onProgress (처리한 수, 처리할 전체 수) — 전체 수는 실제로 처리할 파일 수예요.
     */
    suspend fun process(
        plan: ScanPlan,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> },
    ): ScanSummary = processUntil(plan, isStillCurrent = { true }, onProgress = onProgress).summary

    /**
     * [process]와 같지만, 파일 하나를 처리하기 전마다 [isStillCurrent]로 스캔을 시작한 폴더가 아직 설정의
     * 폴더인지 확인해요. 바뀌었으면 그 자리에서 멈추고 그때까지의 결과를 돌려줘요(남은 파일은 처리·기록하지 않음).
     * 처리하던 파일이 실패했는데 그 사이 폴더가 바뀌었다면(이전 폴더 권한 해제로 읽기 실패 등) FAILED로
     * 기록하지 않고 멈춰요.
     */
    suspend fun processUntil(
        plan: ScanPlan,
        isStillCurrent: suspend () -> Boolean,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> },
    ): ProcessResult {
        var imported = 0
        var notCard = 0
        var failed = 0
        var stopped = false
        val total = plan.toProcess.size
        companyChecker.reset()
        for ((index, file) in plan.toProcess.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (!stillCurrent(isStillCurrent)) {
                stopped = true
                break
            }
            when (processFile(file, isStillCurrent)) {
                Outcome.IMPORTED -> imported++
                Outcome.NOT_A_CARD -> notCard++
                Outcome.FAILED -> if (file.key !in plan.previouslyFailedKeys) failed++
                Outcome.STOPPED -> stopped = true
            }
            if (stopped) break
            onProgress(index + 1, total)
        }
        val summary = ScanSummary(
            totalFiles = plan.totalFiles,
            imported = imported,
            skipped = plan.skipped,
            notCard = notCard,
            failed = failed,
        )
        return ProcessResult(summary, stopped)
    }

    /** 계획 + 처리를 한 번에 (테스트·단순 호출용) */
    suspend fun processAll(
        files: List<ScanCandidate>,
        force: Boolean,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> },
    ): ScanSummary = process(plan(files, force), onProgress)

    /**
     * 파일 하나를 처리해요. 처리 여부는 [plan]에서 이미 정했어요.
     * @param isStillCurrent 실패하거나 "명함 아님"으로 판정했을 때 불러요. false(그 사이 폴더가 바뀜)면
     *   이전 폴더 권한 해제로 읽기가 실패했거나 비어 보였을 수 있어 기록하지 않고 [Outcome.STOPPED]예요.
     */
    suspend fun processFile(
        file: ScanCandidate,
        isStillCurrent: suspend () -> Boolean = { true },
    ): Outcome {
        return try {
            val reading = readCard(file.uri)
            val fields = ScanRules.normalized(reading.fields)
            if (ScanRules.isNotACard(reading.rawText, fields)) {
                if (!stillCurrent(isStillCurrent)) {
                    log("폴더가 바뀌어 처리를 멈춰요(명함 아님 기록 안 함): ${file.name}", null)
                    return Outcome.STOPPED
                }
                record(file, ImportStatus.NOT_A_CARD)
                return Outcome.NOT_A_CARD
            }

            val imagePath = images.save(file.uri)
            val timestamp = now()
            val cardId = try {
                cardRepository.registerScannedCard(
                    card = newCard(fields, reading.review, reading.rawText, file.key, imagePath, timestamp),
                    record = importRecord(file, cardId = null, status = ImportStatus.IMPORTED, at = timestamp),
                )
            } catch (e: CancellationException) {
                // 취소 시점에는 트랜잭션이 이미 끝났을 수도 있어 사본을 지우지 않아요(남으면 고아 정리에서 지워요).
                throw e
            } catch (e: Throwable) {
                images.delete(imagePath)
                throw e
            }
            discardCopyIfReused(cardId, imagePath)
            companyChecker.onRegistered(cardId)
            Outcome.IMPORTED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (!stillCurrent(isStillCurrent)) {
                // 처리하던 중에 폴더가 바뀌었어요. 이전 폴더 권한이 해제돼 실패했을 수 있으니 기록하지 않아요.
                log("폴더가 바뀌어 처리를 멈춰요(실패 기록 안 함): ${file.name}", e)
                return Outcome.STOPPED
            }
            log("명함 처리 실패: ${file.name}", e)
            try {
                record(file, ImportStatus.FAILED)
            } catch (recordError: Throwable) {
                if (recordError is CancellationException) throw recordError
                log("실패 기록 저장 실패: ${file.name}", recordError)
            }
            Outcome.FAILED
        }
    }

    /**
     * 같은 원본의 명함이 이미 있어 그 명함을 재사용했다면 방금 만든 사본은 필요 없어요.
     * 등록은 이미 끝났으므로 여기서 실패해도 FAILED로 바꾸지 않아요(남은 사본은 고아 정리에서 지워요).
     */
    private suspend fun discardCopyIfReused(cardId: Long, imagePath: String) {
        try {
            val stored = cardRepository.getCard(cardId)
            if (stored != null && stored.imagePath != imagePath) images.delete(imagePath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("재사용 명함 확인 실패: id=$cardId", e)
        }
    }

    /** 폴더 확인 자체가 실패하면(취소 제외) 멈추지 않고 계속해요. */
    private suspend fun stillCurrent(check: suspend () -> Boolean): Boolean = try {
        check()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        log("폴더 변경 확인 실패, 계속 처리해요", e)
        true
    }

    private suspend fun record(file: ScanCandidate, status: ImportStatus) {
        cardRepository.recordImport(importRecord(file, cardId = null, status = status, at = now()))
    }

    private fun importRecord(file: ScanCandidate, cardId: Long?, status: ImportStatus, at: Long) = ImportRecord(
        sourceUri = file.key,
        lastModified = file.lastModified,
        size = file.size,
        cardId = cardId,
        status = status,
        importedAt = at,
        displayName = file.name,
    )

    private fun newCard(
        fields: ParsedCardFields,
        review: CardReview,
        rawText: String,
        sourceKey: String,
        imagePath: String,
        timestamp: Long,
    ) = BusinessCard(
        name = fields.name,
        nameEn = fields.nameEn,
        review = review,
        readVersion = BusinessCard.READING_VERSION,
        company = fields.company,
        department = fields.department,
        jobTitle = fields.jobTitle,
        mobile = fields.mobile,
        phone = fields.phone,
        fax = fields.fax,
        email = fields.email,
        website = fields.website,
        address = fields.address,
        imagePath = imagePath,
        sourceUri = sourceKey,
        rawText = rawText,
        createdAt = timestamp,
        updatedAt = timestamp,
    )

    /**
     * 명함 하나를 다시 인식해요.
     * - 현재 폴더에서 원본에 접근할 수 있으면 원본(등록 때와 같은 해상도)으로, 아니면(또는 원본 인식이 실패하면) 사본으로 OCR해요.
     * - 등록 스캔과 같은 2단계 처리([TwoStageReader])를 해요.
     * - OCR이 값을 찾은 필드만 바꾸고 빈 필드는 기존 값을 유지해 updateOcrFields로 저장해요(메모·즐겨찾기 보존).
     * - 사본이 없는데(imagePath가 없거나 그 파일이 없음) 원본으로 인식했으면 원본으로 새 사본을 만들어 imagePath로 함께 저장해요.
     *   사본을 만들지 못해도 인식 결과는 저장하고 로그만 남겨요. 사본이 있으면 기존 경로를 그대로 둬요.
     * - 인식 결과가 "명함 아님"이면 아무것도 바꾸지 않고 false예요. Error를 포함한 모든 실패는 false예요(취소 제외).
     */
    suspend fun reprocess(cardId: Long): Boolean {
        return try {
            val card = cardRepository.getCard(cardId) ?: return false
            val originalUri = card.sourceUri?.takeIf { it.isNotBlank() }?.let { originalOrNull(it) }
            val copyUri = card.imagePath?.takeIf { it.isNotBlank() }?.let { images.fileUriOf(it) }
            val reading = readFirst(listOfNotNull(originalUri, copyUri), cardId) ?: return false
            val parsed = reading.fields
            if (ScanRules.isNotACard(reading.rawText, ScanRules.normalized(parsed))) return false
            // 사본이 없으면 원본만 시도했으므로, 여기까지 왔다면 원본으로 인식한 거예요.
            val restoredPath = if (copyUri == null && originalUri != null) restoreCopy(originalUri, cardId) else null
            try {
                cardRepository.updateOcrFields(
                    id = card.id,
                    fields = ScanRules.mergeOcrFields(card, parsed),
                    rawText = reading.rawText,
                    imagePath = restoredPath ?: card.imagePath,
                    updatedAt = now(),
                    review = reviewAfterReprocess(card, reading),
                    readVersion = BusinessCard.READING_VERSION,
                )
            } catch (e: Throwable) {
                // 취소 시점에는 저장이 끝났을 수도 있어 사본을 남겨요(남으면 고아 정리에서 지워요).
                if (e !is CancellationException) restoredPath?.let(images::delete)
                throw e
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("명함 다시 인식 실패: id=$cardId", e)
            false
        }
    }

    /**
     * 저장된 명함을 지금 방식으로 다시 읽어, 지금 값과 다른 값을 제안으로만 저장해요([RecheckRules], v1.2).
     * 명함 값·원문·사본은 바꾸지 않아요. 사진을 읽지 못하면 표시를 남기지 않고 FAILED예요(다음에 다시 시도).
     */
    suspend fun recheck(cardId: Long): CardRechecker.Outcome {
        return try {
            // 그 사이 지워진 명함은 할 일이 없어요.
            val card = cardRepository.getCard(cardId) ?: return CardRechecker.Outcome.UNCHANGED
            val originalUri = card.sourceUri?.takeIf { it.isNotBlank() }?.let { originalOrNull(it) }
            val copyUri = card.imagePath?.takeIf { it.isNotBlank() }?.let { images.fileUriOf(it) }
            val reading = readFirst(listOfNotNull(originalUri, copyUri), cardId) ?: return CardRechecker.Outcome.FAILED
            val fields = ScanRules.normalized(reading.fields)
            val changes = if (ScanRules.isNotACard(reading.rawText, fields)) {
                emptyMap()
            } else {
                // 저장하기 직전의 값과 비교하고, 읽는 동안 사용자가 고친 칸은 제안하지 않아요.
                val latest = cardRepository.getCard(cardId) ?: card
                RecheckRules.changes(latest, fields, reading.review).filterKeys { card.valueOf(it) == latest.valueOf(it) }
            }
            cardRepository.saveRecheck(cardId, changes)
            if (changes.isEmpty()) CardRechecker.Outcome.UNCHANGED else CardRechecker.Outcome.SUGGESTED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("저장된 명함 다시 확인 실패: id=$cardId", e)
            CardRechecker.Outcome.FAILED
        }
    }

    /** 다시 인식에서 읽지 못해 기존 값을 둔 칸은 확인이 필요하다고 표시하지 않아요(사용자가 넣은 값일 수 있어요). */
    private fun reviewAfterReprocess(card: BusinessCard, reading: CardReading): CardReview {
        var review = reading.review
        if (reading.fields.name.isBlank() && card.name.isNotBlank()) review = review.confirmed(ReviewField.NAME)
        if (reading.fields.company.isBlank() && card.company.isNotBlank()) review = review.confirmed(ReviewField.COMPANY)
        return review
    }

    private suspend fun originalOrNull(key: String): String? = try {
        resolveOriginal(key)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        log("원본 접근 확인 실패", e)
        null
    }

    /** 원본으로 새 사본을 만들어요. 실패하면 null을 돌려주고 로그만 남겨요(다시 인식 결과는 저장해요). */
    private suspend fun restoreCopy(originalUri: String, cardId: Long): String? = try {
        images.save(originalUri)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        log("다시 인식 중 사본 복구 실패(id=$cardId), 인식 결과만 저장해요", e)
        null
    }

    /** 이미지 하나를 읽고 파싱해요(2단계 포함). 읽기 실패·1단계 파싱 실패는 던져요. */
    private suspend fun readCard(imageUri: String): CardReading = imageLock.withLock {
        val pass = ocr.readKorean(imageUri)
        try {
            reader.read(pass)
        } finally {
            pass.close()
        }
    }

    /**
     * 차례대로 읽어 첫 번째로 읽힌 이미지의 결과를 돌려줘요. 이미지 읽기(디코드·한국어 인식)가 실패하면 다음 이미지로,
     * 파싱이 실패하면 던져요(다른 이미지로 다시 해도 같은 파서라서요). 모두 못 읽으면 null
     */
    private suspend fun readFirst(sources: List<String>, cardId: Long): CardReading? = imageLock.withLock {
        for (source in sources) {
            val pass = try {
                ocr.readKorean(source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                log("다시 인식 중 이미지 읽기 실패(id=$cardId), 다음 이미지로 시도해요", e)
                continue
            }
            try {
                return@withLock reader.read(pass)
            } finally {
                pass.close()
            }
        }
        null
    }

    /**
     * 폴더를 끝까지 읽고 끝까지 처리한 스캔에서만 불러요. 이번 목록에 없는 파일의 "명함 아님·처리 실패" 기록을
     * 지워요(지운 명함의 IMPORTED 기록은 저장소가 남겨요). 실패해도 스캔 결과에는 영향이 없어요.
     * @return 지운 기록 수 (실패하면 0)
     */
    suspend fun pruneUnrecognized(presentKeys: Set<String>): Int = try {
        cardRepository.pruneUnrecognizedImports(presentKeys)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        log("지운 사진의 인식 실패 기록 정리 실패", e)
        0
    }

    /** 어떤 명함도 참조하지 않는 사본을 지워요. 스캔 완료 때 불러요. 실패해도 스캔 결과에는 영향이 없어요. */
    suspend fun cleanupOrphanImages(): Int = try {
        val referenced = cardRepository.observeCards().first().mapNotNull { it.imagePath }.toSet()
        images.deleteOrphans(referenced)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        log("사본 폴더 정리 실패", e)
        0
    }
}
