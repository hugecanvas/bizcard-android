package com.jplee.bizcard.parser

import java.util.concurrent.ConcurrentHashMap

/**
 * 전국 법정동(읍·면·동·가·리) 목록(v1.1). 순수 Kotlin이에요: Java 리소스
 * `com/jplee/bizcard/parser/legal_dongs.tsv`(행정표준코드관리시스템 공식 자료, 없어진 이름 포함)를 읽어서
 * JVM 단위 테스트와 기기에서 같게 동작해요. 출처·기준일·형식은 그 파일 머리에 적어 두었어요.
 *
 * 한자 주소의 동 이름을 검증해요. 인식기가 비슷한 한자로 잘못 읽으면(論峴洞 → 論幌洞) 있지도 않은 동(논황동)이 되는데,
 * 그 시군구의 실제 이름과 대조하면 걸러지거나 하나뿐인 실제 이름(논현동)으로 바로잡을 수 있어요.
 */
internal object LegalDongs {

    private const val RESOURCE = "/com/jplee/bizcard/parser/legal_dongs.tsv"

    /**
     * 시군구 하나의 읍면동 이름 → 그 안의 리.
     * @param current 지금 이름
     * @param all 지금 이름과 없어진 이름. 명함에 남은 옛 주소는 이 이름과 꼭 같을 때만 받아요.
     */
    class Areas(val current: Map<String, Set<String>>, val all: Map<String, Set<String>>) {

        /** [area]의 리(없어진 리 포함) */
        fun villages(area: String): Set<String> = all[area].orEmpty()

        companion object {
            val NONE = Areas(emptyMap(), emptyMap())

            /** 여러 곳을 합쳐요(같은 이름의 리는 모아요). */
            fun merge(list: List<Areas>): Areas = list.singleOrNull() ?: Areas(join(list.map { it.current }), join(list.map { it.all }))

            private fun join(maps: List<Map<String, Set<String>>>): Map<String, Set<String>> =
                maps.flatMap { it.entries }.groupBy({ it.key }, { it.value }).mapValues { it.value.flatten().toSet() }
        }
    }

    /** [lines]: "시도\t시군구[ 일반구]" → "지금 이름들\t없어진 이름들"(나눠 읽기 전 글자) */
    private class Table(val lines: Map<String, String>, val asOf: String)

    private val table: Table by lazy(::load)

    /** 시군구마다 처음 쓸 때 나눠 읽은 목록 */
    private val parsed = ConcurrentHashMap<String, Areas>()

    /** 목록 기준일. 리소스를 읽지 못하면 "". */
    val asOf: String get() = table.asOf

    /** 목록에 든 시군구(일반구는 따로 셈) 수 */
    val regionCount: Int get() = table.lines.size

    /** "시도\t시군구[ 일반구]" 이름들 */
    val regionKeys: Set<String> get() = table.lines.keys

    /**
     * 시군구의 읍면동과 리. 없으면 [Areas.NONE]이에요.
     * @param sido 지금 시도 정식 이름([AdminRegions.Sido.currentName])
     * @param region 시군구 이름, 일반구면 "성남시 분당구". 세종은 ""
     */
    fun areas(sido: String, region: String): Areas {
        val key = "$sido\t$region"
        val line = table.lines[key] ?: return Areas.NONE
        return parsed.getOrPut(key) {
            val (current, old) = line.split('\t').let { parse(it[0]) to parse(it.getOrElse(1) { "" }) }
            Areas(current, Areas.merge(listOf(Areas(current, current), Areas(old, old))).all)
        }
    }

    private fun parse(names: String): Map<String, Set<String>> = names.split(' ').filter(String::isNotEmpty).associate { item ->
        val colon = item.indexOf(':')
        if (colon < 0) item to emptySet() else item.substring(0, colon) to item.substring(colon + 1).split(',').toSet()
    }

    private fun load(): Table {
        val empty = Table(emptyMap(), "")
        val stream = try {
            LegalDongs::class.java.getResourceAsStream(RESOURCE)
        } catch (e: Exception) {
            null
        } ?: return empty
        return try {
            val lines = HashMap<String, String>()
            var asOf = ""
            stream.bufferedReader(Charsets.UTF_8).useLines { all ->
                for (line in all) {
                    if (line.startsWith("#")) {
                        if (asOf.isEmpty() && line.startsWith("# 기준일: ")) asOf = line.removePrefix("# 기준일: ").trim()
                        continue
                    }
                    val end = line.indexOf('\t', line.indexOf('\t') + 1)
                    if (end > 0) lines[line.substring(0, end)] = line.substring(end + 1)
                }
            }
            Table(lines, asOf)
        } catch (e: Exception) {
            empty
        }
    }
}
