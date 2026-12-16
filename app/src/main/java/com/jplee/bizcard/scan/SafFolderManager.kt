package com.jplee.bizcard.scan

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.jplee.bizcard.domain.FolderManager
import com.jplee.bizcard.domain.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * SAF(OPEN_DOCUMENT_TREE)로 고른 명함 사진 폴더의 영구 읽기 권한과 촬영 원본을 저장할 쓰기 권한을 관리해요.
 * 교체 순서(권한 획득 → 읽기 확인 → 저장 → 이전 권한 해제)는 [FolderSwitcher]가 지켜요.
 */
internal class SafFolderManager(
    context: Context,
    settingsRepository: SettingsRepository,
) : FolderManager {

    private val appContext = context.applicationContext
    private val resolver get() = appContext.contentResolver

    private val permissions = object : FolderPermissions {
        override fun take(treeUri: String) {
            val uri = Uri.parse(treeUri)
            try {
                resolver.takePersistableUriPermission(uri, READ_FLAG or WRITE_FLAG)
            } catch (_: SecurityException) {
                // 읽기 전용 폴더도 기존 자동 인식에는 계속 쓸 수 있어요.
                resolver.takePersistableUriPermission(uri, READ_FLAG)
            }
        }

        override fun release(treeUri: String) {
            val uri = Uri.parse(treeUri)
            val held = resolver.persistedUriPermissions.firstOrNull { it.uri == uri } ?: return
            val flags = (if (held.isReadPermission) READ_FLAG else 0) or
                (if (held.isWritePermission) WRITE_FLAG else 0)
            if (flags != 0) resolver.releasePersistableUriPermission(uri, flags)
        }

        override fun persistedTreeUris(): List<String> = resolver.persistedUriPermissions
            .filter { it.isReadPermission && isTreeUri(it.uri) }
            .map { it.uri.toString() }

        override fun isReadable(treeUri: String): Boolean = hasAccess(treeUri)
    }

    private val switcher = FolderSwitcher(
        permissions = permissions,
        settings = settingsRepository,
        log = { message, error -> Log.w(TAG, message, error) },
    )

    override suspend fun setFolder(treeUri: Uri) = withContext(Dispatchers.IO) {
        switcher.switchTo(treeUri.toString())
    }

    override fun hasAccess(treeUri: String?): Boolean {
        if (treeUri.isNullOrBlank()) return false
        return try {
            val uri = Uri.parse(treeUri)
            val persisted = resolver.persistedUriPermissions.any {
                it.isReadPermission && it.uri.toString() == treeUri
            }
            persisted && DocumentFile.fromTreeUri(appContext, uri)?.canRead() == true
        } catch (e: Exception) {
            Log.w(TAG, "폴더 권한 확인 실패: $treeUri", e)
            false
        }
    }

    override fun displayName(treeUri: String?): String? {
        if (treeUri.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(treeUri) }.getOrNull() ?: return null
        val name = runCatching { DocumentFile.fromTreeUri(appContext, uri)?.name }.getOrNull()
        if (!name.isNullOrBlank()) return name
        return runCatching { ScanRules.folderNameFromDocumentId(DocumentsContract.getTreeDocumentId(uri)) }
            .getOrNull()
            ?: uri.lastPathSegment
    }

    private fun isTreeUri(uri: Uri): Boolean = runCatching { DocumentsContract.isTreeUri(uri) }.getOrDefault(false)

    private companion object {
        const val TAG = "BizCardScan"
        const val READ_FLAG = Intent.FLAG_GRANT_READ_URI_PERMISSION
        const val WRITE_FLAG = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
