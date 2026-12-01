package com.jplee.bizcard.domain

import com.jplee.bizcard.domain.model.BusinessCard

/**
 * 같은 회사로 보이는 명함끼리 회사 이름을 비교해요(v1.2, 순수 Kotlin → JVM 단위 테스트 대상).
 * 메일·웹 도메인(무료 메일 제외)이나 대표번호·팩스가 같으면 같은 회사로 봐요. 로고 글꼴 때문에 한 장에서 회사 이름을 잘못
 * 읽어도, 같은 회사의 다른 명함에서는 제대로 읽을 때가 있어요.
 */
object CompanyPeers {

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

    /** 같은 회사 명함에서 가장 흔한 다른 이름과 그 명함 수 */
    data class PeerName(val company: String, val cards: Int)

    /**
     * 편집 화면에서 알려 줄, 같은 회사 명함들이 쓰는 이름. 두 장 이상이 쓰면서 [card]와 같은 이름보다 많거나,
     * 한 장이라도 글자 몇 획만 다른 이름일 때만 알려 줘요. 없으면 null
     */
    fun commonName(card: BusinessCard, all: List<BusinessCard>): PeerName? {
        val peers = peersOf(card, all)
        val own = peers.count { CompanyNames.isSame(it.company, card.company) } + if (card.company.isBlank()) 0 else 1
        val others = peers.filterNot { CompanyNames.isSame(it.company, card.company) }
        val (name, votes) = mostCommon(others) ?: return null
        val isLikely = votes >= 2 && votes > own || votes >= own && CompanyNames.isSimilar(name, card.company)
        return if (isLikely) PeerName(name, votes) else null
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
