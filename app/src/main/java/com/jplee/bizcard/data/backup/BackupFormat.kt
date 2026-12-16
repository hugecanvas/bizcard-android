package com.jplee.bizcard.data.backup

import com.jplee.bizcard.data.CardImageFiles
import com.jplee.bizcard.data.SearchText
import com.jplee.bizcard.data.db.CardEntity
import com.jplee.bizcard.data.db.SuggestionEntity
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal data class BackupItem(
    val card: CardEntity,
    val suggestion: SuggestionEntity?,
    /** 파일 안에서 앞에 나온 대표 명함 순번. 기기별 DB id는 저장하지 않는다. */
    val ownerIndex: Int? = null,
)
internal class MissingPhoto : IOException()
internal class InvalidBackup : IOException()
internal class BackupTooLarge : IOException()

/**
 * 명함서랍 파일 v1과 병합 관계를 담는 v2. 매번 새 salt로 키를 만들고 명함 한 장씩 인증·암호화한다.
 * 헤더와 순번을 인증하므로 중간 잘림, 순서 변경, 다른 백업의 사진 끼워 넣기를 거부한다.
 * 파일 경로, Room 기본 키, 검색 보조 열은 이 기기에서 다시 만든다.
 */
internal object BackupFormat {
    private val magic = "BCARD001".toByteArray()
    private val mergedMagic = "BCARD002".toByteArray()
    private const val SALT_SIZE = 16
    private const val TAG_SIZE = 16
    private const val MAX_CARDS = 100_000
    private const val MAX_PHOTO = 8 * 1024 * 1024
    private const val MAX_TEXT = 512 * 1024
    private const val MAX_TOTAL_TEXT = 32 * 1024 * 1024

    fun write(
        stream: OutputStream,
        password: CharArray,
        items: List<BackupItem>,
        cardsDir: File,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ) {
        require(password.size >= 8 && items.isNotEmpty())
        if (items.size > MAX_CARDS) throw BackupTooLarge()
        val salt = ByteArray(SALT_SIZE).also { SecureRandom().nextBytes(it) }
        val withOwners = items.any { it.ownerIndex != null }
        val header = header(if (withOwners) mergedMagic else magic, salt, items.size)
        val key = key(password, salt)
        val output = DataOutputStream(stream)
        output.write(header)
        var textBytes = 0L
        items.forEachIndexed { index, item ->
            progress(index, items.size)
            val buffer = ByteArrayOutputStream()
            val data = DataOutputStream(buffer)
            if (withOwners) {
                val owner = item.ownerIndex
                require(owner == null || (owner in 0 until index && items[owner].ownerIndex == null))
                data.writeInt(owner ?: -1)
            }
            data.writeFields(item)
            textBytes += buffer.size()
            if (buffer.size() > MAX_TEXT || textBytes > MAX_TOTAL_TEXT) throw BackupTooLarge()
            item.card.imagePath?.let { path ->
                val file = File(path)
                if (!CardImageFiles.isInside(cardsDir, path) || !file.isFile || file.length() == 0L) throw MissingPhoto()
                if (file.length() > MAX_PHOTO) throw BackupTooLarge()
                val size = file.length().toInt()
                val photo = ByteArray(size)
                DataInputStream(file.inputStream()).use {
                    it.readFully(photo)
                    if (it.read() != -1) throw MissingPhoto()
                }
                data.write(photo)
            }
            val encrypted = cipher(Cipher.ENCRYPT_MODE, key, index, header).doFinal(buffer.toByteArray())
            output.writeInt(encrypted.size)
            output.write(encrypted)
        }
        output.flush()
    }

    fun read(
        stream: InputStream,
        password: CharArray,
        storePhoto: (ByteArray) -> String,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ): List<BackupItem> {
        val input = DataInputStream(stream)
        val marker = ByteArray(magic.size).also { input.readFully(it) }
        val withOwners = marker.contentEquals(mergedMagic)
        if (!withOwners && !marker.contentEquals(magic)) throw InvalidBackup()
        val salt = ByteArray(SALT_SIZE).also { input.readFully(it) }
        val count = input.readInt()
        if (count !in 1..MAX_CARDS) throw InvalidBackup()
        val header = header(marker, salt, count)
        val key = key(password, salt)
        var textBytes = 0L
        val archived = BooleanArray(count)
        val items = List(count) { index ->
            progress(index, count)
            val length = input.readInt()
            if (length !in TAG_SIZE..(MAX_PHOTO + MAX_TEXT + TAG_SIZE)) throw InvalidBackup()
            val encrypted = ByteArray(length).also { input.readFully(it) }
            val plain = cipher(Cipher.DECRYPT_MODE, key, index, header).doFinal(encrypted)
            val data = DataInputStream(ByteArrayInputStream(plain))
            val owner = if (withOwners) data.readInt() else -1
            if (owner != -1 && (owner !in 0 until index || archived[owner])) throw InvalidBackup()
            archived[index] = owner >= 0
            val item = data.readFields().copy(ownerIndex = owner.takeIf { it >= 0 })
            val photoSize = data.available()
            val metaSize = plain.size - photoSize
            textBytes += metaSize
            if (metaSize > MAX_TEXT || textBytes > MAX_TOTAL_TEXT || photoSize > MAX_PHOTO) throw InvalidBackup()
            if (photoSize == 0) item else {
                val path = storePhoto(ByteArray(photoSize).also { data.readFully(it) })
                item.copy(card = item.card.copy(imagePath = path))
            }
        }
        if (input.read() != -1) throw InvalidBackup()
        return items
    }

    private fun header(marker: ByteArray, salt: ByteArray, count: Int): ByteArray =
        ByteBuffer.allocate(magic.size + SALT_SIZE + 4).put(marker).put(salt).putInt(count).array()

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, 600_000, 256)
        try {
            val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return try { SecretKeySpec(raw, "AES") } finally { raw.fill(0) }
        } finally {
            spec.clearPassword()
        }
    }

    private fun cipher(mode: Int, key: SecretKeySpec, index: Int, header: ByteArray): Cipher {
        // 한 키는 파일 하나에만 쓰며, 레코드마다 서로 다른 96비트 IV를 사용한다.
        val iv = ByteBuffer.allocate(12).putLong(0L).putInt(index).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(128, iv))
            updateAAD(header)
        }
    }

    private fun DataOutputStream.writeFields(item: BackupItem) {
        with(item.card) {
            listOf(name, nameEn, company, department, jobTitle, mobile, phone, fax, email, website,
                address, memo, sourceUri.orEmpty(), rawText, reviewFields, nameCandidates, companyCandidates)
                .forEach { text(it) }
            writeBoolean(favorite)
            writeLong(createdAt)
            writeLong(updatedAt)
            writeInt(readVersion)
        }
        writeBoolean(item.suggestion != null)
        item.suggestion?.run {
            listOf(name, nameEn, company, department, jobTitle, mobile, phone, fax, address).forEach { text(it) }
        }
    }

    private fun DataInputStream.readFields(): BackupItem {
        val name = text()
        val nameEn = text()
        val company = text()
        val department = text()
        val jobTitle = text()
        val mobile = text()
        val phone = text()
        val fax = text()
        val card = CardEntity(
            name = name, nameEn = nameEn, company = company, department = department, jobTitle = jobTitle,
            mobile = mobile, phone = phone, fax = fax, email = text(), website = text(), address = text(),
            memo = text(), imagePath = null, sourceUri = text().ifBlank { null }, rawText = text(),
            reviewFields = text(), nameCandidates = text(), companyCandidates = text(),
            favorite = readBoolean(), createdAt = readLong(), updatedAt = readLong(), readVersion = readInt(),
            searchDigits = SearchText.searchDigits(mobile, phone, fax),
            searchInitials = SearchText.searchInitials(name, company),
        )
        val suggestion = if (readBoolean()) {
            SuggestionEntity(0, text(), text(), text(), text(), text(), text(), text(), text(), text())
        } else null
        return BackupItem(card, suggestion)
    }

    // writeUTF의 65,535바이트 한도보다 긴 OCR 원문과 여러 줄 메모도 보존한다.
    private fun DataOutputStream.text(value: String) {
        val bytes = value.toByteArray()
        if (bytes.size > MAX_TEXT) throw BackupTooLarge()
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.text(): String {
        val size = readInt()
        if (size !in 0..minOf(MAX_TEXT, available())) throw InvalidBackup()
        return ByteArray(size).also { readFully(it) }.toString(Charsets.UTF_8)
    }
}
