package com.jplee.bizcard.data

import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.SortOrder
import java.text.Collator
import java.util.Locale

/**
 * 명함 목록 정렬 규칙 (순수 로직, JVM 단위 테스트 대상).
 * - 공통: 즐겨찾기 먼저(즐겨찾기를 따로 보여 주는 목록은 섞어서 정렬해요)
 * - NAME: 표시 이름(이름, 없으면 회사명) 한국어 가나다순. 이름·회사가 모두 비면 맨 뒤.
 * - RECENT: 등록 시각(createdAt) 최신순
 */
object CardOrdering {

    /** Collator는 스레드 안전하지 않을 수 있어 정렬할 때마다 새로 만들어요 (getInstance는 복제본을 돌려줘요). */
    fun koreanCollator(): Collator = Collator.getInstance(Locale.KOREAN)

    /** 이름순 정렬 키. 비어 있으면 이름·회사가 모두 없는 명함이에요. */
    fun nameKey(card: BusinessCard): String = card.name.trim().ifEmpty { card.company.trim() }

    fun comparator(
        order: SortOrder,
        collator: Collator = koreanCollator(),
        favoritesFirst: Boolean = true,
    ): Comparator<BusinessCard> {
        val first = compareByDescending<BusinessCard> { favoritesFirst && it.favorite }
        return when (order) {
            SortOrder.NAME -> first
                .thenBy { nameKey(it).isEmpty() }
                .thenBy(collator) { nameKey(it) }
                .thenByDescending { it.createdAt }
                .thenBy { it.id }

            SortOrder.RECENT -> first
                .thenByDescending { it.createdAt }
                .thenByDescending { it.id }
        }
    }

    fun sort(cards: List<BusinessCard>, order: SortOrder, favoritesFirst: Boolean = true): List<BusinessCard> =
        cards.sortedWith(comparator(order, favoritesFirst = favoritesFirst))
}
