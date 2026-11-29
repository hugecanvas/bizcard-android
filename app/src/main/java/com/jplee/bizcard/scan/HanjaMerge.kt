package com.jplee.bizcard.scan

/**
 * 한국어 인식 결과에 중국어 인식기가 읽은 한자만 끼워 넣어요(v1.1, 순수 함수 → JVM 단위 테스트 대상).
 *
 * 배경: 앱의 한국어 모델(Kore_ctc·Latn_ctc)은 한자를 한 글자도 내놓지 않고 비슷한 한글·영문으로 바꾸거나
 * 줄을 빠뜨려요(에뮬레이터 OCR 탐사 3.1절: 한자 17줄 중 한자 0자). 그래서 같은 비트맵을 중국어 인식기로
 * 한 번 더 읽고, 위치가 겹치는 자리의 한자만 가져와요. 한자→한글 변환은 파서가 해요.
 *
 * 기준은 한국어 결과예요. 가장 중요한 약속은 "한자가 없는 정상 줄은 절대 바뀌지 않는다"예요.
 * - 받아들인 한자 묶음이 하나도 없는 한국어 줄은 인식기가 준 글자([OcrTextLine.text])와 상자를 그대로 내보내요.
 * - 한자 묶음([Run])은 중국어 결과의 한 낱말 안에서 이어진 한자(CJK 통합 한자·확장·호환 한자)예요.
 *
 * 한자 묶음을 받아들이는 조건(모두 만족해야 해요):
 * 1. 한자가 [MIN_RUN_LENGTH]자 이상 이어져야 해요. 한 글자짜리 고립 한자는 버려요.
 *    - 국내 주소의 한자는 행정구역·도로 이름이라 두 글자 이상(中洞, 江南區, 特別市)이에요.
 *    - 중국어 인식기가 한글 한 음절이나 기호(-→一, ㅁ→口)를 한자로 잘못 읽는 일은 대개 한 글자로 나와요.
 *    - 획이 단순한 한자([STROKE_LIKE_HANJA]: 一, 丨, 二, 口, 十 등)로만 된 묶음도 버려요. 줄표·괄호·네모·
 *      장식 선을 읽은 것일 수 있어서예요(`---` → `一一一`). 驛三洞처럼 다른 한자가 하나라도 섞이면 받아요.
 * 2. 중국어 인식기가 신뢰도를 줘야 하고, 묶음 평균이 [MIN_CHINESE_CONFIDENCE] 이상이어야 해요.
 *    신뢰도가 없으면 판단 근거가 없어서 합치지 않아요(조용히 한글을 바꾸느니 한자를 놓치는 편을 택해요).
 * 3. 같은 행(세로 겹침 [SAME_ROW_RATIO] 이상)에서 가로로 겹치는 한국어 줄이 있어야 해요.
 *    묶음 상자 안에 중심이 들어오는 한국어 글자들을 "덮인 글자"라고 해요.
 *    - 덮인 글자가 없으면(한국어가 그 자리를 빠뜨림) 한국어 쪽 증거가 없어서, 더 높은 기준
 *      [MIN_INSERT_CONFIDENCE]을 넘을 때만 끼워 넣어요.
 *    - 덮인 글자의 한국어 평균 신뢰도가 [TRUSTED_KOREAN_CONFIDENCE] 이상이면 한국어를 믿고 바꾸지 않아요.
 *      한국어 모델이 제 글자(한글·영문·숫자)를 읽을 때는 신뢰도가 높고, 모르는 글자(한자)를 억지로 읽을 때 낮아요.
 *    - 그보다 낮으면, 덮인 글자가 든 한국어 낱말이 한글과 영문·기호가 섞인 꼴(탐사 실측: `B과`, `H좌E`,
 *      `R가즘튜`, `#케라`, `OOF을`)이거나, 중국어 신뢰도가 한국어보다 [MIN_CONFIDENCE_MARGIN] 이상 높을 때만 바꿔요.
 *      한글만으로 된 그럴듯한 쓰레기(`짜과`, `케과`)는 신뢰도 차이로만 가려요.
 * 4. 한국어 줄이 글자 위치를 모두 알아야 해요([OcrTextLine.hasGlyphGeometry]). 모르면 그 줄은 건드리지 않아요.
 *
 * 한국어 줄이 통째로 없는 자리(궁서·굴림 한자 줄, 탐사 p07·p09)의 중국어 줄은, 한자가 줄의
 * [ADDED_LINE_MIN_HANJA_RATIO] 이상이고 두 글자 이상 묶음의 한자가 [ADDED_LINE_MIN_HANJA]자 이상이며
 * 한자 평균 신뢰도가 [MIN_INSERT_CONFIDENCE] 이상일 때만 새 줄로 더해요(로고·도형을 한자로 읽은 경우를 막아요).
 *
 * 띄어쓰기: 한국어 낱말 경계를 따르고, 끼운 묶음은 중국어 결과에서 같은 낱말에 붙어 있던 쪽 한국어 글자에 붙여요.
 * 예: 한국어 "서울쓰뭐뭐 짜과" + 중국어 "??特別市 江南區" → "서울特別市 江南區"
 */
internal object HanjaMerge {

    /** 한자 묶음의 최소 글자 수. 한 글자짜리 고립 한자는 버려요. */
    const val MIN_RUN_LENGTH = 2

    /** 한국어 글자를 덮어쓸 때 중국어 묶음 평균 신뢰도의 최소값 */
    const val MIN_CHINESE_CONFIDENCE = 0.6f

    /** 한국어 글자가 없는 자리에 끼우거나 새 줄을 더할 때의 최소값(한국어 쪽 증거가 없어서 더 높게) */
    const val MIN_INSERT_CONFIDENCE = 0.7f

    /** 덮인 한국어 글자의 평균 신뢰도가 이 값 이상이면 한국어를 믿고 바꾸지 않아요. */
    const val TRUSTED_KOREAN_CONFIDENCE = 0.8f

    /** 한글만으로 된 한국어 글자를 바꾸려면 중국어 신뢰도가 이만큼 더 높아야 해요. */
    const val MIN_CONFIDENCE_MARGIN = 0.15f

    /** 두 상자가 같은 행인지: 세로 겹침 / 낮은 쪽 높이 */
    const val SAME_ROW_RATIO = 0.5

    /** 한국어 줄과 가로로 겹치지 않는 묶음을 그 줄 끝에 붙일 수 있는 최대 거리(묶음 높이의 배수) */
    const val MAX_ATTACH_GAP_RATIO = 2.0

    /** 새 줄로 더할 중국어 줄: 두 글자 이상 묶음에 든 한자 수의 최소값 */
    const val ADDED_LINE_MIN_HANJA = 3

    /** 새 줄로 더할 중국어 줄: 공백을 뺀 글자 중 한자 비율의 최소값 */
    const val ADDED_LINE_MIN_HANJA_RATIO = 0.5

    /** 줄표·괄호·네모·장식 선을 잘못 읽었을 수 있는, 획이 단순한 한자. 이것만으로 된 묶음은 버려요. */
    const val STROKE_LIKE_HANJA = "一丨丶丿乀乁乙乚亅二三十口囗冂凵匚厂卜工人入八丁七亠冖"

    /** 합치기 결과 집계(로그용, 글자 내용은 담지 않아요). */
    data class Stats(
        /** 중국어 결과에서 찾은 한자 묶음 수(한 글자 포함) */
        val runs: Int = 0,
        /** 받아들인 묶음 수(덮어쓰기 + 끼워 넣기) */
        val merged: Int = 0,
        /** 받아들인 묶음 중 한국어 글자가 없는 자리에 끼운 수 */
        val inserted: Int = 0,
        /** 바뀐 한국어 줄 수 */
        val changedLines: Int = 0,
        /** 새로 더한 줄 수 */
        val addedLines: Int = 0,
        val skippedSingle: Int = 0,
        val skippedStrokeLike: Int = 0,
        val skippedNoConfidence: Int = 0,
        val skippedLowConfidence: Int = 0,
        val skippedKoreanTrusted: Int = 0,
        val skippedKoreanPreferred: Int = 0,
        /** 붙일 한국어 줄이 없거나, 그 줄의 글자 위치를 모르거나, 다른 묶음과 겹쳐서 버린 수 */
        val skippedNoPlace: Int = 0,
    ) {
        fun summary(): String =
            "한자 묶음 ${runs}개 중 ${merged}개 합침(끼움 $inserted), 바뀐 줄 $changedLines, 더한 줄 $addedLines, " +
                "제외: 한 글자 $skippedSingle, 단순 획 $skippedStrokeLike, 신뢰도 없음 $skippedNoConfidence, " +
                "신뢰도 낮음 $skippedLowConfidence, " +
                "한국어 신뢰 $skippedKoreanTrusted, 한국어 우선 $skippedKoreanPreferred, 자리 없음 $skippedNoPlace"
    }

    data class Result(val lines: List<MergedLine>, val stats: Stats)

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
    }

    /** 받아들인 묶음과 그 묶음이 덮은 한국어 글자(줄 안 글자 순번) */
    private class Accepted(val run: Run, val covered: List<Int>)

    private class Counter {
        var runs = 0
        var merged = 0
        var inserted = 0
        var addedLines = 0
        var skippedSingle = 0
        var skippedStrokeLike = 0
        var skippedNoConfidence = 0
        var skippedLowConfidence = 0
        var skippedKoreanTrusted = 0
        var skippedKoreanPreferred = 0
        var skippedNoPlace = 0
    }

    private enum class Decision { ACCEPT, LOW_CONFIDENCE, KOREAN_TRUSTED, KOREAN_PREFERRED, CONFLICT }

    /**
     * @param korean 한국어 인식기 줄(기준)
     * @param chinese 중국어 인식기 줄. 비어 있으면(실패·결과 없음) 한국어 줄을 그대로 돌려줘요.
     * @return 한국어 줄 순서 그대로(바뀐 줄은 그 자리에서) + 새로 더한 줄. 읽는 순서 정렬은 호출하는 쪽이 해요.
     */
    fun merge(korean: List<OcrTextLine>, chinese: List<OcrTextLine>): Result {
        val counter = Counter()
        val koreanExtents = korean.map { it.extent }
        val acceptedByLine = List(korean.size) { mutableListOf<Accepted>() }
        val added = mutableListOf<MergedLine>()

        chinese.forEachIndexed { chineseIndex, chineseLine ->
            val chineseBox = chineseLine.extent ?: return@forEachIndexed
            val runs = findRuns(chineseLine, chineseIndex)
            if (runs.isEmpty()) return@forEachIndexed
            counter.runs += runs.size

            val partners = korean.indices.filter { index ->
                val box = koreanExtents[index]
                box != null && box.isSameRow(chineseBox, SAME_ROW_RATIO) && box.horizontalOverlap(chineseBox) > 0
            }
            if (partners.isEmpty()) {
                if (qualifiesAsAddedLine(chineseLine, runs)) {
                    added += MergedLine(chineseLine.text, chineseBox)
                    counter.addedLines++
                } else {
                    counter.skippedNoPlace += runs.size
                }
                return@forEachIndexed
            }

            for (run in runs) {
                if (run.length < MIN_RUN_LENGTH) {
                    counter.skippedSingle++
                    continue
                }
                if (run.strokeLikeOnly) {
                    counter.skippedStrokeLike++
                    continue
                }
                val confidence = run.confidence
                if (confidence == null) {
                    counter.skippedNoConfidence++
                    continue
                }
                if (confidence < MIN_CHINESE_CONFIDENCE) {
                    counter.skippedLowConfidence++
                    continue
                }
                val target = pickTarget(run, partners, koreanExtents)
                if (target == null || !korean[target].hasGlyphGeometry) {
                    counter.skippedNoPlace++
                    continue
                }
                val accepted = acceptedByLine[target]
                val covered = coveredGlyphs(korean[target], run)
                when (decide(run, confidence, korean[target], covered, accepted)) {
                    Decision.ACCEPT -> {
                        accepted += Accepted(run, covered)
                        counter.merged++
                        if (covered.isEmpty()) counter.inserted++
                    }
                    Decision.LOW_CONFIDENCE -> counter.skippedLowConfidence++
                    Decision.KOREAN_TRUSTED -> counter.skippedKoreanTrusted++
                    Decision.KOREAN_PREFERRED -> counter.skippedKoreanPreferred++
                    Decision.CONFLICT -> counter.skippedNoPlace++
                }
            }
        }

        var changedLines = 0
        val lines = korean.mapIndexed { index, line ->
            val accepted = acceptedByLine[index]
            if (accepted.isEmpty()) {
                MergedLine(line.text, line.box)
            } else {
                changedLines++
                rebuild(line, accepted)
            }
        } + added

        val stats = Stats(
            runs = counter.runs,
            merged = counter.merged,
            inserted = counter.inserted,
            changedLines = changedLines,
            addedLines = counter.addedLines,
            skippedSingle = counter.skippedSingle,
            skippedStrokeLike = counter.skippedStrokeLike,
            skippedNoConfidence = counter.skippedNoConfidence,
            skippedLowConfidence = counter.skippedLowConfidence,
            skippedKoreanTrusted = counter.skippedKoreanTrusted,
            skippedKoreanPreferred = counter.skippedKoreanPreferred,
            skippedNoPlace = counter.skippedNoPlace,
        )
        return Result(lines, stats)
    }

    private fun decide(
        run: Run,
        confidence: Float,
        line: OcrTextLine,
        covered: List<Int>,
        accepted: List<Accepted>,
    ): Decision {
        // 다른 중국어 줄의 묶음과 같은 자리면 먼저 받은 것을 둬요.
        if (accepted.any { it.run.box.horizontalOverlap(run.box) > 0 || it.covered.any(covered::contains) }) {
            return Decision.CONFLICT
        }
        if (covered.isEmpty()) {
            return if (confidence >= MIN_INSERT_CONFIDENCE) Decision.ACCEPT else Decision.LOW_CONFIDENCE
        }
        val slots = line.words.flatMapIndexed { wordIndex, word -> word.glyphs.map { wordIndex to it } }
        val coveredSlots = covered.map { slots[it] }
        val koreanConfidence = meanConfidence(coveredSlots.map { it.second })
        if (koreanConfidence != null && koreanConfidence >= TRUSTED_KOREAN_CONFIDENCE) return Decision.KOREAN_TRUSTED
        val noisy = coveredSlots.map { it.first }.distinct().any { isMixedScript(line.words[it].text) }
        if (noisy) return Decision.ACCEPT
        if (koreanConfidence != null && confidence - koreanConfidence >= MIN_CONFIDENCE_MARGIN) return Decision.ACCEPT
        return Decision.KOREAN_PREFERRED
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

    private fun qualifiesAsAddedLine(line: OcrTextLine, runs: List<Run>): Boolean {
        val glyphs = line.words.flatMap { it.glyphs }
        if (glyphs.isEmpty()) return false
        val hanja = glyphs.filter { isHanja(it.text) }
        val longRunHanja = runs.filter { it.meaningful }.sumOf { it.length }
        val confidence = meanConfidence(hanja) ?: return false
        return longRunHanja >= ADDED_LINE_MIN_HANJA &&
            hanja.size >= glyphs.size * ADDED_LINE_MIN_HANJA_RATIO &&
            confidence >= MIN_INSERT_CONFIDENCE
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

    /** 바뀐 한국어 줄을 글자 단위로 다시 만들어요. 덮인 글자를 빼고 그 자리에 묶음을 넣어요. */
    private fun rebuild(line: OcrTextLine, accepted: List<Accepted>): MergedLine {
        class Piece(val text: String, val box: OcrBox, val run: Run?, var key: String)

        val slots = line.words.flatMapIndexed { wordIndex, word -> word.glyphs.map { wordIndex to it } }
        val covered = accepted.flatMapTo(HashSet()) { it.covered }
        val anchored = accepted.groupBy { item ->
            item.covered.minOrNull()
                ?: slots.indexOfFirst { it.second.box.centerX > item.run.box.centerX }.let { if (it < 0) slots.size else it }
        }

        val pieces = mutableListOf<Piece>()
        for (index in 0..slots.size) {
            anchored[index]?.sortedBy { it.run.box.left }?.forEach { item ->
                pieces += Piece(item.run.text, item.run.box, item.run, key = "")
            }
            if (index < slots.size && index !in covered) {
                val (wordIndex, glyph) = slots[index]
                pieces += Piece(glyph.text, glyph.box, run = null, key = "k$wordIndex")
            }
        }
        pieces.forEachIndexed { index, piece ->
            val run = piece.run ?: return@forEachIndexed
            val previous = pieces.getOrNull(index - 1)?.takeIf { it.run == null }
            val next = pieces.getOrNull(index + 1)?.takeIf { it.run == null }
            piece.key = when {
                run.hasPrefix && previous != null && run.wordBox.containsX(previous.box.centerX) -> previous.key
                run.hasSuffix && next != null && run.wordBox.containsX(next.box.centerX) -> next.key
                else -> "z${run.chineseLine}:${run.wordIndex}"
            }
        }

        val text = buildString {
            pieces.forEachIndexed { index, piece ->
                if (index > 0 && pieces[index - 1].key != piece.key) append(' ')
                append(piece.text)
            }
        }
        val base = line.box ?: line.extent
        val box = accepted.fold(base) { acc, item -> acc?.union(item.run.box) ?: item.run.box }
        return MergedLine(text, box)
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

    /**
     * 한글과 영문·기호가 한 낱말에 섞였는지. 한국어 모델이 한자를 억지로 읽은 흔적이에요(`B과`, `H좌E`, `#케라`).
     * 숫자와 흔한 문장 부호(-.,:;()/ 등)는 섞여도 정상으로 봐요(`3층`, `(주)가상`, `45,`).
     */
    fun isMixedScript(word: String): Boolean {
        val hasHangul = word.any { isHangul(it) }
        if (!hasHangul) return false
        return word.any { !isHangul(it) && !it.isDigit() && it !in ORDINARY_PUNCTUATION }
    }

    private const val ORDINARY_PUNCTUATION = "-.,:;()/[]~'\"·‧"

    private fun isHangul(char: Char): Boolean =
        char in '가'..'힣' || char in 'ᄀ'..'ᇿ' || char in '㄰'..'㆏'

    /** 신뢰도를 준 글자들의 평균. 하나도 없으면 null */
    internal fun meanConfidence(glyphs: List<OcrGlyph>): Float? {
        val values = glyphs.mapNotNull { it.confidence }
        if (values.isEmpty()) return null
        return values.sum() / values.size
    }
}
