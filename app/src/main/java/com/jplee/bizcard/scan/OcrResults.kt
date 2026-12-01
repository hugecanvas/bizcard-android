package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrRect
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.OcrToken
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * OCR에 넘긴 비트맵과 원본 이미지의 크기. 인식기 좌표(비트맵 픽셀)를 원본 이미지 픽셀로 되돌릴 때 써요.
 * @param imageWidth 회전 보정 후 원본 이미지 너비(OcrResult.imageWidth와 같아요)
 */
internal data class OcrFrame(
    val bitmapWidth: Int,
    val bitmapHeight: Int,
    val imageWidth: Int,
    val imageHeight: Int,
)

/**
 * 인식기 줄([OcrTextLine], 비트맵 좌표) → [OcrResult](원본 이미지 좌표, 읽는 순서). 순수 함수라 JVM 단위 테스트 대상이에요.
 */
internal object OcrResults {

    /**
     * 1단계(한국어) 결과를 만들어요. 1.0.0과 같은 규칙이에요: 글자가 빈 줄은 빼고, 좌표를 원본 이미지로 되돌리고,
     * [ScanRules.sortReadingOrder]로 정렬하고, text는 줄 글자를 줄바꿈으로 이은 값이에요.
     */
    fun build(korean: List<OcrTextLine>, frame: OcrFrame): OcrResult = build(korean, frame, attachment = null)

    /**
     * 2단계 결과를 만들어요. 한국어 줄의 글자·좌표·순서는 [build]와 똑같고, 줄마다 [attachment]의 후보가 붙어요.
     * 한국어가 빠뜨린 자리의 새 줄(글자 "", 후보만)은 한국어 줄 순서를 바꾸지 않고 읽는 순서 자리에 끼워요.
     * text는 한국어 줄만 이어요(새 줄과 후보는 들어가지 않아요 → rawText는 1단계와 같아요).
     */
    fun build(korean: List<OcrTextLine>, frame: OcrFrame, attachment: AlternativeReadings.Attachment?): OcrResult {
        val scale = Scale(frame)
        val koreanLines = korean.mapIndexedNotNull { index, line ->
            val value = line.text.trim()
            if (value.isEmpty()) return@mapIndexedNotNull null
            val alternatives = attachment?.alternatives?.getOrNull(index).orEmpty()
            scale.line(value, line.box, alternatives)
                .copy(tokens = scale.tokens(line), angle = line.angle, confidence = line.confidence)
        }
        val ordered = ScanRules.sortReadingOrder(koreanLines)
        val text = ordered.joinToString("\n") { it.text }
        val added = attachment?.added.orEmpty()
            .map { scale.line(text = "", box = it.box, alternatives = listOf(it.reading)) }
        val lines = if (added.isEmpty()) ordered else insertInReadingOrder(ordered, ScanRules.sortReadingOrder(added))
        return OcrResult(text = text, lines = lines, imageWidth = frame.imageWidth, imageHeight = frame.imageHeight)
    }

    /**
     * [base]의 순서를 그대로 두고 [extra]를 하나씩 읽는 순서 자리에 끼워요:
     * 처음으로 "끼울 줄보다 뒤에 읽는" 줄 바로 앞, 그런 줄이 없으면 맨 끝이에요.
     */
    internal fun insertInReadingOrder(base: List<OcrLine>, extra: List<OcrLine>): List<OcrLine> {
        val result = base.toMutableList()
        for (line in extra) {
            val index = result.indexOfFirst { readsBefore(line, it) }
            if (index < 0) result += line else result.add(index, line)
        }
        return result
    }

    /** [a]를 [b]보다 먼저 읽는지: 같은 행(세로 중심 차이가 낮은 쪽 높이의 절반 이하)이면 왼쪽이 먼저, 아니면 위가 먼저 */
    private fun readsBefore(a: OcrLine, b: OcrLine): Boolean {
        val tolerance = max(1, min(a.height, b.height)) / 2.0
        val delta = centerY(a) - centerY(b)
        return if (abs(delta) <= tolerance) a.left < b.left else delta < 0
    }

    private fun centerY(line: OcrLine): Double = (line.top + line.bottom) / 2.0

    private class Scale(private val frame: OcrFrame) {
        private val scaleX = if (frame.bitmapWidth > 0) frame.imageWidth.toFloat() / frame.bitmapWidth else 1f
        private val scaleY = if (frame.bitmapHeight > 0) frame.imageHeight.toFloat() / frame.bitmapHeight else 1f

        fun line(text: String, box: OcrBox?, alternatives: List<OcrReading>): OcrLine {
            val confidences = if (alternatives.all { it.confidences.isEmpty() }) emptyList() else alternatives.map { it.confidences }
            val line = OcrLine(text = text, alternatives = alternatives.map { it.text }, alternativeConfidences = confidences)
            if (box == null) return line
            return line.copy(
                left = scaled(box.left, scaleX, frame.imageWidth),
                top = scaled(box.top, scaleY, frame.imageHeight),
                right = scaled(box.right, scaleX, frame.imageWidth),
                bottom = scaled(box.bottom, scaleY, frame.imageHeight),
            )
        }

        /** 낱말과 글자 자리(파서가 자간이 넓은 이름을 다시 이을 때 써요). 글자 위치를 모르는 줄은 비어 있어요. */
        fun tokens(line: OcrTextLine): List<OcrToken> {
            if (!line.hasGlyphGeometry) return emptyList()
            return line.words.map { word ->
                OcrToken(
                    text = word.text,
                    box = rect(checkNotNull(word.box)),
                    glyphs = word.glyphs.flatMap { glyph -> List(glyph.text.length) { rect(glyph.box) } },
                )
            }
        }

        private fun rect(box: OcrBox) = OcrRect(
            left = scaled(box.left, scaleX, frame.imageWidth),
            top = scaled(box.top, scaleY, frame.imageHeight),
            right = scaled(box.right, scaleX, frame.imageWidth),
            bottom = scaled(box.bottom, scaleY, frame.imageHeight),
        )

        private fun scaled(value: Int, scale: Float, limit: Int): Int =
            (value * scale).roundToInt().coerceIn(0, limit.coerceAtLeast(0))
    }
}
