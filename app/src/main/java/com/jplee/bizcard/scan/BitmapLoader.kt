package com.jplee.bizcard.scan

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.BufferedInputStream
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import kotlin.math.max

/**
 * 이미지 URI(content:// 또는 file://)를 축소 디코드하고 EXIF 회전/반전을 반영해요.
 * OCR([MlKitOcrEngine])과 사본 저장([CardImageStore])이 함께 써요.
 */
internal object BitmapLoader {

    /**
     * @param bitmap 회전 보정·축소가 끝난 불투명 비트맵 (긴 변 ≤ maxLongSide)
     * @param orientedWidth 회전 보정 후 원본 이미지 너비(px)
     * @param orientedHeight 회전 보정 후 원본 이미지 높이(px)
     */
    class Decoded(val bitmap: Bitmap, val orientedWidth: Int, val orientedHeight: Int)

    fun decode(context: Context, uri: Uri, maxLongSide: Int): Decoded = try {
        decodeInternal(context, uri, maxLongSide)
    } catch (e: OutOfMemoryError) {
        throw IOException("이미지가 너무 커서 읽지 못했어요: $uri", e)
    }

    private fun decodeInternal(context: Context, uri: Uri, maxLongSide: Int): Decoded {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(context, uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) throw IOException("이미지 형식을 읽을 수 없어요: $uri")

        val orientation = readOrientation(context, uri)
        val options = BitmapFactory.Options().apply {
            inSampleSize = ScanRules.chooseSampleSize(width, height, maxLongSide)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = openStream(context, uri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("이미지를 디코드하지 못했어요: $uri")

        val matrix = orientationMatrix(orientation)
        val rawLongSide = max(raw.width, raw.height)
        if (rawLongSide > maxLongSide) {
            val scale = maxLongSide.toFloat() / rawLongSide
            matrix.postScale(scale, scale)
        }
        val transformed = if (matrix.isIdentity) {
            raw
        } else {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also {
                if (it !== raw) raw.recycle()
            }
        }
        val swapped = swapsAxes(orientation)
        return Decoded(
            bitmap = flattenAlpha(transformed),
            orientedWidth = if (swapped) height else width,
            orientedHeight = if (swapped) width else height,
        )
    }

    /** content://, file://, 스킴 없는 절대 경로를 모두 열어요. */
    fun openStream(context: Context, uri: Uri): InputStream {
        val stream = when (uri.scheme?.lowercase()) {
            null, "" -> FileInputStream(uri.path ?: uri.toString())
            ContentResolver.SCHEME_FILE ->
                FileInputStream(uri.path ?: throw FileNotFoundException("파일 경로가 없어요: $uri"))
            else -> context.contentResolver.openInputStream(uri)
                ?: throw FileNotFoundException("이미지를 열 수 없어요: $uri")
        }
        return BufferedInputStream(stream, BUFFER_SIZE)
    }

    private fun readOrientation(context: Context, uri: Uri): Int = try {
        openStream(context, uri).use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
    } catch (e: Exception) {
        // EXIF가 없거나(PNG 등) 읽지 못하면 회전 없음으로 봐요.
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun orientationMatrix(orientation: Int): Matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                setRotate(180f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                setRotate(90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                setRotate(-90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
            else -> Unit
        }
    }

    private fun swapsAxes(orientation: Int): Boolean = when (orientation) {
        ExifInterface.ORIENTATION_TRANSPOSE,
        ExifInterface.ORIENTATION_ROTATE_90,
        ExifInterface.ORIENTATION_TRANSVERSE,
        ExifInterface.ORIENTATION_ROTATE_270,
        -> true
        else -> false
    }

    /** 투명 배경(PNG 등)은 흰 배경에 합성해요. JPEG 저장/OCR에서 검게 보이는 것을 막아요. */
    private fun flattenAlpha(bitmap: Bitmap): Bitmap {
        if (!bitmap.hasAlpha()) return bitmap
        val opaque = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(opaque).apply {
            drawColor(Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, null)
        }
        bitmap.recycle()
        return opaque
    }

    private const val BUFFER_SIZE = 64 * 1024
}
