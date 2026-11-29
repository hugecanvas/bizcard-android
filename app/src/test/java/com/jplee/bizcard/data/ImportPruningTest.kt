package com.jplee.bizcard.data

import com.jplee.bizcard.data.db.ImportPruning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 지운 사진의 인식 실패 기록 정리 규칙 (Checker#2b P3-5). DAO는 이 규칙과 SQL 조건으로 지워요. */
class ImportPruningTest {

    private val base = "content://com.android.externalstorage.documents/document/primary%3APictures%2F%EB%AA%85%ED%95%A8"

    @Test
    fun `정리 후보 중 이번 폴더 목록에 없는 키만 골라요`() {
        val present = "$base%2Fblank.png"
        val gone = "$base%2Fbroken2.jpg"
        val otherFolder = "content://com.android.externalstorage.documents/document/primary%3APictures%2Fold%2Fa.jpg"

        assertEquals(
            listOf(gone, otherFolder),
            ImportPruning.staleKeys(listOf(present, gone, otherFolder, gone), presentKeys = setOf(present)),
        )
    }

    @Test
    fun `폴더에 모두 있거나 후보가 없으면 지울 것이 없어요`() {
        val present = "$base%2Fblank.png"
        assertTrue(ImportPruning.staleKeys(listOf(present), setOf(present)).isEmpty())
        assertTrue(ImportPruning.staleKeys(emptyList(), setOf(present)).isEmpty())
        assertTrue(ImportPruning.batches(emptyList()).isEmpty())
    }

    @Test
    fun `SQLite 변수 한도를 넘지 않게 나눠 지워요`() {
        val keys = (1..1_234).map { "$base%2F$it.jpg" }

        val batches = ImportPruning.batches(keys)

        assertTrue(ImportPruning.MAX_KEYS_PER_DELETE < 999)
        assertTrue(batches.all { it.size <= ImportPruning.MAX_KEYS_PER_DELETE })
        assertEquals(keys, batches.flatten())
    }
}
