package com.jplee.bizcard.domain

import android.net.Uri
import com.jplee.bizcard.domain.model.AppSettings
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import com.jplee.bizcard.domain.model.SortOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/*
 * 모듈 사이의 계약(Contract). 각 담당 모듈은 이 인터페이스를 구현하고,
 * 다른 모듈은 인터페이스에만 의존해요. 시그니처 변경은 Coordinator와 합의 후에만 해요.
 */

/** 앱 자체 전화번호부 저장소 (담당: data) */
interface CardRepository {
    /**
     * 명함 목록을 관찰해요.
     * @param query 비어 있으면 전체. 이름/회사/부서/직함/이메일/주소/메모 부분 일치,
     *              숫자가 포함되면 하이픈 등을 뺀 전화번호(휴대폰/유선/팩스)도 부분 일치로 찾아요.
     */
    fun observeCards(query: String = "", sortOrder: SortOrder = SortOrder.NAME): Flow<List<BusinessCard>>

    fun observeCard(id: Long): Flow<BusinessCard?>

    suspend fun getCard(id: Long): BusinessCard?

    /** @return 새로 생성된 id */
    suspend fun insertCard(card: BusinessCard): Long

    suspend fun updateCard(card: BusinessCard)

    /** 명함을 지우고, imagePath가 앱 내부 cards 폴더의 파일이면 그 파일도 지워요. 처리 기록은 남겨 재등록을 막아요. */
    suspend fun deleteCard(id: Long)

    suspend fun cardCount(): Int

    suspend fun findImport(sourceUri: String): ImportRecord?

    suspend fun recordImport(record: ImportRecord)

    suspend fun allImports(): List<ImportRecord>
}

/** 앱 설정 (담당: data) */
interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun current(): AppSettings

    suspend fun setFolderUri(uri: String?)

    suspend fun setSortOrder(order: SortOrder)

    suspend fun setLastScanAt(timestamp: Long)
}

/** 이미지 → 텍스트 (담당: scan, ML Kit 한국어 온디바이스 인식) */
interface OcrEngine {
    suspend fun recognize(imageUri: Uri): OcrResult
}

/** OCR 결과 → 명함 필드 (담당: parser, 순수 Kotlin이라 JVM 단위 테스트 가능해야 해요) */
interface CardParser {
    fun parse(result: OcrResult): ParsedCardFields
}

/** 명함 사진 폴더 접근 (담당: scan) */
interface FolderManager {
    /** OPEN_DOCUMENT_TREE로 받은 URI의 영구 권한을 얻고 설정에 저장해요. */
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
     * @param force true면 처리 기록이 있어도 연결된 명함이 없는 파일(삭제됨/실패)을 다시 처리해요.
     */
    suspend fun scanNow(force: Boolean = false): ScanSummary

    /** 앱 범위 코루틴에서 scanNow()를 실행하고 바로 돌아와요 (화면 복귀, 당겨서 새로고침 등). */
    fun requestScan(force: Boolean = false)

    /** 저장된 명함 이미지로 OCR을 다시 돌려 필드를 덮어써요(메모/즐겨찾기는 유지). */
    suspend fun reprocess(cardId: Long): Boolean

    /** WorkManager 주기 스캔 등록 (앱 시작 시 호출, 중복 등록 안전) */
    fun schedulePeriodicScan()
}
