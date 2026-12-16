package com.jplee.bizcard.ui.common

import com.jplee.bizcard.domain.model.ScanFailure
import com.jplee.bizcard.domain.model.ScanState

/** 폴더 상태: 이름(빈 상태 문구용)과 접근 가능 여부 */
data class FolderStatus(val folderUri: String?, val name: String?, val accessible: Boolean)

/** 오류 배너 버튼이 할 일 */
enum class BannerAction(val label: String) {
    /** 폴더 선택기를 다시 띄워요 */
    REPICK_FOLDER("폴더 다시 지정"),

    /** 스캔을 다시 요청해요 */
    RETRY("다시 시도"),
}

sealed interface StatusBanner {
    data class Progress(val text: String, val processed: Int, val total: Int) : StatusBanner
    data class Error(val title: String, val message: String, val action: BannerAction) : StatusBanner
}

/** 스캔 상태와 폴더 상태로 목록 위에 띄울 배너를 정해요 (순수 로직). */
object StatusBanners {

    private const val ACCESS_TITLE = "명함 사진 폴더에 접근할 수 없어요"
    private const val ACCESS_MESSAGE = "폴더가 옮겨졌거나 지워졌을 수 있어요. 폴더를 다시 지정해 주세요."
    private const val RETRY_MESSAGE = "잠시 후 다시 시도해 주세요."

    fun from(state: ScanState, folder: FolderStatus?): StatusBanner? {
        UiTexts.scanProgress(state)?.let { text ->
            val running = state as ScanState.Running
            return StatusBanner.Progress(text, running.processed, running.total)
        }
        if (state is ScanState.Failed && !(state.kind == ScanFailure.FOLDER_ACCESS &&
                folder != null && folder.folderUri == null)
        ) return forFailure(state.kind)
        if (folder != null && !folder.accessible) {
            return if (folder.folderUri == null) {
                StatusBanner.Error(
                    title = "명함 사진 폴더가 지정되지 않았어요",
                    message = "폴더를 지정하면 명함을 자동으로 등록해요.",
                    action = BannerAction.REPICK_FOLDER,
                )
            } else {
                StatusBanner.Error(ACCESS_TITLE, ACCESS_MESSAGE, BannerAction.REPICK_FOLDER)
            }
        }
        return null
    }

    fun forFailure(kind: ScanFailure): StatusBanner.Error = when (kind) {
        ScanFailure.FOLDER_ACCESS -> StatusBanner.Error(ACCESS_TITLE, ACCESS_MESSAGE, BannerAction.REPICK_FOLDER)
        ScanFailure.FOLDER_READ -> StatusBanner.Error("명함 사진 폴더를 읽지 못했어요", RETRY_MESSAGE, BannerAction.RETRY)
        ScanFailure.UNEXPECTED -> StatusBanner.Error("명함을 확인하다 문제가 생겼어요", RETRY_MESSAGE, BannerAction.RETRY)
    }
}
