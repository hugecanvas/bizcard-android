package com.jplee.bizcard.domain.model

/**
 * 앱 자체 전화번호부에 저장되는 명함 한 장.
 * 기본 주소록(ContactsContract)에는 저장하지 않아요.
 */
data class BusinessCard(
    val id: Long = 0,
    val name: String = "",
    val company: String = "",
    val department: String = "",
    val jobTitle: String = "",
    /** 휴대폰 번호 (표시용 형식, 예: 010-1234-5678) */
    val mobile: String = "",
    /** 유선/대표 번호 */
    val phone: String = "",
    /** 팩스 번호 (전화/문자 연결 대상 아님) */
    val fax: String = "",
    val email: String = "",
    val website: String = "",
    val address: String = "",
    val memo: String = "",
    /** 앱 내부 저장소(filesDir/cards/)에 복사한 명함 이미지의 절대 경로. 프리뷰에 사용해요. */
    val imagePath: String? = null,
    /** 원본 이미지의 SAF document URI 문자열 (중복 처리 방지 키) */
    val sourceUri: String? = null,
    /** OCR 원문 전체 텍스트 (검수/재파싱용) */
    val rawText: String = "",
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
) {
    /** 목록/상단바에 보여줄 이름. 이름이 비어 있으면 회사명, 그것도 없으면 기본 문구. */
    val displayName: String
        get() = name.ifBlank { company.ifBlank { "이름 없음" } }
}

/** OCR 텍스트를 파서가 분석한 결과. 비어 있는 필드는 "" 이에요. */
data class ParsedCardFields(
    val name: String = "",
    val company: String = "",
    val department: String = "",
    val jobTitle: String = "",
    val mobile: String = "",
    val phone: String = "",
    val fax: String = "",
    val email: String = "",
    val website: String = "",
    val address: String = "",
)

/** OCR 엔진 결과의 한 줄. 좌표는 원본 이미지 픽셀 기준이에요. */
data class OcrLine(
    val text: String,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
) {
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val width: Int get() = (right - left).coerceAtLeast(0)
}

/** OCR 엔진이 돌려주는 인식 결과. lines는 위에서 아래, 왼쪽에서 오른쪽 순서예요. */
data class OcrResult(
    val text: String,
    val lines: List<OcrLine>,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
)

enum class SortOrder { NAME, RECENT }

data class AppSettings(
    /** 사용자가 지정한 명함 사진 폴더(SAF tree URI). null이면 아직 지정 전(온보딩 필요). */
    val folderUri: String? = null,
    val sortOrder: SortOrder = SortOrder.NAME,
    val lastScanAt: Long = 0L,
)

enum class ImportStatus {
    /** 명함으로 등록됨 */
    IMPORTED,

    /** OCR/저장 중 오류 (다음 강제 스캔 때 다시 시도) */
    FAILED,

    /** 텍스트가 거의 없어 명함이 아니라고 판단함 */
    NOT_A_CARD,
}

/** 폴더 안 이미지 파일 처리 기록. 같은 파일을 두 번 등록하지 않기 위해 써요. */
data class ImportRecord(
    val sourceUri: String,
    val lastModified: Long,
    val size: Long,
    val cardId: Long?,
    val status: ImportStatus,
    val importedAt: Long = System.currentTimeMillis(),
)

data class ScanSummary(
    val totalFiles: Int = 0,
    val imported: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
)

sealed interface ScanState {
    data object Idle : ScanState
    data class Running(val processed: Int, val total: Int) : ScanState
    data class Finished(val summary: ScanSummary, val finishedAt: Long) : ScanState
    data class Failed(val message: String) : ScanState
}
