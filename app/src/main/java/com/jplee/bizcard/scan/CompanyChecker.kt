package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.CompanyPeers
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.domain.model.wasChanged
import kotlinx.coroutines.flow.first
import kotlin.coroutines.cancellation.CancellationException

/**
 * 스캔에서 새로 등록한 명함의 회사 이름을 같은 회사 명함과 비교해 정리해요(v1.2).
 * - 비슷한 이름이 더 많은 명함에 있으면 그 이름으로 맞추고, 원래 읽은 이름은 다른 후보로 남겨요.
 * - 장수가 같으면 바꾸지 않고, 확인이 필요하다고 표시하며 비슷한 이름을 후보로 보여 줘요.
 * - 확실하지 않거나 비어 있는 회사는 같은 회사 명함들이 쓰는 이름을 첫 후보로 보여 줘요.
 * - 이번 스캔에서 등록했고 사용자가 아직 고치지 않은 명함만 다뤄요. 예전에 저장한 명함은 비교에만 쓰고 바꾸지 않아요.
 */
internal class CompanyChecker(
    private val cards: CardRepository,
    private val log: (message: String, error: Throwable?) -> Unit = { _, _ -> },
) {
    private val registered = mutableSetOf<Long>()

    /** 새 스캔을 시작할 때 불러요. */
    fun reset() = registered.clear()

    /** 명함을 등록할 때마다 불러요. 실패해도 등록에는 영향이 없어요(취소 제외). */
    suspend fun onRegistered(cardId: Long) {
        try {
            registered += cardId
            val all = cards.observeCards().first()
            val card = all.firstOrNull { it.id == cardId } ?: return
            val keys = CompanyPeers.keysOf(card)
            if (keys.isEmpty()) return
            // 새 명함 때문에 이번 스캔에서 먼저 등록한 같은 회사 명함의 결과도 달라질 수 있어요.
            all.filter { it.id in registered && CompanyPeers.keysOf(it).any(keys::contains) }.forEach { check(it.id, all) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("같은 회사 명함 비교 실패: id=$cardId", e)
        }
    }

    private suspend fun check(id: Long, all: List<BusinessCard>) {
        val card = cards.getCard(id) ?: return
        if (card.wasChanged) return // 사용자가 고쳤거나 다시 인식했어요.
        val suggestion = CompanyPeers.suggestionFor(card, all)
        val isUnsure = card.company.isBlank() || ReviewField.COMPANY in card.review.fields
        val name = suggestion?.company ?: (if (isUnsure) CompanyPeers.agreedName(card, all) else null) ?: return
        if (suggestion?.isStrong == true) {
            cards.updateOcrFields(
                id = id,
                fields = ExistingCardRefresher.fieldsOf(card).copy(company = name),
                rawText = card.rawText,
                imagePath = card.imagePath,
                updatedAt = card.updatedAt,
                review = card.review.copy(
                    fields = card.review.fields - ReviewField.COMPANY,
                    companyCandidates = candidates(name, listOf(card.company) + card.review.companyCandidates),
                ),
            )
        } else {
            val review = card.review.copy(
                fields = card.review.fields + ReviewField.COMPANY,
                companyCandidates = candidates(card.company, listOf(name) + card.review.companyCandidates),
            )
            if (review != card.review) cards.setReview(id, review)
        }
    }

    private fun candidates(current: String, others: List<String>): List<String> =
        others.filter { it.isNotBlank() && it != current }.distinct().take(CardReview.MAX_CANDIDATES)
}
