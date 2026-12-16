package com.jplee.bizcard.domain.model

/**
 * 앱 자체 전화번호부에 저장되는 명함 한 장.
 * 기본 주소록(ContactsContract)에는 저장하지 않아요.
 */
data class BusinessCard(
    val id: Long = 0,
    val name: String = "",
    /** 명함에 적힌 영문 이름(v1.2). 한글 이름으로 바꾼 명함은 원래 영문 이름이 여기에 남아요. */
    val nameEn: String = "",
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
    /** 인식 결과 중 사용자가 확인하면 좋은 칸과 다른 후보(v1.2). 사용자가 확인하거나 고치면 비워요. */
    val review: CardReview = CardReview.NONE,
    /** 이 명함을 마지막으로 읽은 인식 규칙 버전([READING_VERSION]). 0이면 1.1 이하에서 읽었어요(v1.2). */
    val readVersion: Int = 0,
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
) {
    /** 목록/상단바에 보여줄 이름. 이름이 비어 있으면 회사명, 그것도 없으면 기본 문구. */
    val displayName: String
        get() = name.ifBlank { company.ifBlank { "이름 없음" } }

    companion object {
        /** 지금 앱의 인식 규칙 버전. 이보다 낮은 버전으로 읽은 명함은 "저장된 명함 다시 확인" 대상이에요. */
        // 3: 1.2(이름·회사 고르기, 영문 이름, 전화번호), 4: 1.3(한자로 인쇄한 이름·회사),
        // 5: 1.3.1(한자·한글이 섞인 줄, 나뉘어 읽힌 한자 조각, 넓게 띄운 한자 이름),
        // 6: 1.3.2(띄어 쓴 직함, 메일·웹 주소의 쉼표, "+ 82" 번호, 메일 아이디로 확인한 한자 이름)
        const val READING_VERSION = 6
    }
}

/** 사용자가 확인하면 좋은 칸 */
enum class ReviewField { NAME, COMPANY }

/**
 * 인식 결과를 얼마나 믿을 수 있는지(v1.2).
 * @param fields 확인이 필요한 칸
 * @param nameCandidates 이름 칸의 다른 후보(지금 값은 빼요). 자신 있는 순서예요.
 * @param companyCandidates 회사 칸의 다른 후보
 */
data class CardReview(
    val fields: Set<ReviewField> = emptySet(),
    val nameCandidates: List<String> = emptyList(),
    val companyCandidates: List<String> = emptyList(),
) {
    val isNeeded: Boolean get() = fields.isNotEmpty()

    fun candidates(field: ReviewField): List<String> = when (field) {
        ReviewField.NAME -> nameCandidates
        ReviewField.COMPANY -> companyCandidates
    }

    /** 사용자가 [field]를 확인하거나 고른 뒤의 상태. 그 칸의 표시와 후보를 지워요. */
    fun confirmed(field: ReviewField): CardReview = copy(
        fields = fields - field,
        nameCandidates = if (field == ReviewField.NAME) emptyList() else nameCandidates,
        companyCandidates = if (field == ReviewField.COMPANY) emptyList() else companyCandidates,
    )

    companion object {
        val NONE = CardReview()

        /** 칸마다 남길 후보 수 */
        const val MAX_CANDIDATES = 4
    }
}

/** "저장된 명함 다시 확인"에서 바꿀 수 있는 칸(v1.2) */
enum class SuggestedField { NAME, NAME_EN, COMPANY, DEPARTMENT, JOB_TITLE, MOBILE, PHONE, FAX, ADDRESS }

/**
 * 저장된 명함을 지금 방식으로 다시 읽어 찾은, 지금 값과 다른 값(v1.2).
 * 사용자가 골라서 적용하기 전에는 명함을 바꾸지 않아요.
 * @param changes 바꿀 칸과 새 값
 */
data class CardSuggestion(val card: BusinessCard, val changes: Map<SuggestedField, String>)

/** 등록한 뒤 값이 바뀐 적이 있는지(직접 고침, 다시 인식, 고른 값 저장). 즐겨찾기만 바꾼 것은 들어가지 않아요. */
val BusinessCard.wasChanged: Boolean get() = updatedAt != createdAt

fun BusinessCard.valueOf(field: SuggestedField): String = when (field) {
    SuggestedField.NAME -> name
    SuggestedField.NAME_EN -> nameEn
    SuggestedField.COMPANY -> company
    SuggestedField.DEPARTMENT -> department
    SuggestedField.JOB_TITLE -> jobTitle
    SuggestedField.MOBILE -> mobile
    SuggestedField.PHONE -> phone
    SuggestedField.FAX -> fax
    SuggestedField.ADDRESS -> address
}

/** [changes]의 값으로 바꾼 명함. 사용자가 고른 이름·회사는 더 확인할 필요가 없어요. */
fun BusinessCard.withSuggested(changes: Map<SuggestedField, String>): BusinessCard = copy(
    name = changes[SuggestedField.NAME] ?: name,
    nameEn = changes[SuggestedField.NAME_EN] ?: nameEn,
    company = changes[SuggestedField.COMPANY] ?: company,
    department = changes[SuggestedField.DEPARTMENT] ?: department,
    jobTitle = changes[SuggestedField.JOB_TITLE] ?: jobTitle,
    mobile = changes[SuggestedField.MOBILE] ?: mobile,
    phone = changes[SuggestedField.PHONE] ?: phone,
    fax = changes[SuggestedField.FAX] ?: fax,
    address = changes[SuggestedField.ADDRESS] ?: address,
    review = review
        .let { if (SuggestedField.NAME in changes) it.confirmed(ReviewField.NAME) else it }
        .let { if (SuggestedField.COMPANY in changes) it.confirmed(ReviewField.COMPANY) else it },
)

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
    /** 영문 이름(v1.2). [name]이 한글이고 같은 사람의 영문 이름도 적혀 있을 때만 있어요. */
    val nameEn: String = "",
)

/**
 * 파서 결과와, 그 결과를 얼마나 믿을 수 있는지(v1.2).
 * @param review 다시 읽어도 알 수 없어서 사용자가 확인하면 좋은 칸(여러 이름으로 읽히는 영문 이름 등)과 다른 후보
 * @param rereadFields 글자를 제대로 읽었는지 확실하지 않은 칸. scan이 같은 사진을 다른 방법으로 다시 읽어 비교해요.
 * @param keepFields 다시 읽은 값으로 바꾸지 않는 칸(v1.3). 한자로 인쇄한 줄에서 읽은 이름·회사예요. 한국어 인식기는 그 줄을
 *   빠뜨리므로, 한국어로 다시 읽은 엉뚱한 값끼리 같아도 바꾸지 않아요.
 */
data class CardAnalysis(
    val fields: ParsedCardFields,
    val review: CardReview = CardReview.NONE,
    val rereadFields: Set<ReviewField> = emptySet(),
    val keepFields: Set<ReviewField> = emptySet(),
)

/** 축에 맞춘 상자 (원본 이미지 픽셀) */
data class OcrRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Double get() = (left + right) / 2.0
    val centerY: Double get() = (top + bottom) / 2.0

    fun union(other: OcrRect) = OcrRect(
        minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom),
    )
}

/**
 * 줄 안에서 띄어쓰기로 나뉜 낱말 하나와 그 자리(v1.2).
 * @param glyphs [text]의 글자(Char)마다의 상자. 글자 위치를 모르면 비어 있어요.
 */
data class OcrToken(val text: String, val box: OcrRect, val glyphs: List<OcrRect> = emptyList())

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
    /** 낱말과 글자의 자리(v1.2). 이은 값은 띄어쓰기를 빼면 [text]와 같아요. 위치를 모르면 비어 있어요. */
    val tokens: List<OcrToken> = emptyList(),
    /** 글자가 놓인 방향(도). 0은 가로쓰기, 90쯤이면 인식기가 위아래 글자를 한 줄로 묶은 거예요(v1.2). */
    val angle: Float = 0f,
    /** 줄 전체의 인식 신뢰도(0..1). 모르면 null이에요(v1.2). */
    val confidence: Float? = null,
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
    /** 기기마다 사용자가 직접 켜는 수신 명함 표시 옵션. 명함 백업에는 넣지 않는다. */
    val callerIdEnabled: Boolean = false,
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

/** 저장된 명함 다시 확인의 진행 상태(v1.2) */
sealed interface RecheckState {
    data object Idle : RecheckState

    data class Running(val processed: Int, val total: Int) : RecheckState

    /**
     * @param checked 다시 읽은 명함 수
     * @param failed 사진을 읽지 못한 명함 수(다음에 다시 시도할 수 있어요)
     * @param stopped 중간에 멈췄는지. 남은 명함은 다음에 이어서 해요.
     */
    data class Finished(val checked: Int, val failed: Int, val stopped: Boolean) : RecheckState
}

sealed interface ScanState {
    data object Idle : ScanState

    /** @param total 이번 스캔에서 실제로 처리할 파일 수 (이미 처리해 건너뛸 파일은 빼요) */
    data class Running(val processed: Int, val total: Int) : ScanState
    data class Finished(val summary: ScanSummary, val finishedAt: Long) : ScanState
    data class Failed(val message: String, val kind: ScanFailure = ScanFailure.UNEXPECTED) : ScanState
}
