package com.jplee.bizcard.ui.common

import com.jplee.bizcard.domain.model.ScanFailure
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBannersTest {

    private val okFolder = FolderStatus(folderUri = "content://tree/a", name = "명함", accessible = true)

    @Test
    fun `처리할 파일이 있으면 진행 배너`() {
        val banner = StatusBanners.from(ScanState.Running(3, 10), okFolder)
        assertEquals(StatusBanner.Progress("명함 분석 중 3/10", 3, 10), banner)
    }

    @Test
    fun `처리할 파일이 없는 확인 단계와 정상 상태는 배너가 없다`() {
        assertNull(StatusBanners.from(ScanState.Running(0, 0), okFolder))
        assertNull(StatusBanners.from(ScanState.Idle, okFolder))
        assertNull(StatusBanners.from(ScanState.Finished(ScanSummary(), 1L), okFolder))
    }

    @Test
    fun `폴더 접근 오류만 폴더 다시 지정, 나머지는 다시 시도`() {
        assertEquals(BannerAction.REPICK_FOLDER, error(ScanFailure.FOLDER_ACCESS).action)
        assertEquals(BannerAction.RETRY, error(ScanFailure.FOLDER_READ).action)
        assertEquals(BannerAction.RETRY, error(ScanFailure.UNEXPECTED).action)
        assertEquals("폴더 다시 지정", BannerAction.REPICK_FOLDER.label)
        assertEquals("다시 시도", BannerAction.RETRY.label)
    }

    @Test
    fun `다시 시도 오류 문구는 설정이나 폴더 지정을 권하지 않는다`() {
        val read = error(ScanFailure.FOLDER_READ)
        assertTrue(read.message.contains("다시 시도"))
        assertTrue(!read.message.contains("설정"))
        assertTrue(!error(ScanFailure.FOLDER_ACCESS).message.contains("설정에서"))
    }

    @Test
    fun `스캔 상태가 정상이어도 폴더 권한이 없으면 폴더 다시 지정 배너`() {
        val lost = StatusBanners.from(ScanState.Idle, okFolder.copy(accessible = false)) as StatusBanner.Error
        assertEquals(BannerAction.REPICK_FOLDER, lost.action)
        val none = StatusBanners.from(ScanState.Idle, FolderStatus(null, null, false)) as StatusBanner.Error
        assertEquals("명함 사진 폴더가 지정되지 않았어요", none.title)
        assertNull(StatusBanners.from(ScanState.Idle, null))
    }

    @Test
    fun `스캔 실패가 폴더 상태보다 우선한다`() {
        val banner = StatusBanners.from(ScanState.Failed("x", ScanFailure.UNEXPECTED), okFolder.copy(accessible = false))
        assertEquals(BannerAction.RETRY, (banner as StatusBanner.Error).action)
    }

    @Test
    fun `새 기기에서 복원 후 폴더 미지정은 권한 상실과 구분한다`() {
        val state = ScanState.Failed("x", ScanFailure.FOLDER_ACCESS)
        val banner = StatusBanners.from(state, FolderStatus(null, null, false)) as StatusBanner.Error
        assertEquals("명함 사진 폴더가 지정되지 않았어요", banner.title)
    }

    private fun error(kind: ScanFailure): StatusBanner.Error =
        StatusBanners.from(ScanState.Failed("원문", kind), okFolder) as StatusBanner.Error
}
