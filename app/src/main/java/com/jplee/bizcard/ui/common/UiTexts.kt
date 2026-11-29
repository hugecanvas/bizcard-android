package com.jplee.bizcard.ui.common

import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import com.jplee.bizcard.domain.model.SortOrder
import java.net.URLDecoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 화면에 보여줄 문구를 만드는 순수 로직이에요 (JVM 단위 테스트 대상). */
object UiTexts {

    const val NOTHING_NEW = "새 명함이 없어요"

    /** 설정 화면 개인정보 안내 */
    const val PRIVACY_NOTICE =
        "글자 인식(OCR)은 기기 안에서 처리하고, 명함 사진과 정보를 외부로 보내지 않아요. " +
            "명함 정보와 사진은 이 기기 안에만 저장되며 기본 주소록에는 저장하지 않아요."

    /** 백업 제외 안내 */
    const val BACKUP_NOTICE =
        "명함 정보는 백업에서 제외돼요. 앱을 지우거나 기기를 바꾸면 명함 정보가 옮겨지지 않아요."

    /** 갤러리에서 명함 사진을 넣는 방법 */
    fun galleryHint(folderName: String?): String =
        "갤러리 앱에서 명함 사진을 '${folderLabel(folderName)}' 폴더(앨범)로 옮기거나 복사하면 자동으로 등록돼요."

    /**
     * 폴더 선택 화면에서 새 폴더를 만드는 방법. 시스템 선택기는 기기·버전마다 달라서
     * (상단 '새 폴더' 버튼, 저장소 루트의 '새 폴더 만들기' 버튼, ⋮ 메뉴 등) 한 가지 경로로 단정하지 않아요.
     */
    const val NEW_FOLDER_HINT = "폴더 선택 화면의 '새 폴더' 버튼(또는 ⋮ 메뉴)으로 '명함' 폴더를 만들 수 있어요."

    /** 빈 값을 빼고 " · " 로 이어요. 예: "(주)샘플테크 · 팀장" */
    fun joinDot(vararg parts: String): String =
        parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ")

    /** 목록 두 번째 줄: "회사 · 직함" */
    fun listSubtitle(card: BusinessCard): String = joinDot(card.company, card.jobTitle)

    /** 목록에 보여줄 대표 번호: 휴대폰, 없으면 유선 */
    fun primaryPhone(card: BusinessCard): String = card.mobile.ifBlank { card.phone }.trim()

    /** 상세 화면 소속 줄: "부서 · 직함" */
    fun detailRole(card: BusinessCard): String = joinDot(card.department, card.jobTitle)

    /**
     * 진행 배너 문구. 처리할 파일이 있을 때(total > 0)만 보여요.
     * 처리할 파일이 없는 확인 단계(0/0)는 화면 복귀 때마다 깜빡이지 않도록 배너를 띄우지 않아요.
     */
    fun scanProgress(state: ScanState): String? =
        if (state is ScanState.Running && state.total > 0) "명함 분석 중 ${state.processed}/${state.total}" else null

    /**
     * 스캔 완료 알림 문구. 알릴 내용(새 명함, 명함 아님, 처리 실패)이 없으면 null.
     * 예: "새 명함 2장을 등록했어요. 1장은 명함으로 인식하지 못했어요"
     */
    fun scanResultMessage(summary: ScanSummary): String? {
        val parts = mutableListOf<String>()
        if (summary.imported > 0) parts += "새 명함 ${summary.imported}장을 등록했어요"
        if (summary.notCard > 0) {
            parts += if (parts.isEmpty()) {
                "사진 ${summary.notCard}장을 명함으로 인식하지 못했어요"
            } else {
                "${summary.notCard}장은 명함으로 인식하지 못했어요"
            }
        }
        if (summary.failed > 0) {
            parts += if (parts.isEmpty()) {
                "사진 ${summary.failed}장을 처리하지 못했어요"
            } else {
                "${summary.failed}장은 처리하지 못했어요"
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(". ")
    }

    /** 새로 등록·실패한 것이 하나도 없는 스캔인지 (당겨서 새로고침 "새 명함이 없어요" 판단) */
    fun isNothingNew(summary: ScanSummary): Boolean =
        summary.imported == 0 && summary.notCard == 0 && summary.failed == 0

    fun emptyCardsMessage(folderName: String?): String =
        "아직 명함이 없어요.\n${galleryHint(folderName)}\n사진을 넣은 뒤 화면을 아래로 당기면 바로 확인해요."

    fun noSearchResultMessage(query: String): String = "'${query.trim()}'에 맞는 명함이 없어요."

    /** 목록 상단 개수 표시 */
    fun countLabel(total: Int, shown: Int, query: String): String =
        if (query.isBlank()) "전체 ${total}장" else "검색 결과 ${shown}장 · 전체 ${total}장"

    /** 정렬 칩 옆 안내. 즐겨찾기는 항상 위에 와요. */
    fun sortHint(order: SortOrder): String = when (order) {
        SortOrder.NAME -> "즐겨찾기가 먼저 나오고, 나머지는 이름순이에요"
        SortOrder.RECENT -> "즐겨찾기가 먼저 나오고, 나머지는 최근 등록한 순서예요"
    }

    /** 마지막 스캔 시각. 0이면 아직 없음 */
    fun lastScanText(timestamp: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        if (timestamp <= 0L) "아직 스캔하지 않았어요" else dateTimeText(timestamp, zone)

    fun dateTimeText(timestamp: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val formatter = DateTimeFormatter.ofPattern("yyyy년 M월 d일 a h:mm", Locale.KOREAN)
        return Instant.ofEpochMilli(timestamp).atZone(zone).format(formatter)
    }

    /** 설정 항목: "인식하지 못한 사진 N장" */
    fun unrecognizedLabel(count: Int): String = "인식하지 못한 사진 ${count}장"

    /** 목록 화면 한 줄: 인식하지 못한 사진이 1장 이상일 때만 "인식하지 못한 사진 N장 · 보기", 없으면 null */
    fun unrecognizedNotice(count: Int): String? =
        if (count > 0) joinDot(unrecognizedLabel(count), "보기") else null

    const val UNRECOGNIZED_GUIDE = "다시 찍어 폴더에 넣거나 '전체 다시 스캔'으로 다시 시도할 수 있어요."

    /** 인식하지 못한 사유 */
    fun unrecognizedReason(status: ImportStatus): String = when (status) {
        ImportStatus.NOT_A_CARD -> "명함 아님"
        ImportStatus.FAILED -> "처리 실패"
        ImportStatus.IMPORTED -> "등록됨"
    }

    /**
     * 처리 기록의 파일 이름. 예전 기록처럼 displayName이 비어 있으면
     * document URI의 마지막 경로(예: primary:Pictures/명함/IMG_0001.jpg → IMG_0001.jpg)를 써요.
     */
    fun fileNameOf(record: ImportRecord): String {
        record.displayName.trim().takeIf { it.isNotEmpty() }?.let { return it }
        val lastSegment = record.sourceUri.substringAfterLast('/')
        val decoded = runCatching { URLDecoder.decode(lastSegment, Charsets.UTF_8.name()) }.getOrDefault(lastSegment)
        return decoded.substringAfterLast('/').substringAfterLast(':').ifBlank { "이름 없는 사진" }
    }

    /** "전체 다시 스캔" 확인 문구 */
    fun rescanConfirmMessage(preview: RescanPreview): String {
        if (preview.total == 0) {
            return "다시 처리할 기록이 없어요. 폴더의 새 사진만 확인해요."
        }
        val detail = listOfNotNull(
            preview.deleted.takeIf { it > 0 }?.let { "지운 명함 ${it}건" },
            preview.notCard.takeIf { it > 0 }?.let { "명함 아님 ${it}건" },
            preview.failed.takeIf { it > 0 }?.let { "처리 실패 ${it}건" },
        ).joinToString(" · ")
        val base = "처리 기록 ${preview.total}건($detail)을 다시 처리해요."
        return if (preview.deleted > 0) "$base 지운 명함은 다시 등록될 수 있어요." else base
    }

    /** "다시 인식" 확인 문구 */
    const val REPROCESS_CONFIRM =
        "OCR로 다시 읽어 이름·연락처 등을 바꿔요. 새로 찾지 못한 항목과 메모·즐겨찾기는 그대로 둬요."

    /**
     * 복사 알림을 앱에서 띄울지. Android 13(API 33)부터는 시스템이 복사 알림을 보여주므로 생략해요.
     */
    fun showsCopySnackbar(sdkInt: Int): Boolean = sdkInt < 33

    private fun folderLabel(folderName: String?): String = folderName?.takeIf { it.isNotBlank() } ?: "명함"
}

/** "전체 다시 스캔" 때 다시 처리될 수 있는 기록 수 (명함과 연결되지 않은 처리 기록) */
data class RescanPreview(val deleted: Int, val notCard: Int, val failed: Int) {
    val total: Int get() = deleted + notCard + failed

    companion object {
        fun from(records: List<ImportRecord>): RescanPreview {
            val unlinked = records.filter { it.cardId == null }
            return RescanPreview(
                deleted = unlinked.count { it.status == ImportStatus.IMPORTED },
                notCard = unlinked.count { it.status == ImportStatus.NOT_A_CARD },
                failed = unlinked.count { it.status == ImportStatus.FAILED },
            )
        }
    }
}

/**
 * 스캔 완료(Finished) 상태를 알릴지 판단해요.
 * - 같은 완료 상태(finishedAt)는 한 번만 알려요 (화면 회전/재구독 대비).
 * - 화면이 처음 구독할 때 이미 오래전에 끝난 완료 상태는 알리지 않아요.
 * - 새 명함, 명함 아님, 처리 실패 중 하나라도 있으면 알려요.
 */
class ScanAnnouncer(
    private val createdAt: Long,
    private val staleAfterMillis: Long = 30_000L,
) {
    private var lastAnnouncedAt: Long = Long.MIN_VALUE

    /** 알릴 요약을 돌려주고, 알릴 필요가 없으면 null */
    fun onState(state: ScanState): ScanSummary? {
        if (state !is ScanState.Finished) return null
        if (state.finishedAt == lastAnnouncedAt) return null
        lastAnnouncedAt = state.finishedAt
        if (state.finishedAt < createdAt - staleAfterMillis) return null
        return state.summary.takeUnless { UiTexts.isNothingNew(it) }
    }
}
