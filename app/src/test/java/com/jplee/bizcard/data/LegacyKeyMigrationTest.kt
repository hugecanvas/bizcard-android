package com.jplee.bizcard.data

import com.jplee.bizcard.data.db.LegacyImportRow
import com.jplee.bizcard.data.db.LegacyKeyMigration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** DB v1 → v2 sourceUri 정규화 계획 (Room 마이그레이션이 그대로 실행해요) */
class LegacyKeyMigrationTest {

    private val authority = "com.android.externalstorage.documents"
    private val cards = "primary%3APictures%2F%EB%AA%85%ED%95%A8"
    private val underCards = "content://$authority/tree/$cards/document/$cards%2Fa.jpg"
    private val underPictures = "content://$authority/tree/primary%3APictures/document/$cards%2Fa.jpg"
    private val key = "content://$authority/document/$cards%2Fa.jpg"

    private fun row(uri: String, cardId: Long?, status: String, importedAt: Long, displayName: String = "") =
        LegacyImportRow(uri, lastModified = 1L, size = 2L, cardId = cardId, status = status, importedAt = importedAt, displayName = displayName)

    @Test
    fun `예전 sourceUri는 정규화 키로 바꾸고 해석할 수 없으면 그대로 둬요`() {
        assertEquals(key, LegacyKeyMigration.normalizedKey(underCards))
        assertEquals(key, LegacyKeyMigration.normalizedKey(underPictures))
        assertEquals(key, LegacyKeyMigration.normalizedKey(key))
        assertEquals("content://example/document", LegacyKeyMigration.normalizedKey("content://example/document"))
    }

    @Test
    fun `키가 겹치면 cardId가 있는 행을 남겨요`() {
        val plan = LegacyKeyMigration.planImports(
            listOf(
                row(underCards, cardId = 5, status = "IMPORTED", importedAt = 100),
                row(underPictures, cardId = null, status = "FAILED", importedAt = 900),
            ),
        )

        val rewrite = plan.single()
        assertEquals(setOf(underCards, underPictures), rewrite.removeKeys.toSet())
        assertEquals(row(key, cardId = 5, status = "IMPORTED", importedAt = 100, displayName = "a.jpg"), rewrite.keep)
    }

    @Test
    fun `cardId가 모두 없으면 지운 명함 기록을 실패 기록보다 먼저 남겨요`() {
        val plan = LegacyKeyMigration.planImports(
            listOf(
                row(underPictures, cardId = null, status = "FAILED", importedAt = 900),
                row(underCards, cardId = null, status = "IMPORTED", importedAt = 100),
                row("content://$authority/document/$cards%2Fa.jpg", cardId = null, status = "NOT_A_CARD", importedAt = 500),
            ),
        )

        assertEquals("IMPORTED", plan.single().keep.status)
        assertEquals(3, plan.single().removeKeys.size)
    }

    @Test
    fun `cardId가 여럿이면 가장 최근에 처리한 행을 남겨요`() {
        val plan = LegacyKeyMigration.planImports(
            listOf(
                row(underCards, cardId = 5, status = "IMPORTED", importedAt = 100),
                row(underPictures, cardId = 9, status = "IMPORTED", importedAt = 200),
            ),
        )

        assertEquals(9L, plan.single().keep.cardId)
    }

    @Test
    fun `바꿀 것이 없는 행은 계획에 넣지 않고 이름만 비었으면 채워요`() {
        val named = row(key, cardId = 1, status = "IMPORTED", importedAt = 1, displayName = "a.jpg")
        assertTrue(LegacyKeyMigration.planImports(listOf(named)).isEmpty())

        val unnamed = named.copy(displayName = "")
        assertEquals("a.jpg", LegacyKeyMigration.planImports(listOf(unnamed)).single().keep.displayName)

        val mediaDoc = row("content://com.android.providers.media.documents/document/image%3A42", 1, "IMPORTED", 1)
        assertTrue(LegacyKeyMigration.planImports(listOf(mediaDoc)).isEmpty()) // 경로가 없어 채울 이름이 없음
    }

    @Test
    fun `서로 다른 파일은 따로 남고 결과 키가 겹치지 않아요`() {
        val bUnderCards = "content://$authority/tree/$cards/document/$cards%2Fb.jpg"
        val plan = LegacyKeyMigration.planImports(
            listOf(
                row(underCards, 1, "IMPORTED", 1),
                row(bUnderCards, 2, "IMPORTED", 1),
                row(underPictures, null, "FAILED", 2),
            ),
        )

        val keys = plan.map { it.keep.sourceUri }
        assertEquals(keys.toSet().size, keys.size)
        assertEquals(setOf(key, "content://$authority/document/$cards%2Fb.jpg"), keys.toSet())
        // 그룹끼리 지울 키가 겹치지 않아요(마이그레이션이 그룹마다 지우고 넣어도 안전).
        val removed = plan.flatMap { it.removeKeys }
        assertEquals(removed.toSet().size, removed.size)
    }
}
