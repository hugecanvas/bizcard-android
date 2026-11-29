package com.jplee.bizcard.scan

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import java.io.IOException

/**
 * SAF 폴더(tree URI) 안의 이미지 파일을 나열해요.
 * buildChildDocumentsUriUsingTree 쿼리로 하위 폴더까지 [ScanRules.MAX_FOLDER_DEPTH] 단계 내려가요.
 */
internal class DocumentTreeLister(context: Context) {

    private val appContext = context.applicationContext

    /**
     * @return 오래된 파일부터 (먼저 찍은 명함이 먼저 등록되도록). 하위 폴더를 하나라도 못 읽었으면
     *   [FolderListing.complete]가 false예요(그 목록으로는 지운 사진의 기록을 정리하지 않아요).
     */
    fun listImages(treeUri: Uri): FolderListing {
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        if (treeUri.authority.isNullOrBlank()) throw IOException("폴더 주소에 authority가 없어요: $treeUri")
        val found = mutableListOf<ScanCandidate>()
        val complete = collect(treeUri, rootId, depth = 0, out = found, visited = HashSet())
        return FolderListing(
            files = found.sortedWith(compareBy<ScanCandidate>({ it.lastModified }, { it.name })),
            complete = complete,
        )
    }

    /** @return 이 폴더와 그 아래를 빠짐없이 읽었으면 true */
    private fun collect(
        treeUri: Uri,
        parentId: String,
        depth: Int,
        out: MutableList<ScanCandidate>,
        visited: MutableSet<String>,
    ): Boolean {
        if (!visited.add(parentId)) return true
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val subFolders = mutableListOf<String>()
        val cursor = appContext.contentResolver.query(childrenUri, PROJECTION, null, null, null)
        if (cursor == null) {
            if (depth == 0) throw IOException("명함 폴더 목록을 읽지 못했어요: $treeUri")
            return false
        }
        var complete = true
        cursor.use { c ->
            val idIndex = c.getColumnIndex(Document.COLUMN_DOCUMENT_ID)
            val nameIndex = c.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = c.getColumnIndex(Document.COLUMN_MIME_TYPE)
            val modifiedIndex = c.getColumnIndex(Document.COLUMN_LAST_MODIFIED)
            val sizeIndex = c.getColumnIndex(Document.COLUMN_SIZE)
            if (idIndex < 0) return false
            while (c.moveToNext()) {
                val documentId = c.stringOrNull(idIndex) ?: continue
                val name = c.stringOrNull(nameIndex).orEmpty()
                val mime = c.stringOrNull(mimeIndex)
                if (mime == Document.MIME_TYPE_DIR) {
                    if (depth < ScanRules.MAX_FOLDER_DEPTH && !ScanRules.isHiddenName(name)) {
                        subFolders += documentId
                    }
                } else if (ScanRules.isImageCandidate(name, mime)) {
                    out += ScanCandidate(
                        uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId).toString(),
                        key = DocumentKeys.documentKey(treeUri.authority.orEmpty(), documentId),
                        name = name,
                        mimeType = mime.orEmpty(),
                        lastModified = c.longOrZero(modifiedIndex),
                        size = c.longOrZero(sizeIndex),
                    )
                }
            }
        }
        for (folderId in subFolders) {
            try {
                if (!collect(treeUri, folderId, depth + 1, out, visited)) complete = false
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                // 하위 폴더 하나를 못 읽어도 나머지는 계속 스캔해요(이 목록은 "끝까지 읽지 못함"으로 표시).
                Log.w(TAG, "하위 폴더를 읽지 못했어요: $folderId", e)
                complete = false
            }
        }
        return complete
    }

    private fun Cursor.stringOrNull(index: Int): String? =
        if (index < 0 || isNull(index)) null else getString(index)

    private fun Cursor.longOrZero(index: Int): Long =
        if (index < 0 || isNull(index)) 0L else getLong(index)

    private companion object {
        const val TAG = "BizCardScan"
        val PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_SIZE,
        )
    }
}
