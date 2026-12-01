package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.RecheckState
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.domain.model.SuggestedField
import com.jplee.bizcard.scan.CardRechecker.Outcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 저장된 명함 다시 확인. 가상 데이터만 써요. */
@OptIn(ExperimentalCoroutinesApi::class)
class CardRecheckerTest {

    // ---------- 제안 규칙 ----------

    private val saved = BusinessCard(
        id = 1, name = "홍길", company = "가상전거", mobile = "010-0000-1234", memo = "메모", favorite = true, imagePath = "/data/cards/1.jpg",
    )

    @Test
    fun `확실하게 읽은 다른 이름과 회사를 제안해요`() {
        val changes = RecheckRules.changes(saved, ParsedCardFields(name = "홍길동", company = "(주)가상전기"), CardReview.NONE)
        assertEquals(mapOf(SuggestedField.NAME to "홍길동", SuggestedField.COMPANY to "(주)가상전기"), changes)
    }

    @Test
    fun `확실하지 않은 값은 비어 있는 칸에만 제안해요`() {
        val unsure = CardReview(setOf(ReviewField.NAME, ReviewField.COMPANY))
        val read = ParsedCardFields(name = "홍길동", company = "가상전기")
        assertEquals(emptyMap<SuggestedField, String>(), RecheckRules.changes(saved, read, unsure))
        assertEquals(
            mapOf(SuggestedField.NAME to "홍길동", SuggestedField.COMPANY to "가상전기"),
            RecheckRules.changes(saved.copy(name = "", company = ""), read, unsure),
        )
    }

    @Test
    fun `표기만 다른 값은 제안하지 않아요`() {
        val card = saved.copy(name = "Hong Gildong", company = "주식회사 가상전기")
        val read = ParsedCardFields(name = "HONG GILDONG", company = "(주)가상 전기")
        assertEquals(emptyMap<SuggestedField, String>(), RecheckRules.changes(card, read, CardReview.NONE))
    }

    @Test
    fun `영문 이름을 한글로 바꾸는 제안은 확실하지 않아도 보여 줘요`() {
        val changes = RecheckRules.changes(
            saved.copy(name = "Sun Jun Park"),
            ParsedCardFields(name = "박선준", nameEn = "Sun Jun Park"),
            CardReview(setOf(ReviewField.NAME), listOf("박순준")),
        )
        assertEquals(mapOf(SuggestedField.NAME to "박선준", SuggestedField.NAME_EN to "Sun Jun Park"), changes)
    }

    @Test
    fun `전화번호는 비어 있는 칸만 채우고 다른 칸에 있는 번호는 제안하지 않아요`() {
        val read = ParsedCardFields(mobile = "010-0000-1234", phone = "02-0000-5678", fax = "02-0000-5679")
        assertEquals(
            mapOf(
                SuggestedField.MOBILE to "010-0000-1234", SuggestedField.PHONE to "02-0000-5678",
                SuggestedField.FAX to "02-0000-5679",
            ),
            RecheckRules.changes(saved.copy(mobile = ""), read, CardReview.NONE),
        )
        // 1.1이 유선 칸에 넣은 휴대폰 번호
        val old = saved.copy(mobile = "", phone = "+82 10 0000 1234")
        assertEquals(mapOf(SuggestedField.FAX to "02-0000-5679"), RecheckRules.changes(old, read, CardReview.NONE))
        // 이미 있는 번호와 다르게 읽어도 바꾸지 않아요.
        val full = saved.copy(mobile = "010-0000-9999", phone = "02-0000-9999", fax = "02-0000-9998")
        assertEquals(emptyMap<SuggestedField, String>(), RecheckRules.changes(full, read, CardReview.NONE))
    }

    @Test
    fun `영문 이름·부서·직함·주소는 빈칸만 채우고 값을 지우거나 메일을 바꾸지 않아요`() {
        val card = saved.copy(department = "영업팀", address = "서울특별시 중구 세종대로 110")
        val read = ParsedCardFields(
            nameEn = "Hong Gildong", department = "영업림", jobTitle = "과장", address = "다른 주소",
            mobile = "010-0000-9999", email = "new@example.com",
        )
        assertEquals(
            mapOf(SuggestedField.NAME_EN to "Hong Gildong", SuggestedField.JOB_TITLE to "과장"),
            RecheckRules.changes(card, read, CardReview.NONE),
        )
    }

    // ---------- 진행 ----------

    private fun repository(count: Int) = FakeCardRepository().apply {
        for (id in 1L..count) {
            cards[id] = saved.copy(id = id, company = "가상전기", imagePath = "/data/cards/$id.jpg")
        }
    }

    private fun TestScope.rechecker(
        cards: FakeCardRepository,
        prepare: suspend () -> Unit = {},
        recheck: suspend (Long) -> Outcome,
    ) = CardRechecker(this, cards, recheck, prepare)

    @Test
    fun `예전 방식으로 읽은 사진이 있는 명함만 차례로 읽어요`() = runTest {
        val cards = repository(4)
        cards.cards[2] = cards.cards.getValue(2).copy(readVersion = BusinessCard.READING_VERSION)
        cards.cards[3] = cards.cards.getValue(3).copy(imagePath = null, sourceUri = null)
        val order = mutableListOf<String>()
        val rechecker = rechecker(cards, prepare = { order += "준비" }) { id ->
            order += "$id"
            cards.saveRecheck(id, emptyMap())
            Outcome.UNCHANGED
        }

        rechecker.start()
        advanceUntilIdle()

        assertEquals(listOf("준비", "1", "4"), order)
        assertEquals(RecheckState.Finished(checked = 2, failed = 0, stopped = false), rechecker.state.value)
        assertEquals(emptyList<Long>(), cards.cardIdsToRecheck())
    }

    @Test
    fun `멈추면 읽던 명함까지만 마치고 다음에 남은 명함부터 이어서 해요`() = runTest {
        val cards = repository(3)
        val gate = CompletableDeferred<Unit>()
        val read = mutableListOf<Long>()
        val rechecker = rechecker(cards) { id ->
            read += id
            if (id == 1L && !gate.isCompleted) gate.await()
            cards.saveRecheck(id, emptyMap())
            Outcome.UNCHANGED
        }

        rechecker.start()
        rechecker.start() // 이미 하고 있으면 다시 시작하지 않아요.
        advanceUntilIdle()
        assertEquals(RecheckState.Running(0, 3), rechecker.state.value)
        rechecker.stop()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(1L), read)
        assertEquals(RecheckState.Finished(checked = 1, failed = 0, stopped = true), rechecker.state.value)

        rechecker.start()
        advanceUntilIdle()
        assertEquals(listOf(1L, 2L, 3L), read)
        assertEquals(RecheckState.Finished(checked = 2, failed = 0, stopped = false), rechecker.state.value)
    }

    @Test
    fun `읽지 못한 명함은 세기만 하고 다음에 다시 시도해요`() = runTest {
        val cards = repository(2)
        val rechecker = rechecker(cards) { id ->
            if (id == 1L) Outcome.FAILED else Outcome.UNCHANGED.also { cards.saveRecheck(id, emptyMap()) }
        }
        rechecker.start()
        advanceUntilIdle()
        assertEquals(RecheckState.Finished(checked = 1, failed = 1, stopped = false), rechecker.state.value)
        assertEquals(listOf(1L), cards.cardIdsToRecheck())
    }

    @Test
    fun `예상하지 못한 오류가 나도 진행 중으로 남지 않고 다시 시작할 수 있어요`() = runTest {
        val cards = repository(1)
        var broken = true
        val rechecker = rechecker(cards, prepare = { if (broken) throw IllegalStateException("테스트") }) { id ->
            cards.saveRecheck(id, emptyMap())
            Outcome.UNCHANGED
        }
        rechecker.start()
        advanceUntilIdle()
        assertTrue((rechecker.state.value as RecheckState.Finished).stopped)
        broken = false
        rechecker.start()
        advanceUntilIdle()
        assertEquals(RecheckState.Finished(checked = 1, failed = 0, stopped = false), rechecker.state.value)
    }

    @Test
    fun `모두 읽은 뒤 같은 회사 명함에 더 많은 이름도 제안하고 명함 값은 그대로예요`() = runTest {
        val cards = repository(3)
        for (id in 1L..3) cards.cards[id] = cards.cards.getValue(id).copy(email = "user$id@gasang.example.com")
        cards.cards[1] = cards.cards.getValue(1).copy(company = "가상전거")
        val before = cards.cards.toMap()
        val rechecker = rechecker(cards) { id ->
            cards.saveRecheck(id, if (id == 1L) mapOf(SuggestedField.JOB_TITLE to "과장") else emptyMap())
            Outcome.SUGGESTED
        }
        rechecker.start()
        advanceUntilIdle()
        assertEquals(
            mapOf(1L to mapOf(SuggestedField.JOB_TITLE to "과장", SuggestedField.COMPANY to "가상전기")),
            cards.suggestions.toMap(),
        )
        for ((id, card) in before) assertEquals(card.copy(readVersion = BusinessCard.READING_VERSION), cards.cards[id])
    }

    @Test
    fun `확인하는 동안 그대로 두기로 한 명함에는 회사 이름도 다시 제안하지 않아요`() = runTest {
        val cards = repository(4)
        for (id in 1L..4) cards.cards[id] = cards.cards.getValue(id).copy(email = "user$id@gasang.example.com")
        for (id in 1L..2) cards.cards[id] = cards.cards.getValue(id).copy(company = "가상전거")
        for (id in 5L..6) cards.cards[id] = cards.cards.getValue(4).copy(id = id, readVersion = BusinessCard.READING_VERSION)
        val rechecker = rechecker(cards) { id ->
            cards.saveRecheck(id, if (id <= 2L) mapOf(SuggestedField.JOB_TITLE to "과장") else emptyMap())
            if (id == 4L) cards.suggestions.remove(1) // 1번은 사용자가 "그대로 두기"를 눌렀어요.
            if (id <= 2L) Outcome.SUGGESTED else Outcome.UNCHANGED
        }
        rechecker.start()
        advanceUntilIdle()
        assertEquals(
            mapOf(2L to mapOf(SuggestedField.JOB_TITLE to "과장", SuggestedField.COMPANY to "가상전기")),
            cards.suggestions.toMap(),
        )
    }
}
