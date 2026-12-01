package com.jplee.bizcard.data.db

import com.jplee.bizcard.data.SearchText
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.CardSuggestion
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.domain.model.SuggestedField
import com.jplee.bizcard.domain.model.valueOf

/** 도메인 → 엔티티. 검색 보조 컬럼(searchDigits, searchInitials)을 여기서 계산해요. */
internal fun BusinessCard.toEntity(): CardEntity = CardEntity(
    id = id,
    name = name,
    company = company,
    department = department,
    jobTitle = jobTitle,
    mobile = mobile,
    phone = phone,
    fax = fax,
    email = email,
    website = website,
    address = address,
    memo = memo,
    imagePath = imagePath,
    sourceUri = sourceUri,
    rawText = rawText,
    favorite = favorite,
    createdAt = createdAt,
    updatedAt = updatedAt,
    searchDigits = SearchText.searchDigits(mobile, phone, fax),
    searchInitials = SearchText.searchInitials(name, company),
    nameEn = nameEn,
    reviewFields = review.fieldsColumn(),
    nameCandidates = candidatesColumn(review.nameCandidates),
    companyCandidates = candidatesColumn(review.companyCandidates),
    readVersion = readVersion,
)

/** [CardEntity.reviewFields] 열 값 */
internal fun CardReview.fieldsColumn(): String = fields.sorted().joinToString(",") { it.name }

/** 후보 열 값. 후보 안의 줄바꿈은 빈칸으로 바꿔요. */
internal fun candidatesColumn(candidates: List<String>): String =
    candidates.joinToString("\n") { it.replace('\n', ' ') }

private fun CardEntity.review() = CardReview(
    // 알 수 없는 이름(더 새로운 버전이 저장한 값 등)은 무시해요.
    fields = reviewFields.split(',').mapNotNull { name -> ReviewField.entries.firstOrNull { it.name == name } }.toSet(),
    nameCandidates = nameCandidates.split('\n').filter(String::isNotBlank),
    companyCandidates = companyCandidates.split('\n').filter(String::isNotBlank),
)

internal fun CardEntity.toDomain(): BusinessCard = BusinessCard(
    id = id,
    name = name,
    nameEn = nameEn,
    company = company,
    department = department,
    jobTitle = jobTitle,
    mobile = mobile,
    phone = phone,
    fax = fax,
    email = email,
    website = website,
    address = address,
    memo = memo,
    imagePath = imagePath,
    sourceUri = sourceUri,
    rawText = rawText,
    review = review(),
    readVersion = readVersion,
    favorite = favorite,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

/** 바꿀 값이 있는 칸만. 모두 비어 있으면 null이에요(저장할 제안이 없음). */
internal fun suggestionEntity(cardId: Long, changes: Map<SuggestedField, String>): SuggestionEntity? {
    if (changes.values.all(String::isBlank)) return null
    fun value(field: SuggestedField) = changes[field].orEmpty()
    return SuggestionEntity(
        cardId = cardId,
        name = value(SuggestedField.NAME),
        nameEn = value(SuggestedField.NAME_EN),
        company = value(SuggestedField.COMPANY),
        department = value(SuggestedField.DEPARTMENT),
        jobTitle = value(SuggestedField.JOB_TITLE),
        mobile = value(SuggestedField.MOBILE),
        phone = value(SuggestedField.PHONE),
        fax = value(SuggestedField.FAX),
        address = value(SuggestedField.ADDRESS),
    )
}

internal fun SuggestionEntity.changes(): Map<SuggestedField, String> = mapOf(
    SuggestedField.NAME to name,
    SuggestedField.NAME_EN to nameEn,
    SuggestedField.COMPANY to company,
    SuggestedField.DEPARTMENT to department,
    SuggestedField.JOB_TITLE to jobTitle,
    SuggestedField.MOBILE to mobile,
    SuggestedField.PHONE to phone,
    SuggestedField.FAX to fax,
    SuggestedField.ADDRESS to address,
).filterValues(String::isNotBlank)

/** [before]에서 [after]로 값이 바뀐 칸을 뺀 제안. 남은 제안이 없으면 null이에요. */
internal fun SuggestionEntity.withoutChangedFields(before: BusinessCard, after: BusinessCard): SuggestionEntity? =
    suggestionEntity(cardId, changes().filterKeys { before.valueOf(it) == after.valueOf(it) })

/** 그 사이 명함과 같아진 값은 빼요. 남은 값이 없으면 null이에요. */
internal fun SuggestionWithCard.toDomain(): CardSuggestion? {
    val card = card.toDomain()
    val changes = suggestion.changes().filter { (field, value) -> card.valueOf(field) != value }
    return if (changes.isEmpty()) null else CardSuggestion(card, changes)
}

internal fun ImportRecord.toEntity(): ImportEntity = ImportEntity(
    sourceUri = sourceUri,
    lastModified = lastModified,
    size = size,
    cardId = cardId,
    status = status.name,
    importedAt = importedAt,
    displayName = displayName,
)

internal fun ImportEntity.toDomain(): ImportRecord = ImportRecord(
    sourceUri = sourceUri,
    lastModified = lastModified,
    size = size,
    cardId = cardId,
    // 알 수 없는 값이면 FAILED로 보고 다음 강제 스캔 때 다시 시도하게 해요.
    status = ImportStatus.entries.firstOrNull { it.name == status } ?: ImportStatus.FAILED,
    importedAt = importedAt,
    displayName = displayName,
)

/** 새 명함 저장 전 정리: id는 항상 새로 발급, 0인 시각은 now로 채워요. */
internal fun BusinessCard.preparedForInsert(now: Long): BusinessCard {
    val created = if (createdAt > 0) createdAt else now
    val updated = if (updatedAt > 0) updatedAt else created
    return copy(id = 0, createdAt = created, updatedAt = updated)
}

/** 명함 수정 전 정리: updatedAt은 호출자가 채우지만 0이면 now로 채워요. */
internal fun BusinessCard.preparedForUpdate(now: Long): BusinessCard =
    if (updatedAt > 0) this else copy(updatedAt = now)
