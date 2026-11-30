package com.jplee.bizcard.scan

import kotlin.math.max
import kotlin.math.min

/**
 * 한국어 줄과 같은 자리를 읽은 중국어 글자를 한 줄로 합쳐요(v1.1, 순수 함수 → JVM 단위 테스트 대상).
 * 중국어 읽기를 뼈대로 두고, 한국어가 또렷하게 읽은 한글 자리만 그 한글로 바꿔요.
 * 예: 한국어 "서울금 H짧 테헤란 152" + 중국어 "对鲁特別市江南區印创赴路152" → "서울特別市江南區테헤란路152"
 *
 * 이 읽기는 줄의 후보([AlternativeReadings])일 뿐이에요. 한국어 줄 글자([OcrTextLine.text])는 절대 바꾸지 않아요.
 * 파서가 주소 줄에서만 공식 지명과 대조해 골라 써요.
 *
 * 왜 이렇게 하나요(2026-11-30 에뮬레이터 실측, 가상 명함 60장)
 * - 중국어 인식기는 줄 전체를 빠짐없이 글자로 나눠요. 한자는 잘 읽고(신뢰도 중앙 0.67), 한글은 비슷한 한자로 읽어요
 *   (서울 → 对鲁, 테헤란 → 印创赴, 중앙 0.15).
 * - 한국어 인식기는 한글은 또렷하게 읽지만(서 0.83·울 0.94) 한자는 엉뚱한 글자로 읽거나(금 0.16) 빠뜨려요. 빠뜨린 한자
 *   자리까지 앞 글자 상자가 늘어나서(울의 상자가 特別을 덮음) 상자 위치만으로 짝지으면 진짜 한자가 지워져요.
 * - 중국어가 한글을 잘못 읽은 글자의 6.6%는 신뢰도가 0.5 이상이에요(부 → 早 0.79). 그래서 신뢰도 기준 하나로 가르지 않고
 *   글자 수로 짝지어요: 한국어 한글 n글자 자리 근처에서, 이어진 중국어 n글자 가운데 신뢰도 합이 가장 낮은 곳을 바꿔요.
 */
internal object GlyphFusion {

    /** 이 신뢰도 이상인 한글로 이어진 묶음만 믿어요. */
    const val STRONG = 0.5f

    /** 한 글자뿐인 한글 묶음은 이 신뢰도 이상일 때만 믿어요(쓰레기 "과" 0.56은 빼고 3층의 층 0.79는 써요). */
    const val SINGLE = 0.7f

    /** 믿는 한글 사이에 낀 한글 한 글자는 이 신뢰도 이상이면 같은 묶음으로 봐요(테 0.75·헤 0.41·란 0.91). */
    const val INNER = 0.35f

    /** 한글 묶음 상자 안에 남은, 이 신뢰도 미만의 글자(숫자·기호 제외)는 한글을 나눠 읽은 조각으로 보고 빼요. */
    const val LEFTOVER = 0.3f

    /** 한글 묶음의 짝을 찾을 때, 글자 폭의 이만큼 바깥까지 봐요(두 인식기의 상자가 조금 어긋나요). */
    const val MARGIN_RATIO = 0.5

    /** 한 글자만 있어도 뜻이 있는 행정 단위 한자(한글 도로 이름 + 路 등) */
    private const val UNIT_HANJA = "道市郡區区邑面洞里路街"

    /** 한국어가 또렷하게 읽은, 한 낱말 안에서 이어진 한글 */
    private class Run(val glyphs: List<OcrGlyph>, val word: Int) {
        val box: OcrBox = OcrBox.unionOf(glyphs.map { it.box })!!
        val confidence: Float = glyphs.sumOf { (it.confidence ?: 0f).toDouble() }.toFloat() / glyphs.size
        val margin: Double = box.width * MARGIN_RATIO / glyphs.size
    }

    /** 중국어 뼈대의 한 글자 */
    private class Cell(val glyph: OcrGlyph, val word: Int) {
        val x: Double = glyph.box.centerX
        val confidence: Float = glyph.confidence ?: 0f
        val isSymbol: Boolean = glyph.text.all { !it.isLetter() }

        /** 이 글자를 대신하는 한글 묶음. 묶음의 첫 자리에서만 내보내요. */
        var run: Run? = null
        var dropped = false
    }

    /** 합친 줄의 한 조각. 낱말 번호는 띄어쓰기를 정할 때 써요(모르면 null). */
    private class Part(val glyphs: List<OcrGlyph>, val chineseWord: Int?, val koreanWord: Int?)

    /**
     * @param line 한국어 줄. 글자 위치를 모르면 합칠 수 없어요.
     * @param chinese 같은 자리를 읽은 중국어 낱말들(왼쪽부터)
     * @return 합친 읽기. 글자 위치를 모르거나, 바꿀 한글이 없거나, 남은 한자가 없으면 null이에요.
     */
    fun fuse(line: OcrTextLine, chinese: List<OcrWord>): OcrReading? {
        if (!line.hasGlyphGeometry) return null
        val cells = chinese.flatMapIndexed { word, w -> w.glyphs.map { Cell(it, word) } }
        val runs = hangulRuns(line)
        if (cells.isEmpty() || runs.isEmpty()) return null

        // 근처에 중국어 글자가 없는 묶음(중국어가 빠뜨린 한글)만 따로 끼워요. 중국어가 더 자신 있게 읽은 자리의 한글은 버려요.
        val alone = mutableListOf<Run>()
        for (run in runs) {
            val near = nearCells(run, cells)
            if (near.isEmpty()) alone += run else windowFor(run, near, cells).forEach { it.run = run }
        }
        for (cell in cells) {
            cell.dropped = cell.run == null && !cell.isSymbol && cell.confidence < LEFTOVER && runs.any { it.box.containsX(cell.x) }
        }
        if (!isWorthReading(cells.filter { it.run == null && !it.dropped }.map { it.glyph })) return null
        return join(parts(line, cells, alone))
    }

    /** 믿는 한글로 시작하고 끝나는 묶음. 사이에 낀 한글 한 글자는 [INNER] 이상이면 이어요. */
    private fun hangulRuns(line: OcrTextLine): List<Run> = line.words.flatMapIndexed { word, w ->
        val runs = mutableListOf<Run>()
        var from = -1
        var to = -1
        fun close() {
            if (from >= 0) runs += Run(w.glyphs.subList(from, to + 1), word)
            from = -1
        }
        for (i in w.glyphs.indices) {
            if (!isStrong(w.glyphs[i])) {
                val bridges = from >= 0 && to == i - 1 && isHangul(w.glyphs[i]) && (w.glyphs[i].confidence ?: 0f) >= INNER &&
                    w.glyphs.getOrNull(i + 1)?.let(::isStrong) == true
                if (!bridges) close()
                continue
            }
            if (from < 0) from = i
            to = i
        }
        close()
        runs.filter { it.glyphs.size >= 2 || it.confidence >= SINGLE }
    }

    private fun isStrong(glyph: OcrGlyph): Boolean = isHangul(glyph) && (glyph.confidence ?: 0f) >= STRONG

    private fun isHangul(glyph: OcrGlyph): Boolean = glyph.text.length == 1 && glyph.text[0] in '가'..'힣'

    /** [run] 근처의 글자 순번(다른 묶음이 차지한 글자와 숫자·기호는 빼요) */
    private fun nearCells(run: Run, cells: List<Cell>): List<Int> = cells.indices.filter { i ->
        val cell = cells[i]
        cell.run == null && !cell.isSymbol && cell.x >= run.box.left - run.margin && cell.x <= run.box.right + run.margin
    }

    /**
     * [run]을 대신할 자리: [near]의 이어진 글자 가운데 묶음 글자 수만큼의, 신뢰도 합이 가장 낮은 구간이에요.
     * 근처 글자가 모자라면 있는 만큼만 바꿔요. 묶음보다 자신 있게 읽은 구간은 바꾸지 않고(빈 목록), 묶음 상자 밖에 있으면서
     * [STRONG] 이상으로 읽은 글자는 구간에서 빼요.
     */
    private fun windowFor(run: Run, near: List<Int>, cells: List<Cell>): List<Cell> {
        // 이어진 자리끼리 나눠서 봐요.
        val stretches = mutableListOf(mutableListOf(near[0]))
        for (i in near.drop(1)) if (i == stretches.last().last() + 1) stretches.last() += i else stretches += mutableListOf(i)
        val windows = stretches.flatMap { stretch ->
            val size = min(run.glyphs.size, stretch.size)
            (0..stretch.size - size).map { from -> stretch.subList(from, from + size).map(cells::get) }
        }
        val longest = windows.maxOf { it.size }
        val best = windows.filter { it.size == longest }.minByOrNull { w -> w.sumOf { it.confidence.toDouble() } }!!
        fun isOutside(cell: Cell) = !run.box.containsX(cell.x) && cell.confidence >= STRONG
        val window = best.dropWhile(::isOutside).dropLastWhile(::isOutside)
        if (window.isEmpty() || window.sumOf { it.confidence.toDouble() } / window.size >= run.confidence) return emptyList()
        return window
    }

    /** 남은 한자가 두 글자(단순한 획 제외) 이상이거나, 자신 있게 읽은 행정 단위가 있어야 읽을 만해요. */
    private fun isWorthReading(glyphs: List<OcrGlyph>): Boolean {
        val hanja = glyphs.filter { HanjaText.isHanja(it.text) }
        return HanjaText.meaningfulCount(hanja.joinToString("") { it.text }) >= AlternativeReadings.MIN_HANJA ||
            hanja.any { it.text in UNIT_HANJA && (it.confidence ?: 0f) >= STRONG }
    }

    /** 뼈대 순서대로 조각을 모아요. 중국어가 놓친 자리의 한글 묶음([alone])은 왼쪽 끝 위치에 끼워요. */
    private fun parts(line: OcrTextLine, cells: List<Cell>, alone: List<Run>): List<Part> {
        val symbols = line.words.flatMapIndexed { word, w -> w.glyphs.filter { g -> g.text.all { !it.isLetter() } }.map { it to word } }
        val waiting = alone.sortedBy { it.box.left }.toMutableList()
        val parts = mutableListOf<Part>()
        val placed = HashSet<Run>()
        for (cell in cells) {
            while (waiting.isNotEmpty() && waiting[0].box.left < cell.glyph.box.left) parts += waiting.removeAt(0).let { Part(it.glyphs, null, it.word) }
            val run = cell.run
            when {
                run != null -> if (placed.add(run)) parts += Part(run.glyphs, cell.word, run.word)
                cell.dropped -> Unit
                else -> {
                    // 숫자는 같은 자리를 더 자신 있게 읽은 쪽을 써요. 같은 기호(쉼표 등)는 한국어 띄어쓰기를 따르려고 짝지어요.
                    val twin = symbols.firstOrNull { (k, _) ->
                        (k.text == cell.glyph.text || isDigit(k) && isDigit(cell.glyph)) && isSamePlace(k.box, cell.glyph.box)
                    }
                    val glyph = twin?.first?.takeIf { (it.confidence ?: 0f) > cell.confidence } ?: cell.glyph
                    parts += Part(listOf(glyph), cell.word, twin?.second)
                }
            }
        }
        waiting.forEach { parts += Part(it.glyphs, null, it.word) }
        return parts
    }

    private fun isDigit(glyph: OcrGlyph): Boolean = glyph.text.length == 1 && glyph.text[0] in '0'..'9'

    /** 두 글자가 좁은 쪽 폭의 절반 이상 겹치는지 */
    private fun isSamePlace(a: OcrBox, b: OcrBox): Boolean = a.horizontalOverlap(b) * 2 >= max(1, min(a.width, b.width))

    private fun join(parts: List<Part>): OcrReading {
        val text = StringBuilder()
        val confidences = mutableListOf<Float?>()
        parts.forEachIndexed { i, part ->
            if (i > 0 && isWordBreak(parts[i - 1], part)) {
                text.append(' ')
                confidences += null
            }
            for (glyph in part.glyphs) {
                text.append(glyph.text)
                repeat(glyph.text.length) { confidences += glyph.confidence }
            }
        }
        return OcrReading(text.toString(), confidences)
    }

    /** 둘 다 한국어 낱말을 알면 한국어 띄어쓰기를, 아니면 중국어 띄어쓰기를 따라요. 한쪽만 알면 띄어 쓰지 않아요. */
    private fun isWordBreak(a: Part, b: Part): Boolean = when {
        a.koreanWord != null && b.koreanWord != null -> a.koreanWord != b.koreanWord
        a.chineseWord != null && b.chineseWord != null -> a.chineseWord != b.chineseWord
        else -> false
    }
}

/** 한자 글자 판정(scan 공용) */
internal object HanjaText {

    /** 줄표·괄호·네모·장식 선을 잘못 읽었을 수 있는, 획이 단순한 한자 */
    const val STROKE_LIKE = "一丨丶丿乀乁乙乚亅二三十口囗冂凵匚厂卜工人入八丁七亠冖"

    /** 글자가 모두 한자(CJK 통합 한자·확장·호환 한자)인지 */
    fun isHanja(text: String): Boolean {
        if (text.isEmpty()) return false
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            if (!isHanjaCodePoint(codePoint)) return false
            index += Character.charCount(codePoint)
        }
        return true
    }

    fun isHanjaCodePoint(codePoint: Int): Boolean =
        codePoint in 0x4E00..0x9FFF || // CJK 통합 한자
            codePoint in 0x3400..0x4DBF || // 확장 A
            codePoint in 0xF900..0xFAFF || // 호환 한자
            codePoint in 0x20000..0x323AF || // 확장 B~H
            codePoint in 0x2F800..0x2FA1F // 호환 한자 보충

    /** 획이 단순한 한자([STROKE_LIKE])를 뺀 한자 글자 수 */
    fun meaningfulCount(text: String): Int {
        var count = 0
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val char = String(Character.toChars(codePoint))
            if (isHanjaCodePoint(codePoint) && char !in STROKE_LIKE) count++
            index += Character.charCount(codePoint)
        }
        return count
    }
}
