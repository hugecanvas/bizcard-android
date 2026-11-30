package com.jplee.bizcard.parser

/**
 * 시도·시군구의 한국 한자 표기(v1.1). 순수 Kotlin이에요: Java 리소스
 * `com/jplee/bizcard/parser/admin_regions_hanja.tsv`를 읽어서 JVM 단위 테스트와 기기에서 같게 동작해요.
 *
 * 한자로 읽은 지역 이름은 독음이 아니라 한자끼리 비교해요. 독음만 보면 다른 한자가 같은 이름으로 읽혀 틀린 지역이 되기 때문이에요
 * (九路區 → 구로구, 실제 구로구는 九老區. 廣州市 경기도 광주시와 光州市 광주광역시).
 * 간체자·중국 번체·일본 신자체는 같은 글자로 봐요(区 = 區, 镇 = 鎭).
 */
internal object RegionHanja {

    private const val RESOURCE = "/com/jplee/bizcard/parser/admin_regions_hanja.tsv"

    private class Table(
        val sido: Map<String, List<String>>,
        val sigungu: Map<String, List<String>>,
        /** 다른 꼴 → 표기에 쓴 글자 */
        val standard: Map<Char, Char>,
    )

    private val table: Table by lazy(::load)

    /** 한자 표기를 아는 시도 이름(정식·줄임말·옛 이름) */
    val sidoNames: Set<String> get() = table.sido.keys

    /** 한자 표기를 아는 시군구·일반구 이름 */
    val sigunguNames: Set<String> get() = table.sigungu.keys

    /** 시도 이름의 한자 표기(없으면 빈 목록) */
    fun sidoForms(name: String): List<String> = table.sido[name].orEmpty()

    /** 시군구·일반구 이름의 한자 표기(없으면 빈 목록. 고성군처럼 여러 개일 수 있어요) */
    fun sigunguForms(name: String): List<String> = table.sigungu[name].orEmpty()

    /** 같은 글자의 다른 꼴을 표기에 쓴 글자로 바꿔요. 지명에 쓰지 않는 글자는 그대로예요. */
    fun standard(c: Char): Char = table.standard[c] ?: c

    /**
     * 읽은 글자 [src]가 이름 [name]의 한자 표기 [form]과 몇 자리 다른지. 길이가 다르면 null.
     * 한자 자리는 한자끼리 비교하고(다른 꼴은 같은 글자), 한글로 읽은 자리는 이름의 한글과 비교해요(강南區, 서울特別市).
     */
    fun difference(src: String, form: String, name: String): Int? {
        if (src.length != form.length || name.length != form.length) return null
        return src.indices.count { i -> !same(src[i], form, name, i) }
    }

    /** [difference]가 한 자리일 때 그 자리. 아니면 null */
    fun onlyDifference(src: String, form: String, name: String): Int? {
        if (difference(src, form, name) != 1) return null
        return src.indices.first { i -> !same(src[i], form, name, i) }
    }

    /**
     * [src]에 한 글자를 더하거나 빼면 [form]이 되는지(인식기가 글자를 빠뜨리거나 끼워 넣은 경우: 海區 → 鎭海區, 忠清请南道 → 忠淸南道).
     * 끝 글자(행정 단위)는 빠지거나 바뀌지 않아야 해요.
     */
    fun isOneLetterMissingOrAdded(src: String, form: String, name: String): Boolean {
        if (name.length != form.length || src.isEmpty() || !same(src.last(), form, name, form.lastIndex)) return false
        return when (src.length) {
            form.length - 1 -> form.indices.any { skip -> src.indices.all { i -> same(src[i], form, name, if (i < skip) i else i + 1) } }
            form.length + 1 -> src.indices.any { skip -> form.indices.all { i -> same(src[if (i < skip) i else i + 1], form, name, i) } }
            else -> false
        }
    }

    private fun same(read: Char, form: String, name: String, i: Int): Boolean =
        if (HanjaHangul.isHanja(read)) standard(read) == form[i] else read == name[i]

    private fun load(): Table {
        val empty = Table(emptyMap(), emptyMap(), emptyMap())
        val stream = try {
            RegionHanja::class.java.getResourceAsStream(RESOURCE)
        } catch (e: Exception) {
            null
        } ?: return empty
        return try {
            stream.bufferedReader(Charsets.UTF_8).use { parse(it.readLines()) }
        } catch (e: Exception) {
            empty
        }
    }

    private fun parse(lines: List<String>): Table {
        val sido = LinkedHashMap<String, MutableList<String>>()
        val sigungu = LinkedHashMap<String, MutableList<String>>()
        val standard = HashMap<Char, Char>()
        for (line in lines) {
            val cols = line.split('\t')
            if (line.startsWith("#") || cols.size < 2) continue
            when (cols[0]) {
                "S", "G" -> for (pair in cols[1].split(' ')) {
                    val colon = pair.indexOf(':')
                    if (colon <= 0) continue
                    val names = if (cols[0] == "S") sido else sigungu
                    names.getOrPut(pair.substring(0, colon)) { mutableListOf() } += pair.substring(colon + 1)
                }
                "V" -> for (c in cols[1].drop(1)) standard[c] = cols[1][0]
            }
        }
        return Table(sido, sigungu, standard)
    }
}
