package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.ParsedCardFields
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

    /** OCR용 디코드: 긴 변 최대 픽셀 */
    const val OCR_MAX_LONG_SIDE = 2048

    /** 앱 내부 사본: 긴 변 최대 픽셀 */
    const val STORE_MAX_LONG_SIDE = 1600

    /** 한 번에 디코드할 최대 픽셀 수 (ARGB_8888 기준 약 16MB) */
    const val MAX_DECODE_PIXELS: Long = 2048L * 2048L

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
     * - 일반 스캔: 기록이 없거나 FAILED 이면 처리
     * - 강제 스캔: 위 조건 + 기록은 있지만 연결된 명함이 없으면(cardId 없음/명함 삭제됨) 처리
     */
    fun decide(record: ImportRecord?, force: Boolean): Decision = when {
        record == null -> Decision.PROCESS
        record.status == ImportStatus.FAILED -> Decision.PROCESS
        !force -> Decision.SKIP
        record.cardId == null -> Decision.PROCESS
        else -> Decision.PROCESS_IF_CARD_MISSING
    }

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
