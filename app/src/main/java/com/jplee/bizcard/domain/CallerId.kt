package com.jplee.bizcard.domain

/** 전화가 올 때 필요한 값만 조회한다. 메모, 원문과 사진은 읽지 않는다. */
data class CallerCard(
    val id: Long,
    val name: String,
    val nameEn: String,
    val company: String,
    val jobTitle: String,
    val mobile: String,
    val phone: String,
)

internal data class CallerLabel(val id: Long, val title: String, val subtitle: String)

internal object CallerId {
    private val separators = Regex("""[\s().-]""")
    private val valid = Regex("""\+?[0-9]{8,15}""")
    private val space = Regex("""\s+""")

    /** 내선, 후속 다이얼, 여러 번호가 섞인 값은 다른 사람을 표시할 수 있으므로 제외한다. */
    fun key(number: String?): String? {
        if (number == null || number.length > 64) return null
        val compact = number.replace(separators, "")
        if (!valid.matches(compact)) return null
        val digits = compact.removePrefix("+")
        return when {
            digits.startsWith("82") && digits.length >= 10 -> {
                val local = "0" + digits.drop(2).removePrefix("0")
                local.takeIf { it.length in 9..11 && !it.startsWith("00") }
            }
            compact.startsWith("+") -> compact.takeUnless { it.startsWith("+0") }
            else -> digits
        }
    }

    suspend fun lookup(
        number: String?,
        candidates: suspend (String) -> List<CallerCard>,
    ): CallerLabel? {
        val target = key(number) ?: return null
        // SQL은 국제 표기에 공통인 뒷자리로 범위만 줄인다. 최종 판정은 전체 번호로 한다.
        val card = candidates(target.takeLast(8)).singleOrNull {
            target == key(it.mobile) || target == key(it.phone)
        } ?: return null
        val person = card.name.clean().ifEmpty { card.nameEn.clean() }
        val company = card.company.clean()
        val title = person.ifEmpty { company }.ifEmpty { return null }
        val subtitle = listOf(company, card.jobTitle.clean())
            .filter { it.isNotEmpty() && it != title }.distinct().joinToString(" · ")
        return CallerLabel(card.id, title, subtitle)
    }

    private fun String.clean() = trim().replace(space, " ").take(80)
}
