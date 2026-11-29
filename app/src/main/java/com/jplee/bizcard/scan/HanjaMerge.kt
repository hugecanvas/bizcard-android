package com.jplee.bizcard.scan

/**
 * 한국어 줄에 중국어 인식기가 읽은 한자 묶음만 끼워 넣은 "섞은 읽기"를 만들어요(v1.1, 순수 함수 → JVM 단위 테스트 대상).
 *
 * 이 읽기는 줄의 후보([AlternativeReadings])일 뿐이에요. 한국어 줄 글자([OcrTextLine.text])는 절대 바꾸지 않아요.
 * 파서가 주소 줄에서만 시도·시군구 사전으로 검증해 골라 써요. 그래서 기준은 글자를 직접 바꾸던 때(Checker#4)보다 느슨해요:
 * 진짜 한자가 신뢰도로 버려지는 것(D2)보다, 틀린 후보가 하나 더 생기는 편이 나아요(파서가 걸러요).
 *
 * 배경: 앱의 한국어 모델(Kore_ctc·Latn_ctc)은 한자를 한 글자도 내놓지 않고 비슷한 한글·영문으로 바꾸거나 줄을 빠뜨려요.
 * 중국어 모델은 한자를 읽지만 한글을 비슷한 한자로 읽어요(울→量, 서울→对鲁). 섞은 읽기는 한국어가 잘 읽은 한글과
 * 중국어가 읽은 한자를 함께 담으려는 거예요. 예: 한국어 "서울케과 江南區"(쓰레기) + 중국어 "量特別市" → "서울特別市 …"
 *
 * 한자 묶음([Run])은 중국어 결과의 한 낱말 안에서 이어진 한자(CJK 통합 한자·확장·호환 한자)예요. 받아들이는 조건:
 * 1. 두 글자([MIN_RUN_LENGTH]) 이상이고, 획이 단순한 한자([STROKE_LIKE_HANJA]: 一, 二, 口 등)로만 되지 않아야 해요.
 *    한 글자 고립 한자, 줄표·장식 선을 읽은 `一一` 같은 것은 버려요.
 * 2. 같은 행(세로 겹침 [SAME_ROW_RATIO] 이상)에서 가로로 겹치는 한국어 줄이 있어야 하고, 그 줄의 글자 위치를 알아야 해요.
 * 3. 묶음 양 끝의 한자 중, 그 아래 한국어 글자가 모두 신뢰도 [TRUSTED_KOREAN_GLYPH_CONFIDENCE] 이상인 한자는 빼요.
 *    한국어가 자신 있게 읽은 글자(서울의 `울`)를 중국어 오인식(`量`)으로 바꾸지 않으려는 거예요(D1). 빼고 남은 묶음도
 *    1번 조건을 만족해야 해요.
 * 4. 중국어 평균 신뢰도가 [MIN_CHINESE_CONFIDENCE] 이상이어야 해요. 덮을 한국어 글자가 없는 자리(한국어가 빠뜨림)에
 *    끼울 때는 [MIN_INSERT_CONFIDENCE] 이상이어야 해요. 신뢰도를 주지 않았으면 받아들여요(후보라서 파서가 걸러요).
 *
 * 띄어쓰기: 한국어 낱말 경계를 따르고, 끼운 묶음은 중국어 결과에서 같은 낱말에 붙어 있던 쪽 한국어 글자에 붙여요.
 * 예: 한국어 "서울쓰뭐뭐 짜과" + 중국어 "??特別市 江南區" → "서울特別市 江南區"
 */
internal object HanjaMerge {

    /** 한자 묶음의 최소 글자 수. 한 글자짜리 고립 한자는 버려요. */
    const val MIN_RUN_LENGTH = 2

    /** 한국어 글자를 덮을 때 중국어 묶음 평균 신뢰도의 최소값(Checker#4 때 0.6 → 후보라서 낮춤) */
    const val MIN_CHINESE_CONFIDENCE = 0.3f

    /** 한국어 글자가 없는 자리에 끼울 때의 최소값(한국어 쪽 증거가 없어서 조금 더 높게, Checker#4 때 0.7) */
    const val MIN_INSERT_CONFIDENCE = 0.5f

    /** 묶음 끝 한자 아래 한국어 글자가 모두 이 신뢰도 이상이면 그 한자는 빼고 한국어 글자를 남겨요. */
    const val TRUSTED_KOREAN_GLYPH_CONFIDENCE = 0.8f

    /** 두 상자가 같은 행인지: 세로 겹침 / 낮은 쪽 높이 */
    const val SAME_ROW_RATIO = 0.5

    /** 한국어 줄과 가로로 겹치지 않는 묶음을 그 줄 끝에 붙일 수 있는 최대 거리(묶음 높이의 배수) */
    const val MAX_ATTACH_GAP_RATIO = 2.0

    /** 줄표·괄호·네모·장식 선을 잘못 읽었을 수 있는, 획이 단순한 한자. 이것만으로 된 묶음은 버려요. */
    const val STROKE_LIKE_HANJA = "一丨丶丿乀乁乙乚亅二三十口囗冂凵匚厂卜工人入八丁七亠冖"

    /** 묶음 신뢰도 분포 구간 경계(로그용): 없음, <0.3, <0.6, <0.8, ≥0.8 */
    private val CONFIDENCE_BOUNDS = floatArrayOf(0.3f, 0.6f, 0.8f)

    /** 합치기 집계(로그용, 글자 내용은 담지 않아요). */
    data class Stats(
        /** 중국어 결과에서 찾은 한자 묶음 수(한 글자 포함) */
        val runs: Int = 0,
        /** 받아들인 묶음 수(덮어쓰기 + 끼워 넣기) */
        val merged: Int = 0,
        /** 받아들인 묶음 중 한국어 글자가 없는 자리에 끼운 수 */
        val inserted: Int = 0,
        /** 섞은 읽기가 생긴 한국어 줄 수 */
        val changedLines: Int = 0,
        /** 묶음 끝에서 뺀 한자 수(한국어가 자신 있게 읽은 자리) */
        val trimmedGlyphs: Int = 0,
        val skippedSingle: Int = 0,
        val skippedStrokeLike: Int = 0,
        val skippedLowConfidence: Int = 0,
        /** 끝 한자를 빼고 나니 두 글자가 안 남은 묶음(한국어가 자신 있게 읽은 자리) */
        val skippedKoreanTrusted: Int = 0,
        /** 붙일 한국어 줄이 없거나, 그 줄의 글자 위치를 모르거나, 다른 묶음과 겹쳐서 버린 수 */
        val skippedNoPlace: Int = 0,
        /** 두 글자 이상 묶음의 중국어 평균 신뢰도 분포: [없음, <0.3, <0.6, <0.8, ≥0.8] */
        val confidenceBuckets: List<Int> = listOf(0, 0, 0, 0, 0),
    ) {
        fun summary(): String =
            "한자 묶음 ${runs}개 중 ${merged}개 합침(끼움 $inserted, 끝 한자 뺌 $trimmedGlyphs), 섞은 줄 $changedLines, " +
                "제외: 한 글자 $skippedSingle, 단순 획 $skippedStrokeLike, 신뢰도 낮음 $skippedLowConfidence, " +
                "한국어 신뢰 $skippedKoreanTrusted, 자리 없음 $skippedNoPlace, " +
                "신뢰도 분포(없음/<.3/<.6/<.8/≥.8) ${confidenceBuckets.joinToString("/")}"
    }

    /**
     * @param readings 한국어 줄마다 섞은 읽기. 받아들인 묶음이 없는 줄은 null이에요.
     */
    data class Result(val readings: List<String?>, val stats: Stats)

    /** 중국어 결과의 한 낱말 안에서 이어진 한자 */
    private class Run(
        val chineseLine: Int,
        val wordIndex: Int,
        /** 이 묶음이 든 중국어 낱말 상자 */
        val wordBox: OcrBox,
        val glyphs: List<OcrGlyph>,
        /** 같은 낱말 안에서 묶음 앞·뒤에 다른 글자가 있는지(띄어쓰기 판단용) */
        val hasPrefix: Boolean,
        val hasSuffix: Boolean,
    ) {
        val text: String = glyphs.joinToString("") { it.text }
        val box: OcrBox = OcrBox.unionOf(glyphs.map { it.box })!!
        val length: Int get() = glyphs.size
        val confidence: Float? = HanjaMerge.meanConfidence(glyphs)

        /** 획이 단순한 한자로만 됐는지(줄표·장식 선을 읽었을 수 있음) */
        val strokeLikeOnly: Boolean = glyphs.all { it.text in STROKE_LIKE_HANJA }

        /** 받아들일 만한 꼴인지: 두 글자 이상이고, 단순한 획 한자만으로 되지 않았어요. */
        val meaningful: Boolean get() = length >= MIN_RUN_LENGTH && !strokeLikeOnly

        /** 앞에서 [start]개, 뒤에서 [end]개를 뺀 묶음. 뺀 자리에는 한국어 글자가 남으니 그쪽에 붙어 있다고 봐요. */
        fun trimmed(start: Int, end: Int): Run = Run(
            chineseLine = chineseLine,
            wordIndex = wordIndex,
            wordBox = wordBox,
            glyphs = glyphs.subList(start, glyphs.size - end),
            hasPrefix = hasPrefix || start > 0,
            hasSuffix = hasSuffix || end > 0,
        )
    }

    /** 받아들인 묶음과 그 묶음이 덮은 한국어 글자(줄 안 글자 순번) */
    private class Accepted(val run: Run, val covered: List<Int>)

    private class Counter {
        var runs = 0
        var merged = 0
        var inserted = 0
        var trimmedGlyphs = 0
        var skippedSingle = 0
        var skippedStrokeLike = 0
        var skippedLowConfidence = 0
        var skippedKoreanTrusted = 0
        var skippedNoPlace = 0
        val buckets = IntArray(CONFIDENCE_BOUNDS.size + 2)

        fun countConfidence(value: Float?) {
            val bucket = if (value == null) 0 else 1 + CONFIDENCE_BOUNDS.count { value >= it }
            buckets[bucket]++
        }
    }

    /**
     * @param korean 한국어 인식기 줄(기준)
     * @param chinese 중국어 인식기 줄. 비어 있으면 섞은 읽기가 없어요.
     * @return 한국어 줄 순서 그대로, 줄마다 섞은 읽기(없으면 null)
     */
    fun merge(korean: List<OcrTextLine>, chinese: List<OcrTextLine>): Result {
        val counter = Counter()
        val koreanExtents = korean.map { it.extent }
        val acceptedByLine = List(korean.size) { mutableListOf<Accepted>() }

        chinese.forEachIndexed { chineseIndex, chineseLine ->
            val chineseBox = chineseLine.extent ?: return@forEachIndexed
            val runs = findRuns(chineseLine, chineseIndex)
            if (runs.isEmpty()) return@forEachIndexed
            counter.runs += runs.size

            val partners = korean.indices.filter { index ->
                val box = koreanExtents[index]
                box != null && box.isSameRow(chineseBox, SAME_ROW_RATIO) && box.horizontalOverlap(chineseBox) > 0
            }

            for (original in runs) {
                if (original.length < MIN_RUN_LENGTH) {
                    counter.skippedSingle++
                    continue
                }
                if (original.strokeLikeOnly) {
                    counter.skippedStrokeLike++
                    continue
                }
                counter.countConfidence(original.confidence)
                val target = pickTarget(original, partners, koreanExtents)
                if (target == null || !korean[target].hasGlyphGeometry) {
                    counter.skippedNoPlace++
                    continue
                }
                val line = korean[target]
                val run = trimTrustedEdges(original, line)
                if (run == null || !run.meaningful) {
                    counter.skippedKoreanTrusted++
                    continue
                }
                val covered = coveredGlyphs(line, run)
                val minimum = if (covered.isEmpty()) MIN_INSERT_CONFIDENCE else MIN_CHINESE_CONFIDENCE
                val confidence = run.confidence
                if (confidence != null && confidence < minimum) {
                    counter.skippedLowConfidence++
                    continue
                }
                val accepted = acceptedByLine[target]
                // 다른 중국어 줄의 묶음과 같은 자리면 먼저 받은 것을 둬요.
                if (accepted.any { it.run.box.horizontalOverlap(run.box) > 0 || it.covered.any(covered::contains) }) {
                    counter.skippedNoPlace++
                    continue
                }
                accepted += Accepted(run, covered)
                counter.merged++
                counter.trimmedGlyphs += original.length - run.length
                if (covered.isEmpty()) counter.inserted++
            }
        }

        var changedLines = 0
        val readings = korean.mapIndexed { index, line ->
            val accepted = acceptedByLine[index]
            if (accepted.isEmpty()) {
                null
            } else {
                changedLines++
                rebuild(line, accepted)
            }
        }

        val stats = Stats(
            runs = counter.runs,
            merged = counter.merged,
            inserted = counter.inserted,
            changedLines = changedLines,
            trimmedGlyphs = counter.trimmedGlyphs,
            skippedSingle = counter.skippedSingle,
            skippedStrokeLike = counter.skippedStrokeLike,
            skippedLowConfidence = counter.skippedLowConfidence,
            skippedKoreanTrusted = counter.skippedKoreanTrusted,
            skippedNoPlace = counter.skippedNoPlace,
            confidenceBuckets = counter.buckets.toList(),
        )
        return Result(readings, stats)
    }

    /**
     * 묶음 양 끝에서, 아래 한국어 글자가 모두 자신 있게 읽힌 한자를 빼요(가운데는 건드리지 않아요).
     * 아래 한국어 글자 = 한자 상자 안에 가로 중심이 들어오는 한국어 글자. 신뢰도를 모르는 한국어 글자는 믿지 않아요.
     * @return 뺀 묶음. 모두 빠지면 null
     */
    private fun trimTrustedEdges(run: Run, line: OcrTextLine): Run? {
        val koreanGlyphs = line.words.flatMap { it.glyphs }
        fun sitsOnTrusted(glyph: OcrGlyph): Boolean {
            val under = koreanGlyphs.filter { glyph.box.containsX(it.box.centerX) }
            return under.isNotEmpty() && under.all { (it.confidence ?: 0f) >= TRUSTED_KOREAN_GLYPH_CONFIDENCE }
        }
        var start = 0
        while (start < run.length && sitsOnTrusted(run.glyphs[start])) start++
        if (start == run.length) return null
        var end = 0
        while (end < run.length - start && sitsOnTrusted(run.glyphs[run.length - 1 - end])) end++
        return if (start == 0 && end == 0) run else run.trimmed(start, end)
    }

    /** 묶음 상자 안에 가로 중심이 들어오는 한국어 글자들의 줄 안 순번 */
    private fun coveredGlyphs(line: OcrTextLine, run: Run): List<Int> {
        val result = mutableListOf<Int>()
        var index = 0
        for (word in line.words) {
            for (glyph in word.glyphs) {
                if (run.box.containsX(glyph.box.centerX)) result += index
                index++
            }
        }
        return result
    }

    /** 같은 행 한국어 줄 중 가로로 가장 많이 겹치는 줄, 없으면 가장 가까운 줄(너무 멀면 null) */
    private fun pickTarget(run: Run, partners: List<Int>, extents: List<OcrBox?>): Int? {
        val sameRow = partners.filter { extents[it]!!.isSameRow(run.box, SAME_ROW_RATIO) }
        if (sameRow.isEmpty()) return null
        val best = sameRow.maxByOrNull { extents[it]!!.horizontalOverlap(run.box) }!!
        if (extents[best]!!.horizontalOverlap(run.box) > 0) return best
        val nearest = sameRow.minByOrNull { extents[it]!!.horizontalGap(run.box) }!!
        val gap = extents[nearest]!!.horizontalGap(run.box)
        return if (gap <= run.box.height * MAX_ATTACH_GAP_RATIO) nearest else null
    }

    private fun findRuns(line: OcrTextLine, chineseLine: Int): List<Run> {
        val runs = mutableListOf<Run>()
        line.words.forEachIndexed { wordIndex, word ->
            val wordBox = word.box ?: return@forEachIndexed
            var start = -1
            for (index in 0..word.glyphs.size) {
                val hanja = index < word.glyphs.size && isHanja(word.glyphs[index].text)
                if (hanja && start < 0) start = index
                if (!hanja && start >= 0) {
                    runs += Run(
                        chineseLine = chineseLine,
                        wordIndex = wordIndex,
                        wordBox = wordBox,
                        glyphs = word.glyphs.subList(start, index),
                        hasPrefix = start > 0,
                        hasSuffix = index < word.glyphs.size,
                    )
                    start = -1
                }
            }
        }
        return runs
    }

    /**
     * 섞은 읽기를 글자 단위로 만들어요. 덮인 한국어 글자를 빼고 그 자리에 묶음을 넣어요.
     * 띄어쓰기: 묶음이 한국어 낱말의 일부를 덮었으면 그 낱말에 남은 앞·뒤 글자에 붙여요(한국어 낱말 경계 우선).
     * 아니면 중국어 결과에서 같은 낱말에 붙어 있던 쪽 한국어 글자에 붙이고, 그것도 아니면 띄어 써요.
     */
    private fun rebuild(line: OcrTextLine, accepted: List<Accepted>): String {
        class Piece(val text: String, val box: OcrBox, val item: Accepted?, val wordIndex: Int, var key: String)

        val slots = line.words.flatMapIndexed { wordIndex, word -> word.glyphs.map { wordIndex to it } }
        val covered = accepted.flatMapTo(HashSet()) { it.covered }
        val anchored = accepted.groupBy { item ->
            item.covered.minOrNull()
                ?: slots.indexOfFirst { it.second.box.centerX > item.run.box.centerX }.let { if (it < 0) slots.size else it }
        }

        val pieces = mutableListOf<Piece>()
        for (index in 0..slots.size) {
            anchored[index]?.sortedBy { it.run.box.left }?.forEach { item ->
                pieces += Piece(item.run.text, item.run.box, item, wordIndex = -1, key = "")
            }
            if (index < slots.size && index !in covered) {
                val (wordIndex, glyph) = slots[index]
                pieces += Piece(glyph.text, glyph.box, item = null, wordIndex = wordIndex, key = "k$wordIndex")
            }
        }
        pieces.forEachIndexed { index, piece ->
            val item = piece.item ?: return@forEachIndexed
            val run = item.run
            val coveredWords = item.covered.mapTo(HashSet()) { slots[it].first }
            val previous = pieces.getOrNull(index - 1)?.takeIf { it.item == null }
            val next = pieces.getOrNull(index + 1)?.takeIf { it.item == null }
            piece.key = when {
                previous != null && previous.wordIndex in coveredWords -> previous.key
                next != null && next.wordIndex in coveredWords -> next.key
                run.hasPrefix && previous != null && run.wordBox.containsX(previous.box.centerX) -> previous.key
                run.hasSuffix && next != null && run.wordBox.containsX(next.box.centerX) -> next.key
                else -> "z${run.chineseLine}:${run.wordIndex}"
            }
        }

        return buildString {
            pieces.forEachIndexed { index, piece ->
                if (index > 0 && pieces[index - 1].key != piece.key) append(' ')
                append(piece.text)
            }
        }
    }

    /** 글자가 모두 한자(CJK 통합 한자·확장 A~·호환 한자)인지 */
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

    /** 획이 단순한 한자([STROKE_LIKE_HANJA])를 뺀 한자 글자 수 */
    fun meaningfulHanjaCount(text: String): Int {
        var count = 0
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val char = String(Character.toChars(codePoint))
            if (isHanjaCodePoint(codePoint) && char !in STROKE_LIKE_HANJA) count++
            index += Character.charCount(codePoint)
        }
        return count
    }

    /** 신뢰도를 준 글자들의 평균. 하나도 없으면 null */
    internal fun meanConfidence(glyphs: List<OcrGlyph>): Float? {
        val values = glyphs.mapNotNull { it.confidence }
        if (values.isEmpty()) return null
        return values.sum() / values.size
    }
}
