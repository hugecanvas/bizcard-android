package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.CompanyNames
import com.jplee.bizcard.domain.PhoneNumbers
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ReviewField
import kotlinx.coroutines.flow.first
import kotlin.coroutines.cancellation.CancellationException

/**
 * 같은 회사로 보이는 명함끼리 회사 이름을 비교해요(v1.2, 순수 Kotlin → JVM 단위 테스트 대상).
 * 메일·웹 도메인(무료 메일 제외)이나 대표번호·팩스가 같으면 같은 회사로 봐요. 로고 글꼴 때문에 한 장에서 회사 이름을 잘못
 * 읽어도, 같은 회사의 다른 명함에서는 제대로 읽을 때가 있어요.
 */
internal object CompanyPeers {

    /**
     * @param company 같은 회사 명함에 있는, 글자 몇 획만 다른 회사 이름
     * @param isStrong 그 이름이 지금 이름보다 더 많은 명함에 있는지. 아니면(장수가 같음) 어느 쪽이 맞는지 알 수 없어요.
     */
    data class Suggestion(val company: String, val isStrong: Boolean)

    /** [card]의 회사 이름보다 믿을 만하거나 똑같이 믿을 만한 비슷한 이름. 없으면 null */
    fun suggestionFor(card: BusinessCard, all: List<BusinessCard>): Suggestion? {
        if (card.company.isBlank()) return null
        val peers = peersOf(card, all)
        val own = 1 + peers.count { CompanyNames.isSame(it.company, card.company) }
        val (name, votes) = mostCommon(peers.filter { CompanyNames.isSimilar(it.company, card.company) }) ?: return null
        return if (votes < own) null else Suggestion(name, isStrong = votes > own)
    }

    /**
     * 같은 회사 명함 두 장 이상이 똑같이 쓰는 이름. [card]의 이름과 비슷하지 않아도 돼요(로고나 문구를 회사로 잘못 읽었을 때).
     * 계열사가 대표번호를 함께 쓰기도 해서 자동으로 바꾸지 않고 후보로만 보여 줘요. 없으면 null
     */
    fun agreedName(card: BusinessCard, all: List<BusinessCard>): String? {
        val peers = peersOf(card, all)
        if (peers.any { CompanyNames.isSame(it.company, card.company) }) return null
        return mostCommon(peers)?.takeIf { (_, votes) -> votes >= 2 }?.first
    }

    private fun peersOf(card: BusinessCard, all: List<BusinessCard>): List<BusinessCard> {
        val keys = keysOf(card)
        if (keys.isEmpty()) return emptyList()
        return all.filter { it.id != card.id && CompanyNames.key(it.company).length >= 2 && keysOf(it).any(keys::contains) }
    }

    /** 같은 회사인지 비교하는 값: 메일·웹 도메인, 유선·팩스 번호 */
    fun keysOf(card: BusinessCard): Set<String> {
        val hosts = listOf(card.email.substringAfter('@', ""), card.website.substringAfter("://").substringBefore('/'))
            .map { it.trim().lowercase().removePrefix("www.") }
            .filter { '.' in it && !CompanyNames.isFreeMailHost(it) }
        val numbers = listOf(card.phone, card.fax).map(PhoneNumbers::digitsOnly).filter { it.length >= MIN_NUMBER_LENGTH }
        return (hosts + numbers).toSet()
    }

    /** 핵심 이름이 같은 명함이 가장 많은 이름(그중 가장 흔한 표기)과 명함 수 */
    private fun mostCommon(cards: List<BusinessCard>): Pair<String, Int>? {
        val group = cards.groupBy { CompanyNames.key(it.company) }.values.maxByOrNull { it.size } ?: return null
        val name = group.groupingBy { it.company }.eachCount()
            .maxWith(compareBy<Map.Entry<String, Int>>({ it.value }, { it.key.length })).key
        return name to group.size
    }

    private const val MIN_NUMBER_LENGTH = 8
}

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
        if (card.updatedAt != card.createdAt) return // 사용자가 고쳤거나 다시 인식했어요.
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
