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
import com.jplee.bizcard.domain.model.OcrResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.Executor
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * ML Kit 온디바이스 인식(번들 모델)으로 이미지를 읽어요.
 * - 이미지는 직접 디코드해요: 긴 변 최대 2048px로 축소, EXIF 회전 보정 → InputImage.fromBitmap(bitmap, 0)
 * - [recognize](OcrEngine 계약)는 한국어 인식기로 한 번만 읽어요(1.0.0과 같아요).
 * - 스캔은 [staged]로 두 단계로 읽어요(v1.1): 한국어로 읽은 비트맵을 들고 있다가, 파서가 원하면 같은 비트맵을
 *   중국어 인식기로 읽어 줄마다 후보를 붙여요([AlternativeReadings]). 한국어 줄 글자는 바꾸지 않아요. 흐름은 [TwoStageReader].
 * - 이름이나 회사가 확실하지 않으면 같은 비트맵의 크기를 바꿔 한국어로 더 읽어요(v1.2, [RereadVariant]).
 * - 중국어 인식기는 처음 필요할 때 만들고 재사용해요. 만들지 못하면 이번 실행에서는 다시 시도하지 않아요.
 * - 줄 좌표는 회전 보정된 원본 이미지 픽셀 기준으로 되돌려 담아요 (OcrResult.imageWidth/Height와 같은 좌표계).
 * - content:// 와 file:// URI 모두 지원해요.
 */
class MlKitOcrEngine(context: Context) : OcrEngine {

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

    /** 두 단계 읽기(scan 내부용) */
    internal val staged: StagedOcr = object : StagedOcr {
        override suspend fun readKorean(imageUri: String): KoreanPass = readKoreanPass(Uri.parse(imageUri))
    }

    override suspend fun recognize(imageUri: Uri): OcrResult {
        val pass = readKoreanPass(imageUri)
        try {
            return pass.result
        } finally {
            pass.close()
        }
    }

    private suspend fun readKoreanPass(imageUri: Uri): KoreanPass = withContext(Dispatchers.IO) {
        val decoded = BitmapLoader.decode(appContext, imageUri, ScanRules.OCR_MAX_LONG_SIDE)
        val bitmap = decoded.bitmap
        val started = SystemClock.elapsedRealtime()
        val korean = try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
        } catch (e: CancellationException) {
            // ML Kit이 아직 비트맵을 읽고 있을 수 있어 recycle 하지 않고 GC에 맡겨요.
            throw e
        } catch (e: Exception) {
            bitmap.recycle()
            throw e
        }
        val elapsedMs = SystemClock.elapsedRealtime() - started
        try {
            val frame = OcrFrame(bitmap.width, bitmap.height, decoded.orientedWidth, decoded.orientedHeight)
            val lines = koreanTextLines(korean)
            MlKitKoreanPass(bitmap, frame, lines, OcrResults.build(lines, frame), elapsedMs)
        } catch (e: Throwable) {
            bitmap.recycle()
            throw e
        }
    }

    /** 한국어로 읽은 비트맵. 2단계(중국어)를 위해 [close]까지 들고 있어요. */
    private inner class MlKitKoreanPass(
        private val bitmap: Bitmap,
        private val frame: OcrFrame,
        private val lines: List<OcrTextLine>,
        override val result: OcrResult,
        override val elapsedMs: Long,
    ) : KoreanPass {

        private val lock = Any()
        private var closed = false

        /** 취소돼 ML Kit이 아직 비트맵을 읽고 있을 수 있어요(그때는 recycle 하지 않고 GC에 맡겨요). */
        private var abandoned = false

        override suspend fun readAlternatives(): AlternativePass = withContext(Dispatchers.IO) {
            val client = chineseClient() ?: throw IllegalStateException("중국어 인식기를 쓸 수 없어요")
            synchronized(lock) { check(!closed) { "이미 닫은 이미지예요" } }
            val started = SystemClock.elapsedRealtime()
            val chinese = try {
                client.process(InputImage.fromBitmap(bitmap, 0)).await()
            } catch (e: CancellationException) {
                synchronized(lock) { abandoned = true }
                throw e
            }
            val chineseMs = SystemClock.elapsedRealtime() - started
            val attachment = AlternativeReadings.attach(lines, toTextLines(chinese))
            AlternativePass(OcrResults.build(lines, frame, attachment), chineseMs, attachment.stats)
        }

        override suspend fun reread(variant: RereadVariant): OcrResult = withContext(Dispatchers.IO) {
            synchronized(lock) { check(!closed) { "이미 닫은 이미지예요" } }
            val (width, height) = variant.size(bitmap.width, bitmap.height)
            val resized = Bitmap.createScaledBitmap(bitmap, width.coerceAtLeast(1), height.coerceAtLeast(1), true)
            val text = try {
                recognizer.process(InputImage.fromBitmap(resized, 0)).await()
            } catch (e: CancellationException) {
                // ML Kit이 아직 비트맵을 읽고 있을 수 있어 recycle 하지 않고 GC에 맡겨요(크기가 같으면 원래 비트맵이에요).
                synchronized(lock) { abandoned = true }
                throw e
            } catch (e: Throwable) {
                if (resized !== bitmap) resized.recycle()
                throw e
            }
            val resizedFrame = frame.copy(bitmapWidth = resized.width, bitmapHeight = resized.height)
            if (resized !== bitmap) resized.recycle()
            OcrResults.build(koreanTextLines(text), resizedFrame)
        }

        override fun close() {
            synchronized(lock) {
                if (closed) return
                closed = true
                if (!abandoned) bitmap.recycle()
            }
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
     * 줄 글자·상자만 담아요(그 줄에는 합친 읽기를 만들지 않고, 줄 글자는 예전과 같아요).
     */
    private fun koreanTextLines(text: Text): List<OcrTextLine> = try {
        toTextLines(text)
    } catch (e: Exception) {
        Log.w(TAG, "한국어 글자 위치 읽기 실패, 줄 단위로만 써요", e)
        text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            val value = line.text.trim()
            if (value.isEmpty()) return@mapNotNull null
            OcrTextLine(
                text = value,
                box = boxOf(line.boundingBox, line.cornerPoints),
                words = emptyList(),
                angle = angleOf(line.angle),
                confidence = confidenceOf(line.confidence),
            )
        }
    }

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
                angle = angleOf(line.angle),
            )
        }

        fun boxOf(rect: Rect?, points: Array<Point>?): OcrBox? {
            if (rect != null) return OcrBox(rect.left, rect.top, rect.right, rect.bottom)
            if (points.isNullOrEmpty()) return null
            return OcrBox(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
        }

        /** ML Kit 신뢰도(0..1). 값이 없거나(0, NaN) 범위를 벗어나면 null/잘라내기 */
        fun confidenceOf(value: Float): Float? = if (value.isNaN() || value <= 0f) null else value.coerceAtMost(1f)

        /** ML Kit 줄 기울기(도, 시계 방향). 값이 없으면 0 */
        fun angleOf(value: Float): Float = if (value.isNaN()) 0f else value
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
