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
    /**
     * 원본 이미지의 정규화된 document URI 문자열 (중복 처리 방지 키).
     * 선택한 폴더(tree)와 무관한 형태예요: DocumentsContract.buildDocumentUri(authority, documentId).
     * 파일을 열 때는 현재 폴더 tree URI로 다시 만들어 써요.
     */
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
    /**
     * 같은 자리를 다른 인식기가 읽은 다른 후보들(v1.1, 예: 중국어 인식기의 한자 읽기, 한국어·중국어를 합친 읽기).
     * 파서는 주소를 고를 때 이 후보를 공식 지명과 대조해 쓰고, [text]에서 찾지 못한 이름·회사·부서·직함만 한자로 읽어 채워요.
     * [text]에서 찾은 값과 전화·메일은 후보로 바꾸지 않아요.
     * 비어 있으면 후보가 없는 거예요.
     */
    val alternatives: List<String> = emptyList(),
    /**
     * [alternatives]와 같은 순서로, 후보 글자(Char)마다의 인식 신뢰도(0..1)예요. 모르는 글자와 띄어쓰기는 null이에요.
     * 후보의 신뢰도를 모르면 그 후보 목록이 비어 있고, 모든 후보의 신뢰도를 모르면 전체가 비어 있어요.
     */
    val alternativeConfidences: List<List<Float?>> = emptyList(),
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
    /** 기존 명함에 적용한 파서 규칙 버전(CardParser.version). 0이면 아직 한 번도 적용하지 않았어요(v1.1에서 추가). */
    val parserVersion: Int = 0,
)

enum class ImportStatus {
    /** 명함으로 등록됨 */
    IMPORTED,

    /**
     * OCR/파싱/저장 중 오류.
     * 일반 스캔에서는 파일이 바뀌었거나(lastModified/size) 마지막 시도 후 1시간이 지났을 때만,
     * 강제 스캔에서는 항상 다시 시도해요.
     */
    FAILED,

    /** 텍스트가 거의 없어 명함이 아니라고 판단함 (파일이 바뀌었거나(lastModified/size) 강제 스캔 때 다시 시도) */
    NOT_A_CARD,
}

/** 폴더 안 이미지 파일 처리 기록. 같은 파일을 두 번 등록하지 않기 위해 써요. */
data class ImportRecord(
    /** 정규화된 document URI (BusinessCard.sourceUri와 같은 형식) */
    val sourceUri: String,
    val lastModified: Long,
    val size: Long,
    val cardId: Long?,
    val status: ImportStatus,
    /** 마지막으로 처리(시도)한 시각 */
    val importedAt: Long = System.currentTimeMillis(),
    /** 사용자에게 보여줄 파일 이름 (예: IMG_0001.jpg). 예전 기록은 ""일 수 있어요. */
    val displayName: String = "",
)

data class ScanSummary(
    /** 폴더에서 찾은 대상 이미지 수 */
    val totalFiles: Int = 0,
    /** 이번 스캔에서 새로 등록한 명함 수 */
    val imported: Int = 0,
    /** 이미 처리한 기록이 있어 건너뛴 파일 수 */
    val skipped: Int = 0,
    /** 이번 스캔에서 명함이 아니라고 판정한 파일 수 */
    val notCard: Int = 0,
    /**
     * 이번 스캔에서 새로 처리하지 못한 파일 수. 이미 FAILED였던 파일이 다시 실패한 경우는 세지 않아요
     * (같은 깨진 파일 때문에 알림이 반복되지 않게). 실패 기록 자체는 설정의 인식하지 못한 사진 목록에 남아요.
     */
    val failed: Int = 0,
)

/** 스캔 실패 종류. 화면이 어떤 조치를 권할지 정해요. */
enum class ScanFailure {
    /** 폴더 권한을 잃었거나 폴더가 없어짐 → 폴더 다시 지정 */
    FOLDER_ACCESS,

    /** 폴더 목록을 읽지 못함(일시적) → 다시 시도 */
    FOLDER_READ,

    /** 예상하지 못한 오류 → 다시 시도 */
    UNEXPECTED,
}

sealed interface ScanState {
    data object Idle : ScanState

    /** @param total 이번 스캔에서 실제로 처리할 파일 수 (이미 처리해 건너뛸 파일은 빼요) */
    data class Running(val processed: Int, val total: Int) : ScanState
    data class Finished(val summary: ScanSummary, val finishedAt: Long) : ScanState
    data class Failed(val message: String, val kind: ScanFailure = ScanFailure.UNEXPECTED) : ScanState
}
