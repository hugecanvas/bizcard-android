package com.jplee.bizcard.scan

import kotlin.math.max
import kotlin.math.min

/*
 * 인식기 결과를 Android 클래스 없이 다루기 위한 모델이에요(한국어·중국어 결과 합치기용, JVM 단위 테스트 대상).
 * 좌표는 OCR에 넘긴 비트맵의 픽셀 기준이에요. 원본 이미지 좌표로 바꾸는 일은 [MlKitOcrEngine]이 해요.
 */

/** 축에 맞춘 상자 (비트맵 픽셀) */
internal data class OcrBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Double get() = (left + right) / 2.0

    fun union(other: OcrBox) = OcrBox(
        left = min(left, other.left),
        top = min(top, other.top),
        right = max(right, other.right),
        bottom = max(bottom, other.bottom),
    )

    /** 가로로 겹치는 길이(px). 겹치지 않으면 0 */
    fun horizontalOverlap(other: OcrBox): Int = (min(right, other.right) - max(left, other.left)).coerceAtLeast(0)

    /** 가로로 떨어진 거리(px). 겹치면 0 */
    fun horizontalGap(other: OcrBox): Int = max(other.left - right, left - other.right).coerceAtLeast(0)

    /** 세로로 겹치는 길이가 두 상자 중 낮은 쪽 높이의 [ratio] 이상이면 같은 행으로 봐요. */
    fun isSameRow(other: OcrBox, ratio: Double): Boolean {
        val overlap = min(bottom, other.bottom) - max(top, other.top)
        if (overlap <= 0) return false
        val shorter = max(1, min(height, other.height))
        return overlap >= shorter * ratio
    }

    fun containsX(x: Double): Boolean = x >= left && x <= right

    companion object {
        fun unionOf(boxes: List<OcrBox>): OcrBox? = boxes.reduceOrNull { a, b -> a.union(b) }
    }
}

/**
 * 글자 하나(ML Kit Symbol).
 * @param confidence 0..1. 인식기가 값을 주지 않았으면 null이에요.
 */
internal data class OcrGlyph(val text: String, val box: OcrBox, val confidence: Float? = null)

/** 띄어쓰기로 나뉜 낱말 하나. 글자는 왼쪽부터예요. */
internal data class OcrWord(val glyphs: List<OcrGlyph>) {
    val text: String get() = glyphs.joinToString("") { it.text }
    val box: OcrBox? get() = OcrBox.unionOf(glyphs.map { it.box })
}

/**
 * 인식기 결과 한 줄.
 * @param text 인식기가 준 줄 글자(앞뒤 공백 제거). 합치기에서 바뀌지 않은 줄은 이 값이 그대로 나가요.
 * @param box 줄 상자. 인식기가 주지 않았으면 null
 * @param words 글자 위치까지 아는 낱말들. 위치를 모르는 글자가 있으면 비어 있어요(그 줄은 합치기에서 건드리지 않아요).
 */
internal data class OcrTextLine(val text: String, val box: OcrBox?, val words: List<OcrWord>) {
    /** 낱말을 한 칸 띄어 이었을 때 [text]와 같아서 글자 단위로 다시 만들어도 원문이 바뀌지 않는지 */
    val hasGlyphGeometry: Boolean
        get() = words.isNotEmpty() && words.all { it.glyphs.isNotEmpty() } &&
            words.joinToString(" ") { it.text } == collapseSpaces(text)

    /** 줄 상자, 없으면 글자 상자들을 합친 상자 */
    val extent: OcrBox? get() = box ?: OcrBox.unionOf(words.mapNotNull { it.box })

    companion object {
        fun collapseSpaces(value: String): String = value.trim().split(WHITESPACE).filter { it.isNotEmpty() }.joinToString(" ")

        private val WHITESPACE = Regex("\\s+")
    }
}

/** 합친 결과 한 줄 (비트맵 픽셀 좌표) */
internal data class MergedLine(val text: String, val box: OcrBox?)

/**
 * 인식기의 Line/Element/Symbol을 [OcrTextLine]으로 바꾸는 순수 규칙이에요(Android 쪽은 값만 꺼내 넘겨요).
 */
internal object OcrLineBuilder {

    /**
     * ML Kit Element 하나 (Android 클래스 없이 값만).
     * @param symbols 글자별 값. 상자가 없는 글자가 있으면 비워서 넘겨요.
     */
    data class RawElement(
        val text: String,
        val box: OcrBox?,
        val confidence: Float?,
        val symbols: List<OcrGlyph>,
    )

    /**
     * 줄 하나를 만들어요.
     * - 글자(Symbol) 글자를 이은 값이 Element 글자와 같으면 Symbol 상자를 써요. 아니면 Element 상자를 글자 수로 나눠요.
     * - Element 사이 띄어쓰기는 줄 글자([lineText])에서 찾아요. 줄 글자와 맞춰지지 않으면 Element마다 낱말로 봐요.
     * - 위치를 모르는 Element(상자 없음, 글자 안 공백)가 있으면 낱말을 비워요(합치기에서 건드리지 않음).
     * - 글자 신뢰도가 없으면 Element → 줄 신뢰도를 써요.
     */
    fun build(
        lineText: String,
        lineBox: OcrBox?,
        lineConfidence: Float?,
        elements: List<RawElement>,
    ): OcrTextLine {
        val text = lineText.trim()
        val glyphLists = elements.map { element -> glyphsOf(element, lineConfidence) }
        if (elements.isEmpty() || glyphLists.any { it == null }) return OcrTextLine(text, lineBox, emptyList())

        val startsWord = wordStarts(text, elements.map { it.text })
        val words = mutableListOf<MutableList<OcrGlyph>>()
        glyphLists.forEachIndexed { index, glyphs ->
            if (index == 0 || startsWord[index] || words.isEmpty()) words += mutableListOf<OcrGlyph>()
            words.last() += glyphs!!
        }
        return OcrTextLine(text, lineBox, words.map { OcrWord(it) })
    }

    private fun glyphsOf(element: RawElement, lineConfidence: Float?): List<OcrGlyph>? {
        if (element.text.isEmpty() || element.text.any { it.isWhitespace() }) return null
        val fallback = element.confidence ?: lineConfidence
        val symbols = element.symbols
        if (symbols.isNotEmpty() && symbols.joinToString("") { it.text } == element.text) {
            return symbols.map { if (it.confidence == null) it.copy(confidence = fallback) else it }
        }
        val box = element.box ?: return null
        return evenSplit(element.text, box, fallback)
    }

    /** 글자 상자가 없을 때: 낱말 상자를 글자(코드 포인트) 수로 똑같이 나눠요. 한글·한자처럼 폭이 고른 글자에 맞아요. */
    fun evenSplit(text: String, box: OcrBox, confidence: Float?): List<OcrGlyph> {
        val chars = codePointStrings(text)
        if (chars.isEmpty()) return emptyList()
        val step = box.width.toDouble() / chars.size
        return chars.mapIndexed { index, char ->
            val left = box.left + (step * index).toInt()
            val right = if (index == chars.lastIndex) box.right else box.left + (step * (index + 1)).toInt()
            OcrGlyph(char, OcrBox(left, box.top, max(left, right), box.bottom), confidence)
        }
    }

    /** 각 Element가 새 낱말을 시작하는지(앞에 공백이 있는지). 줄 글자에서 차례로 찾지 못하면 모두 새 낱말로 봐요. */
    private fun wordStarts(lineText: String, elementTexts: List<String>): BooleanArray {
        val result = BooleanArray(elementTexts.size) { true }
        var cursor = 0
        for ((index, elementText) in elementTexts.withIndex()) {
            var position = cursor
            while (position < lineText.length && lineText[position].isWhitespace()) position++
            if (!lineText.startsWith(elementText, position)) return BooleanArray(elementTexts.size) { true }
            result[index] = index == 0 || position > cursor
            cursor = position + elementText.length
        }
        return result
    }

    fun codePointStrings(text: String): List<String> {
        val result = mutableListOf<String>()
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val count = Character.charCount(codePoint)
            result += text.substring(index, index + count)
            index += count
        }
        return result
    }
}
