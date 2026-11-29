package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.model.OcrLine

/**
 * 한국어 인식 줄마다 중국어 인식기의 읽기를 후보로 붙여요(v1.1 2단계, 순수 함수 → JVM 단위 테스트 대상).
 * 한국어 줄 글자(text)는 절대 바꾸지 않아요. 파서가 주소 줄에서만 후보를 사전으로 검증해 골라요(Checker#4 D1 재발 방지).
 *
 * 한국어 줄 하나에 붙는 후보(차례대로, 같은 값은 한 번만, 그 줄 글자와 같은 값은 빼요):
 * 1. 중국어 읽기: 같은 행(세로 겹침이 낮은 쪽 높이의 [SAME_ROW_RATIO] 이상)에서 경계 상자가 가로로 겹치는 중국어 줄의 글자.
 *    - 중국어 줄 하나는 가장 많이 겹치는 한국어 줄 하나에 줘요. 같은 행의 한국어 줄 여러 개에 걸치고 낱말 위치를 알면,
 *      낱말마다 가로 중심이 든 줄(없으면 가장 가까운 줄)에 나눠 줘요.
 *    - 한국어 줄 하나에 중국어 조각이 여럿이면 읽는 순서(위→아래, 왼쪽→오른쪽)로 한 칸 띄어 이어요.
 *    - 획이 단순한 한자(一, 二, 口 등)를 뺀 한자가 [MIN_HANJA]자 이상일 때만 붙여요(숫자·영문만 다시 읽은 것은 쓸모가 없어요).
 * 2. 섞은 읽기: [HanjaMerge]가 한국어 줄에 중국어 한자 묶음만 끼운 읽기. 예: "서울케과 …" → "서울特別市 …"
 *
 * 한국어 줄과 같은 행에서 겹치지 않는 중국어 줄(한국어가 줄을 통째로 빠뜨린 자리, 탐사 p07·p09)은 새 줄([AddedLine])로
 * 돌려줘요. 한자 조건(1번과 같음)을 만족할 때만이에요. [OcrResults.build]가 글자가 빈 줄로 읽는 순서 자리에 끼워요.
 */
internal object AlternativeReadings {

    /** 같은 행인지: 세로 겹침 / 낮은 쪽 높이 */
    const val SAME_ROW_RATIO = HanjaMerge.SAME_ROW_RATIO

    /** 후보·새 줄이 되려면 획이 단순한 한자를 뺀 한자가 이만큼 있어야 해요. */
    const val MIN_HANJA = 2

    /** 한국어가 빠뜨린 자리의 중국어 줄 (비트맵 좌표) */
    data class AddedLine(val reading: String, val box: OcrBox)

    /** 후보 붙이기 집계(로그용, 글자 내용은 담지 않아요). */
    data class Stats(
        val koreanLines: Int = 0,
        val chineseLines: Int = 0,
        /** 후보가 하나라도 붙은 한국어 줄 수 */
        val linesWithAlternatives: Int = 0,
        /** 중국어 읽기 후보가 붙은 한국어 줄 수 */
        val chineseReadings: Int = 0,
        /** 섞은 읽기 후보가 붙은 한국어 줄 수 */
        val mixedReadings: Int = 0,
        /** 새로 넣은 줄 수 */
        val addedLines: Int = 0,
        /** 한자가 모자라 후보·새 줄로 쓰지 않은 중국어 읽기 수 */
        val skippedReadings: Int = 0,
        val merge: HanjaMerge.Stats = HanjaMerge.Stats(),
    ) {
        fun summary(): String =
            "후보 붙인 줄 $linesWithAlternatives/$koreanLines(중국어 읽기 $chineseReadings, 섞은 읽기 $mixedReadings), " +
                "새 줄 $addedLines, 중국어 줄 $chineseLines(한자 부족 $skippedReadings) / ${merge.summary()}"
    }

    /**
     * @param alternatives 한국어 줄([attach]의 korean)과 같은 순서로, 줄마다 후보 목록(없으면 빈 목록)
     * @param added 새로 넣을 줄
     */
    data class Attachment(val alternatives: List<List<String>>, val added: List<AddedLine>, val stats: Stats)

    /** 한국어 줄 하나에 모은 중국어 조각 */
    private class Piece(val text: String, val box: OcrBox)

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
            val reading = OcrTextLine.collapseSpaces(line.text)
            val box = line.extent
            if (reading.isEmpty() || box == null) continue
            val partners = korean.indices.filter { index ->
                val extent = extents[index]
                extent != null && extent.isSameRow(box, SAME_ROW_RATIO) && extent.horizontalOverlap(box) > 0
            }
            when {
                partners.isEmpty() ->
                    if (hasEnoughHanja(reading)) added += AddedLine(reading, box) else skipped++
                partners.size == 1 || !line.hasGlyphGeometry -> {
                    val owner = partners.maxByOrNull { extents[it]!!.horizontalOverlap(box) }!!
                    pieces[owner] += Piece(reading, box)
                }
                else -> distributeWords(line, partners, extents).forEach { (owner, piece) -> pieces[owner] += piece }
            }
        }

        val merged = HanjaMerge.merge(korean, chinese)
        var chineseReadings = 0
        var mixedReadings = 0
        val alternatives = korean.indices.map { index ->
            val own = OcrTextLine.collapseSpaces(korean[index].text)
            val result = mutableListOf<String>()
            if (pieces[index].isNotEmpty()) {
                val reading = joinInReadingOrder(pieces[index])
                if (hasEnoughHanja(reading)) {
                    if (reading != own) {
                        result += reading
                        chineseReadings++
                    }
                } else {
                    skipped++
                }
            }
            val mixed = merged.readings[index]?.let(OcrTextLine::collapseSpaces)
            if (mixed != null && mixed.isNotEmpty() && mixed != own && mixed !in result) {
                result += mixed
                mixedReadings++
            }
            result.toList()
        }

        val stats = Stats(
            koreanLines = korean.size,
            chineseLines = chinese.size,
            linesWithAlternatives = alternatives.count { it.isNotEmpty() },
            chineseReadings = chineseReadings,
            mixedReadings = mixedReadings,
            addedLines = added.size,
            skippedReadings = skipped,
            merge = merged.stats,
        )
        return Attachment(alternatives, added, stats)
    }

    /** 획이 단순한 한자를 뺀 한자가 [MIN_HANJA]자 이상인지 */
    fun hasEnoughHanja(text: String): Boolean = HanjaMerge.meaningfulHanjaCount(text) >= MIN_HANJA

    /** 같은 행의 한국어 줄 여러 개에 걸친 중국어 줄을 낱말 단위로 나눠요. 한 한국어 줄에 간 낱말은 한 조각이에요. */
    private fun distributeWords(line: OcrTextLine, partners: List<Int>, extents: List<OcrBox?>): List<Pair<Int, Piece>> {
        val byOwner = linkedMapOf<Int, MutableList<OcrWord>>()
        for (word in line.words) {
            val box = word.box ?: continue
            byOwner.getOrPut(ownerOf(box, partners, extents)) { mutableListOf() } += word
        }
        return byOwner.map { (owner, words) ->
            owner to Piece(words.joinToString(" ") { it.text }, OcrBox.unionOf(words.mapNotNull { it.box })!!)
        }
    }

    /** 낱말 가로 중심이 든 한국어 줄(여럿이면 가장 많이 겹치는 줄), 없으면 가로로 가장 가까운 줄 */
    private fun ownerOf(box: OcrBox, partners: List<Int>, extents: List<OcrBox?>): Int {
        val containing = partners.filter { extents[it]!!.containsX(box.centerX) }
        if (containing.isNotEmpty()) return containing.maxByOrNull { extents[it]!!.horizontalOverlap(box) }!!
        return partners.minByOrNull { extents[it]!!.horizontalGap(box) }!!
    }

    private fun joinInReadingOrder(pieces: List<Piece>): String {
        if (pieces.size == 1) return pieces.single().text
        val asLines = pieces.map { OcrLine(it.text, it.box.left, it.box.top, it.box.right, it.box.bottom) }
        return ScanRules.sortReadingOrder(asLines).joinToString(" ") { it.text }
    }
}
