package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.CompanyNames
import com.jplee.bizcard.domain.CompanyPeers
import com.jplee.bizcard.domain.PhoneNumbers
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.RecheckState
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.domain.model.SuggestedField
import com.jplee.bizcard.domain.model.valueOf
import com.jplee.bizcard.domain.model.withSuggested
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/** 다시 읽은 결과에서 사용자에게 제안할 값을 고르는 규칙(v1.2, 순수 Kotlin → JVM 단위 테스트 대상) */
internal object RecheckRules {

    /**
     * - 이름·회사: 지금 값과 다르고 새 값을 확실하게 읽었을 때만 제안해요. 지금 값이 비어 있거나, 영문 이름을 한글로 바꾸는
     *   경우에는 확실하지 않아도 제안해요(사용자가 보고 고르니까요). 띄어쓰기나 법인 표시만 다르면 제안하지 않아요.
     * - 영문 이름·부서·직함·전화번호·주소: 지금 비어 있는 칸만 채워요. 다른 칸에 이미 있는 번호는 제안하지 않아요.
     * - 값을 지우는 제안은 하지 않아요. 메일과 웹사이트는 다루지 않아요.
     */
    fun changes(card: BusinessCard, fields: ParsedCardFields, review: CardReview): Map<SuggestedField, String> {
        val result = linkedMapOf<SuggestedField, String>()
        val toHangul = fields.name.any { it in '가'..'힣' } && card.name.isNotBlank() && card.name.none { it in '가'..'힣' }
        if (fields.name.isNotBlank() && !isSameText(card.name, fields.name) &&
            (card.name.isBlank() || toHangul || ReviewField.NAME !in review.fields)
        ) {
            result[SuggestedField.NAME] = fields.name
        }
        if (fields.company.isNotBlank() && card.company != fields.company && !CompanyNames.isSame(card.company, fields.company) &&
            (card.company.isBlank() || ReviewField.COMPANY !in review.fields)
        ) {
            result[SuggestedField.COMPANY] = fields.company
        }
        val numbers = listOf(card.mobile, card.phone, card.fax).map(PhoneNumbers::toDomesticDigits).toMutableSet()
        val blanks = listOf(
            SuggestedField.NAME_EN to fields.nameEn,
            SuggestedField.DEPARTMENT to fields.department,
            SuggestedField.JOB_TITLE to fields.jobTitle,
            SuggestedField.MOBILE to fields.mobile,
            SuggestedField.PHONE to fields.phone,
            SuggestedField.FAX to fields.fax,
            SuggestedField.ADDRESS to fields.address,
        )
        for ((field, value) in blanks) {
            if (value.isBlank() || card.valueOf(field).isNotBlank()) continue
            if (field in PHONE_FIELDS && !numbers.add(PhoneNumbers.toDomesticDigits(value))) continue
            result[field] = value
        }
        return result
    }

    private val PHONE_FIELDS = setOf(SuggestedField.MOBILE, SuggestedField.PHONE, SuggestedField.FAX)

    private fun isSameText(a: String, b: String): Boolean =
        a.filterNot(Char::isWhitespace).equals(b.filterNot(Char::isWhitespace), ignoreCase = true)
}

/**
 * 예전 방식으로 읽은 명함을 사용자가 요청할 때 다시 읽어요(v1.2).
 * - 명함 값은 바꾸지 않아요. 지금 값과 다른 값은 제안으로만 저장하고, 사용자가 화면에서 고른 값만 적용해요.
 * - 한 장이 끝날 때마다 저장해서, 멈추거나 앱이 꺼져도 다음에 남은 명함부터 이어서 해요.
 * - 사진을 읽지 못한 명함은 표시를 남기지 않아 다음에 다시 시도할 수 있어요.
 * - 모두 읽은 뒤 같은 회사 명함끼리 비교해, 더 많은 명함에 있는 비슷한 회사 이름도 제안해요([CompanyPeers]).
 */
internal class CardRechecker(
    private val scope: CoroutineScope,
    private val cards: CardRepository,
    private val recheck: suspend (cardId: Long) -> Outcome,
    /** 시작하기 전에 할 일(앱 업데이트 뒤의 기존 명함 정리) */
    private val prepare: suspend () -> Unit = {},
    private val log: (message: String, error: Throwable?) -> Unit = { _, _ -> },
) {
    enum class Outcome {
        /** 제안할 값이 있음 */
        SUGGESTED,

        /** 지금 값과 같거나 제안할 만큼 확실하지 않음 */
        UNCHANGED,

        /** 사진을 읽지 못함 */
        FAILED,
    }

    private val mutableState = MutableStateFlow<RecheckState>(RecheckState.Idle)
    val state: StateFlow<RecheckState> = mutableState.asStateFlow()

    private val lock = Any()
    private var running = false

    @Volatile
    private var stopRequested = false

    /** 남은 명함을 다시 읽기 시작해요. 이미 하고 있으면 아무것도 하지 않아요. */
    fun start() {
        synchronized(lock) {
            if (running) return
            running = true
            stopRequested = false
            mutableState.value = RecheckState.Running(0, 0)
        }
        scope.launch {
            try {
                mutableState.value = run()
            } catch (e: CancellationException) {
                mutableState.value = RecheckState.Idle
                throw e
            } catch (e: Throwable) {
                log("저장된 명함 다시 확인 실패", e)
                mutableState.value = RecheckState.Finished(checked = 0, failed = 0, stopped = true)
            } finally {
                synchronized(lock) { running = false }
            }
        }
    }

    /** 읽고 있던 명함까지만 마치고 멈춰요. */
    fun stop() {
        stopRequested = true
    }

    private suspend fun run(): RecheckState {
        prepare()
        val ids = cards.cardIdsToRecheck()
        var failed = 0
        val checked = mutableSetOf<Long>()
        val suggested = mutableSetOf<Long>()
        for ((index, id) in ids.withIndex()) {
            if (stopRequested) break
            currentCoroutineContext().ensureActive()
            mutableState.value = RecheckState.Running(index, ids.size)
            val outcome = recheck(id)
            if (outcome == Outcome.FAILED) failed++ else checked += id
            if (outcome == Outcome.SUGGESTED) suggested += id
        }
        suggestCommonCompanies(checked, suggested)
        return RecheckState.Finished(checked.size, failed, stopped = checked.size + failed < ids.size)
    }

    /**
     * 제안을 모두 적용했을 때의 값으로 비교해요. 실패해도 이미 저장한 제안은 그대로예요.
     * 확인하는 동안 사용자가 제안을 모두 저장했거나 그대로 두기로 한 명함([suggested] 중 제안이 없어진 것)에는 다시 제안하지 않아요.
     */
    private suspend fun suggestCommonCompanies(checked: Set<Long>, suggested: Set<Long>) {
        if (checked.isEmpty()) return
        try {
            val suggestions = cards.observeSuggestions().first().associate { it.card.id to it.changes }
            val updated = cards.observeCards().first().map { card -> card.withSuggested(suggestions[card.id].orEmpty()) }
            val handled = suggested - suggestions.keys
            for (card in updated.filter { it.id in checked && it.id !in handled }) {
                val better = CompanyPeers.suggestionFor(card, updated)?.takeIf { it.isStrong } ?: continue
                cards.saveRecheck(card.id, suggestions[card.id].orEmpty() + (SuggestedField.COMPANY to better.company))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("다시 확인한 명함의 회사 비교 실패", e)
        }
    }
}
