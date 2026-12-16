package com.jplee.bizcard.domain

import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview

internal enum class MatchReason(val label: String) {
    MOBILE("휴대폰"), EMAIL("이메일"), NAME_COMPANY("이름과 회사"), NAME_PHONE("이름과 전화번호"),
}

internal data class DuplicatePair(
    val first: BusinessCard,
    val second: BusinessCard,
    val reasons: Set<MatchReason>,
) {
    val key = minOf(first.id, second.id) to maxOf(first.id, second.id)
}

internal enum class MergeField(val label: String, val read: (BusinessCard) -> String) {
    NAME("이름", BusinessCard::name),
    NAME_EN("영문 이름", BusinessCard::nameEn),
    COMPANY("회사", BusinessCard::company),
    DEPARTMENT("부서", BusinessCard::department),
    TITLE("직함", BusinessCard::jobTitle),
    MOBILE("휴대폰", BusinessCard::mobile),
    PHONE("전화", BusinessCard::phone),
    FAX("팩스", BusinessCard::fax),
    EMAIL("이메일", BusinessCard::email),
    WEB("웹사이트", BusinessCard::website),
    ADDRESS("주소", BusinessCard::address),
}

/** 후보만 제안한다. 같은 회사나 대표번호만으로는 같은 사람이라고 판단하지 않는다. */
internal object DuplicateCards {
    private val mobilePattern = Regex("01[016789][0-9]{7,8}")
    private val emailPattern = Regex("[^@\\s]+@[^@\\s]+[.][^@\\s]+")
    private val sharedMail = setOf("info", "sales", "support", "admin", "contact", "office", "help", "service")
    private data class Key(val reason: MatchReason, val value: String, val name: String = "")

    private fun number(raw: String): String {
        val digits = PhoneNumbers.digitsOnly(raw)
        return if (digits.startsWith("820")) digits.drop(2) else PhoneNumbers.toDomesticDigits(raw)
    }

    private fun keys(card: BusinessCard): Set<Key> = buildSet {
        val name = card.name.filter(Char::isLetterOrDigit).lowercase().takeIf { it.length >= 2 }
        val company = CompanyNames.key(card.company)
        val phone = number(card.phone)
        for (n in listOf(number(card.mobile), phone)) {
            if (mobilePattern.matches(n)) add(Key(MatchReason.MOBILE, n))
        }
        val email = card.email.trim().lowercase()
        if (emailPattern.matches(email)) {
            if (email.substringBefore('@') !in sharedMail) add(Key(MatchReason.EMAIL, email))
            else if (name != null) add(Key(MatchReason.EMAIL, email, name))
        }
        if (name != null) {
            if (company.length >= 2) add(Key(MatchReason.NAME_COMPANY, company, name))
            if (phone.length in 9..11 && phone.startsWith('0') && !mobilePattern.matches(phone)) {
                add(Key(MatchReason.NAME_PHONE, phone, name))
            }
        }
    }

    // 일치하는 키끼리만 비교한다. 같은 값이 너무 많아도 한 화면 분량 이상을 만들지 않는다.
    fun find(
        cards: List<BusinessCard>,
        skipped: Set<Pair<Long, Long>> = emptySet(),
        limit: Int = 100,
    ): List<DuplicatePair> {
        if (limit <= 0) return emptyList()
        val index = mutableMapOf<Key, MutableList<BusinessCard>>()
        val result = mutableListOf<DuplicatePair>()
        for (card in cards) {
            val shared = mutableMapOf<BusinessCard, MutableSet<MatchReason>>()
            for (key in keys(card)) {
                val group = index.getOrPut(key) { mutableListOf() }
                for (other in group) {
                    if (other.id == card.id) continue
                    val pair = minOf(card.id, other.id) to maxOf(card.id, other.id)
                    if (pair in skipped) continue
                    if (result.size + shared.size >= limit && other !in shared) break
                    shared.getOrPut(other) { linkedSetOf() }.add(key.reason)
                }
                group.add(card)
            }
            for ((other, reasons) in shared) {
                result += if (card.updatedAt > other.updatedAt) DuplicatePair(card, other, reasons)
                    else DuplicatePair(other, card, reasons)
            }
            if (result.size >= limit) break
        }
        return result.sortedWith(compareByDescending<DuplicatePair> { MatchReason.MOBILE in it.reasons }
            .thenByDescending { MatchReason.EMAIL in it.reasons }.thenByDescending { it.reasons.size })
    }

    /** 미리보기와 실제 저장에 같은 규칙을 쓴다. 다른 쪽 명함은 사진·메모와 함께 DB에 보관한다. */
    fun merged(
        keep: BusinessCard,
        other: BusinessCard,
        useOther: Set<MergeField>,
        now: Long,
    ): BusinessCard {
        require(keep.id != other.id)
        fun value(field: MergeField): String {
            val a = field.read(keep)
            val b = field.read(other)
            return if (a.isBlank() || (field in useOther && b.isNotBlank())) b.ifBlank { a } else a
        }
        val notes = listOf(keep.memo, other.memo).filter(String::isNotBlank).distinct().toMutableList()
        val changed = MergeField.entries.mapNotNull { field ->
            val original = field.read(keep)
            if (original.isBlank() || value(field) == original) null else "${field.label}  $original"
        }
        if (changed.isNotEmpty()) notes.add("병합 전 정보\n" + changed.joinToString("\n"))
        return keep.copy(
            name = value(MergeField.NAME), nameEn = value(MergeField.NAME_EN),
            company = value(MergeField.COMPANY), department = value(MergeField.DEPARTMENT),
            jobTitle = value(MergeField.TITLE), mobile = value(MergeField.MOBILE),
            phone = value(MergeField.PHONE), fax = value(MergeField.FAX),
            email = value(MergeField.EMAIL), website = value(MergeField.WEB),
            address = value(MergeField.ADDRESS), memo = notes.joinToString("\n\n"),
            favorite = keep.favorite || other.favorite, review = CardReview.NONE,
            updatedAt = maxOf(now, keep.updatedAt + 1),
        )
    }
}
