package com.jplee.bizcard.ui.common

import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ScanState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 화면에 보여줄 문구를 만드는 순수 로직이에요 (JVM 단위 테스트 대상). */
object UiTexts {

    /** 빈 값을 빼고 " · " 로 이어요. 예: "(주)샘플테크 · 팀장" */
    fun joinDot(vararg parts: String): String =
        parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ")

    /** 목록 두 번째 줄: "회사 · 직함" */
    fun listSubtitle(card: BusinessCard): String = joinDot(card.company, card.jobTitle)

    /** 목록에 보여줄 대표 번호: 휴대폰, 없으면 유선 */
    fun primaryPhone(card: BusinessCard): String = card.mobile.ifBlank { card.phone }.trim()

    /** 상세 화면 소속 줄: "부서 · 직함" */
    fun detailRole(card: BusinessCard): String = joinDot(card.department, card.jobTitle)

    /** 진행 배너 문구. Running이 아니면 null */
    fun scanProgress(state: ScanState): String? = when (state) {
        is ScanState.Running ->
            if (state.total > 0) "명함 분석 중 ${state.processed}/${state.total}" else "명함 폴더 확인 중…"
        else -> null
    }

    fun importedMessage(count: Int): String = "새 명함 ${count}장을 등록했어요"

    fun emptyCardsMessage(folderName: String?): String {
        val folder = folderName?.takeIf { it.isNotBlank() } ?: "명함"
        return "아직 명함이 없어요.\n지정한 폴더('$folder')에 명함 사진을 넣으면 자동으로 등록돼요."
    }

    fun noSearchResultMessage(query: String): String = "'${query.trim()}'에 맞는 명함이 없어요."

    /** 목록 상단 개수 표시 */
    fun countLabel(total: Int, shown: Int, query: String): String =
        if (query.isBlank()) "전체 ${total}장" else "검색 결과 ${shown}장 · 전체 ${total}장"

    /** 마지막 스캔 시각. 0이면 아직 없음 */
    fun lastScanText(timestamp: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (timestamp <= 0L) return "아직 스캔하지 않았어요"
        val formatter = DateTimeFormatter.ofPattern("yyyy년 M월 d일 a h:mm", Locale.KOREAN)
        return Instant.ofEpochMilli(timestamp).atZone(zone).format(formatter)
    }
}

/**
 * 스캔 완료(Finished) 상태를 스낵바로 알릴지 판단해요.
 * - 같은 완료 상태(finishedAt)는 한 번만 알려요 (화면 회전/재구독 대비).
 * - 화면이 처음 구독할 때 이미 오래전에 끝난 완료 상태는 알리지 않아요.
 */
class ScanAnnouncer(
    private val createdAt: Long,
    private val staleAfterMillis: Long = 30_000L,
) {
    private var lastAnnouncedAt: Long = Long.MIN_VALUE

    /** 알릴 새 명함 수를 돌려주고, 알릴 필요가 없으면 null */
    fun onState(state: ScanState): Int? {
        if (state !is ScanState.Finished) return null
        if (state.finishedAt == lastAnnouncedAt) return null
        lastAnnouncedAt = state.finishedAt
        if (state.finishedAt < createdAt - staleAfterMillis) return null
        return state.summary.imported.takeIf { it > 0 }
    }
}
