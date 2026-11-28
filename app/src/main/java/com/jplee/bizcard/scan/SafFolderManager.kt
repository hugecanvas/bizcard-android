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
 * SAF(OPEN_DOCUMENT_TREE)로 고른 명함 사진 폴더의 영구 읽기 권한을 관리해요.
 */
internal class SafFolderManager(
    context: Context,
    private val settingsRepository: SettingsRepository,
) : FolderManager {

    private val appContext = context.applicationContext
    private val resolver get() = appContext.contentResolver

    override suspend fun setFolder(treeUri: Uri) = withContext(Dispatchers.IO) {
        val newKey = treeUri.toString()
        try {
            resolver.takePersistableUriPermission(treeUri, READ_FLAG)
        } catch (e: SecurityException) {
            // 영구 권한을 줄 수 없는 URI여도 이번 실행 동안은 읽을 수 있어요. hasAccess()가 false로 알려줘요.
            Log.w(TAG, "영구 권한을 얻지 못했어요: $treeUri", e)
        }

        // 이전 폴더(및 남아 있는 다른 폴더) 권한은 돌려줘요. 앱이 영구 권한을 쥐는 대상은 명함 폴더뿐이에요.
        val previous = runCatching { settingsRepository.current().folderUri }.getOrNull()
        val stale = linkedSetOf<Uri>()
        previous?.takeIf { it.isNotBlank() && it != newKey }?.let { stale += Uri.parse(it) }
        runCatching { resolver.persistedUriPermissions }.getOrDefault(emptyList())
            .map { it.uri }
            .filter { it.toString() != newKey && isTreeUri(it) }
            .forEach { stale += it }
        stale.forEach { uri ->
            runCatching { resolver.releasePersistableUriPermission(uri, READ_FLAG) }
        }

        settingsRepository.setFolderUri(newKey)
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
    }
}
