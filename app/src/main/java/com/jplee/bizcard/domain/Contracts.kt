package com.jplee.bizcard.domain

import android.net.Uri
import com.jplee.bizcard.domain.model.AppSettings
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardAnalysis
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.CardSuggestion
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.RecheckState
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.domain.model.SuggestedField
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf

/*
 * 모듈 사이의 계약(Contract). 각 담당 모듈은 이 인터페이스를 구현하고,
 * 다른 모듈은 인터페이스에만 의존해요. 시그니처 변경은 Coordinator와 합의 후에만 해요.
 */

/** 앱 자체 전화번호부 저장소 (담당: data) */
interface CardRepository {
    /**
     * 명함 목록을 관찰해요.
     * @param query 비어 있으면 전체. 이름/영문 이름/회사/부서/직함/이메일/웹사이트/주소/메모 부분 일치,
     *              숫자가 포함되면 하이픈 등을 뺀 전화번호(휴대폰/유선/팩스)도 부분 일치로 찾아요.
     * @param favoritesFirst 즐겨찾기를 맨 앞에 둘지. 즐겨찾기를 따로 보여 주는 화면은 false로 불러요(v1.2).
     */
    fun observeCards(
        query: String = "",
        sortOrder: SortOrder = SortOrder.NAME,
        favoritesFirst: Boolean = true,
    ): Flow<List<BusinessCard>>

    fun observeCard(id: Long): Flow<BusinessCard?>

    suspend fun getCard(id: Long): BusinessCard?

    /** 사진 사본을 정리할 때 쓰는 전체 참조 경로. 목록에서 숨긴 병합 보관본까지 포함한다. */
    suspend fun referencedImagePaths(): Set<String>

    /** @return 새로 생성된 id */
    suspend fun insertCard(card: BusinessCard): Long

    /**
     * 편집 화면 저장처럼 카드 전체를 바꿀 때만 써요. 일부 열만 바꿀 때는 아래 전용 함수를 써요.
     * 값이 바뀐 칸에 남은 제안([observeSuggestions])은 함께 지워요(고친 값을 예전 제안으로 되돌리라고 하지 않게).
     */
    suspend fun updateCard(card: BusinessCard)

    /** 명함을 지우고, imagePath가 앱 내부 cards 폴더의 파일이면 그 파일도 지워요. 처리 기록은 남겨 재등록을 막아요. */
    suspend fun deleteCard(id: Long)

    suspend fun cardCount(): Int

    suspend fun findImport(sourceUri: String): ImportRecord?

    suspend fun recordImport(record: ImportRecord)

    suspend fun allImports(): List<ImportRecord>

    /*
     * Act#1에서 추가한 함수들이에요. 아래 기본 구현은 테스트 대역과 이전 구현이 컴파일되도록 둔 호환용이에요.
     * data 구현(RoomCardRepository)은 반드시 단일 트랜잭션·부분 갱신으로 재정의해요.
     */

    /**
     * 스캔으로 만든 새 명함과 그 처리 기록(IMPORTED, cardId = 저장된 id)을 한 트랜잭션으로 저장해요.
     * 같은 sourceUri의 명함이 이미 있으면 새로 만들지 않고 그 명함 id로 기록만 남겨요.
     * @return 저장된(또는 기존) 명함 id
     */
    suspend fun registerScannedCard(card: BusinessCard, record: ImportRecord): Long {
        val id = insertCard(card)
        recordImport(record.copy(cardId = id, status = ImportStatus.IMPORTED))
        return id
    }

    /**
     * 다시 인식 결과를 저장해요. OCR이 채우는 열(name~address, nameEn, rawText, imagePath, updatedAt)만 바꾸고
     * memo·favorite·createdAt·sourceUri는 그대로 둬요. 명함이 없으면 아무것도 하지 않아요.
     * 어떤 값을 넣을지(빈 OCR 필드는 기존 값 유지 등)는 호출하는 쪽(scan)이 정해서 넘겨요.
     * 값이 바뀐 칸에 남은 제안은 함께 지우고, 사진을 다시 읽었으면([readVersion]이 있으면) 그 명함의 제안을 모두 지워요.
     * @param review 확인이 필요한 칸과 다른 후보(v1.2). null이면 그대로 둬요.
     * @param readVersion 이 명함을 읽은 인식 규칙 버전(v1.2). null이면 그대로 둬요.
     */
    suspend fun updateOcrFields(
        id: Long,
        fields: ParsedCardFields,
        rawText: String,
        imagePath: String?,
        updatedAt: Long = System.currentTimeMillis(),
        review: CardReview? = null,
        readVersion: Int? = null,
    ) {
        val card = getCard(id) ?: return
        updateCard(
            card.copy(
                name = fields.name,
                nameEn = fields.nameEn,
                company = fields.company,
                department = fields.department,
                jobTitle = fields.jobTitle,
                mobile = fields.mobile,
                phone = fields.phone,
                fax = fields.fax,
                email = fields.email,
                website = fields.website,
                address = fields.address,
                rawText = rawText,
                imagePath = imagePath,
                updatedAt = updatedAt,
                review = review ?: card.review,
                readVersion = readVersion ?: card.readVersion,
            ),
        )
    }

    /** 확인이 필요한 칸과 다른 후보만 바꿔요(v1.2). */
    suspend fun setReview(id: Long, review: CardReview) {
        val card = getCard(id) ?: return
        updateCard(card.copy(review = review))
    }

    /*
     * 저장된 명함 다시 확인(v1.2). 예전 방식으로 읽은 명함을 다시 읽어 찾은 값은 제안으로만 저장하고,
     * 사용자가 고른 값만 명함에 적용해요. 아래 기본 구현은 테스트 대역 호환용(아무것도 없음)이고 data 구현이 재정의해요.
     */

    /** 다시 확인할 수 있는 명함: 사진이 있고, 예전 인식 규칙([BusinessCard.READING_VERSION]보다 낮음)으로 읽은 명함 */
    suspend fun cardIdsToRecheck(): List<Long> = emptyList()

    /** [cardIdsToRecheck]의 수를 관찰해요. */
    fun observeRecheckCount(): Flow<Int> = flowOf(0)

    /** 아직 고르지 않은 제안을 명함 순서로 관찰해요. 그 사이 명함과 같아진 값은 빼요. */
    fun observeSuggestions(): Flow<List<CardSuggestion>> = flowOf(emptyList())

    /**
     * 명함을 다시 읽은 결과를 저장해요. 명함 값은 바꾸지 않고, 다시 확인했다는 표시와 제안만 남겨요.
     * 명함이 그 사이 지워졌으면 아무것도 하지 않아요.
     * @param changes 지금 값과 다른 값. 비어 있으면 제안을 남기지 않아요.
     */
    suspend fun saveRecheck(cardId: Long, changes: Map<SuggestedField, String>) {}

    /**
     * 사용자가 고른 제안을 한 트랜잭션으로 명함에 적용하고, 적용한 제안을 지워요. 고르지 않은 칸은 바꾸지 않아요.
     * @param selected 명함 id별로 적용할 칸
     * @return 바꾼 칸의 수
     */
    suspend fun applySuggestions(selected: Map<Long, Set<SuggestedField>>): Int = 0

    /** 명함은 그대로 두고 남은 제안을 지워요. */
    suspend fun dismissSuggestions(cardIds: Set<Long>) {}

    /** 즐겨찾기 열만 바꿔요. */
    suspend fun setFavorite(id: Long, favorite: Boolean) {
        val card = getCard(id) ?: return
        updateCard(card.copy(favorite = favorite))
    }

    /** 명함으로 등록되지 않은 처리 기록(NOT_A_CARD, FAILED)을 최근 처리 순으로 관찰해요. 설정 화면 목록에 써요. */
    fun observeUnrecognizedImports(): Flow<List<ImportRecord>> = flow {
        emit(allImports().filter { it.status != ImportStatus.IMPORTED }.sortedByDescending { it.importedAt })
    }

    /**
     * 폴더를 끝까지 읽은 스캔에서, 이번 목록에 없는 파일의 "명함 아님·처리 실패" 기록(NOT_A_CARD, FAILED이고
     * cardId가 없는 것)을 지워요. 사용자가 지운 명함의 기록(IMPORTED, cardId 없음)은 일반 스캔에서
     * 되살아나지 않도록 남겨요. 중간에 멈춘 스캔에서는 부르지 않아요.
     * 기본 구현은 호환용(아무것도 지우지 않음)이고, data 구현이 한 쿼리로 재정의해요.
     * @param presentKeys 이번 스캔에서 폴더에 있던 파일의 정규화 키
     * @return 지운 기록 수
     */
    suspend fun pruneUnrecognizedImports(presentKeys: Set<String>): Int = 0
}

/** 앱 설정 (담당: data) */
interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun current(): AppSettings

    suspend fun setFolderUri(uri: String?)

    suspend fun setSortOrder(order: SortOrder)

    suspend fun setCallerIdEnabled(enabled: Boolean)

    suspend fun setLastScanAt(timestamp: Long)

    /**
     * 기존 명함에 [CardParser.refine]을 적용한 파서 규칙 버전을 저장해요(v1.1에서 추가).
     * 기본 구현은 테스트 대역 호환용이고, data 구현(DataStore)이 재정의해요.
     */
    suspend fun setParserVersion(version: Int) {}
}

/** 이미지 → 텍스트 (담당: scan, ML Kit 한국어 온디바이스 인식) */
interface OcrEngine {
    suspend fun recognize(imageUri: Uri): OcrResult
}

/** OCR 결과 → 명함 필드 (담당: parser, 순수 Kotlin이라 JVM 단위 테스트 가능해야 해요) */
interface CardParser {
    fun parse(result: OcrResult): ParsedCardFields

    /**
     * [parse]와 같은 값에, 확인이 필요한 칸과 다른 후보를 더한 결과예요(v1.2).
     * [CardAnalysis.rereadFields]가 있으면 scan이 같은 사진을 다른 방법으로 더 읽어 두 번 이상 나온 값을 써요.
     * 기본 구현은 모두 확실한 것으로 봐요.
     */
    fun analyze(result: OcrResult): CardAnalysis = CardAnalysis(parse(result))

    /**
     * 파서 규칙 버전. 규칙이 바뀌어 이미 저장된 명함도 다시 정리해야 할 때 올려요.
     * 저장된 버전(AppSettings.parserVersion)보다 크면 scan이 기존 명함마다 [refine]을 한 번 적용한 뒤 저장된 버전을 올려요.
     */
    val version: Int get() = 1

    /**
     * 이미 저장된 명함 값을 지금 규칙으로 정리해요(앱 업데이트 후 한 번, v1.1에서 추가).
     * - 값의 형태만 바꿔요: 이름·회사의 한글 사이 띄어쓰기 제거, 국내 주소의 한자를 한글로.
     * - 비어 있는 연락처(휴대폰·유선·팩스·이메일·웹사이트)는 OCR 원문 [rawText]에서 다시 찾아 채워요.
     * - 값이 있는 연락처와 그 밖의 필드는 바꾸지 않아요(사용자가 고친 값 보존).
     * 기본 구현은 아무것도 바꾸지 않아요.
     */
    fun refine(existing: ParsedCardFields, rawText: String): ParsedCardFields = existing

    /**
     * 한국어 인식 결과([result])와 그 파싱 결과([parsed])를 보고, 다른 인식기(한자를 읽는 중국어 인식기)의
     * 후보를 더 받으면 도움이 될지 알려 줘요(v1.1). 예: 주소를 못 찾았는데 번지 숫자가 있는 주소 같은 줄이 있을 때,
     * 연락처는 있는데 이름을 못 찾았을 때(한자로 인쇄한 이름).
     * true면 scan이 다른 인식기로 한 번 더 읽어 [OcrLine.alternatives]를 채운 뒤 다시 [parse]해요.
     * 한글 이름과 주소가 정상으로 잡힌 명함은 false여야 해요(속도). 기본 구현은 false예요.
     */
    fun wantsAlternativeReadings(result: OcrResult, parsed: ParsedCardFields): Boolean = false
}

/** 명함 사진 폴더 접근 (담당: scan) */
interface FolderManager {
    /**
     * OPEN_DOCUMENT_TREE로 받은 URI의 영구 권한을 얻고, 실제로 읽을 수 있는지 확인한 뒤 설정에 저장해요.
     * 저장까지 성공한 다음에만 이전 폴더의 권한을 해제해요.
     * @throws SecurityException 영구 권한을 얻지 못했거나 폴더를 읽을 수 없을 때
     * @throws java.io.IOException 설정을 저장하지 못했을 때
     * 실패하면 기존 폴더 설정과 권한은 그대로 남아요.
     */
    suspend fun setFolder(treeUri: Uri)

    /** 저장된 폴더에 아직 읽기 권한이 있는지 */
    fun hasAccess(treeUri: String?): Boolean

    /** 사용자에게 보여줄 폴더 이름 (예: "명함") */
    fun displayName(treeUri: String?): String?
}

/** 폴더 스캔 → OCR → 파싱 → 저장 파이프라인 (담당: scan) */
interface CardScanner {
    val state: StateFlow<ScanState>

    /**
     * 폴더의 이미지 중 아직 처리하지 않은 파일을 등록해요. 동시에 여러 번 불려도 한 번만 돌아요.
     * 파일 하나의 실패(Exception뿐 아니라 Error 포함, 취소 제외)는 FAILED로 기록하고 다음 파일로 넘어가요.
     * 스캔이 끝나면 state는 반드시 Finished 또는 Failed가 돼요(Running에 남지 않아요).
     * 스캔 중에 설정의 폴더가 바뀌면 그 자리에서 멈춰요(아직 처리하지 않은 파일은 기록하지 않음).
     * 이어서 들어온 요청이 새 폴더를 스캔해요.
     * @param force true면 처리 기록이 있어도 연결된 명함이 없는 파일(삭제됨/명함 아님/실패)을 다시 처리해요.
     */
    suspend fun scanNow(force: Boolean = false): ScanSummary

    /** 앱 범위 코루틴에서 scanNow()를 실행하고 바로 돌아와요 (화면 복귀, 당겨서 새로고침 등). */
    fun requestScan(force: Boolean = false)

    /**
     * 명함 하나를 다시 인식해요. 현재 폴더에서 원본에 접근할 수 있으면 원본으로, 아니면 저장된 사본으로 OCR해요.
     * OCR이 값을 찾은 필드만 바꾸고 빈 필드는 기존 값을 유지해요. 메모·즐겨찾기는 그대로예요.
     * @return 다시 인식해 저장했으면 true
     */
    suspend fun reprocess(cardId: Long): Boolean

    /** WorkManager 주기 스캔 등록 (앱 시작 시 호출, 중복 등록 안전) */
    fun schedulePeriodicScan()

    /*
     * 저장된 명함 다시 확인(v1.2). 앱이 켜져 있는 동안 돌고, 명함 값은 바꾸지 않아요.
     * 찾은 값은 [CardRepository.observeSuggestions]로 보여 주고 사용자가 고른 값만 적용해요.
     * 기본 구현은 테스트 대역 호환용(아무것도 하지 않음)이에요.
     */

    val recheckState: StateFlow<RecheckState> get() = MutableStateFlow(RecheckState.Idle)

    /** 예전 방식으로 읽은 명함을 다시 읽기 시작해요(앱 범위). 이미 하고 있으면 아무것도 하지 않아요. */
    fun startRecheck() {}

    /** 읽고 있던 명함까지만 마치고 멈춰요. 다음에 남은 명함부터 이어서 할 수 있어요. */
    fun stopRecheck() {}
}
