package com.jplee.bizcard.scan

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

class CaptureProvider : FileProvider()

/** 기본 카메라에는 한 장의 임시 URI만 넘겨요. 원본은 촬영 확인 뒤에만 SAF 폴더에 만들어요. */
internal class CameraStorage(private val context: Context) {
    private val resolver = context.contentResolver
    private val files = CameraFiles(File(context.filesDir, "camera"))

    fun prepare(): Pair<String, Uri> {
        val photo = files.prepare()
        return photo.name to FileProvider.getUriForFile(context, "${context.packageName}.capture", photo)
    }

    fun cancel(name: String) = files.cancel(name)

    fun confirm(name: String) = files.confirm(name) { file -> imageType(file) != null }

    private fun imageType(file: File): String? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        return options.outMimeType?.takeIf {
            options.outWidth > 0 && options.outHeight > 0 && it in ScanRules.IMAGE_MIME_TYPES
        }
    }

    fun pending() = files.pending()

    fun canSave(tree: Uri): Boolean = runCatching {
        resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission } &&
            resolver.query(root(tree), arrayOf(Document.COLUMN_FLAGS), null, null, null)?.use {
                it.moveToFirst() && (it.getInt(0) and Document.FLAG_DIR_SUPPORTS_CREATE) != 0
            } == true
    }.getOrDefault(false)

    /** 폴더 스캔이 기록 중인 사진을 가져가지 않도록 파일 목록 조회와 같은 잠금을 써요. */
    suspend fun save(tree: Uri, photo: File, retry: Boolean): Uri = folderLock.withLock {
        check(photo == pending())
        val mime = imageType(photo) ?: throw IOException()
        val extension = when (mime) {
            "image/png", "image/webp", "image/heic", "image/heif" -> mime.substringAfter('/')
            else -> "jpg"
        }
        val name = photo.name.substringBefore('.') + "." + extension
        if (retry) {
            val previous = DocumentFile.fromTreeUri(context, tree)?.findFile(name)
            if (previous != null && matches(previous.uri, photo)) {
                photo.delete()
                return@withLock previous.uri
            }
        }

        val target = DocumentsContract.createDocument(resolver, root(tree), mime, name)
            ?: throw IOException()
        try {
            val output = resolver.openOutputStream(target, "w") ?: throw IOException()
            output.use { out -> photo.inputStream().use { it.copyTo(out, 64 * 1024) } }
            if (!matches(target, photo)) throw IOException()
        } catch (e: Exception) {
            // 이번에 새로 만든 문서만 정리하고 앱 안의 확정본은 재시도를 위해 남겨요.
            runCatching { DocumentsContract.deleteDocument(resolver, target) }
            throw e
        }
        photo.delete()
        target
    }

    private fun matches(target: Uri, photo: File): Boolean =
        resolver.openInputStream(target)?.use { CameraFiles.matches(photo, it) } ?: throw IOException()

    companion object {
        val folderLock = Mutex()

        fun root(tree: Uri): Uri =
            DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    }
}
