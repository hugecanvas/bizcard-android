package com.jplee.bizcard.parser

import com.jplee.bizcard.parser.ParserDictionaries as Dict

/*
 * 정규식 작성 규칙은 KoreanCardParser.kt 머리말과 같아요(ICU·OpenJDK 공통 문법만, RegexPortabilityTest가 검사).
 */

/** 영문 이름으로 보이는 글(v1.2). "Hong Gil-dong", "HONG, Gil Dong", "G. D. Hong", "John A. Smith" */
internal object EnglishNames {

    /**
     * @param usual 보통 쓰는 모양("John Smith", "Hong Gil-dong")인지
     * @param hasTitle 같은 행에 직함이 있는지
     */
    class Found(val text: String, val row: CardRow, val usual: Boolean, val hasTitle: Boolean)

    /** 첫 글자가 대문자인 낱말 하나("Gil-dong", "O'Neil", "A.", "SMITH,") */
    private val namePart = Regex("""[A-Z][A-Za-z]*(?:[-'’.][A-Za-z]+)*[.,]?""")
    private val usualName = Regex("""[A-Z][a-z]+(?:[-'][A-Za-z]+)?\s[A-Z][a-z]+(?:[-'][A-Za-z]+)?""")

    private val honorifics = setOf("mr", "ms", "mrs", "dr", "prof", "ph.d", "phd")

    /** 이름에 쓰지 않는 낱말(회사·업종·슬로건·주소·연락처 표지). 하나라도 있으면 이름으로 보지 않아요. */
    private val stopWords: Set<String> = (
        "office area sales general korea korean group metal solution solutions engineering technology technologies tech system " +
            "systems industry industrial industries international global trading trade company corporation corp co ltd inc llc " +
            "limited business service services marketing customer support team department division dept headquarters quarter " +
            "branch factory plant works tel fax mobile phone email mail home homepage page website web address add the and of " +
            "for with your our best better life world new energy power electric electrical electronics machine machinery " +
            "machines tool tools steel iron motor motors pump pumps valve valves chemical chemicals construction design art " +
            "studio research development institute laboratory lab quality certified management iso first smart green eco bio " +
            "medical hospital clinic university college school bank insurance securities finance financial capital investment " +
            "law firm tax accounting consulting logistics food foods coffee hotel tour travel media network networks software " +
            "digital data cloud security city republic south north east west building bldg tower floor road street avenue " +
            "seoul busan daegu incheon gwangju daejeon ulsan sejong gyeonggi jeju asia europe america product products project " +
            "shop store market center centre complex high top total auto automation control controls robot robotics " +
            "material materials parts supply equipment instrument instruments marine ship heavy light precision creative " +
            "innovation innovative future tomorrow today partner partners partnership member members since from to at by " +
            "is are all more only plus super grand royal golden gold silver happy good great value trust safety clean " +
            "water air gas oil fire door window house housing interior exterior furniture print printing packaging package " +
            "welding casting forging cutting coating paint plating bearing bolt bolts cable wire lighting lamp led semiconductor " +
            "display battery solar environment environmental engineers sale rental lease legal patent certified hand free " +
            "direct call name card business"
        ).split(' ').toSet()

    private val segmentBreaks = charArrayOf('|', '/', '·', '(', ')', ':', '•', 'ㆍ', '[', ']')

    fun find(rows: List<CardRow>): List<Found> = rows.filter { it.kind == LineKind.TEXT }.flatMap { row ->
        segments(row.text).mapNotNull { segment -> nameIn(segment, row) }
    }

    /** 한글과 구분 기호로 나눈 조각들 */
    private fun segments(text: String): List<String> {
        val latin = text.map { c -> if (Dict.isHangul(c) || HanjaHangul.isHanja(c)) '|' else c }.joinToString("")
        return latin.split(*segmentBreaks).map { it.trim() }.filter { it.length >= MIN_LENGTH }
    }

    private fun nameIn(segment: String, row: CardRow): Found? {
        val all = segment.split(' ').filter(String::isNotEmpty)
        val words = all.dropWhile(::isExtra).dropLastWhile(::isExtra)
        if (words.size !in 2..4 || words.any { !namePart.matches(it) }) return null
        val pieces = words.flatMap { it.lowercase().split('-', '.', ',', '\'', '’') }.filter(String::isNotEmpty)
        if (pieces.any { it in stopWords } || pieces.sumOf { it.length } < MIN_LENGTH || pieces.none { it.length >= 2 }) return null
        val text = words.joinToString(" ").trimEnd(',', '.')
        val hasTitle = Dict.KOREAN_TITLES.any { it in row.text.split(' ') } || all.any(Dict::isTitleToken)
        return Found(text, row, usualName.matches(text), hasTitle)
    }

    private fun isExtra(word: String): Boolean =
        Dict.isTitleToken(word) || word.lowercase().trimEnd('.', ',') in honorifics || word.none(Char::isLetter)

    private const val MIN_LENGTH = 4
}
