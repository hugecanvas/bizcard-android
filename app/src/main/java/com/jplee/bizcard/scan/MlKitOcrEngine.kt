package com.jplee.bizcard.scan

import android.content.Context
import android.graphics.Rect
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.jplee.bizcard.domain.OcrEngine
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.Executor
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/**
 * ML Kit 한국어 텍스트 인식(번들 모델, 온디바이스)으로 이미지를 읽어요.
 * - 이미지는 직접 디코드해요: 긴 변 최대 2048px로 축소, EXIF 회전 보정 → InputImage.fromBitmap(bitmap, 0)
 * - 줄 좌표는 회전 보정된 원본 이미지 픽셀 기준으로 되돌려 담아요 (OcrResult.imageWidth/Height와 같은 좌표계).
 * - content:// 와 file:// URI 모두 지원해요.
 */
class MlKitOcrEngine(context: Context) : OcrEngine {

    private val appContext = context.applicationContext

    /** 앱 시작 비용을 줄이려고 처음 인식할 때 만들어요. 앱이 살아 있는 동안 재사용해요. */
    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }

    override suspend fun recognize(imageUri: Uri): OcrResult = withContext(Dispatchers.IO) {
        val decoded = BitmapLoader.decode(appContext, imageUri, ScanRules.OCR_MAX_LONG_SIDE)
        val bitmap = decoded.bitmap
        val text = try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
        } catch (e: CancellationException) {
            // ML Kit이 아직 비트맵을 읽고 있을 수 있어 recycle 하지 않고 GC에 맡겨요.
            throw e
        } catch (e: Exception) {
            bitmap.recycle()
            throw e
        }
        val result = toOcrResult(
            text = text,
            bitmapWidth = bitmap.width,
            bitmapHeight = bitmap.height,
            imageWidth = decoded.orientedWidth,
            imageHeight = decoded.orientedHeight,
        )
        bitmap.recycle()
        result
    }

    private fun toOcrResult(
        text: Text,
        bitmapWidth: Int,
        bitmapHeight: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): OcrResult {
        val scaleX = if (bitmapWidth > 0) imageWidth.toFloat() / bitmapWidth else 1f
        val scaleY = if (bitmapHeight > 0) imageHeight.toFloat() / bitmapHeight else 1f
        val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            val value = line.text.trim()
            if (value.isEmpty()) return@mapNotNull null
            val box = line.boundingBox ?: boundsOf(line.cornerPoints)
            if (box == null) {
                OcrLine(text = value)
            } else {
                OcrLine(
                    text = value,
                    left = scaled(box.left, scaleX, imageWidth),
                    top = scaled(box.top, scaleY, imageHeight),
                    right = scaled(box.right, scaleX, imageWidth),
                    bottom = scaled(box.bottom, scaleY, imageHeight),
                )
            }
        }
        val ordered = ScanRules.sortReadingOrder(lines)
        return OcrResult(
            text = ordered.joinToString("\n") { it.text },
            lines = ordered,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
        )
    }

    private fun scaled(value: Int, scale: Float, limit: Int): Int =
        (value * scale).roundToInt().coerceIn(0, limit.coerceAtLeast(0))

    private fun boundsOf(points: Array<android.graphics.Point>?): Rect? {
        if (points.isNullOrEmpty()) return null
        return Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
    }
}

/** 콜백을 호출한 스레드에서 바로 실행해요 (resume은 어차피 코루틴 디스패처로 넘어가요). */
private val DirectExecutor = Executor { it.run() }

/** play-services 코루틴 라이브러리 없이 Task를 기다려요. */
private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener(DirectExecutor) { result -> cont.resume(result) }
    addOnFailureListener(DirectExecutor) { error -> cont.resumeWithException(error) }
    addOnCanceledListener(DirectExecutor) { cont.cancel() }
}
