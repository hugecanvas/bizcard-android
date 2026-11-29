package com.jplee.bizcard.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 명함 테이블. [com.jplee.bizcard.domain.model.BusinessCard]의 모든 필드 + 검색 보조 컬럼.
 * 보조 컬럼은 직접 채우지 말고 `BusinessCard.toEntity()`로 만들어요 (insert/update 때 자동 계산).
 * sourceUri 인덱스(v2)는 스캔 등록 때 같은 원본의 명함을 찾는 데 써요. 예전에 생긴 중복이 있을 수 있어 유일 제약은 두지 않아요.
 */
@Entity(
    tableName = "cards",
    indices = [Index("name"), Index("createdAt"), Index("sourceUri")],
)
data class CardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val company: String,
    val department: String,
    val jobTitle: String,
    val mobile: String,
    val phone: String,
    val fax: String,
    val email: String,
    val website: String,
    val address: String,
    val memo: String,
    val imagePath: String?,
    val sourceUri: String?,
    val rawText: String,
    val favorite: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    /** 휴대폰/유선/팩스 번호의 숫자만, 공백으로 구분 (예: "01012345678 021234567") */
    val searchDigits: String,
    /** 이름·회사의 한글 초성, 공백으로 구분 (예: "ㄱㄱㅅ ㅅㅍㅌㅋ") */
    val searchInitials: String,
)
