package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.model.OcrLine

/**
 * 한국어 인식 줄마다 중국어 인식기의 읽기를 후보로 붙여요(v1.1 2단계, 순수 함수 → JVM 단위 테스트 대상).
 * 한국어 줄 글자(text)는 절대 바꾸지 않아요. 파서가 주소 줄에서만 후보를 공식 지명과 대조해 골라요(Checker#4 D1 재발 방지).
 *
 * 한국어 줄 하나에 붙는 후보(차례대로, 같은 값은 한 번만, 그 줄 글자와 같은 값은 빼요):
 * 1. 중국어 읽기: 같은 행(세로 겹침이 낮은 쪽 높이의 [SAME_ROW_RATIO] 이상)에서 경계 상자가 가로로 겹치는 중국어 줄의 글자.
 *    - 중국어 줄 하나는 가장 많이 겹치는 한국어 줄 하나에 줘요. 같은 행의 한국어 줄 여러 개에 걸치고 낱말 위치를 알면,
 *      낱말마다 가로 중심이 든 줄(없으면 가장 가까운 줄)에 나눠 줘요.
 *    - 한국어 줄 하나에 중국어 조각이 여럿이면 읽는 순서(위→아래, 왼쪽→오른쪽)로 한 칸 띄어 이어요.
 *    - 획이 단순한 한자(一, 二, 口 등)를 뺀 한자가 [MIN_HANJA]자 이상일 때만 붙여요(숫자·영문만 다시 읽은 것은 쓸모가 없어요).
 * 2. 합친 읽기: [GlyphFusion]이 자리마다 더 자신 있게 읽은 글자를 고른 읽기. 예: "서울금 H짧 테헤란 152" → "서울特別市 江南區 테헤란路 152"
 * 후보마다 글자별 신뢰도를 함께 담아요. 파서가 목록으로 확인할 수 없는 도로 이름을 거를 때 써요.
 *
 * 한국어 줄과 같은 행에서 겹치지 않는 중국어 줄(한국어가 줄을 통째로 빠뜨린 자리, 탐사 p07·p09)은 새 줄([AddedLine])로
 * 돌려줘요. 한자 조건(1번과 같음)을 만족할 때만이에요. [OcrResults.build]가 글자가 빈 줄로 읽는 순서 자리에 끼워요.
 */
internal object AlternativeReadings {

    /** 같은 행인지: 세로 겹침 / 낮은 쪽 높이 */
    const val SAME_ROW_RATIO = 0.5

    /** 후보·새 줄이 되려면 획이 단순한 한자를 뺀 한자가 이만큼 있어야 해요. */
    const val MIN_HANJA = 2

    /**
     * 한국어가 빠뜨린 자리의 한자 한 글자(넓게 띄운 이름 李 度 允의 度)는 이 신뢰도 이상이면 새 줄로 넣어요(v1.3.1).
     * 파서가 같은 높이의 다른 한자 조각과 이어 읽어요. 이을 조각이 없으면 쓰지 않아요.
     */
    const val SINGLE_HANJA = 0.3f

    /** 한국어가 빠뜨린 자리의 중국어 줄 (비트맵 좌표) */
    data class AddedLine(val reading: OcrReading, val box: OcrBox)

    /** 후보 붙이기 집계(로그용, 글자 내용은 담지 않아요). */
    data class Stats(
        val koreanLines: Int = 0,
        val chineseLines: Int = 0,
        /** 후보가 하나라도 붙은 한국어 줄 수 */
        val linesWithAlternatives: Int = 0,
        /** 중국어 읽기 후보가 붙은 한국어 줄 수 */
        val chineseReadings: Int = 0,
        /** 합친 읽기 후보가 붙은 한국어 줄 수 */
        val fusedReadings: Int = 0,
        /** 새로 넣은 줄 수 */
        val addedLines: Int = 0,
        /** 한자가 모자라 후보·새 줄로 쓰지 않은 중국어 읽기 수 */
        val skippedReadings: Int = 0,
    ) {
        fun summary(): String =
            "후보 붙인 줄 $linesWithAlternatives/$koreanLines(중국어 읽기 $chineseReadings, 합친 읽기 $fusedReadings), " +
                "새 줄 $addedLines, 중국어 줄 $chineseLines(한자 부족 $skippedReadings)"
    }

    /**
     * @param alternatives 한국어 줄([attach]의 korean)과 같은 순서로, 줄마다 후보 목록(없으면 빈 목록)
     * @param added 새로 넣을 줄
     */
    data class Attachment(val alternatives: List<List<OcrReading>>, val added: List<AddedLine>, val stats: Stats)

    /** 한국어 줄 하나에 모은 중국어 조각. [words]는 글자 위치를 모르면 비어 있어요. */
    private class Piece(val reading: OcrReading, val box: OcrBox, val words: List<OcrWord>)

    /**
     * @param korean 한국어 인식기 줄(기준, 글자는 바꾸지 않아요)
     * @param chinese 같은 비트맵을 읽은 중국어 인식기 줄
     */
    fun attach(korean: List<OcrTextLine>, chinese: List<OcrTextLine>): Attachment {
        val extents = korean.map { it.extent }
        val pieces = List(korean.size) { mutableListOf<Piece>() }
        val added = mutableListOf<AddedLine>()
        var skipped = 0

        for (line in chinese) {
            val reading = OcrReading.of(line)
            val box = line.extent
            if (reading.text.isEmpty() || box == null) continue
            val words = if (line.hasGlyphGeometry) line.words else emptyList()
            val partners = korean.indices.filter { index ->
                val extent = extents[index]
                extent != null && extent.isSameRow(box, SAME_ROW_RATIO) && extent.horizontalOverlap(box) > 0
            }
            when {
                partners.isEmpty() ->
                    if (hasEnoughHanja(reading.text) || isSingleHanja(reading)) added += AddedLine(reading, box) else skipped++
                partners.size == 1 || !line.hasGlyphGeometry -> {
                    val owner = partners.maxByOrNull { extents[it]!!.horizontalOverlap(box) }!!
                    pieces[owner] += Piece(reading, box, words)
                }
                else -> distributeWords(line, partners, extents).forEach { (owner, piece) -> pieces[owner] += piece }
            }
        }

        var chineseReadings = 0
        var fusedReadings = 0
        val alternatives = korean.indices.map { index ->
            val own = OcrTextLine.collapseSpaces(korean[index].text)
            val result = mutableListOf<OcrReading>()
            val ordered = inReadingOrder(pieces[index])
            if (ordered.isNotEmpty()) {
                val reading = ordered.map { it.reading }.reduce(OcrReading::plus)
                if (hasEnoughHanja(reading.text)) {
                    if (reading.text != own) {
                        result += reading
                        chineseReadings++
                    }
                } else {
                    skipped++
                }
            }
            val fused = GlyphFusion.fuse(korean[index], ordered.flatMap { it.words })
            if (fused != null && fused.text != own && result.none { it.text == fused.text }) {
                result += fused
                fusedReadings++
            }
            result.toList()
        }

        val stats = Stats(
            koreanLines = korean.size,
            chineseLines = chinese.size,
            linesWithAlternatives = alternatives.count { it.isNotEmpty() },
            chineseReadings = chineseReadings,
            fusedReadings = fusedReadings,
            addedLines = added.size,
            skippedReadings = skipped,
        )
        return Attachment(alternatives, added, stats)
    }

    /** 획이 단순한 한자를 뺀 한자가 [MIN_HANJA]자 이상인지 */
    fun hasEnoughHanja(text: String): Boolean = HanjaText.meaningfulCount(text) >= MIN_HANJA

    /** 글자가 획이 단순하지 않은 한자 한 글자뿐이고 [SINGLE_HANJA] 이상으로 읽었는지 */
    fun isSingleHanja(reading: OcrReading): Boolean {
        val letters = reading.text.indices.filter { reading.text[it].isLetterOrDigit() }
        if (letters.size != 1 || HanjaText.meaningfulCount(reading.text) != 1) return false
        return (reading.confidences.getOrNull(letters[0]) ?: 0f) >= SINGLE_HANJA
    }

    /** 같은 행의 한국어 줄 여러 개에 걸친 중국어 줄을 낱말 단위로 나눠요. 한 한국어 줄에 간 낱말은 한 조각이에요. */
    private fun distributeWords(line: OcrTextLine, partners: List<Int>, extents: List<OcrBox?>): List<Pair<Int, Piece>> {
        val byOwner = linkedMapOf<Int, MutableList<OcrWord>>()
        for (word in line.words) {
            val box = word.box ?: continue
            byOwner.getOrPut(ownerOf(box, partners, extents)) { mutableListOf() } += word
        }
        return byOwner.map { (owner, words) ->
            owner to Piece(OcrReading.of(words), OcrBox.unionOf(words.mapNotNull { it.box })!!, words)
        }
    }

    /** 낱말 가로 중심이 든 한국어 줄(여럿이면 가장 많이 겹치는 줄), 없으면 가로로 가장 가까운 줄 */
    private fun ownerOf(box: OcrBox, partners: List<Int>, extents: List<OcrBox?>): Int {
        val containing = partners.filter { extents[it]!!.containsX(box.centerX) }
        if (containing.isNotEmpty()) return containing.maxByOrNull { extents[it]!!.horizontalOverlap(box) }!!
        return partners.minByOrNull { extents[it]!!.horizontalGap(box) }!!
    }

    private fun inReadingOrder(pieces: List<Piece>): List<Piece> {
        if (pieces.size <= 1) return pieces
        // 순번을 글자로 넣어 정렬한 뒤 조각으로 되돌려요.
        val asLines = pieces.mapIndexed { i, it -> OcrLine(i.toString(), it.box.left, it.box.top, it.box.right, it.box.bottom) }
        return ScanRules.sortReadingOrder(asLines).map { pieces[it.text.toInt()] }
    }
}
