package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ScanFailure
import com.jplee.bizcard.scan.ScanRules.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanRulesTest {

    private fun record(status: ImportStatus, cardId: Long?) = ImportRecord(
        sourceUri = "content://test/tree/1/document/1",
        lastModified = 1_000L,
        size = 2_000L,
        cardId = cardId,
        status = status,
        importedAt = 3_000L,
    )

    // ---------- 처리 여부 결정 표 ----------

    private data class Row(
        val label: String,
        val record: ImportRecord?,
        val force: Boolean,
        val expected: Decision,
        val lastModified: Long = 1_000L,
        val size: Long = 2_000L,
        val now: Long = 3_000L + 60_000L, // 마지막 시도 1분 뒤
    )

    private val hour = ScanRules.FAILED_RETRY_INTERVAL_MS

    @Test
    fun `처리 여부 결정 표`() {
        val failed = record(ImportStatus.FAILED, null)
        val table = listOf(
            Row("기록 없음 / 일반", null, false, Decision.PROCESS),
            Row("기록 없음 / 강제", null, true, Decision.PROCESS),
            Row("FAILED, 그대로, 1분 뒤 / 일반", failed, false, Decision.SKIP),
            Row("FAILED, 그대로, 1분 뒤 / 강제", failed, true, Decision.PROCESS),
            Row("FAILED, 수정 시각 바뀜 / 일반", failed, false, Decision.PROCESS, lastModified = 1_001L),
            Row("FAILED, 크기 바뀜 / 일반", failed, false, Decision.PROCESS, size = 2_001L),
            Row("FAILED, 1시간 직전 / 일반", failed, false, Decision.SKIP, now = 3_000L + hour - 1),
            Row("FAILED, 정확히 1시간 / 일반", failed, false, Decision.PROCESS, now = 3_000L + hour),
            Row("FAILED(cardId 있음), 그대로 / 일반", record(ImportStatus.FAILED, 7), false, Decision.SKIP),
            Row("IMPORTED / 일반", record(ImportStatus.IMPORTED, 7), false, Decision.SKIP),
            Row("IMPORTED, 파일 바뀜 / 일반", record(ImportStatus.IMPORTED, 7), false, Decision.SKIP, size = 9L),
            Row("IMPORTED / 강제", record(ImportStatus.IMPORTED, 7), true, Decision.PROCESS_IF_CARD_MISSING),
            Row("IMPORTED(cardId 없음 = 지운 명함) / 일반", record(ImportStatus.IMPORTED, null), false, Decision.SKIP),
            Row("IMPORTED(cardId 없음 = 지운 명함) / 강제", record(ImportStatus.IMPORTED, null), true, Decision.PROCESS),
            Row("NOT_A_CARD / 일반", record(ImportStatus.NOT_A_CARD, null), false, Decision.SKIP),
            Row("NOT_A_CARD, 1시간 뒤 / 일반", record(ImportStatus.NOT_A_CARD, null), false, Decision.SKIP, now = 3_000L + hour * 5),
            Row("NOT_A_CARD, 수정 시각 바뀜 / 일반", record(ImportStatus.NOT_A_CARD, null), false, Decision.PROCESS, lastModified = 1_001L),
            Row("NOT_A_CARD, 크기 바뀜 / 일반", record(ImportStatus.NOT_A_CARD, null), false, Decision.PROCESS, size = 2_001L),
            Row("NOT_A_CARD / 강제", record(ImportStatus.NOT_A_CARD, null), true, Decision.PROCESS),
            Row("NOT_A_CARD, 파일 바뀜 / 강제", record(ImportStatus.NOT_A_CARD, null), true, Decision.PROCESS, size = 2_001L),
            Row("IMPORTED(cardId 없음), 파일 바뀜 / 일반", record(ImportStatus.IMPORTED, null), false, Decision.SKIP, lastModified = 1_001L),
        )
        table.forEach { row ->
            assertEquals(
                row.label,
                row.expected,
                ScanRules.decide(row.record, row.force, row.lastModified, row.size, row.now),
            )
        }
    }

    // ---------- 다시 인식 필드 병합 ----------

    @Test
    fun `다시 인식은 OCR이 찾은 필드만 바꾸고 빈 필드는 기존 값을 유지해요`() {
        val existing = BusinessCard(
            name = "김가상",
            company = "(주)샘플테크",
            department = "손으로 넣은 부서",
            jobTitle = "팀장",
            mobile = "010-0000-1234",
            email = "old@example.com",
            website = "www.example.com",
            memo = "메모는 병합 대상이 아님",
        )
        val ocr = ParsedCardFields(
            name = " 김가상 ",
            company = "",
            mobile = "010 0000 5678",
            email = "new@example.com",
            address = "서울특별시 중구 예시로 1",
        )

        val merged = ScanRules.mergeOcrFields(existing, ocr)

        assertEquals("김가상", merged.name)
        assertEquals("(주)샘플테크", merged.company) // OCR이 못 찾음 → 기존 값
        assertEquals("손으로 넣은 부서", merged.department)
        assertEquals("팀장", merged.jobTitle)
        assertEquals("010-0000-5678", merged.mobile) // OCR 값 + 형식 맞춤
        assertEquals("", merged.phone)
        assertEquals("new@example.com", merged.email)
        assertEquals("www.example.com", merged.website)
        assertEquals("서울특별시 중구 예시로 1", merged.address)
    }

    @Test
    fun `유선 칸의 휴대폰 번호를 휴대폰 칸에서 찾으면 두 칸에 남기지 않아요`() {
        val existing = BusinessCard(phone = "010-0000-1234", fax = "02-0000-5678")
        val moved = ScanRules.mergeOcrFields(existing, ParsedCardFields(mobile = "010.0000.1234"))
        assertEquals(listOf("010-0000-1234", "", "02-0000-5678"), listOf(moved.mobile, moved.phone, moved.fax))

        val withPhone = ScanRules.mergeOcrFields(existing, ParsedCardFields(mobile = "010-0000-1234", phone = "02-0000-1111"))
        assertEquals(listOf("010-0000-1234", "02-0000-1111"), listOf(withPhone.mobile, withPhone.phone))
        // 다른 번호이거나, 두 칸에 일부러 같은 번호를 넣어 둔 명함은 그대로 둬요.
        val other = ScanRules.mergeOcrFields(existing, ParsedCardFields(mobile = "010-0000-9999"))
        assertEquals(listOf("010-0000-9999", "010-0000-1234"), listOf(other.mobile, other.phone))
        val both = ScanRules.mergeOcrFields(existing.copy(mobile = "010-0000-1234"), ParsedCardFields(mobile = "010-0000-1234"))
        assertEquals("010-0000-1234", both.phone)
    }

    @Test
    fun `저장 형식 정리는 공백을 빼고 전화번호 형식을 맞춰요`() {
        val normalized = ScanRules.normalized(
            ParsedCardFields(name = " 김가상\n", mobile = "+82 10-0000-1234", phone = "0200001234", fax = " "),
        )
        assertEquals("김가상", normalized.name)
        assertEquals("010-0000-1234", normalized.mobile)
        assertEquals("02-0000-1234", normalized.phone)
        assertEquals("", normalized.fax)
    }

    // ---------- 사본 폴더 정리 ----------

    @Test
    fun `참조되지 않은 오래된 사본과 남은 임시 파일만 골라요`() {
        val now = 100L * 60_000L
        val old = now - ScanRules.ORPHAN_MIN_AGE_MS
        val recent = now - ScanRules.ORPHAN_MIN_AGE_MS + 1
        val files = listOf(
            ScanRules.StoredFile("kept.jpg", old),
            ScanRules.StoredFile("orphan.jpg", old),
            ScanRules.StoredFile("just-written.jpg", recent),
            ScanRules.StoredFile("crashed.jpg.tmp", old),
            ScanRules.StoredFile("writing.jpg.tmp", recent),
        )

        val orphans = ScanRules.selectOrphanFiles(files, referencedNames = setOf("kept.jpg"), now = now)

        assertEquals(listOf("orphan.jpg", "crashed.jpg.tmp"), orphans)
    }

    // ---------- 주기 워커 결과 ----------

    @Test
    fun `주기 워커는 폴더 권한 문제면 failure 일시 오류면 retry 그 밖은 success예요`() {
        assertEquals(ScanRules.WorkerDecision.SUCCESS, ScanRules.workerDecision(null))
        assertEquals(ScanRules.WorkerDecision.FAILURE, ScanRules.workerDecision(ScanFailure.FOLDER_ACCESS))
        assertEquals(ScanRules.WorkerDecision.RETRY, ScanRules.workerDecision(ScanFailure.FOLDER_READ))
        assertEquals(ScanRules.WorkerDecision.RETRY, ScanRules.workerDecision(ScanFailure.UNEXPECTED))
    }

    // ---------- 명함 아님 판정 ----------

    @Test
    fun `글자가 5자 미만이면 명함이 아니에요`() {
        val fields = ParsedCardFields(name = "김가상")
        assertTrue(ScanRules.isNotACard("", fields))
        assertTrue(ScanRules.isNotACard("김가상", fields))
        assertTrue(ScanRules.isNotACard(" 김 가 \n 상 ", fields))
        assertTrue(ScanRules.isNotACard("abcd", fields))
    }

    @Test
    fun `이름 회사 전화 이메일이 모두 비면 명함이 아니에요`() {
        val text = "오늘의 메뉴 김치찌개 된장찌개"
        assertTrue(ScanRules.isNotACard(text, ParsedCardFields()))
        assertTrue(ScanRules.isNotACard(text, ParsedCardFields(name = " ", website = "www.example.com", address = "서울")))
    }

    @Test
    fun `핵심 필드가 하나라도 있으면 명함이에요`() {
        val text = "김가상 010-0000-1234 sample@example.com"
        assertFalse(ScanRules.isNotACard(text, ParsedCardFields(name = "김가상")))
        assertFalse(ScanRules.isNotACard(text, ParsedCardFields(company = "(주)샘플테크")))
        assertFalse(ScanRules.isNotACard(text, ParsedCardFields(mobile = "010-0000-1234")))
        assertFalse(ScanRules.isNotACard(text, ParsedCardFields(phone = "02-000-0000")))
        assertFalse(ScanRules.isNotACard(text, ParsedCardFields(fax = "02-000-0001")))
        assertFalse(ScanRules.isNotACard(text, ParsedCardFields(email = "sample@example.com")))
    }

    // ---------- MIME 필터 ----------

    @Test
    fun `지원 MIME은 스캔 대상이에요`() {
        listOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif", "IMAGE/JPEG", "image/jpg")
            .forEach { mime -> assertTrue(mime, ScanRules.isImageCandidate("card", mime)) }
    }

    @Test
    fun `그 밖의 MIME은 제외해요`() {
        listOf("image/gif", "image/bmp", "image/svg+xml", "video/mp4", "application/pdf", "text/plain")
            .forEach { mime -> assertFalse(mime, ScanRules.isImageCandidate("card.jpg", mime)) }
    }

    @Test
    fun `MIME을 모르면 확장자로 판단해요`() {
        assertTrue(ScanRules.isImageCandidate("명함1.JPG", null))
        assertTrue(ScanRules.isImageCandidate("card.jpeg", ""))
        assertTrue(ScanRules.isImageCandidate("card.heic", "application/octet-stream"))
        assertTrue(ScanRules.isImageCandidate("card.webp", "*/*"))
        assertFalse(ScanRules.isImageCandidate("card.gif", null))
        assertFalse(ScanRules.isImageCandidate("card", null))
        assertFalse(ScanRules.isImageCandidate(null, null))
    }

    @Test
    fun `숨김 임시 휴지통 파일은 제외해요`() {
        assertFalse(ScanRules.isImageCandidate(".pending-1700000000-IMG_0001.jpg", "image/jpeg"))
        assertFalse(ScanRules.isImageCandidate(".trashed-1700000000-IMG_0002.jpg", "image/jpeg"))
        assertFalse(ScanRules.isImageCandidate(".nomedia", null))
        assertTrue(ScanRules.isHiddenName(".thumbnails"))
        assertFalse(ScanRules.isHiddenName("명함"))
    }

    // ---------- 디코드 축소 비율 ----------

    @Test
    fun `축소 비율은 목표 크기 아래로 떨어지지 않으면서 메모리 한도를 지켜요`() {
        // 4000x3000(12MP): 2로 줄이면 2000 < 2048이라 1이지만, 픽셀 한도 때문에 2
        assertEquals(2, ScanRules.chooseSampleSize(4000, 3000, 2048))
        // 4624x3468(16MP): 2로 줄여도 2312 ≥ 2048, 픽셀 4.0M ≤ 한도
        assertEquals(2, ScanRules.chooseSampleSize(4624, 3468, 2048))
        // 8000x6000(48MP)
        assertEquals(4, ScanRules.chooseSampleSize(8000, 6000, 2048))
        // 작은 이미지는 그대로
        assertEquals(1, ScanRules.chooseSampleSize(1000, 800, 2048))
        // 사본(1600): 4000 → 2000 디코드 후 Matrix로 1600
        assertEquals(2, ScanRules.chooseSampleSize(3000, 4000, 1600))
        // 잘못된 크기
        assertEquals(1, ScanRules.chooseSampleSize(0, 0, 2048))
    }

    @Test
    fun `축소 비율은 픽셀 한도를 지키고 필요 이상으로 줄이지 않아요`() {
        fun pixels(w: Int, h: Int, sample: Int): Long =
            ((w + sample - 1) / sample).toLong() * ((h + sample - 1) / sample)

        val sizes = listOf(800 to 600, 2048 to 1536, 3000 to 4000, 4032 to 3024, 4624 to 3468, 6000 to 8000, 12000 to 9000)
        for ((w, h) in sizes) {
            for (target in listOf(1600, 2048)) {
                val sample = ScanRules.chooseSampleSize(w, h, target)
                val label = "${w}x$h target=$target sample=$sample"
                assertTrue(label, Integer.bitCount(sample) == 1)
                assertTrue(label, pixels(w, h, sample) <= ScanRules.MAX_DECODE_PIXELS)
                if (sample > 1) {
                    // 한 단계 덜 줄였다면: 긴 변이 목표의 2배 이상 남거나(=더 줄여도 됨) 픽셀 한도를 넘어요.
                    val half = sample / 2
                    val longAtSample = maxOf(w, h) / sample
                    assertTrue(label, longAtSample >= target || pixels(w, h, half) > ScanRules.MAX_DECODE_PIXELS)
                }
            }
        }
    }

    // ---------- OCR 줄 정렬 ----------

    @Test
    fun `OCR 줄은 위에서 아래로 정렬해요`() {
        val lines = listOf(
            OcrLine("sample@example.com", left = 40, top = 300, right = 400, bottom = 330),
            OcrLine("김가상", left = 40, top = 100, right = 200, bottom = 160),
            OcrLine("010-0000-1234", left = 40, top = 220, right = 360, bottom = 250),
        )
        assertEquals(
            listOf("김가상", "010-0000-1234", "sample@example.com"),
            ScanRules.sortReadingOrder(lines).map { it.text },
        )
    }

    @Test
    fun `같은 줄 높이의 줄은 왼쪽에서 오른쪽으로 정렬해요`() {
        val lines = listOf(
            OcrLine("팀장", left = 260, top = 118, right = 330, bottom = 148),
            OcrLine("개발팀", left = 360, top = 120, right = 460, bottom = 150),
            OcrLine("김가상", left = 40, top = 100, right = 200, bottom = 160),
            OcrLine("(주)샘플테크", left = 40, top = 20, right = 300, bottom = 60),
            OcrLine("010-0000-1234", left = 40, top = 220, right = 360, bottom = 250),
        )
        assertEquals(
            listOf("(주)샘플테크", "김가상", "팀장", "개발팀", "010-0000-1234"),
            ScanRules.sortReadingOrder(lines).map { it.text },
        )
    }

    @Test
    fun `줄이 하나 이하면 그대로 돌려줘요`() {
        assertEquals(emptyList<OcrLine>(), ScanRules.sortReadingOrder(emptyList()))
        val one = listOf(OcrLine("김가상", 1, 2, 3, 4))
        assertEquals(one, ScanRules.sortReadingOrder(one))
    }

    // ---------- 폴더 이름 ----------

    @Test
    fun `tree document id에서 폴더 이름을 꺼내요`() {
        assertEquals("명함", ScanRules.folderNameFromDocumentId("primary:Pictures/명함"))
        assertEquals("명함", ScanRules.folderNameFromDocumentId("primary:Pictures/명함/"))
        assertEquals("Cards", ScanRules.folderNameFromDocumentId("1A2B-3C4D:DCIM/Cards"))
        assertEquals("Download", ScanRules.folderNameFromDocumentId("primary:Download"))
        assertEquals("primary", ScanRules.folderNameFromDocumentId("primary:"))
        assertEquals("명함", ScanRules.folderNameFromDocumentId("raw:/storage/emulated/0/Download/명함"))
    }
}
