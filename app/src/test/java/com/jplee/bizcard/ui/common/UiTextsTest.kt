package com.jplee.bizcard.ui.common

import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import com.jplee.bizcard.domain.model.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `진행 문구는 처리할 파일이 있을 때만 보인다`() {
        assertEquals("명함 분석 중 3/10", UiTexts.scanProgress(ScanState.Running(3, 10)))
        assertNull(UiTexts.scanProgress(ScanState.Running(0, 0)))
        assertNull(UiTexts.scanProgress(ScanState.Idle))
        assertNull(UiTexts.scanProgress(ScanState.Failed("x")))
    }

    @Test
    fun `완료 알림은 새 명함, 명함 아님, 처리 실패를 이어 붙인다`() {
        assertEquals("새 명함 3장을 등록했어요", UiTexts.scanResultMessage(ScanSummary(imported = 3)))
        assertEquals(
            "새 명함 2장을 등록했어요. 1장은 명함으로 인식하지 못했어요",
            UiTexts.scanResultMessage(ScanSummary(imported = 2, notCard = 1)),
        )
        assertEquals(
            "새 명함 2장을 등록했어요. 1장은 명함으로 인식하지 못했어요. 4장은 처리하지 못했어요",
            UiTexts.scanResultMessage(ScanSummary(imported = 2, notCard = 1, failed = 4)),
        )
    }

    @Test
    fun `새 명함이 없어도 명함 아님이나 실패가 있으면 알린다`() {
        assertEquals("사진 2장을 명함으로 인식하지 못했어요", UiTexts.scanResultMessage(ScanSummary(notCard = 2)))
        assertEquals("사진 1장을 처리하지 못했어요", UiTexts.scanResultMessage(ScanSummary(failed = 1)))
        assertEquals(
            "사진 2장을 명함으로 인식하지 못했어요. 1장은 처리하지 못했어요",
            UiTexts.scanResultMessage(ScanSummary(notCard = 2, failed = 1)),
        )
        assertNull(UiTexts.scanResultMessage(ScanSummary(totalFiles = 9, skipped = 9)))
        assertTrue(UiTexts.isNothingNew(ScanSummary(skipped = 9)))
        assertFalse(UiTexts.isNothingNew(ScanSummary(failed = 1)))
    }

    @Test
    fun `빈 상태는 갤러리에서 넣는 방법을 안내하고 검색 결과 없음과 구분된다`() {
        val empty = UiTexts.emptyCardsMessage("명함")
        assertTrue(empty.startsWith("아직 명함이 없어요."))
        assertTrue(empty.contains("갤러리 앱에서 명함 사진을 '명함' 폴더(앨범)로 옮기거나 복사하면 자동으로 등록돼요."))
        assertTrue(UiTexts.emptyCardsMessage("거래처").contains("'거래처' 폴더(앨범)"))
        assertTrue(UiTexts.emptyCardsMessage(null).contains("'명함' 폴더(앨범)"))
        assertEquals("'김가'에 맞는 명함이 없어요.", UiTexts.noSearchResultMessage(" 김가 "))
    }

    @Test
    fun `개수 표시와 정렬 안내`() {
        assertEquals("전체 12장", UiTexts.countLabel(total = 12, shown = 12, query = ""))
        assertEquals("검색 결과 2장 · 전체 12장", UiTexts.countLabel(total = 12, shown = 2, query = "김"))
        assertTrue(UiTexts.sortHint(SortOrder.NAME).contains("즐겨찾기가 먼저"))
        assertTrue(UiTexts.sortHint(SortOrder.RECENT).contains("등록한 순서"))
    }

    @Test
    fun `마지막 스캔 시각`() {
        assertEquals("아직 스캔하지 않았어요", UiTexts.lastScanText(0L))
        // 2026-01-02 15:04 KST
        assertEquals("2026년 1월 2일 오후 3:04", UiTexts.lastScanText(1767333840000L, ZoneId.of("Asia/Seoul")))
    }

    @Test
    fun `인식하지 못한 사진의 파일 이름과 사유`() {
        val named = record("content://x/document/primary%3APictures%2F%EB%AA%85%ED%95%A8%2Fa.jpg", displayName = "IMG_0001.jpg")
        assertEquals("IMG_0001.jpg", UiTexts.fileNameOf(named))
        // 예전 기록은 displayName이 비어 있어 URI의 마지막 경로를 써요.
        val legacy = record("content://x/document/primary%3APictures%2F%EB%AA%85%ED%95%A8%2Fcard%201.png")
        assertEquals("card 1.png", UiTexts.fileNameOf(legacy))
        assertEquals("명함 아님", UiTexts.unrecognizedReason(ImportStatus.NOT_A_CARD))
        assertEquals("처리 실패", UiTexts.unrecognizedReason(ImportStatus.FAILED))
        assertEquals("인식하지 못한 사진 3장", UiTexts.unrecognizedLabel(3))
    }

    @Test
    fun `목록 화면 한 줄은 인식하지 못한 사진이 1장 이상일 때만 보여요`() {
        assertEquals(null, UiTexts.unrecognizedNotice(0))
        assertEquals(null, UiTexts.unrecognizedNotice(-1))
        assertEquals("인식하지 못한 사진 1장 · 보기", UiTexts.unrecognizedNotice(1))
        assertEquals("인식하지 못한 사진 12장 · 보기", UiTexts.unrecognizedNotice(12))
    }

    @Test
    fun `전체 다시 스캔 미리보기는 명함과 연결되지 않은 기록만 센다`() {
        val records = listOf(
            record("a", status = ImportStatus.IMPORTED, cardId = 1),
            record("b", status = ImportStatus.IMPORTED, cardId = null),
            record("c", status = ImportStatus.NOT_A_CARD),
            record("d", status = ImportStatus.NOT_A_CARD),
            record("e", status = ImportStatus.FAILED),
        )
        val preview = RescanPreview.from(records)
        assertEquals(RescanPreview(deleted = 1, notCard = 2, failed = 1), preview)
        assertEquals(4, preview.total)
        assertEquals(
            "처리 기록 4건(지운 명함 1건 · 명함 아님 2건 · 처리 실패 1건)을 다시 처리해요. 지운 명함은 다시 등록될 수 있어요.",
            UiTexts.rescanConfirmMessage(preview),
        )
        assertEquals(
            "처리 기록 2건(명함 아님 2건)을 다시 처리해요.",
            UiTexts.rescanConfirmMessage(RescanPreview(deleted = 0, notCard = 2, failed = 0)),
        )
        assertEquals("다시 처리할 기록이 없어요. 폴더의 새 사진만 확인해요.", UiTexts.rescanConfirmMessage(RescanPreview(0, 0, 0)))
    }

    @Test
    fun `Android 13 이상에서는 복사 스낵바를 띄우지 않는다`() {
        assertTrue(UiTexts.showsCopySnackbar(32))
        assertFalse(UiTexts.showsCopySnackbar(33))
        assertFalse(UiTexts.showsCopySnackbar(37))
    }

    @Test
    fun `개인정보 안내는 외부 전송 없음과 백업 제외를 알린다`() {
        assertTrue(UiTexts.PRIVACY_NOTICE.contains("외부로 보내지 않아요"))
        assertTrue(UiTexts.PRIVACY_NOTICE.contains("기기 안에서 처리"))
        assertTrue(UiTexts.BACKUP_NOTICE.contains("옮겨지지 않아요"))
    }

    @Test
    fun `새 폴더 안내는 선택기마다 다른 버튼과 메뉴를 모두 가리킨다`() {
        assertEquals(
            "폴더 선택 화면의 '새 폴더' 버튼(또는 ⋮ 메뉴)으로 '명함' 폴더를 만들 수 있어요.",
            UiTexts.NEW_FOLDER_HINT,
        )
        // 예전 문구처럼 ⋮ 메뉴만 유일한 경로로 안내하지 않아요(API 37 DocumentsUI는 상단 버튼).
        assertFalse(UiTexts.NEW_FOLDER_HINT.contains("⋮ 메뉴 →"))
    }

    private fun record(
        uri: String,
        status: ImportStatus = ImportStatus.NOT_A_CARD,
        cardId: Long? = null,
        displayName: String = "",
    ) = ImportRecord(sourceUri = uri, lastModified = 0, size = 0, cardId = cardId, status = status, importedAt = 0, displayName = displayName)
}

class ScanAnnouncerTest {

    private fun finished(at: Long, imported: Int = 0, notCard: Int = 0, failed: Int = 0) =
        ScanState.Finished(ScanSummary(imported = imported, notCard = notCard, failed = failed), finishedAt = at)

    @Test
    fun `같은 완료 상태는 한 번만 알린다`() {
        val announcer = ScanAnnouncer(createdAt = 1_000L)
        assertNull(announcer.onState(ScanState.Running(1, 2)))
        assertEquals(2, announcer.onState(finished(at = 2_000L, imported = 2))?.imported)
        assertNull(announcer.onState(finished(at = 2_000L, imported = 2)))
        assertEquals(1, announcer.onState(finished(at = 3_000L, imported = 1))?.imported)
    }

    @Test
    fun `새 명함이 없어도 명함 아님이나 실패가 있으면 알린다`() {
        val announcer = ScanAnnouncer(createdAt = 1_000L)
        assertEquals(3, announcer.onState(finished(at = 2_000L, notCard = 3))?.notCard)
        assertEquals(1, announcer.onState(finished(at = 3_000L, failed = 1))?.failed)
        assertNull(announcer.onState(finished(at = 4_000L)))
        assertNull(announcer.onState(ScanState.Idle))
    }

    @Test
    fun `화면이 생기기 오래전에 끝난 스캔은 알리지 않는다`() {
        val announcer = ScanAnnouncer(createdAt = 100_000L, staleAfterMillis = 30_000L)
        assertNull(announcer.onState(finished(at = 10_000L, imported = 5)))
        val fresh = ScanAnnouncer(createdAt = 100_000L, staleAfterMillis = 30_000L)
        assertEquals(5, fresh.onState(finished(at = 95_000L, imported = 5))?.imported)
    }
}
