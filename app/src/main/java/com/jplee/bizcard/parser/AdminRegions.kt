package com.jplee.bizcard.parser

/**
 * 국내 행정구역 사전(시도·시군구·일반구, v1.1). 순수 Kotlin이에요: Java 리소스
 * `com/jplee/bizcard/parser/admin_regions.tsv`를 읽어서 JVM 단위 테스트와 기기에서 같게 동작해요.
 * 출처·기준일·형식은 그 파일 머리에 적어 두었어요.
 *
 * 주소 후보([AddressReading])가 시도·시군구 이름을 검증하고, 한 글자 오인식을 사전 이름으로 바로잡을 때 써요.
 * 옛 이름(강원도, 경상북도 군위군, 인천 중구 등)도 같이 받아요: 명함에는 바뀌기 전 주소가 오래 남아요.
 */
internal object AdminRegions {

    private const val RESOURCE = "/com/jplee/bizcard/parser/admin_regions.tsv"

    /** 시도 이름 끝말. 긴 것부터 봐요(강원특별자치도는 '도'가 아니라 '특별자치도'). */
    val SIDO_SUFFIXES: List<String> = listOf("통합특별시", "특별자치시", "특별자치도", "특별시", "광역시", "직할시", "도")

    /** 시군구 이름 끝말 */
    const val SIGUNGU_SUFFIXES = "시군구"

    /**
     * 시도 하나. [names]의 첫 이름이 정식 이름이고, 나머지는 줄임말·옛 이름이에요(서울, 서울시, 강원도 …).
     * [currentName]은 지금 시도 이름이에요(옛 시도인 광주광역시·전라남도는 전남광주통합특별시).
     */
    class Sido(val names: List<String>, val currentName: String) {
        val official: String get() = names.first()
        val isOld: Boolean get() = currentName != official
        override fun toString(): String = official
    }

    /** 시군구 하나. 일반구면 [city]가 소속 시 이름이에요(성남시 분당구). [old]는 옛 이름(O·W 줄)이에요. */
    class Sigungu(val name: String, val sido: Sido, val city: String?, val old: Boolean) {
        override fun toString(): String = listOfNotNull(sido.official, city, name).joinToString(" ")
    }

    private class Table(
        val sidos: List<Sido>,
        val sidoByName: Map<String, Sido>,
        val sigunguByName: Map<String, List<Sigungu>>,
        /** 낱말 경계를 찾을 때 쓰는 이름(3글자 이상 시도 이름, 모든 시군구·일반구 이름)을 첫 글자로 묶었어요. */
        val namesByFirst: Map<Char, List<String>>,
        val shortAliases: List<String>,
        /** (시도, 시 이름) → 일반구 이름들 */
        val gusByCity: Map<Pair<Sido, String>, List<String>>,
        val sigunguCount: Int,
        val oldSigunguCount: Int,
        val guCount: Int,
        val asOf: String,
    )

    private val table: Table by lazy(::load)

    /** 사전 기준일(파일 머리의 "기준일:"). 리소스를 읽지 못하면 "". */
    val asOf: String get() = table.asOf

    /** 시도 수(옛 시도 포함) */
    val sidoCount: Int get() = table.sidos.size

    /** 지금 시도 수 */
    val currentSidoCount: Int get() = table.sidos.count { !it.isOld }

    /** 시군구 수(G 줄, 지금 이름. 같은 이름도 시도마다 따로 셈) */
    val sigunguCount: Int get() = table.sigunguCount

    /** 옛 시군구 수(O 줄) */
    val oldSigunguCount: Int get() = table.oldSigunguCount

    /** 일반구 수(U 줄) */
    val guCount: Int get() = table.guCount

    val sidos: List<Sido> get() = table.sidos

    /** 시도 이름(정식·줄임말·옛 이름)이면 그 시도 */
    fun sido(name: String): Sido? = table.sidoByName[name]

    /** 시군구·일반구 이름이면 그 이름을 쓰는 모든 곳(중구는 여러 시도에 있어요) */
    fun sigungu(name: String): List<Sigungu> = table.sigunguByName[name].orEmpty()

    /** 일반구가 있는 시인지(성남시, 수원시 …) */
    fun hasGu(city: Sigungu): Boolean = guNames(city).isNotEmpty()

    /** [city]의 일반구 이름들(없어진 일반구 포함). 일반구가 없으면 빈 목록 */
    fun guNames(city: Sigungu): List<String> =
        if (city.city == null) table.gusByCity[city.sido to city.name].orEmpty() else emptyList()

    /** 사전에 있는 이름(시도·시군구·일반구)인지 */
    fun isName(name: String): Boolean = name in table.sidoByName || name in table.sigunguByName

    /** 두 글자 시도 줄임말(서울, 부산, 경기, 충북 …) */
    val shortAliases: List<String> get() = table.shortAliases

    /** 시도 이름 끝말(특별시·광역시 …). 없으면 null */
    fun sidoSuffix(name: String): String? = SIDO_SUFFIXES.firstOrNull { name.endsWith(it) && name.length > it.length }

    /** 이름 끝말: 시도 끝말이 있으면 그것, 아니면 마지막 글자가 시·군·구일 때 그 글자 */
    fun suffixOf(name: String): String? =
        sidoSuffix(name) ?: name.lastOrNull()?.takeIf { it in SIGUNGU_SUFFIXES && name.length >= 2 }?.toString()

    /**
     * [name]과 끝말이 같고 앞부분 길이가 같으며 앞부분이 꼭 한 글자만 다른 사전 이름들(오인식 바로잡기 후보).
     * 앞부분이 두 글자 이상일 때만 찾아요(한 글자 앞부분은 한 글자만 달라도 완전히 다른 이름이에요: 중구·남구).
     */
    fun oneOffNames(name: String): List<String> {
        val suffix = suffixOf(name) ?: return emptyList()
        val prefix = name.dropLast(suffix.length)
        if (prefix.length < 2) return emptyList()
        return (table.sidoByName.keys + table.sigunguByName.keys).filter { n ->
            n != name && suffixOf(n) == suffix && n.length == name.length &&
                n.indices.count { n[it] != name[it] } == 1
        }
    }

    /**
     * [text]의 [pos]부터 시작하는 사전 이름의 길이(가장 긴 것). 없으면 0.
     * 두 글자 시도 줄임말은 바로 뒤에 다른 사전 이름이 올 때만 받아요(서울강남구 → 서울 | 강남구, 서울페라는 나누지 않음).
     * 이름 바로 뒤가 '로'·'길'이면 도로 이름의 일부라 받지 않아요(남구로, 중구로).
     */
    fun leadingNameLength(text: String, pos: Int): Int {
        fullNameLength(text, pos).takeIf { it > 0 }?.let { return it }
        for (alias in table.shortAliases) {
            if (text.startsWith(alias, pos) && fullNameLength(text, pos + alias.length) > 0) return alias.length
        }
        return 0
    }

    /** [piece]가 사전 이름이 아니면서 3글자 이상 사전 이름으로 끝나면 그 이름의 길이(경기저성남시 → 3). 없으면 0. */
    fun trailingNameLength(piece: String): Int {
        if (isName(piece)) return 0
        var best = 0
        for (names in table.namesByFirst.values) {
            for (n in names) if (n.length in 3 until piece.length && n.length > best && piece.endsWith(n)) best = n.length
        }
        return best
    }

    /** [text]의 [pos]부터 시작하는 사전 이름의 길이(가장 긴 것, 두 글자 시도 줄임말은 빼요). 없으면 0. */
    fun fullNameLength(text: String, pos: Int): Int {
        if (pos >= text.length) return 0
        var best = 0
        for (n in table.namesByFirst[text[pos]].orEmpty()) {
            if (n.length <= best || !text.startsWith(n, pos)) continue
            val after = text.getOrNull(pos + n.length)
            if (after == '로' || after == '길') continue
            best = n.length
        }
        return best
    }

    private fun load(): Table {
        val empty = Table(emptyList(), emptyMap(), emptyMap(), emptyMap(), emptyList(), emptyMap(), 0, 0, 0, "")
        val stream = try {
            AdminRegions::class.java.getResourceAsStream(RESOURCE)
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
        var asOf = ""
        val sidos = mutableListOf<Sido>()
        val sidoByName = LinkedHashMap<String, Sido>()
        val byOfficial = HashMap<String, Sido>()
        val rows = mutableListOf<List<String>>()
        for (line in lines) {
            if (line.startsWith("#")) {
                if (asOf.isEmpty() && line.startsWith("# 기준일: ")) asOf = line.removePrefix("# 기준일: ").trim()
                continue
            }
            val cols = line.split('\t')
            if (cols.size < 3 || cols[0].isEmpty()) continue
            if (cols[0] == "S") {
                val official = cols[1]
                val others = cols[2].split(' ').filter(String::isNotBlank)
                val current = cols.getOrNull(3)?.takeIf { it.startsWith("옛:") }?.removePrefix("옛:") ?: official
                val sido = Sido(listOf(official) + others, current)
                sidos += sido
                byOfficial[official] = sido
                for (n in sido.names) sidoByName.putIfAbsent(n, sido)
            } else {
                rows += cols
            }
        }
        val sigungu = LinkedHashMap<String, MutableList<Sigungu>>()
        var current = 0
        var old = 0
        var gu = 0
        for (cols in rows) {
            val sido = byOfficial[cols[1]] ?: continue
            when (cols[0]) {
                "G", "O" -> for (n in cols[2].split(' ').filter(String::isNotBlank)) {
                    sigungu.getOrPut(n) { mutableListOf() } += Sigungu(n, sido, null, old = cols[0] == "O")
                    if (cols[0] == "G") current++ else old++
                }
                "U", "W" -> if (cols.size >= 4) {
                    for (n in cols[3].split(' ').filter(String::isNotBlank)) {
                        sigungu.getOrPut(n) { mutableListOf() } += Sigungu(n, sido, cols[2], old = cols[0] == "W")
                        if (cols[0] == "U") gu++
                    }
                }
            }
        }
        val names = (sidoByName.keys.filter { it.length >= 3 } + sigungu.keys).distinct()
        return Table(
            sidos = sidos,
            sidoByName = sidoByName,
            sigunguByName = sigungu,
            namesByFirst = names.groupBy { it[0] },
            shortAliases = sidoByName.keys.filter { it.length == 2 },
            gusByCity = sigungu.values.flatten().filter { it.city != null }.groupBy({ it.sido to it.city!! }, { it.name }),
            sigunguCount = current,
            oldSigunguCount = old,
            guCount = gu,
            asOf = asOf,
        )
    }
}
