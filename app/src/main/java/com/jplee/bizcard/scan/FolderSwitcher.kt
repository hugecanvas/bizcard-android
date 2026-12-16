package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.SettingsRepository
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** SAF 영구 권한 조작 (Android 구현: [SafFolderManager] 안의 ContentResolver 어댑터) */
internal interface FolderPermissions {
    /** 영구 읽기 권한과 지원되는 경우 쓰기 권한을 얻어요. 실패하면 SecurityException */
    fun take(treeUri: String)

    /** 이 폴더에 유지한 읽기·쓰기 권한을 돌려줘요. */
    fun release(treeUri: String)

    /** 지금 영구 읽기 권한이 있는 폴더(tree) URI들 */
    fun persistedTreeUris(): List<String>

    /** 영구 권한이 있고 실제로 폴더를 읽을 수 있는지 */
    fun isReadable(treeUri: String): Boolean
}

/**
 * 명함 폴더 교체 순서를 지켜요 (FolderManager.setFolder 계약):
 * 1) 새 폴더 영구 권한 획득 → 2) 읽기 확인 → 3) 설정 저장 → 4) 이전 폴더(및 남은 다른 폴더) 권한 해제
 * 1~3 중 하나라도 실패하면 기존 설정과 권한을 그대로 두고 예외를 던져요
 * (이번에 새로 얻은 권한만 되돌려요). 같은 폴더를 다시 고르면 권한을 해제하지 않아요.
 */
internal class FolderSwitcher(
    private val permissions: FolderPermissions,
    private val settings: SettingsRepository,
    private val log: (message: String, error: Throwable?) -> Unit = { _, _ -> },
) {

    /**
     * @throws SecurityException 영구 권한을 얻지 못했거나 폴더를 읽을 수 없을 때
     * @throws IOException 설정을 저장하지 못했을 때(또는 현재 설정을 읽지 못했을 때)
     */
    suspend fun switchTo(newUri: String) {
        val previous = try {
            settings.current().folderUri
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("현재 설정을 읽지 못했어요", e)
        }
        val alreadyPersisted = newUri in safePersisted()

        permissions.take(newUri)
        try {
            if (!permissions.isReadable(newUri)) {
                throw SecurityException("선택한 폴더를 읽을 수 없어요: $newUri")
            }
            try {
                settings.setFolderUri(newUri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                throw IOException("폴더 설정을 저장하지 못했어요", e)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // 이번에 새로 얻은 권한만 되돌려요. 원래 있던 권한(같은 폴더 재선택 포함)은 그대로 둬요.
            if (!alreadyPersisted) releaseQuietly(newUri)
            throw e
        }

        // 저장까지 성공한 다음에만 이전 폴더와 남아 있는 다른 폴더 권한을 정리해요.
        val stale = (listOfNotNull(previous?.takeIf { it.isNotBlank() }) + safePersisted())
            .filter { it != newUri }
            .distinct()
        stale.forEach(::releaseQuietly)
    }

    private fun safePersisted(): List<String> = try {
        permissions.persistedTreeUris()
    } catch (e: Exception) {
        log("영구 권한 목록을 읽지 못했어요", e)
        emptyList()
    }

    private fun releaseQuietly(uri: String) {
        try {
            permissions.release(uri)
        } catch (e: Exception) {
            log("권한 해제 실패: $uri", e)
        }
    }
}
