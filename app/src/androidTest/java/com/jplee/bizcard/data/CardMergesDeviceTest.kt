package com.jplee.bizcard.data

import android.graphics.Bitmap
import androidx.room.Room
import com.jplee.bizcard.scan.ScanRules
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jplee.bizcard.data.backup.CardBackups
import com.jplee.bizcard.data.db.BizCardDatabase
import com.jplee.bizcard.data.db.ImportEntity
import com.jplee.bizcard.data.db.toDomain
import com.jplee.bizcard.data.db.toEntity
import com.jplee.bizcard.domain.MergeField
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ImportStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** 모든 데이터는 가상의 명함과 테스트 전용 메모리 DB에만 만든다. */
@RunWith(AndroidJUnit4::class)
class CardMergesDeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private fun database() = Room.inMemoryDatabaseBuilder(app, BizCardDatabase::class.java).build()
    private val db = database()
    private val dao = db.cardDao()
    private val store = CardMerges(db)
    private val dir = File(app.cacheDir, "duplicate-test-${UUID.randomUUID()}").apply { mkdirs() }

    @After fun close() {
        db.close()
        dir.deleteRecursively()
    }

    private suspend fun insert(n: Int, phone: String = "010-0000-5000"): BusinessCard {
        val uri = "content://example/document/$n"
        val card = BusinessCard(
            name = "김가상", company = "예시회사", mobile = phone, email = "card$n@example.org",
            jobTitle = "직급$n", favorite = n == 2, memo = "메모$n", sourceUri = uri,
            createdAt = n.toLong(), updatedAt = n.toLong(),
        )
        val id = dao.registerScanned(card.toEntity(), ImportEntity(uri, 7, 80, null, ImportStatus.IMPORTED.name, 9))
        return requireNotNull(dao.getById(id)).toDomain()
    }

    @Test fun mergeHidesOnlyTheOtherCardAndKeepsBothImports() = runBlocking {
        val a = insert(1)
        val b = insert(2)
        assertTrue(store.merge(a, b, setOf(MergeField.TITLE)))
        val active = dao.observeAll().first().single()
        assertEquals(a.id, active.id)
        assertEquals(b.jobTitle, active.jobTitle)
        assertTrue(active.favorite && active.memo.contains("메모1") && active.memo.contains("메모2"))
        assertTrue(dao.search("%card2@%", null, null).first().isEmpty())
        assertEquals(1, dao.count())
        assertEquals(b.id, db.importDao().find(requireNotNull(b.sourceUri))?.cardId)
        assertEquals(b.id, insert(2).id)
        assertEquals(1, dao.count())
        val item = store.archived().first().single()
        assertEquals(b, item.card)
        assertEquals(a.id, item.owner)
        assertTrue(store.separate(item))
        assertFalse(store.separate(item))
        assertEquals(2, dao.count())
    }

    @Test fun refusesStaleOrUnrelatedPairsAndDoesNotOverwriteEdits() = runBlocking {
        val a = insert(1)
        val b = insert(2)
        val changed = b.copy(name = "이예시", mobile = "010-0000-9888", memo = "보존")
        dao.updateCard(changed.toEntity())
        assertFalse(store.merge(a, b, emptySet()))
        assertFalse(store.merge(a, changed, emptySet()))
        assertFalse(store.merge(a, a, emptySet()))
        assertEquals(2, dao.count())
        assertEquals("보존", dao.getById(b.id)?.memo)
    }

    @Test fun nestedMergeFlattensAndExplicitDeleteDetachesEveryImport() = runBlocking {
        val a = insert(1)
        val b = insert(2)
        val c = insert(3)
        assertTrue(store.merge(a, b, emptySet()))
        assertTrue(store.merge(c, requireNotNull(dao.getById(a.id)).toDomain(), emptySet()))
        assertEquals(listOf(c.id, c.id), store.archived().first().map { it.owner })
        assertEquals(3, dao.deleteGroup(c.id).size)
        assertTrue(dao.backupCards().isEmpty())
        db.importDao().all().forEach { assertNull(it.cardId) }
    }

    @Test fun archivedPhotosSurviveAgeBasedCleanupAndBackupRestore() = runBlocking {
        val photos = File(dir, "cards").apply { mkdirs() }
        val first = File(photos, "first.jpg")
        val other = File(photos, "other.jpg")
        val bitmap = Bitmap.createBitmap(24, 12, Bitmap.Config.ARGB_8888)
        try {
            listOf(first, other).forEach { file ->
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
            }
        } finally {
            bitmap.recycle()
        }
        val a = insert(1).copy(imagePath = first.path)
        val b = insert(2).copy(imagePath = other.path)
        dao.updateCard(a.toEntity())
        dao.updateCard(b.toEntity())
        assertTrue(store.merge(a, b, emptySet()))
        val repository = RoomCardRepository(dao, db.importDao(), { photos })
        assertEquals(1, repository.observeCards().first().size)
        val referenced = repository.referencedImagePaths().map { File(it).name }.toSet()
        assertEquals(setOf(first.name, other.name), referenced)
        val old = listOf(first.name, other.name, "unused.jpg").map { ScanRules.StoredFile(it, 1L) }
        assertEquals(listOf("unused.jpg"), ScanRules.selectOrphanFiles(old, referenced, 3_600_000L))

        val password = "test-archive".toCharArray()
        val bytes = ByteArrayOutputStream()
        val counts = CardBackups(db, photos, dir).export(bytes, password)
        assertEquals(2, counts.photos)
        val target = database()
        try {
            val manager = CardBackups(target, File(dir, "copies"), File(dir, "stage"))
            manager.restore(manager.preview(bytes.toByteArray().inputStream(), password))
            val archive = CardMerges(target).archived().first().single()
            val copy = File(requireNotNull(archive.card.imagePath))
            assertTrue(copy.isFile && copy.readBytes().contentEquals(other.readBytes()))
            assertTrue(CardMerges(target).separate(archive))
            assertEquals(2, target.cardDao().observeAll().first().size)
        } finally {
            target.close()
        }
    }

    @Test fun transferRebuildsArchiveLinksEvenWithDifferentIds() = runBlocking {
        val a = insert(1)
        val b = insert(2)
        assertTrue(store.merge(b, a, emptySet()))
        val password = "example-test".toCharArray()
        val output = ByteArrayOutputStream()
        val counts = CardBackups(db, dir, dir).export(output, password)
        assertEquals(1, counts.cards)
        assertEquals(1, counts.archived)
        val target = database()
        try {
            target.cardDao().insert(BusinessCard(name = "기존자료").toEntity())
            val backups = CardBackups(target, File(dir, "copies"), File(dir, "stage"))
            repeat(2) { run ->
                val data = backups.preview(output.toByteArray().inputStream(), password)
                val result = backups.restore(data)
                assertEquals(if (run == 0) 1 else 0, result.added)
                assertEquals(if (run == 0) 1 else 0, result.archived)
            }
            val active = target.cardDao().observeAll().first().single { it.sourceUri == b.sourceUri }
            val archive = CardMerges(target).archived().first().single()
            assertEquals(active.id, archive.owner)
            assertEquals(a.sourceUri, archive.card.sourceUri)
            assertEquals(2, target.cardDao().count())
            assertEquals(3, target.cardDao().backupCards().size)
        } finally {
            target.close()
        }
    }
}
