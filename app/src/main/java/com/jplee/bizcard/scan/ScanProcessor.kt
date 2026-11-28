package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.PhoneNumbers
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ScanSummary
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.cancellation.CancellationException

/** 명함 폴더에서 찾은 이미지 파일 하나 (SAF document) */
internal data class ScanCandidate(
    /** buildDocumentUriUsingTree로 만든 document URI 문자열 (중복 방지 키) */
    val uri: String,
    val name: String,
    val mimeType: String,
    val lastModified: Long,
    val size: Long,
)

/** 명함 이미지 사본 저장소 (Android 구현: [CardImageStore]) */
internal interface CardImages {
    /** 원본을 앱 내부 cards 폴더에 복사하고 절대 경로를 돌려줘요. */
    suspend fun save(sourceUri: String): String

    /** [save]로 만든 사본을 지워요 (등록 실패 시 정리용). */
    fun delete(path: String)

    /** 저장된 사본을 OCR에 넘길 file:// URI 문자열. 파일이 없으면 null. */
    fun fileUriOf(path: String): String?
}

/**
 * 파일 목록 → (처리 여부 결정) → OCR → 파싱 → "명함 아님" 판정 → 사본 저장 → 등록 → 처리 기록.
 * Android 의존이 없어 가짜 저장소/OCR로 단위 테스트해요.
 */
internal class ScanProcessor(
    private val cardRepository: CardRepository,
    private val cardParser: CardParser,
    private val images: CardImages,
    /** content:// 또는 file:// URI 문자열 → OCR 결과 */
    private val recognize: suspend (imageUri: String) -> OcrResult,
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (message: String, error: Throwable?) -> Unit = { _, _ -> },
) {

    enum class Outcome { IMPORTED, SKIPPED, NOT_A_CARD, FAILED }

    /**
     * 파일을 순서대로 처리해요. 한 파일이 실패해도 다음 파일을 계속 처리해요.
     * 요약: imported = 새로 등록, failed = 이번에 실패, skipped = 나머지(이미 처리함/명함 아님).
     */
    suspend fun processAll(
        files: List<ScanCandidate>,
        force: Boolean,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> },
    ): ScanSummary {
        var imported = 0
        var skipped = 0
        var failed = 0
        files.forEachIndexed { index, file ->
            currentCoroutineContext().ensureActive()
            when (processFile(file, force)) {
                Outcome.IMPORTED -> imported++
                Outcome.FAILED -> failed++
                Outcome.SKIPPED, Outcome.NOT_A_CARD -> skipped++
            }
            onProgress(index + 1, files.size)
        }
        return ScanSummary(totalFiles = files.size, imported = imported, skipped = skipped, failed = failed)
    }

    suspend fun processFile(file: ScanCandidate, force: Boolean): Outcome {
        return try {
            if (!shouldProcess(file, force)) return Outcome.SKIPPED

            val ocr = recognize(file.uri)
            val fields = cardParser.parse(ocr)
            if (ScanRules.isNotACard(ocr.text, fields)) {
                record(file, cardId = null, status = ImportStatus.NOT_A_CARD)
                return Outcome.NOT_A_CARD
            }

            val imagePath = images.save(file.uri)
            val timestamp = now()
            val cardId = try {
                cardRepository.insertCard(
                    BusinessCard(
                        imagePath = imagePath,
                        sourceUri = file.uri,
                        createdAt = timestamp,
                        updatedAt = timestamp,
                    ).withParsed(fields, ocr.text),
                )
            } catch (e: Throwable) {
                images.delete(imagePath)
                throw e
            }
            try {
                record(file, cardId = cardId, status = ImportStatus.IMPORTED)
            } catch (e: Throwable) {
                // 기록 없이 명함만 남으면 다음 스캔에서 중복 등록되니 되돌려요.
                runCatching { cardRepository.deleteCard(cardId) }
                throw e
            }
            Outcome.IMPORTED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("명함 처리 실패: ${file.name}", e)
            try {
                record(file, cardId = null, status = ImportStatus.FAILED)
            } catch (recordError: Exception) {
                if (recordError is CancellationException) throw recordError
                log("실패 기록 저장 실패: ${file.name}", recordError)
            }
            Outcome.FAILED
        }
    }

    private suspend fun shouldProcess(file: ScanCandidate, force: Boolean): Boolean {
        val record = cardRepository.findImport(file.uri)
        return when (ScanRules.decide(record, force)) {
            ScanRules.Decision.PROCESS -> true
            ScanRules.Decision.SKIP -> false
            ScanRules.Decision.PROCESS_IF_CARD_MISSING ->
                record?.cardId?.let { cardRepository.getCard(it) } == null
        }
    }

    private suspend fun record(file: ScanCandidate, cardId: Long?, status: ImportStatus) {
        cardRepository.recordImport(
            ImportRecord(
                sourceUri = file.uri,
                lastModified = file.lastModified,
                size = file.size,
                cardId = cardId,
                status = status,
                importedAt = now(),
            ),
        )
    }

    /**
     * 저장된 명함 이미지로 OCR을 다시 돌려 필드와 rawText를 덮어써요.
     * 메모/즐겨찾기/생성 시각/이미지/원본 URI는 유지하고 updatedAt만 갱신해요.
     * 이미지가 없거나, 인식 결과가 "명함 아님"이면(사용자 데이터를 빈 값으로 덮지 않도록) false예요.
     */
    suspend fun reprocess(cardId: Long): Boolean {
        return try {
            val card = cardRepository.getCard(cardId) ?: return false
            val path = card.imagePath?.takeIf { it.isNotBlank() } ?: return false
            val fileUri = images.fileUriOf(path) ?: return false
            val ocr = recognize(fileUri)
            val fields = cardParser.parse(ocr)
            if (ScanRules.isNotACard(ocr.text, fields)) return false
            cardRepository.updateCard(card.withParsed(fields, ocr.text).copy(updatedAt = now()))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("명함 다시 인식 실패: id=$cardId", e)
            false
        }
    }

    private fun BusinessCard.withParsed(fields: ParsedCardFields, rawText: String): BusinessCard = copy(
        name = fields.name.trim(),
        company = fields.company.trim(),
        department = fields.department.trim(),
        jobTitle = fields.jobTitle.trim(),
        mobile = formatPhone(fields.mobile),
        phone = formatPhone(fields.phone),
        fax = formatPhone(fields.fax),
        email = fields.email.trim(),
        website = fields.website.trim(),
        address = fields.address.trim(),
        rawText = rawText,
    )

    /** 저장은 PhoneNumbers.format() 결과로 맞춰요 (이미 형식이 맞으면 그대로예요). */
    private fun formatPhone(value: String): String = if (value.isBlank()) "" else PhoneNumbers.format(value)
}
