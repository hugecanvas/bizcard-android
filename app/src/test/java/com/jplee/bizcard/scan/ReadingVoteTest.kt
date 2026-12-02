package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.model.CardAnalysis
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.domain.model.ReviewField.COMPANY
import com.jplee.bizcard.domain.model.ReviewField.NAME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** 여러 번 읽은 결과의 투표. 가상 데이터만 써요. */
class ReadingVoteTest {

    private fun reading(
        name: String = "",
        company: String = "",
        unsure: Set<ReviewField> = emptySet(),
        review: CardReview = CardReview.NONE,
        fields: ParsedCardFields = ParsedCardFields(),
    ) = CardAnalysis(fields.copy(name = name, company = company), review, unsure)

    private val both = setOf(NAME, COMPANY)

    @Test
    fun `한자 줄에서 읽은 칸은 한국어로 다시 읽은 값으로 바꾸지 않아요`() {
        // 한국어 인식기는 한자 줄을 빠뜨려서, 다시 읽으면 엉뚱한 줄끼리 같아질 수 있어요(v1.3).
        val base = CardAnalysis(
            ParsedCardFields(name = "홍길", company = "(주)가상상사"),
            CardReview(fields = setOf(COMPANY)),
            rereadFields = setOf(NAME),
            keepFields = setOf(COMPANY),
        )
        val result = ReadingVote.merge(base, listOf(reading("홍길동", "품질최우선"), reading("홍길동", "품질최우선")))
        assertEquals("(주)가상상사", result.fields.company)
        assertEquals("이름은 그대로 투표해요", "홍길동", result.fields.name)
        assertEquals("한자에서 읽은 회사는 계속 확인이 필요해요", setOf(COMPANY), result.review.fields)
        assertEquals(listOf("품질최우선"), result.review.companyCandidates)
    }

    @Test
    fun `두 번 이상 같은 값을 쓰고 확인 표시를 하지 않아요`() {
        val result = ReadingVote.merge(
            reading("홍길", "가상전거", both),
            listOf(reading("홍길동", "가상전기"), reading("홍길동", "(주)가상전기")),
        )
        assertEquals("홍길동", result.fields.name)
        assertEquals("핵심 이름이 같으면 먼저 읽은 표기를 써요", "가상전기", result.fields.company)
        assertEquals(emptySet<ReviewField>(), result.review.fields)
        assertEquals(listOf("홍길"), result.review.nameCandidates)
        assertEquals(listOf("가상전거"), result.review.companyCandidates)
        assertEquals(emptySet<ReviewField>(), result.rereadFields)
    }

    @Test
    fun `모두 다르면 기본 읽기 값을 두고 확인을 부탁해요`() {
        val result = ReadingVote.merge(
            reading("홍길동", "가상전기", both),
            listOf(reading("홍길농", "가상전거"), reading("흥길동", "가상천기")),
        )
        assertEquals("홍길동", result.fields.name)
        assertEquals("가상전기", result.fields.company)
        assertEquals(both, result.review.fields)
        assertEquals(listOf("홍길농", "흥길동"), result.review.nameCandidates)
        assertEquals(listOf("가상전거", "가상천기"), result.review.companyCandidates)
    }

    @Test
    fun `기본 읽기가 비어 있어도 한 번만 나온 값으로 채우지 않고 후보로 남겨요`() {
        val result = ReadingVote.merge(reading("", "가상전기", setOf(NAME)), listOf(reading("고객님", "가상전기"), reading("", "가상전기")))
        assertEquals("", result.fields.name)
        assertEquals(setOf(NAME), result.review.fields)
        assertEquals(listOf("고객님"), result.review.nameCandidates)
    }

    @Test
    fun `확실하던 칸은 다시 읽은 값이 달라도 확인을 부탁하지 않아요`() {
        val result = ReadingVote.merge(reading("홍길동", "가상전기", setOf(COMPANY)), listOf(reading("홍길농", "가상전기"), reading("", "가상전기")))
        assertEquals("홍길동", result.fields.name)
        assertEquals(emptySet<ReviewField>(), result.review.fields)
    }

    @Test
    fun `다시 읽지 못했으면 확실하지 않은 칸을 모두 확인해 달라고 해요`() {
        val base = reading("홍길동", "가상전기", setOf(COMPANY), CardReview(setOf(NAME), listOf("홍길농")))
        val result = ReadingVote.merge(base, emptyList())
        assertEquals(base.fields, result.fields)
        assertEquals(CardReview(both, listOf("홍길농")), result.review)
        assertEquals(emptySet<ReviewField>(), result.rereadFields)
    }

    @Test
    fun `다시 읽어도 알 수 없는 것은 값이 같아도 확인이 필요해요`() {
        val ambiguous = CardReview(setOf(NAME), listOf("박선전"))
        val english = ParsedCardFields(nameEn = "Sun Jun Park")
        val result = ReadingVote.merge(
            reading("박선준", "가상전거", setOf(COMPANY), ambiguous, english),
            listOf(reading("박선준", "가상전기", review = ambiguous), reading("박선준", "가상전기", review = ambiguous)),
        )
        assertEquals("박선준", result.fields.name)
        assertEquals("Sun Jun Park", result.fields.nameEn)
        assertEquals("가상전기", result.fields.company)
        assertEquals(setOf(NAME), result.review.fields)
        assertEquals(listOf("박선전"), result.review.nameCandidates)
    }

    @Test
    fun `연락처와 주소는 기본 읽기 값이고 빈 부서·직함은 이름을 가져온 읽기에서 채워요`() {
        val base = ParsedCardFields(mobile = "010-0000-1234", address = "서울특별시 중구 세종대로 110", department = "영업팀")
        val other = ParsedCardFields(mobile = "010-0000-9999", address = "다른 주소", department = "영업림", jobTitle = "과장")
        val result = ReadingVote.merge(
            reading("", "", both, fields = base),
            listOf(reading("홍길동", "가상전기", fields = other), reading("홍길동", "가상전기", fields = other)),
        )
        assertEquals(base.copy(name = "홍길동", company = "가상전기", jobTitle = "과장"), result.fields)
    }

    @Test
    fun `후보는 같은 값을 빼고 정해진 수까지만 남겨요`() {
        val many = CardReview(companyCandidates = listOf("(주)가상전기", "나", "누리1", "누리2", "누리3", "누리4"))
        val result = ReadingVote.merge(reading("홍길동", "가상전기", setOf(COMPANY), many), listOf(reading("홍길동", "가상전거")))
        assertEquals(CardReview.MAX_CANDIDATES, result.review.companyCandidates.size)
        assertEquals("가상전거", result.review.companyCandidates.first())
        assertEquals(emptyList<String>(), result.review.companyCandidates.filter { "가상전기" in it })
    }

    @Test
    fun `다시 읽는 크기는 기본 읽기와 늘 달라요`() {
        assertEquals(1400 to 1500, RereadVariant.NARROW.size(2000, 1500))
        assertEquals(1400 to 1050, RereadVariant.RESIZED.size(2000, 1500))
        assertEquals(1050 to 1400, RereadVariant.RESIZED.size(1500, 2000))
        for (size in listOf(400 to 300, 1000 to 800, 1400 to 1000, 1539 to 900, 1541 to 900, 2048 to 1536)) {
            for (variant in RereadVariant.entries) {
                val (width, height) = variant.size(size.first, size.second)
                assertNotEquals("$variant $size", size, width to height)
                assertEquals("$variant $size", true, maxOf(width, height) <= 2200)
            }
        }
        assertEquals("작은 사진은 키워 읽어요", 1400 to 1120, RereadVariant.RESIZED.size(1000, 800))
    }
}
