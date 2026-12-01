package com.jplee.bizcard.ui.edit

import com.jplee.bizcard.domain.PhoneNumbers
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ReviewField

/** 편집 화면 입력값. 순수 데이터라 JVM 단위 테스트가 가능해요. */
data class CardForm(
    val name: String = "",
    val nameEn: String = "",
    val company: String = "",
    val department: String = "",
    val jobTitle: String = "",
    val mobile: String = "",
    val phone: String = "",
    val fax: String = "",
    val email: String = "",
    val website: String = "",
    val address: String = "",
    val memo: String = "",
) {
    /**
     * 입력값을 명함에 반영해요. 전화번호는 [PhoneNumbers.format]으로 맞추고,
     * 나머지는 앞뒤 공백을 정리해요. 메모는 줄바꿈을 살리고 끝 공백만 정리해요.
     * 사용자가 값을 보고 저장했으므로 "확인 필요" 표시와 후보는 지워요.
     */
    fun applyTo(card: BusinessCard, now: Long): BusinessCard = card.copy(
        name = name.trim(),
        nameEn = nameEn.trim(),
        company = company.trim(),
        department = department.trim(),
        jobTitle = jobTitle.trim(),
        mobile = formatPhone(mobile),
        phone = formatPhone(phone),
        fax = formatPhone(fax),
        email = email.trim(),
        website = website.trim(),
        address = address.trim(),
        memo = memo.trimEnd(),
        review = CardReview.NONE,
        updatedAt = now,
    )

    fun valueOf(field: ReviewField): String = when (field) {
        ReviewField.NAME -> name
        ReviewField.COMPANY -> company
    }

    companion object {
        fun from(card: BusinessCard): CardForm = CardForm(
            name = card.name,
            nameEn = card.nameEn,
            company = card.company,
            department = card.department,
            jobTitle = card.jobTitle,
            mobile = card.mobile,
            phone = card.phone,
            fax = card.fax,
            email = card.email,
            website = card.website,
            address = card.address,
            memo = card.memo,
        )

        fun formatPhone(value: String): String =
            if (value.isBlank()) "" else PhoneNumbers.format(value.trim())
    }
}
