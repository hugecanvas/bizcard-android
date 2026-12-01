package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.PhoneNumbers
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ScanFailure
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 스캔 파이프라인의 순수 규칙 모음이에요.
 * Android 클래스에 의존하지 않아서 JVM 단위 테스트로 검증해요.
 */
internal object ScanRules {

    /** 이보다 글자 수(공백 제외)가 적으면 명함이 아니라고 봐요. */
    const val MIN_CARD_TEXT_LENGTH = 5

    /** 지정 폴더(깊이 0) 아래로 몇 단계의 하위 폴더까지 내려갈지 */
    const val MAX_FOLDER_DEPTH = 3

    /** OCR용 디코드: 긴 변 최대 픽셀 (등록·다시 인식 모두 원본은 이 해상도로 읽어요) */
    const val OCR_MAX_LONG_SIDE = 2048

    /** 앱 내부 사본: 긴 변 최대 픽셀 */
    const val STORE_MAX_LONG_SIDE = 1600

    /** 한 번에 디코드할 최대 픽셀 수 (ARGB_8888 기준 약 16MB) */
    const val MAX_DECODE_PIXELS: Long = 2048L * 2048L

    /** 일반 스캔에서 FAILED 파일을 다시 시도하기까지 기다리는 시간 (파일이 바뀌면 바로 다시 시도) */
    const val FAILED_RETRY_INTERVAL_MS: Long = 60L * 60L * 1000L

    /** 사본 폴더 정리 때 이보다 최근에 바뀐 파일은 쓰는 중일 수 있어 건드리지 않아요. */
    const val ORPHAN_MIN_AGE_MS: Long = 10L * 60L * 1000L

    /** 사본을 쓰는 중에 쓰는 임시 파일 확장자 */
    const val TEMP_SUFFIX = ".tmp"

    val IMAGE_MIME_TYPES: Set<String> = setOf(
        "image/jpeg",
        "image/jpg",
        "image/pjpeg",
        "image/png",
        "image/webp",
        "image/heic",
        "image/heif",
    )

    val IMAGE_EXTENSIONS: Set<String> = setOf("jpg", "jpeg", "png", "webp", "heic", "heif")

    /** MIME을 모를 때 제공자가 돌려주는 값들 → 확장자로 판단해요. */
    private val UNKNOWN_MIME_TYPES = setOf("", "application/octet-stream", "*/*")

    enum class Decision {
        /** OCR부터 다시 처리 */
        PROCESS,

        /** 건너뜀 */
        SKIP,

        /** 기록에 연결된 명함이 아직 있으면 건너뛰고, 없으면(사용자가 지움) 처리 */
        PROCESS_IF_CARD_MISSING,
    }

    /**
     * 처리 기록을 보고 이 파일을 처리할지 정해요.
     * - 기록 없음: 처리
     * - FAILED: 강제 스캔이면 항상, 일반 스캔이면 파일이 바뀌었거나(lastModified/size)
     *   마지막 시도 후 [FAILED_RETRY_INTERVAL_MS]가 지났을 때만 처리
     * - NOT_A_CARD: 강제 스캔이면 항상, 일반 스캔이면 파일이 바뀌었을 때만(lastModified/size) 처리
     *   (같은 이름으로 다시 찍어 덮어쓴 사진을 다시 보도록)
     * - IMPORTED: 일반 스캔은 건너뜀(파일이 바뀌어도). 강제 스캔은 연결된 명함이 없으면 처리
     */
    fun decide(
        record: ImportRecord?,
        force: Boolean,
        lastModified: Long,
        size: Long,
        now: Long,
    ): Decision = when {
        record == null -> Decision.PROCESS
        record.status == ImportStatus.FAILED ->
            if (force || isChanged(record, lastModified, size) || now - record.importedAt >= FAILED_RETRY_INTERVAL_MS) {
                Decision.PROCESS
            } else {
                Decision.SKIP
            }
        record.status == ImportStatus.NOT_A_CARD && !force ->
            if (isChanged(record, lastModified, size)) Decision.PROCESS else Decision.SKIP
        !force -> Decision.SKIP
        record.cardId == null -> Decision.PROCESS
        else -> Decision.PROCESS_IF_CARD_MISSING
    }

    private fun isChanged(record: ImportRecord, lastModified: Long, size: Long): Boolean =
        record.lastModified != lastModified || record.size != size

    /**
     * "명함 아님" 판정: OCR 글자가 [MIN_CARD_TEXT_LENGTH]자 미만이거나,
     * 파싱 결과에 이름/회사/전화(휴대폰·유선·팩스)/이메일이 하나도 없으면 명함이 아니에요.
     */
    fun isNotACard(text: String, fields: ParsedCardFields): Boolean {
        val meaningful = text.count { !it.isWhitespace() }
        if (meaningful < MIN_CARD_TEXT_LENGTH) return true
        return listOf(fields.name, fields.company, fields.mobile, fields.phone, fields.fax, fields.email)
            .all { it.isBlank() }
    }

    /** 파서 결과를 저장 형식으로 다듬어요: 앞뒤 공백 제거, 전화번호는 PhoneNumbers.format() */
    fun normalized(fields: ParsedCardFields): ParsedCardFields = ParsedCardFields(
        name = fields.name.trim(),
        nameEn = fields.nameEn.trim(),
        company = fields.company.trim(),
        department = fields.department.trim(),
        jobTitle = fields.jobTitle.trim(),
        mobile = formatPhone(fields.mobile),
        phone = formatPhone(fields.phone),
        fax = formatPhone(fields.fax),
        email = fields.email.trim(),
        website = fields.website.trim(),
        address = fields.address.trim(),
    )

    private fun formatPhone(value: String): String = if (value.isBlank()) "" else PhoneNumbers.format(value)

    /**
     * 다시 인식 결과 병합: OCR이 값을 찾은 필드만 바꾸고, 빈 필드는 기존 명함 값을 그대로 둬요.
     * (사용자가 손으로 넣은 값이 OCR이 못 찾았다는 이유로 지워지지 않게 해요.)
     * 유선 칸에 있던 휴대폰 번호를 휴대폰 칸에서 찾았으면, 같은 번호가 두 칸에 남지 않게 유선 칸을 비워요.
     */
    fun mergeOcrFields(existing: BusinessCard, ocr: ParsedCardFields): ParsedCardFields {
        val found = normalized(ocr)
        fun pick(ocrValue: String, current: String) = ocrValue.ifBlank { current }
        val movedToMobile = existing.mobile.isBlank() && found.mobile.isNotBlank() &&
            PhoneNumbers.toDomesticDigits(existing.phone) == PhoneNumbers.toDomesticDigits(found.mobile)
        return ParsedCardFields(
            name = pick(found.name, existing.name),
            nameEn = pick(found.nameEn, existing.nameEn),
            company = pick(found.company, existing.company),
            department = pick(found.department, existing.department),
            jobTitle = pick(found.jobTitle, existing.jobTitle),
            mobile = pick(found.mobile, existing.mobile),
            phone = pick(found.phone, if (movedToMobile) "" else existing.phone),
            fax = pick(found.fax, existing.fax),
            email = pick(found.email, existing.email),
            website = pick(found.website, existing.website),
            address = pick(found.address, existing.address),
        )
    }

    /** 사본 폴더 안의 파일 하나 (정리 대상 판단용) */
    data class StoredFile(val name: String, val lastModified: Long)

    /**
     * 어떤 명함도 참조하지 않는 사본 파일을 골라요.
     * 최근 [ORPHAN_MIN_AGE_MS] 안에 바뀐 파일(쓰는 중이거나 막 써서 아직 등록 전)은 건드리지 않아요.
     * 오래된 임시 파일(.tmp)은 중간에 앱이 종료돼 남은 것이라 지워요.
     * @param referencedNames 명함들이 참조하는 사본 파일 이름
     */
    fun selectOrphanFiles(
        files: List<StoredFile>,
        referencedNames: Set<String>,
        now: Long,
        minAgeMs: Long = ORPHAN_MIN_AGE_MS,
    ): List<String> = files
        .filter { now - it.lastModified >= minAgeMs }
        .filter { it.name.endsWith(TEMP_SUFFIX) || it.name !in referencedNames }
        .map { it.name }

    enum class WorkerDecision { SUCCESS, RETRY, FAILURE }

    /**
     * 주기 스캔 워커 결과: 폴더 권한 문제는 사용자 조치가 필요해서 백오프 재시도 없이 failure
     * (주기 작업은 failure여도 다음 주기에 다시 실행돼요), 일시적인 읽기 오류·예상 못 한 오류는 retry.
     */
    fun workerDecision(failure: ScanFailure?): WorkerDecision = when (failure) {
        null -> WorkerDecision.SUCCESS
        ScanFailure.FOLDER_ACCESS -> WorkerDecision.FAILURE
        ScanFailure.FOLDER_READ, ScanFailure.UNEXPECTED -> WorkerDecision.RETRY
    }

    /** 숨김/임시 파일(.pending-, .trashed-, .thumbnails 등)인지 */
    fun isHiddenName(name: String?): Boolean = name?.startsWith(".") == true

    /**
     * 폴더 안 파일 중 스캔 대상 이미지인지 판단해요.
     * MIME이 jpeg/png/webp/heic/heif 이면 대상이고, MIME을 알 수 없으면 확장자로 판단해요.
     */
    fun isImageCandidate(displayName: String?, mimeType: String?): Boolean {
        if (isHiddenName(displayName)) return false
        val mime = mimeType.orEmpty().substringBefore(';').trim().lowercase()
        if (mime in IMAGE_MIME_TYPES) return true
        if (mime in UNKNOWN_MIME_TYPES) return extensionOf(displayName) in IMAGE_EXTENSIONS
        return false
    }

    private fun extensionOf(name: String?): String =
        name.orEmpty().substringAfterLast('.', missingDelimiterValue = "").lowercase()

    /**
     * BitmapFactory inSampleSize(2의 거듭제곱)를 골라요.
     * 1) 디코드 결과의 긴 변이 [maxLongSide] 아래로 떨어지지 않는 범위에서 최대한 줄이고
     *    (마지막 정밀 축소는 Matrix로 해요),
     * 2) 그래도 픽셀 수가 [maxPixels]를 넘으면 메모리를 위해 한 단계씩 더 줄여요.
     */
    fun chooseSampleSize(
        width: Int,
        height: Int,
        maxLongSide: Int,
        maxPixels: Long = MAX_DECODE_PIXELS,
    ): Int {
        if (width <= 0 || height <= 0 || maxLongSide <= 0) return 1
        val pixelLimit = if (maxPixels > 0) maxPixels else Long.MAX_VALUE
        val longSide = max(width, height)
        var sample = 1
        while (longSide / (sample * 2) >= maxLongSide) sample *= 2
        while (ceilDiv(width, sample).toLong() * ceilDiv(height, sample) > pixelLimit) sample *= 2
        return sample
    }

    private fun ceilDiv(value: Int, divisor: Int): Int = (value + divisor - 1) / divisor

    /**
     * OCR 줄을 읽는 순서로 정렬해요: 위 → 아래, 세로 중심이 같은 줄 높이면 왼쪽 → 오른쪽.
     * 세로 중심 차이가 두 줄 중 낮은 쪽 높이의 절반 이하면 같은 줄로 봐요.
     */
    fun sortReadingOrder(lines: List<OcrLine>): List<OcrLine> {
        if (lines.size < 2) return lines
        val byCenter = lines.sortedWith(compareBy<OcrLine>({ it.top + it.bottom }, { it.left }))
        val rows = mutableListOf<MutableList<OcrLine>>()
        for (line in byCenter) {
            val row = rows.lastOrNull()
            if (row != null && isSameRow(row.first(), line)) row += line else rows += mutableListOf(line)
        }
        return rows.flatMap { row -> row.sortedBy { it.left } }
    }

    private fun isSameRow(anchor: OcrLine, line: OcrLine): Boolean {
        val tolerance = max(1, min(anchor.height, line.height)) / 2.0
        return abs(centerY(anchor) - centerY(line)) <= tolerance
    }

    private fun centerY(line: OcrLine): Double = (line.top + line.bottom) / 2.0

    /**
     * DocumentFile 이름을 못 얻을 때 쓰는 폴더 이름: tree document id에서 마지막 경로 조각을 꺼내요.
     * "primary:Pictures/명함" → "명함", "primary:" → "primary"
     */
    fun folderNameFromDocumentId(documentId: String): String {
        val path = documentId.substringAfter(':', missingDelimiterValue = documentId).trimEnd('/')
        val last = path.substringAfterLast('/')
        return last.ifBlank { documentId.substringBefore(':').ifBlank { documentId } }
    }
}
