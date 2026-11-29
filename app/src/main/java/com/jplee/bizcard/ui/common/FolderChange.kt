package com.jplee.bizcard.ui.common

import kotlinx.coroutines.CancellationException
import java.io.IOException

enum class FolderFailure { PERMISSION, SAVE, UNKNOWN }

sealed interface FolderChangeResult {
    data object Success : FolderChangeResult
    data class Failure(val reason: FolderFailure) : FolderChangeResult
}

/**
 * FolderManager.setFolder 호출 결과를 화면 문구로 바꿔요.
 * setFolder는 실패하면 예외를 던지고 기존 폴더 설정과 권한을 그대로 둬요.
 * 그래서 성공 문구는 예외 없이 끝났을 때만 보여줘요. 취소는 그대로 전파해요.
 */
object FolderChange {

    suspend fun run(setFolder: suspend () -> Unit): FolderChangeResult = try {
        setFolder()
        FolderChangeResult.Success
    } catch (e: CancellationException) {
        throw e
    } catch (_: SecurityException) {
        FolderChangeResult.Failure(FolderFailure.PERMISSION)
    } catch (_: IOException) {
        FolderChangeResult.Failure(FolderFailure.SAVE)
    } catch (_: Throwable) {
        FolderChangeResult.Failure(FolderFailure.UNKNOWN)
    }

    /**
     * @param keepsPrevious 이미 쓰던 폴더가 있어 그대로 유지되는 경우(설정·목록). 온보딩은 false.
     */
    fun failureMessage(reason: FolderFailure, keepsPrevious: Boolean): String {
        val base = when (reason) {
            FolderFailure.PERMISSION -> "폴더 권한을 얻지 못했어요. 다른 폴더를 선택해 주세요."
            FolderFailure.SAVE -> "폴더 설정을 저장하지 못했어요. 다시 시도해 주세요."
            FolderFailure.UNKNOWN -> "폴더를 지정하지 못했어요. 다시 시도해 주세요."
        }
        return if (keepsPrevious) "$base 지금은 기존 폴더를 그대로 써요." else base
    }
}

/** 취소는 전파하고 나머지 Throwable(Error 포함)은 실패로 바꿔요. (inline이라 block 안에서 suspend 함수를 부를 수 있어요) */
inline fun <T> runCatchingNonCancellation(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}
