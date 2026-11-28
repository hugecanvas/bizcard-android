package com.jplee.bizcard.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
abstract class CardDao {

    @Query("SELECT * FROM cards ORDER BY favorite DESC, createdAt DESC")
    abstract fun observeAll(): Flow<List<CardEntity>>

    /**
     * 통합 검색. 패턴은 모두 `%...%` 형태이고 LIKE 이스케이프 문자는 `\` 예요
     * ([com.jplee.bizcard.data.SearchText.containsPattern]).
     * @param text 일반 텍스트 패턴 (이름/회사/부서/직함/이메일/주소/메모, ASCII 대소문자 무시)
     * @param digits 전화번호 숫자 패턴, 없으면 null
     * @param initials 초성 패턴, 없으면 null
     */
    @Query(
        """
        SELECT * FROM cards
        WHERE name LIKE :text ESCAPE '\'
           OR company LIKE :text ESCAPE '\'
           OR department LIKE :text ESCAPE '\'
           OR jobTitle LIKE :text ESCAPE '\'
           OR email LIKE :text ESCAPE '\'
           OR address LIKE :text ESCAPE '\'
           OR memo LIKE :text ESCAPE '\'
           OR (:digits IS NOT NULL AND searchDigits LIKE :digits ESCAPE '\')
           OR (:initials IS NOT NULL AND searchInitials LIKE :initials ESCAPE '\')
        ORDER BY favorite DESC, createdAt DESC
        """,
    )
    abstract fun search(text: String, digits: String?, initials: String?): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE id = :id")
    abstract fun observeById(id: Long): Flow<CardEntity?>

    @Query("SELECT * FROM cards WHERE id = :id")
    abstract suspend fun getById(id: Long): CardEntity?

    @Insert
    abstract suspend fun insert(card: CardEntity): Long

    @Update
    abstract suspend fun update(card: CardEntity): Int

    @Query("DELETE FROM cards WHERE id = :id")
    abstract suspend fun deleteById(id: Long): Int

    @Query("SELECT COUNT(*) FROM cards")
    abstract suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM cards WHERE imagePath = :imagePath")
    abstract suspend fun countByImagePath(imagePath: String): Int

    @Query("UPDATE imports SET cardId = NULL WHERE cardId = :cardId")
    abstract suspend fun detachImports(cardId: Long): Int

    /**
     * 명함을 지우고 그 명함을 가리키던 처리 기록의 cardId를 null로 바꿔요 (한 트랜잭션).
     * @return 지운 명함, 없었으면 null
     */
    @Transaction
    open suspend fun deleteAndDetach(id: Long): CardEntity? {
        val card = getById(id) ?: return null
        deleteById(id)
        detachImports(id)
        return card
    }
}
