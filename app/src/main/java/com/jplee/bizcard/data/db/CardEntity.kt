package com.jplee.bizcard.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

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
    /** 영문 이름 (v3에서 추가) */
    @ColumnInfo(defaultValue = "''") val nameEn: String = "",
    /** 확인이 필요한 칸: [com.jplee.bizcard.domain.model.ReviewField]의 name을 쉼표로 이은 값 (v3) */
    @ColumnInfo(defaultValue = "''") val reviewFields: String = "",
    /** 이름의 다른 후보, 줄바꿈으로 구분 (v3) */
    @ColumnInfo(defaultValue = "''") val nameCandidates: String = "",
    /** 회사의 다른 후보, 줄바꿈으로 구분 (v3) */
    @ColumnInfo(defaultValue = "''") val companyCandidates: String = "",
    /** 이 명함을 읽은 인식 규칙 버전, 1.1 이하에서 읽은 명함은 0 (v3) */
    @ColumnInfo(defaultValue = "0") val readVersion: Int = 0,
    /** 병합할 때 원본을 지우지 않고 대표 명함에 연결한다. 일반 명함은 null이다. */
    val mergedInto: Long? = null,
)

/**
 * 저장된 명함을 다시 읽어 찾은 값(v3). 사용자가 고를 때까지 명함과 따로 둬요. 빈 값은 바꿀 것이 없는 칸이에요.
 * 명함을 지우면 함께 지워져요.
 */
@Entity(
    tableName = "card_suggestions",
    foreignKeys = [
        ForeignKey(
            entity = CardEntity::class,
            parentColumns = ["id"],
            childColumns = ["cardId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SuggestionEntity(
    @PrimaryKey val cardId: Long,
    val name: String,
    val nameEn: String,
    val company: String,
    val department: String,
    val jobTitle: String,
    val mobile: String,
    val phone: String,
    val fax: String,
    val address: String,
)

data class SuggestionWithCard(
    @Embedded val suggestion: SuggestionEntity,
    @Relation(parentColumn = "cardId", entityColumn = "id") val card: CardEntity,
)
