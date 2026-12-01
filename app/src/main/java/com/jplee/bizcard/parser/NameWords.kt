package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.model.OcrRect
import com.jplee.bizcard.parser.ParserDictionaries as Dict

/**
 * 행을 이름을 찾기 좋은 낱말로 나눠요(v1.2).
 * - 구분 기호(/ | , · :)로 나누고 앞뒤 기호를 떼요.
 * - 이름과 직함 사이의 세로줄을 글자로 읽은 것("길동1", "I", "l")을 지워요.
 * - 이름과 붙어 읽힌 직함을 떼어 봐요("홍길동과장", "이사홍 길 동"). 이름에 직함과 같은 글자가 든 사람("전무영")도 있어서
 *   떼지 않은 것까지 [variations]로 모두 돌려주고, 점수로 골라요.
 */
internal object NameWords {

    /**
     * @param part 행에서 몇 번째 낱말인지. 붙어 있던 이름과 직함은 번호가 같아요.
     * @param whole 이름과 직함으로 나누기 전의 낱말
     */
    class Word(val text: String, val box: OcrRect, val isTitle: Boolean, val part: Int, val whole: String)

    private enum class Split { NONE, LEADING_TITLE, TRAILING_TITLE }

    private val separators = charArrayOf('/', '|', ',', '·', ':', '‧', '•', 'ㆍ')

    /** 세로줄을 잘못 읽은 글자 */
    private const val DIVIDERS = "1Il|ㅣ"

    private const val MAX_TITLE = 4
    private const val MAX_NAME = 4

    /** 앞뒤의 기호를 떼요(괄호는 남겨요). */
    fun clean(text: String): String = text
        .dropWhile { !isWordChar(it) && it !in "(（" }
        .dropLastWhile { !isWordChar(it) && it !in ")）" }

    private fun isWordChar(c: Char): Boolean = Dict.isHangul(c) || c in '0'..'9' || c in 'A'..'Z' || c in 'a'..'z'

    /** 붙은 직함을 떼지 않은 낱말들 */
    fun plain(row: CardRow): List<Word> = words(row, Split.NONE)

    /** 뒤에 붙은 직함을 뗀 낱말들 */
    fun of(row: CardRow): List<Word> = words(row, Split.TRAILING_TITLE)

    /** 나눌 수 있는 모든 방법(같은 결과는 한 번만) */
    fun variations(row: CardRow): List<List<Word>> =
        Split.entries.map { words(row, it) }.distinctBy { words -> words.map { it.text } }

    private fun words(row: CardRow, split: Split): List<Word> {
        var index = 0
        return row.tokens.flatMap { token ->
            clean(token.text).split(*separators).map(::withoutDivider).filter(String::isNotEmpty).flatMap { part ->
                val number = index++
                splitTitle(part, split).map { Word(it, token.box, Dict.isTitleToken(it), number, part) }
            }
        }
    }

    private fun withoutDivider(part: String): String {
        if (part.length == 1 && part in DIVIDERS) return ""
        val body = part.trim { it in DIVIDERS }
        return if (body != part && Dict.isAllHangul(body)) body else part
    }

    private fun splitTitle(part: String, split: Split): List<String> {
        if (split == Split.NONE || !Dict.isAllHangul(part) || Dict.isTitleToken(part)) return listOf(part)
        for (length in minOf(MAX_TITLE, part.length - 1) downTo 2) {
            if (part.length - length > MAX_NAME) continue
            val (head, tail) = when (split) {
                Split.LEADING_TITLE -> part.take(length) to part.drop(length)
                else -> part.dropLast(length) to part.takeLast(length)
            }
            if (Dict.isTitleToken(if (split == Split.LEADING_TITLE) head else tail)) return listOf(head, tail)
        }
        return listOf(part)
    }
}
