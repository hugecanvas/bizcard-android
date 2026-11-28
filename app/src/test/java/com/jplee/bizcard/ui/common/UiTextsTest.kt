package com.jplee.bizcard.ui.common

import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

class UiTextsTest {

    @Test
    fun `목록 부제목은 회사와 직함을 점으로 잇고 빈 값은 뺀다`() {
        assertEquals("(주)샘플테크 · 팀장", UiTexts.listSubtitle(BusinessCard(company = "(주)샘플테크", jobTitle = "팀장")))
        assertEquals("예시상사", UiTexts.listSubtitle(BusinessCard(company = "예시상사")))
        assertEquals("과장", UiTexts.listSubtitle(BusinessCard(jobTitle = " 과장 ")))
        assertEquals("", UiTexts.listSubtitle(BusinessCard()))
    }

    @Test
    fun `대표 번호는 휴대폰 우선, 없으면 유선`() {
        assertEquals("010-0000-1111", UiTexts.primaryPhone(BusinessCard(mobile = "010-0000-1111", phone = "02-000-0000")))
        assertEquals("02-000-0000", UiTexts.primaryPhone(BusinessCard(phone = "02-000-0000")))
        assertEquals("", UiTexts.primaryPhone(BusinessCard()))
    }

    @Test
    fun `스캔 진행 문구`() {
        assertEquals("명함 분석 중 3/10", UiTexts.scanProgress(ScanState.Running(3, 10)))
        assertEquals("명함 폴더 확인 중…", UiTexts.scanProgress(ScanState.Running(0, 0)))
        assertNull(UiTexts.scanProgress(ScanState.Idle))
        assertNull(UiTexts.scanProgress(ScanState.Failed("x")))
    }

    @Test
    fun `빈 상태와 검색 결과 없음 문구를 구분한다`() {
        assertEquals(
            "아직 명함이 없어요.\n지정한 폴더('명함')에 명함 사진을 넣으면 자동으로 등록돼요.",
            UiTexts.emptyCardsMessage("명함"),
        )
        assertEquals(
            "아직 명함이 없어요.\n지정한 폴더('명함')에 명함 사진을 넣으면 자동으로 등록돼요.",
            UiTexts.emptyCardsMessage(null),
        )
        assertEquals("'김가'에 맞는 명함이 없어요.", UiTexts.noSearchResultMessage(" 김가 "))
    }

    @Test
    fun `개수 표시`() {
        assertEquals("전체 12장", UiTexts.countLabel(total = 12, shown = 12, query = ""))
        assertEquals("검색 결과 2장 · 전체 12장", UiTexts.countLabel(total = 12, shown = 2, query = "김"))
    }

    @Test
    fun `새 명함 등록 문구`() {
        assertEquals("새 명함 3장을 등록했어요", UiTexts.importedMessage(3))
    }

    @Test
    fun `마지막 스캔 시각`() {
        assertEquals("아직 스캔하지 않았어요", UiTexts.lastScanText(0L))
        // 2026-01-02 15:04 KST
        val ts = 1767333840000L
        assertEquals("2026년 1월 2일 오후 3:04", UiTexts.lastScanText(ts, ZoneId.of("Asia/Seoul")))
    }
}

class ScanAnnouncerTest {

    private fun finished(imported: Int, at: Long) =
        ScanState.Finished(ScanSummary(totalFiles = imported, imported = imported), finishedAt = at)

    @Test
    fun `새로 등록된 명함이 있으면 한 번만 알린다`() {
        val announcer = ScanAnnouncer(createdAt = 1_000L)
        assertNull(announcer.onState(ScanState.Running(1, 2)))
        assertEquals(2, announcer.onState(finished(2, at = 2_000L)))
        assertNull(announcer.onState(finished(2, at = 2_000L)))
        assertEquals(1, announcer.onState(finished(1, at = 3_000L)))
    }

    @Test
    fun `등록된 명함이 없으면 알리지 않는다`() {
        val announcer = ScanAnnouncer(createdAt = 1_000L)
        assertNull(announcer.onState(finished(0, at = 2_000L)))
        assertNull(announcer.onState(ScanState.Idle))
    }

    @Test
    fun `화면이 생기기 오래전에 끝난 스캔은 알리지 않는다`() {
        val announcer = ScanAnnouncer(createdAt = 100_000L, staleAfterMillis = 30_000L)
        assertNull(announcer.onState(finished(5, at = 10_000L)))
        // 방금 끝난 스캔(온보딩 직후 등)은 알린다
        val fresh = ScanAnnouncer(createdAt = 100_000L, staleAfterMillis = 30_000L)
        assertEquals(5, fresh.onState(finished(5, at = 95_000L)))
    }
}
