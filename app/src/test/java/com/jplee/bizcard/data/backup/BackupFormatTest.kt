package com.jplee.bizcard.data.backup

import com.jplee.bizcard.data.db.SuggestionEntity
import com.jplee.bizcard.data.db.toEntity
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ReviewField
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException

class BackupFormatTest {
    @get:Rule val temp = TemporaryFolder()
    private val password = "가상 비밀번호 123".toCharArray()
    private val sample = BusinessCard(
        id = 45, name = "김가상", nameEn = "Gasang Kim", company = "가상전자", department = "개발팀",
        jobTitle = "부장", mobile = "010-0000-1234", phone = "02-000-1234", fax = "02-000-1235",
        email = "sample@example.com", website = "https://example.com", address = "예시로 10",
        memo = "예시\n메모 🗂", sourceUri = "content://example/document/1", rawText = "가상\n".repeat(12_000),
        review = CardReview(setOf(ReviewField.NAME), listOf("김예시", "김가람"), listOf("예시전자")),
        favorite = true, createdAt = 111, updatedAt = 222, readVersion = 6,
    ).toEntity()
    private val suggestion = SuggestionEntity(45, "김예시", "Kim", "가상", "팀", "장", "1", "2", "3", "번지")

    private fun write(items: List<BackupItem>, dir: File = temp.root): ByteArray =
        ByteArrayOutputStream().apply { BackupFormat.write(this, password, items, dir) }.toByteArray()

    private fun read(data: ByteArray, secret: CharArray = password): List<BackupItem> =
        BackupFormat.read(data.inputStream(), secret, { error("예상하지 못한 사진") })

    @Test fun allFieldsPhotosAndSuggestionsRoundTrip() {
        val bytes = ByteArray(130_000) { it.toByte() }
        val file = temp.newFile("image.jpg").apply { writeBytes(bytes) }
        val textOnly = BackupItem(sample.copy(id = 0, sourceUri = null, rawText = ""), null)
        val records = listOf(BackupItem(sample.copy(imagePath = file.path), suggestion), textOnly)
        val encrypted = write(records)
        assertFalse(encrypted.toString(Charsets.UTF_8).contains("김가상"))
        assertFalse(encrypted.contentEquals(write(records)))
        val restored = BackupFormat.read(encrypted.inputStream(), password, {
            assertArrayEquals(bytes, it)
            "new.jpg"
        })
        assertEquals(BackupItem(sample.copy(id = 0, imagePath = "new.jpg"), suggestion.copy(cardId = 0)), restored[0])
        assertEquals(textOnly, restored[1])
    }

    @Test fun mergedArchiveIsVersionedAndEncryptedWithItsOwnerIndex() {
        val normal = BackupItem(sample, null)
        assertEquals("BCARD001", write(listOf(normal)).take(8).toByteArray().decodeToString())
        val saved = write(listOf(normal, BackupItem(sample.copy(name = "보관"), null, ownerIndex = 0)))
        assertEquals("BCARD002", saved.take(8).toByteArray().decodeToString())
        val restored = BackupFormat.read(saved.inputStream(), password, { error("no photo") })
        assertEquals(listOf(null, 0), restored.map { it.ownerIndex })
        assertEquals("보관", restored[1].card.name)
        assertThrows(GeneralSecurityException::class.java) {
            BackupFormat.read(saved.clone().apply { this[7] = '1'.code.toByte() }.inputStream(), password, { "" })
        }
    }

    @Test fun archiveCannotPointToItselfOrAnotherArchive() {
        val ordinary = BackupItem(sample, null)
        val archived = ordinary.copy(ownerIndex = 0)
        assertThrows(IllegalArgumentException::class.java) { write(listOf(archived)) }
        assertThrows(IllegalArgumentException::class.java) { write(listOf(ordinary, archived, archived.copy(ownerIndex = 1))) }
    }

    @Test fun wrongPasswordDamageAndTrailingBytesRejected() {
        val data = write(listOf(BackupItem(sample, null)))
        assertThrows(GeneralSecurityException::class.java) { read(data, "wrong-password".toCharArray()) }
        assertThrows(GeneralSecurityException::class.java) {
            read(data.clone().apply { this[lastIndex] = (last().toInt() xor 1).toByte() })
        }
        assertThrows(IOException::class.java) { read(data.copyOf(data.size - 1)) }
        assertThrows(InvalidBackup::class.java) { read(data + 1.toByte()) }
        assertThrows(InvalidBackup::class.java) { read(data.clone().apply { this[0] = 0 }) }
        assertThrows(InvalidBackup::class.java) { read(data.clone().apply { ByteBuffer.wrap(this).putInt(28, Int.MAX_VALUE) }) }
    }

    @Test fun orderAndCountAreAuthenticated() {
        val data = write(listOf(BackupItem(sample, null), BackupItem(sample.copy(name = "김예시"), null)))
        val second = 32 + ByteBuffer.wrap(data).getInt(28)
        val reversed = data.copyOfRange(0, 28) + data.copyOfRange(second, data.size) + data.copyOfRange(28, second)
        assertThrows(GeneralSecurityException::class.java) { read(reversed) }
        assertThrows(GeneralSecurityException::class.java) {
            read(data.copyOf(second).apply { ByteBuffer.wrap(this).putInt(24, 1) })
        }
    }

    @Test fun noSilentLossOrOutsideImageRead() {
        val dir = temp.newFolder("cards")
        val outside = temp.newFile("outside").apply { writeText("가상") }
        for (file in listOf(outside, File(dir, "missing.jpg"))) {
            assertThrows(MissingPhoto::class.java) {
                write(listOf(BackupItem(sample.copy(imagePath = file.path), null)), dir)
            }
        }
        assertThrows(IllegalArgumentException::class.java) { write(emptyList()) }
    }

    @Test fun abandonedFilesOnlyAreCleaned() {
        val active = TransferFiles.folder(temp.root).apply { mkdirs() }
        val old = File(active.parentFile, "old-session").apply { mkdirs() }
        File(old, "sample.jpg").writeBytes(byteArrayOf(1))
        TransferFiles.clearPreviousSessions(temp.root)
        assertFalse(old.exists())
        assertEquals(true, active.isDirectory)
    }
}
