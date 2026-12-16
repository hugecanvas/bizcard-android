package com.jplee.bizcard.data.backup

import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jplee.bizcard.data.db.BizCardDatabase
import com.jplee.bizcard.data.db.SuggestionEntity
import com.jplee.bizcard.data.db.toEntity
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ReviewField
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID

/** 앱의 실제 DB와 사진 폴더에는 접근하지 않는다. */
@RunWith(AndroidJUnit4::class)
class CardBackupsDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "test-${UUID.randomUUID()}").apply { mkdirs() }
    private val photos = File(dir, "photos")
    private val stage = File(dir, "stage")
    private val db = Room.inMemoryDatabaseBuilder(context, BizCardDatabase::class.java).build()
    private val dao = db.cardDao()
    private val backups = CardBackups(db, photos, stage)
    private val password = "가상12345678".toCharArray()

    private val card = BusinessCard(
        name = "김가상", company = "가상상사", mobile = "010-0000-5678", memo = "가상 메모", favorite = true,
        sourceUri = "content://example/document/1", readVersion = 5, rawText = "가상상사\n김가상",
        review = CardReview(setOf(ReviewField.NAME), listOf("김예시")), createdAt = 123, updatedAt = 456,
    ).toEntity()

    @After fun clean() {
        db.close()
        dir.deleteRecursively()
    }

    private fun jpeg(): ByteArray {
        val bitmap = Bitmap.createBitmap(16, 10, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        return ByteArrayOutputStream().apply {
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, this))
            bitmap.recycle()
        }.toByteArray()
    }

    private suspend fun fixture(): ByteArray {
        photos.mkdirs()
        val picture = File(photos, "old.jpg").apply { writeBytes(jpeg()) }
        val first = dao.insert(card.copy(imagePath = picture.path))
        dao.upsertSuggestion(SuggestionEntity(first, "김예시", "", "", "", "", "", "", "", ""))
        val second = dao.insert(card.copy(imagePath = picture.path, sourceUri = "content://example/document/2"))
        val out = ByteArrayOutputStream()
        assertEquals(BackupCounts(2, 2), backups.export(out, password))
        dao.deleteById(first)
        dao.deleteById(second)
        picture.delete()
        return out.toByteArray()
    }

    @Test fun freshDeviceThenRepeatedRestoreAndPhotoRepair() = runBlocking {
        val data = fixture()
        val before = dao.insert(card.copy(name = "기존명함", sourceUri = null))
        val pending = backups.preview(data.inputStream(), password)
        assertEquals(BackupCounts(2, 2), pending.counts)
        assertEquals(1, dao.count())
        assertEquals(RestoreCounts(2, 0, 0), backups.restore(pending))
        val id = checkNotNull(db.importDao().find(card.sourceUri!!)!!.cardId)
        assertEquals(3, dao.count())
        assertEquals("기존명함", dao.getById(before)?.name)
        val restored = checkNotNull(dao.getById(id))
        assertEquals(card.copy(id = id), restored.copy(imagePath = null))
        assertEquals("김예시", dao.suggestion(id)?.name)
        assertArrayEquals(jpeg(), File(restored.imagePath!!).readBytes())
        assertTrue(dao.search("%ㄱㄱㅅ%", null, "%ㄱㄱㅅ%").first().any { it.id == id })
        dao.update(restored.copy(memo = "복원 뒤 수정"))
        assertEquals(RestoreCounts(0, 2, 0), backups.restore(backups.preview(data.inputStream(), password)))
        assertEquals(2, photos.listFiles()!!.size)
        File(restored.imagePath!!).delete()
        assertEquals(RestoreCounts(0, 1, 1), backups.restore(backups.preview(data.inputStream(), password)))
        assertEquals("복원 뒤 수정", dao.getById(id)?.memo)
        assertEquals(2, photos.listFiles()!!.size)
        assertTrue(stage.listFiles()!!.isEmpty())
    }

    @Test fun cancelAndLateDamageNeverTouchExistingCards() = runBlocking {
        val data = fixture()
        val original = dao.insert(card.copy(name = "기존명함", sourceUri = null))
        backups.preview(data.inputStream(), password).close()
        assertTrue(stage.listFiles()!!.isEmpty())
        val truncated = data.copyOf(data.size - 1)
        val problem = runCatching { backups.preview(truncated.inputStream(), password) }.exceptionOrNull()
        assertTrue(problem is IOException)
        assertTrue(stage.listFiles()!!.isEmpty())
        assertEquals("기존명함", dao.getById(original)?.name)
        assertEquals(1, dao.count())
        assertTrue(photos.listFiles()!!.isEmpty())
    }

    @Test fun secondImageFailureRollsBackDatabaseAndFirstMovedPhoto() = runBlocking {
        val data = fixture()
        val pending = backups.preview(data.inputStream(), password)
        File(pending.items.last().card.imagePath!!).delete()
        val problem = runCatching { backups.restore(pending) }.exceptionOrNull()
        assertTrue(problem is IOException)
        assertTrue(photos.listFiles()!!.isEmpty())
        assertFalse(pending.staging.exists())
        assertEquals(0, dao.count())
        assertTrue(dao.backupSuggestions().isEmpty())
        assertTrue(db.importDao().all().isEmpty())
    }
}
