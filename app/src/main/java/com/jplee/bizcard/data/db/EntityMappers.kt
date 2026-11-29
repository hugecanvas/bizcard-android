package com.jplee.bizcard.data.db

import com.jplee.bizcard.data.SearchText
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ImportStatus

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
)

internal fun CardEntity.toDomain(): BusinessCard = BusinessCard(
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
)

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
