package com.jplee.bizcard.scan

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/**
 * 명함 원본 이미지를 앱 내부 `filesDir/cards/<uuid>.jpg`로 복사해요.
 * (긴 변 최대 1600px, EXIF 회전 반영, JPEG 품질 85) 원본이 지워져도 프리뷰가 유지돼요.
 */
internal class CardImageStore(context: Context) : CardImages {

    private val appContext = context.applicationContext
    private val cardsDir: File get() = File(appContext.filesDir, CARDS_DIR)

    override suspend fun save(sourceUri: String): String = withContext(Dispatchers.IO) {
        val decoded = BitmapLoader.decode(appContext, Uri.parse(sourceUri), ScanRules.STORE_MAX_LONG_SIDE)
        val bitmap = decoded.bitmap
        val dir = cardsDir
        if (!dir.isDirectory && !dir.mkdirs()) {
            bitmap.recycle()
            throw IOException("사본 폴더를 만들지 못했어요: $dir")
        }
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        val temp = File(dir, "${target.name}${ScanRules.TEMP_SUFFIX}")
        try {
            FileOutputStream(temp).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                    throw IOException("JPEG 저장에 실패했어요")
                }
                out.fd.sync()
            }
            if (!temp.renameTo(target)) throw IOException("사본 파일 이름을 바꾸지 못했어요: $target")
        } catch (e: Exception) {
            temp.delete()
            target.delete()
            throw e
        } finally {
            bitmap.recycle()
        }
        target.absolutePath
    }

    /** 앱 내부 cards 폴더 안의 파일만 지워요. */
    override fun delete(path: String) {
        val file = File(path)
        if (isInCardsDir(file)) file.delete()
    }

    override fun fileUriOf(path: String): String? {
        val file = File(path)
        return if (file.isFile) Uri.fromFile(file).toString() else null
    }

    /**
     * cards 폴더에서 어떤 명함도 참조하지 않는 파일을 지워요.
     * 최근 10분 안에 바뀐 파일(쓰는 중이거나 막 써서 아직 등록 전)은 남겨요([ScanRules.selectOrphanFiles]).
     */
    override suspend fun deleteOrphans(referencedPaths: Set<String>): Int = withContext(Dispatchers.IO) {
        val dir = cardsDir
        val files = dir.listFiles()?.filter { it.isFile } ?: return@withContext 0
        val referencedNames = referencedPaths.mapNotNull { path ->
            File(path).takeIf { isInCardsDir(it) }?.name
        }.toSet()
        val orphanNames = ScanRules.selectOrphanFiles(
            files = files.map { ScanRules.StoredFile(it.name, it.lastModified()) },
            referencedNames = referencedNames,
            now = System.currentTimeMillis(),
        ).toSet()
        files.count { it.name in orphanNames && it.delete() }
    }

    private fun isInCardsDir(file: File): Boolean =
        runCatching { file.canonicalFile.parentFile == cardsDir.canonicalFile }.getOrDefault(false)

    private companion object {
        const val CARDS_DIR = "cards"
        const val JPEG_QUALITY = 85
    }
}
