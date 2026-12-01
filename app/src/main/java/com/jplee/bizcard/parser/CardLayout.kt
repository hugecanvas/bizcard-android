package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrRect
import com.jplee.bizcard.domain.model.OcrToken
import com.jplee.bizcard.parser.ParserDictionaries as Dict
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 파서가 앞에서 알아낸 줄의 쓰임새 */
internal enum class LineKind { TEXT, CONTACT, ADDRESS }

/** 이름·회사를 고를 때 쓰는 한 행. 좌표는 글자가 바로 서도록 돌린 값이에요. */
internal class CardRow(
    val text: String,
    val tokens: List<OcrToken>,
    val box: OcrRect,
    val kind: LineKind,
    val confidence: Float? = null,
    /** 왼쪽 줄에 이어 붙인 조각 수 */
    val joined: Int = 0,
    /** 세로로 잘못 묶인 줄에서 풀어낸 글자 하나인지 */
    val exploded: Boolean = false,
) {
    val height: Int get() = box.height
    val compact: String get() = text.replace(" ", "")
}

/**
 * 명함 한 장의 글자 배치(v1.2).
 *
 * ML Kit는 자간을 띄운 이름("홍  길  동")을 조각내거나, 위아래에 놓인 글자를 세로로 한 줄로 묶어요. 실제 명함은 대부분
 * 이름의 자간을 띄우므로, 낱말과 글자의 자리를 보고 행을 다시 맞춰요.
 * 1. 사진이 돌아가 있으면 좌표를 바로 세워요([upright]).
 * 2. 다른 줄과 직각으로 묶인 줄은 글자로 풀어요([explode]).
 * 3. 같은 높이에 있는 1~2글자 조각을 왼쪽 줄에 이어 붙여요([join]).
 *
 * 낱말 자리를 모르는 줄은 줄 상자를 글자 수로 나눠 쓰고, 줄 상자도 모르면 맨 아래에 쌓인 것으로 봐요.
 *
 * @param rows 읽는 순서의 행
 * @param textHeight 연락처·주소 줄의 글자 높이(없으면 모든 줄의 중간값). 글자 크기는 늘 이 값과 비교해요.
 * @param hasSizes 글자 크기를 아는지. 모르면 크기로 고르지 않아요.
 */
internal class CardLayout private constructor(
    val rows: List<CardRow>,
    val textHeight: Double,
    val pageHeight: Double,
    val hasSizes: Boolean,
) {
    /** 글자 크기 비율(본문 글자 = 1) */
    fun ratio(height: Number): Double = height.toDouble() / textHeight

    companion object {
        /** 자리를 모르는 줄의 글자 높이 */
        private const val DEFAULT_HEIGHT = 40

        private const val LONG_LINE = 4

        /**
         * @param lines 읽는 순서의 줄과 쓰임새
         * @param imageWidth 사진 크기. 모르면 0
         */
        fun of(lines: List<Pair<OcrLine, LineKind>>, imageWidth: Int = 0, imageHeight: Int = 0): CardLayout {
            val (boxed, unboxed) = lines.partition { (line, _) -> line.width > 0 && line.height > 0 }
            // 자리를 모르는 줄이 조금 섞여도 나머지 줄의 자리는 써요. 절반이 넘으면 자리를 믿지 않아요.
            val located = boxed.size > unboxed.size
            val joined = if (located) {
                val placed = join(locatedRows(boxed, imageWidth, imageHeight))
                // 세로로 묶인 줄에 한글이 없으면 풀어낸 글자가 하나도 없을 수 있어요.
                placed + stackedRows(unboxed, top = placed.maxOfOrNull { it.box.bottom } ?: 0)
            } else {
                stackedRows(lines)
            }
            val body = joined.filter { it.kind != LineKind.TEXT }.map { it.height }
            val textHeight = (median(body) ?: median(joined.map { it.height }) ?: 1).coerceAtLeast(1)
            val bottom = joined.maxOfOrNull { it.box.bottom } ?: 1
            val turned = located && mainQuarter(boxed) % 2 != 0
            val page = if (turned) imageWidth else imageHeight
            return CardLayout(
                rows = joined,
                textHeight = textHeight.toDouble(),
                pageHeight = max(1, if (page > 0 && located) page else bottom).toDouble(),
                hasSizes = lines.any { (line, _) -> line.height > 0 },
            )
        }

        private fun median(values: List<Int>): Int? = if (values.isEmpty()) null else values.sorted()[values.size / 2]

        /** 자리를 모르는 줄: 높이만 쓰고 [top]부터 아래로 쌓아요. */
        private fun stackedRows(lines: List<Pair<OcrLine, LineKind>>, top: Int = 0): List<CardRow> {
            var y = top
            return lines.map { (line, kind) ->
                val height = if (line.height > 0) line.height else DEFAULT_HEIGHT
                val box = OcrRect(0, y, height * line.text.length, y + height)
                y += height * 3 / 2
                CardRow(line.text, evenTokens(line.text, box), box, kind, line.confidence)
            }
        }

        private fun locatedRows(lines: List<Pair<OcrLine, LineKind>>, imageWidth: Int, imageHeight: Int): List<CardRow> {
            val quarter = mainQuarter(lines)
            val width = max(imageWidth, lines.maxOf { it.first.right })
            val height = max(imageHeight, lines.maxOf { it.first.bottom })

            fun upright(box: OcrRect): OcrRect = when (quarter) {
                1 -> OcrRect(box.top, width - box.right, box.bottom, width - box.left)
                2 -> OcrRect(width - box.right, height - box.bottom, width - box.left, height - box.top)
                3 -> OcrRect(height - box.bottom, box.left, height - box.top, box.right)
                else -> box
            }

            val main = mainAngle(lines)
            val rows = lines.flatMap { (line, kind) ->
                val box = upright(OcrRect(line.left, line.top, line.right, line.bottom))
                val tokens = line.tokens.map { OcrToken(it.text, upright(it.box), it.glyphs.map(::upright)) }
                if (isCrosswise(line.angle, main) && line.text.count { it != ' ' } >= 2 &&
                    tokens.isNotEmpty() && tokens.all { it.glyphs.size == it.text.length }
                ) {
                    explode(tokens, kind, line.confidence)
                } else {
                    listOf(CardRow(line.text, tokens.ifEmpty { evenTokens(line.text, box) }, box, kind, line.confidence))
                }
            }
            // 돌아간 사진은 scan이 정한 순서가 글을 읽는 순서와 달라요.
            return if (quarter == 0) rows else rows.sortedWith(compareBy({ it.box.centerY }, { it.box.left }))
        }

        /** 글자 대부분이 놓인 방향(도). 짧은 줄은 방향이 자주 틀려서 긴 줄만 봐요. */
        private fun mainAngle(lines: List<Pair<OcrLine, LineKind>>): Float {
            val angles = lines.map { it.first }.filter { line -> line.text.count { it != ' ' } >= LONG_LINE }.map { it.angle }.sorted()
            return if (angles.isEmpty()) 0f else angles[angles.size / 2]
        }

        /** [mainAngle]을 90도 단위로(0~3) */
        private fun mainQuarter(lines: List<Pair<OcrLine, LineKind>>): Int = ((mainAngle(lines) / 90f).roundToInt() % 4 + 4) % 4

        private fun isCrosswise(angle: Float, main: Float): Boolean {
            val difference = abs(((angle - main + 540f) % 360f) - 180f)
            return difference > 45f && difference < 135f
        }

        /** 세로로 잘못 묶인 줄을 한글 글자 하나씩으로 풀어요. */
        private fun explode(tokens: List<OcrToken>, kind: LineKind, confidence: Float?): List<CardRow> = tokens.flatMap { token ->
            token.text.indices.filter { Dict.isHangul(token.text[it]) }.map { i ->
                val text = token.text[i].toString()
                val box = token.glyphs[i]
                CardRow(text, listOf(OcrToken(text, box, listOf(box))), box, kind, confidence, exploded = true)
            }
        }

        /** 낱말 자리를 모르는 줄: 줄 상자를 글자 수로 나눠요. 글자 자리는 정확하지 않아서 비워요. */
        private fun evenTokens(text: String, box: OcrRect): List<OcrToken> {
            if (text.isEmpty()) return emptyList()
            val step = box.width.toDouble() / text.length
            val tokens = mutableListOf<OcrToken>()
            var i = 0
            while (i < text.length) {
                if (text[i] == ' ') {
                    i++
                    continue
                }
                var j = i
                while (j < text.length && text[j] != ' ') j++
                val left = box.left + (step * i).toInt()
                val right = box.left + (step * j).toInt()
                tokens += OcrToken(text.substring(i, j), OcrRect(left, box.top, right, box.bottom))
                i = j
            }
            return tokens
        }

        /** 떨어져 읽힌 조각: 한글 1~2글자, 또는 그 뒤에 직함이 붙은 줄("길동 과장") */
        private class Piece(val letters: String, val endsWithTitle: Boolean)

        private fun pieceOf(row: CardRow): Piece? {
            if (row.kind != LineKind.TEXT) return null
            val words = NameWords.of(row)
            val letters = words.takeWhile { !it.isTitle }
            val titles = words.drop(letters.size)
            val text = letters.joinToString("") { it.text }
            if (text.length !in 1..2 || !Dict.isAllHangul(text) || titles.any { !it.isTitle }) return null
            if (titles.isEmpty() && (row.compact.count(Dict::isHangul) != text.length || text in Dict.NAME_STOPWORDS)) return null
            return Piece(text, titles.isNotEmpty())
        }

        /** 조각을 왼쪽 줄에 이어 붙여요. "대표 천" + "성" + "오" → 한 행 */
        private fun join(rows: List<CardRow>): List<CardRow> {
            val pieces = HashMap<CardRow, Piece?>()
            for (row in rows) pieces[row] = pieceOf(row)
            val order = rows.sortedBy { it.box.left }
            val position = rows.withIndex().associate { (index, row) -> row to index }
            val used = HashSet<CardRow>()
            val result = mutableListOf<Pair<Int, CardRow>>()
            for (start in order) {
                if (!used.add(start)) continue
                val index = position.getValue(start)
                result += index to if (canStart(start)) extend(start, rows, order, pieces, used) else start
            }
            return result.sortedBy { it.first }.map { it.second }
        }

        private fun canStart(row: CardRow): Boolean {
            val last = row.tokens.lastOrNull()?.let { NameWords.clean(it.text) } ?: return false
            return row.kind != LineKind.ADDRESS && Dict.isAllHangul(last) && (last.length <= 2 || row.tokens.size > 1) &&
                row.compact.length <= MAX_START_LENGTH
        }

        private fun extend(
            start: CardRow,
            rows: List<CardRow>,
            order: List<CardRow>,
            pieces: Map<CardRow, Piece?>,
            used: MutableSet<CardRow>,
        ): CardRow {
            val tokens = start.tokens.toMutableList()
            var box = start.box
            var joined = 0
            // 한 줄에 큰 글자와 작은 글자가 섞여 있으면 작은 글자 높이를 기준으로 봐요.
            val glyphHeight = start.tokens.map { it.box.height }.filter { it > 0 }.minOrNull() ?: return start
            while (true) {
                val tail = tokens.last()
                val tailHeight = max(MIN_HEIGHT, min(tail.box.height.toDouble(), glyphHeight * 1.6))
                val next = order.firstOrNull { piece ->
                    piece !== start && piece !in used && pieces[piece] != null && isNextTo(tail, piece, tailHeight)
                } ?: break
                val blocked = rows.any { other ->
                    other !== start && other !== next && other !in used && pieces[other] == null &&
                        abs(other.box.centerY - next.box.centerY) < 0.5 * min(other.height.toDouble(), tailHeight) &&
                        other.box.left > tail.box.right && other.box.right < next.box.left
                }
                if (blocked) break
                used += next
                joined++
                tokens += newTokens(tail, next)
                box = box.union(next.box)
                if (pieces.getValue(next)!!.endsWithTitle) break
            }
            if (joined == 0) return start
            return CardRow(tokens.joinToString(" ") { it.text }, tokens, box, start.kind, start.confidence, joined)
        }

        /** 같은 높이이고 글자 크기가 비슷하며 오른쪽에 있는지 */
        private fun isNextTo(tail: OcrToken, piece: CardRow, tailHeight: Double): Boolean {
            val first = newTokens(tail, piece).firstOrNull()?.box ?: return false
            val height = first.height.toDouble()
            val gap = first.left - tail.box.right
            return abs(first.centerY - tail.box.centerY) <= 0.65 * max(tailHeight, min(height, tailHeight * 1.5)) &&
                height <= tailHeight * 2.4 && height >= tailHeight * 0.45 &&
                gap >= -0.45 * tailHeight && gap <= 9 * tailHeight
        }

        /** 이어 붙일 낱말. "홍 길" + "길동"처럼 같은 자리를 두 번 읽은 첫 글자는 빼요. */
        private fun newTokens(tail: OcrToken, piece: CardRow): List<OcrToken> {
            val first = piece.tokens.first()
            if (first.text.length < 2 || !isSameGlyph(tail, first)) return piece.tokens
            val rest = first.glyphs.drop(1)
            val box = rest.reduceOrNull(OcrRect::union) ?: first.box
            return listOf(OcrToken(first.text.drop(1), box, rest)) + piece.tokens.drop(1)
        }

        /** 앞 낱말의 끝 글자와 다음 조각의 첫 글자가 같은 자리인지. 글자 자리를 모르면 같은 글자가 겹쳐 있을 때만이에요. */
        private fun isSameGlyph(tail: OcrToken, next: OcrToken): Boolean {
            val last = tail.glyphs.lastOrNull()
            val first = next.glyphs.firstOrNull()
            if (last == null || first == null) return tail.text.last() == next.text.first() && next.box.left < tail.box.right
            val overlap = min(last.right, first.right) - max(last.left, first.left)
            return overlap >= 0.5 * max(1, min(last.width, first.width)) ||
                overlap > 0 && tail.text.last() == next.text.first()
        }

        private const val MAX_START_LENGTH = 12
        private const val MIN_HEIGHT = 8.0
    }
}
