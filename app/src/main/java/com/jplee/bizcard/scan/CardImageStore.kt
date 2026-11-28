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
        val temp = File(dir, "${target.name}.tmp")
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
        val inCardsDir = runCatching { file.canonicalFile.parentFile == cardsDir.canonicalFile }.getOrDefault(false)
        if (inCardsDir) file.delete()
    }

    override fun fileUriOf(path: String): String? {
        val file = File(path)
        return if (file.isFile) Uri.fromFile(file).toString() else null
    }

    private companion object {
        const val CARDS_DIR = "cards"
        const val JPEG_QUALITY = 85
    }
}
