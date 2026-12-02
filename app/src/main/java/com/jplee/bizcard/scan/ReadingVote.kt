package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CompanyNames
import com.jplee.bizcard.domain.model.CardAnalysis
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ReviewField
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 같은 사진을 한국어로 다시 읽는 방법(v1.2).
 * ML Kit는 글자 크기와 자간이 조금만 달라져도 다르게 읽을 때가 있어서, 크기를 바꿔 읽은 값과 비교해요.
 * 한 가지 방법으로 바꿔 쓰면 맞던 값이 틀려지기도 해서, 두 번 이상 같은 값만 써요([ReadingVote]).
 */
internal enum class RereadVariant {
    /** 가로만 70%로 좁혀요. 자간을 넓게 띄운 이름이 덜 갈려요. */
    NARROW {
        override fun size(width: Int, height: Int) = (width * 0.7).roundToInt() to height
    },

    /** 긴 변을 1400px로 줄여요. 이미 작은 사진은 기본 읽기와 같아지지 않게 키워요. */
    RESIZED {
        override fun size(width: Int, height: Int): Pair<Int, Int> {
            val longSide = max(1, max(width, height))
            val scale = if (longSide >= RESIZED_LONG_SIDE * 1.1) RESIZED_LONG_SIDE.toDouble() / longSide else ENLARGE
            return (width * scale).roundToInt() to (height * scale).roundToInt()
        }
    }, ;

    /** 다시 읽을 비트맵의 크기(너비, 높이) */
    abstract fun size(width: Int, height: Int): Pair<Int, Int>

    private companion object {
        const val RESIZED_LONG_SIDE = 1400
        const val ENLARGE = 1.4
    }
}

/** 같은 사진을 여러 방법으로 읽은 결과에서 이름과 회사를 정해요(v1.2, 순수 Kotlin → JVM 단위 테스트 대상). */
internal object ReadingVote {

    /**
     * 두 번 이상 똑같이 나온 이름·회사를 쓰고, 그런 값이 없으면 기본 읽기 값을 그대로 써요.
     * 기본 읽기가 비어 있어도 한 번만 나온 값으로 채우지 않고 후보로만 남겨요(사람 이름이 없는 명함에 엉뚱한 이름이 생겨요).
     * 연락처와 주소는 늘 기본 읽기 값이에요. 비어 있는 부서·직함은 이름을 가져온 읽기에서 채워요.
     *
     * 확실하지 않던 칸은 두 번 이상 같으면 믿고, 아니면 [CardReview.fields]에 넣어 사용자에게 확인을 부탁해요.
     * 다르게 읽은 값은 다른 후보로 남겨요.
     *
     * @param base 기본 읽기
     * @param others 다른 방법으로 다시 읽은 결과. 비어 있으면(다시 읽지 못함) 확실하지 않은 칸을 모두 확인이 필요한 것으로 봐요.
     */
    fun merge(base: CardAnalysis, others: List<CardAnalysis>): CardAnalysis {
        if (others.isEmpty()) {
            return base.copy(review = base.review.copy(fields = base.review.fields + base.rereadFields), rereadFields = emptySet())
        }
        val readings = listOf(base) + others
        // 한자 줄에서 읽은 칸은 한국어로 다시 읽은 값으로 바꾸지 않아요(v1.3, [CardAnalysis.keepFields]).
        val name = if (ReviewField.NAME in base.keepFields) Choice(base.fields.name, 1, base) else choose(readings, ::nameKey) { it.fields.name }
        val company = if (ReviewField.COMPANY in base.keepFields) {
            Choice(base.fields.company, 1, base)
        } else {
            choose(readings, CompanyNames::key) { it.fields.company }
        }
        val named = name.reading
        val needed = mutableSetOf<ReviewField>()
        // 여러 이름으로 읽히는 영문처럼 다시 읽어도 알 수 없는 것은 그대로 확인이 필요해요.
        needed += named.review.fields
        needed += base.review.fields.filter { it in base.keepFields }
        if (ReviewField.NAME in base.rereadFields && name.votes < 2) needed += ReviewField.NAME
        if (ReviewField.COMPANY in base.rereadFields && company.votes < 2) needed += ReviewField.COMPANY
        return CardAnalysis(
            fields = base.fields.copy(
                name = name.value,
                nameEn = named.fields.nameEn.ifBlank { readings.firstNotNullOfOrNull { it.fields.nameEn.ifBlank { null } }.orEmpty() },
                company = company.value,
                department = base.fields.department.ifBlank { named.fields.department },
                jobTitle = base.fields.jobTitle.ifBlank { named.fields.jobTitle },
            ),
            review = CardReview(
                fields = needed,
                nameCandidates = candidates(
                    name.value, readings.map { it.fields.name } + readings.flatMap { it.review.nameCandidates }, ::nameKey,
                ),
                companyCandidates = candidates(
                    company.value, readings.map { it.fields.company } + readings.flatMap { it.review.companyCandidates },
                    CompanyNames::key,
                ),
            ),
        )
    }

    private class Choice(val value: String, val votes: Int, val reading: CardAnalysis)

    private fun choose(readings: List<CardAnalysis>, key: (String) -> String, value: (CardAnalysis) -> String): Choice {
        val groups = readings.filter { key(value(it)).length >= 2 }.groupBy { key(value(it)) }.values.sortedByDescending { it.size }
        val agreed = groups.firstOrNull()?.takeIf { top -> top.size >= 2 && groups.none { it !== top && it.size == top.size } }
        val chosen = agreed?.first() ?: readings.first()
        return Choice(value(chosen), agreed?.size ?: 1, chosen)
    }

    private fun nameKey(name: String): String = name.filterNot(Char::isWhitespace).lowercase()

    private fun candidates(value: String, others: List<String>, key: (String) -> String): List<String> {
        val seen = mutableSetOf(key(value))
        return others.filter { it.isNotBlank() && seen.add(key(it)) }.take(CardReview.MAX_CANDIDATES)
    }
}
