package com.jplee.bizcard.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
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
 * ML Kit 온디바이스 인식(번들 모델)으로 이미지를 읽어요.
 * - 이미지는 직접 디코드해요: 긴 변 최대 2048px로 축소, EXIF 회전 보정 → InputImage.fromBitmap(bitmap, 0)
 * - 같은 비트맵을 한국어 인식기(기준)와 중국어 인식기로 읽고, 중국어가 읽은 한자만 한국어 결과에 끼워 넣어요
 *   ([HanjaMerge], v1.1). 한국어 모델은 한자를 읽지 못해서예요. 한자→한글 변환은 파서가 해요.
 * - 중국어 인식기가 실패하면(초기화 실패 포함) 한국어 결과만으로 계속해요(FAILED로 만들지 않아요).
 * - 장마다 두 인식기의 처리 시간과 합치기 집계(글자 내용 없음)를 BizCardScan 태그로 로그에 남겨요.
 * - 줄 좌표는 회전 보정된 원본 이미지 픽셀 기준으로 되돌려 담아요 (OcrResult.imageWidth/Height와 같은 좌표계).
 * - content:// 와 file:// URI 모두 지원해요.
 *
 * @param mergeHanja false면 한국어 인식기만 써요(기기 테스트에서 합치기 전후를 비교할 때).
 */
class MlKitOcrEngine(context: Context, private val mergeHanja: Boolean = true) : OcrEngine {

    private val appContext = context.applicationContext

    /** 앱 시작 비용을 줄이려고 처음 인식할 때 만들어요. 앱이 살아 있는 동안 재사용해요. */
    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }

    private val chineseLock = Any()

    @Volatile
    private var chineseRecognizer: TextRecognizer? = null

    /** 중국어 인식기를 만들지 못했으면 이번 프로세스에서는 다시 시도하지 않아요(장마다 같은 오류를 내지 않게). */
    @Volatile
    private var chineseUnavailable = false

    override suspend fun recognize(imageUri: Uri): OcrResult = withContext(Dispatchers.IO) {
        val decoded = BitmapLoader.decode(appContext, imageUri, ScanRules.OCR_MAX_LONG_SIDE)
        val bitmap = decoded.bitmap
        val koreanStarted = SystemClock.elapsedRealtime()
        val korean = try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
        } catch (e: CancellationException) {
            // ML Kit이 아직 비트맵을 읽고 있을 수 있어 recycle 하지 않고 GC에 맡겨요.
            throw e
        } catch (e: Exception) {
            bitmap.recycle()
            throw e
        }
        val koreanMs = SystemClock.elapsedRealtime() - koreanStarted

        val chinese = if (mergeHanja) recognizeChinese(bitmap) else ChinesePass(text = null, elapsedMs = 0, note = "끔")
        val bitmapWidth = bitmap.width
        val bitmapHeight = bitmap.height
        // 취소면 위에서 던져서 여기 오지 않아요(그때는 recycle 하지 않아요).
        bitmap.recycle()

        val mergeStarted = SystemClock.elapsedRealtime()
        val koreanLines = koreanTextLines(korean)
        val merged = if (chinese.text == null) {
            HanjaMerge.Result(koreanLines.map { MergedLine(it.text, it.box) }, HanjaMerge.Stats())
        } else {
            mergeSafely(koreanLines, chinese.text)
        }
        val result = toOcrResult(
            lines = merged.lines,
            bitmapWidth = bitmapWidth,
            bitmapHeight = bitmapHeight,
            imageWidth = decoded.orientedWidth,
            imageHeight = decoded.orientedHeight,
        )
        val mergeMs = SystemClock.elapsedRealtime() - mergeStarted
        Log.i(
            TAG,
            "OCR 처리 시간: 한국어 ${koreanMs}ms, 중국어 ${chinese.elapsedMs}ms(${chinese.note}), 합치기 ${mergeMs}ms, " +
                "줄 ${result.lines.size}개 / ${merged.stats.summary()}",
        )
        result
    }

    /** 한국어 결과로 이어 가요. 중국어 쪽 문제는 로그만 남기고 null 결과로 돌려줘요(취소만 던져요). */
    private suspend fun recognizeChinese(bitmap: Bitmap): ChinesePass {
        val client = chineseClient() ?: return ChinesePass(text = null, elapsedMs = 0, note = "인식기 없음")
        val started = SystemClock.elapsedRealtime()
        return try {
            val text = client.process(InputImage.fromBitmap(bitmap, 0)).await()
            ChinesePass(text = text, elapsedMs = SystemClock.elapsedRealtime() - started, note = "성공")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "중국어 인식 실패, 한국어 결과만 써요", e)
            ChinesePass(text = null, elapsedMs = SystemClock.elapsedRealtime() - started, note = "실패")
        }
    }

    private fun chineseClient(): TextRecognizer? {
        chineseRecognizer?.let { return it }
        if (chineseUnavailable) return null
        synchronized(chineseLock) {
            chineseRecognizer?.let { return it }
            if (chineseUnavailable) return null
            return try {
                TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()).also { chineseRecognizer = it }
            } catch (e: Throwable) {
                // ExceptionInInitializerError·NoClassDefFoundError 같은 Error도 한국어 결과만으로 계속해요.
                chineseUnavailable = true
                Log.w(TAG, "중국어 인식기를 만들지 못했어요. 이번 실행에서는 한국어 결과만 써요", e)
                null
            }
        }
    }

    /**
     * 한국어 결과를 순수 모델로 바꿔요. 글자 단위 값(Element·Symbol)을 읽다 예상 못 한 오류가 나면
     * 줄 글자·상자만 담아요(그 줄은 합치기에서 건드리지 않고, 결과는 예전과 같아요).
     */
    private fun koreanTextLines(text: Text): List<OcrTextLine> = try {
        toTextLines(text)
    } catch (e: Exception) {
        Log.w(TAG, "한국어 글자 위치 읽기 실패, 줄 단위로만 써요", e)
        text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            val value = line.text.trim()
            if (value.isEmpty()) null else OcrTextLine(value, boxOf(line.boundingBox, line.cornerPoints), emptyList())
        }
    }

    /** 합치기 규칙에서 예상 못 한 오류가 나도 한국어 결과로 계속해요. */
    private fun mergeSafely(koreanLines: List<OcrTextLine>, chinese: Text): HanjaMerge.Result = try {
        HanjaMerge.merge(koreanLines, toTextLines(chinese))
    } catch (e: Throwable) {
        Log.w(TAG, "한자 합치기 실패, 한국어 결과만 써요", e)
        HanjaMerge.Result(koreanLines.map { MergedLine(it.text, it.box) }, HanjaMerge.Stats())
    }

    private class ChinesePass(val text: Text?, val elapsedMs: Long, val note: String)

    private fun toOcrResult(
        lines: List<MergedLine>,
        bitmapWidth: Int,
        bitmapHeight: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): OcrResult {
        val scaleX = if (bitmapWidth > 0) imageWidth.toFloat() / bitmapWidth else 1f
        val scaleY = if (bitmapHeight > 0) imageHeight.toFloat() / bitmapHeight else 1f
        val ocrLines = lines.mapNotNull { line ->
            val value = line.text.trim()
            if (value.isEmpty()) return@mapNotNull null
            val box = line.box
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
        val ordered = ScanRules.sortReadingOrder(ocrLines)
        return OcrResult(
            text = ordered.joinToString("\n") { it.text },
            lines = ordered,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
        )
    }

    private fun scaled(value: Int, scale: Float, limit: Int): Int =
        (value * scale).roundToInt().coerceIn(0, limit.coerceAtLeast(0))

    private companion object {
        const val TAG = "BizCardScan"

        /** ML Kit Text → 순수 모델. 글자가 빈 줄은 빼요(예전과 같아요). */
        fun toTextLines(text: Text): List<OcrTextLine> = text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            val value = line.text.trim()
            if (value.isEmpty()) return@mapNotNull null
            OcrLineBuilder.build(
                lineText = value,
                lineBox = boxOf(line.boundingBox, line.cornerPoints),
                lineConfidence = confidenceOf(line.confidence),
                elements = line.elements.map { element ->
                    val symbols = element.symbols.map { symbol ->
                        val box = boxOf(symbol.boundingBox, symbol.cornerPoints)
                        box?.let { OcrGlyph(symbol.text, it, confidenceOf(symbol.confidence)) }
                    }
                    OcrLineBuilder.RawElement(
                        text = element.text,
                        box = boxOf(element.boundingBox, element.cornerPoints),
                        confidence = confidenceOf(element.confidence),
                        // 상자가 없는 글자가 하나라도 있으면 글자 상자를 쓰지 않고 낱말 상자를 나눠요.
                        symbols = if (symbols.any { it == null }) emptyList() else symbols.filterNotNull(),
                    )
                },
            )
        }

        fun boxOf(rect: Rect?, points: Array<Point>?): OcrBox? {
            if (rect != null) return OcrBox(rect.left, rect.top, rect.right, rect.bottom)
            if (points.isNullOrEmpty()) return null
            return OcrBox(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
        }

        /** ML Kit 신뢰도(0..1). 값이 없거나(0, NaN) 범위를 벗어나면 null/잘라내기 */
        fun confidenceOf(value: Float): Float? = if (value.isNaN() || value <= 0f) null else value.coerceAtMost(1f)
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
