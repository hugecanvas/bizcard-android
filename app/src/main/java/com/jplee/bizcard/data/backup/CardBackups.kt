package com.jplee.bizcard.data.backup

import android.graphics.BitmapFactory
import androidx.room.withTransaction
import com.jplee.bizcard.data.CardImageFiles
import com.jplee.bizcard.data.db.BizCardDatabase
import com.jplee.bizcard.data.db.CardEntity
import com.jplee.bizcard.data.db.ImportEntity
import com.jplee.bizcard.domain.model.ImportStatus
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

internal data class BackupCounts(val cards: Int, val photos: Int, val archived: Int = 0)
internal data class RestoreCounts(val added: Int, val skipped: Int, val repaired: Int, val archived: Int = 0)
internal class EmptyLibrary : IOException()

internal class RestorePreview(
    internal val items: List<BackupItem>,
    internal val staging: File,
) : Closeable {
    val counts = items.counts()
    override fun close() { staging.deleteRecursively() }
}

private fun List<BackupItem>.counts(): BackupCounts {
    val hidden = count { it.ownerIndex != null }
    return BackupCounts(size - hidden, count { it.card.imagePath != null }, hidden)
}

/** 한 화면의 IO 코루틴에서 실행한다. 외부 파일이 지정한 경로에 쓰지 않는다. */
internal class CardBackups(
    private val db: BizCardDatabase,
    private val cardsDir: File,
    private val workDir: File,
) {
    private val dao = db.cardDao()

    suspend fun export(
        output: OutputStream,
        password: CharArray,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ): BackupCounts {
        // 스냅샷을 얻은 뒤 트랜잭션을 닫아 느린 암호화/파일 쓰기가 스캔을 막지 않게 한다.
        val items = db.withTransaction {
            val suggestions = dao.backupSuggestions().associateBy { it.cardId }
            val rows = dao.backupCards().sortedBy { it.mergedInto != null }
            val positions = rows.mapIndexed { index, row -> row.id to index }.toMap()
            rows.map { row ->
                val owner = row.mergedInto?.let { positions.getValue(it) }
                BackupItem(row, suggestions[row.id], owner)
            }
        }
        if (items.isEmpty()) throw EmptyLibrary()
        val context = currentCoroutineContext()
        BackupFormat.write(output, password, items, cardsDir) { done, total ->
            context.ensureActive()
            progress(done, total)
        }
        return items.counts()
    }

    suspend fun preview(
        input: InputStream,
        password: CharArray,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ): RestorePreview {
        val dir = File(workDir, UUID.randomUUID().toString())
        if (!dir.mkdirs()) throw IOException()
        val context = currentCoroutineContext()
        try {
            val items = BackupFormat.read(input, password, { photo ->
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(photo, 0, photo.size, options)
                if (options.outMimeType != "image/jpeg" || options.outWidth !in 1..2048 ||
                    options.outHeight !in 1..2048
                ) throw InvalidBackup()
                val target = File(dir, "${UUID.randomUUID()}.jpg")
                target.outputStream().use {
                    it.write(photo)
                    it.fd.sync()
                }
                target.absolutePath
            }) { done, total ->
                context.ensureActive()
                progress(done, total)
            }
            return RestorePreview(items, dir)
        } catch (error: Throwable) {
            dir.deleteRecursively()
            throw error
        }
    }

    // 재실행할 때 같은 원본은 한 장씩 대응시킨다. 이전 버전에서 이미 중복된 명함도
    // 새 기기로 처음 옮길 때는 모두 보존한다. 이름이나 번호만 같은 사람은 합치지 않는다.
    private fun identity(card: CardEntity): Any = card.sourceUri?.takeIf { it.isNotBlank() }
        ?: card.copy(id = 0, imagePath = null, searchDigits = "", searchInitials = "", mergedInto = null)

    suspend fun restore(preview: RestorePreview): RestoreCounts = withContext(NonCancellable) {
        if (!cardsDir.isDirectory && !cardsDir.mkdirs()) throw IOException()
        val moved = mutableListOf<File>()
        var committed = false
        try {
            val result = db.withTransaction {
                val remaining = dao.backupCards().groupBy(::identity).mapValues { ArrayDeque(it.value) }
                var added = 0
                var repaired = 0
                var archived = 0
                val owners = LongArray(preview.items.size)
                for ((index, item) in preview.items.withIndex()) {
                    val (card, suggestion, ownerIndex) = item
                    val existing = remaining[identity(card)]?.removeFirstOrNull()
                    // 기존 명함은 다시 병합하거나 덮어쓰지 않는다. 새 보관본만 현재 대표에 연결한다.
                    if (existing != null) owners[index] = existing.mergedInto ?: existing.id
                    if (existing != null &&
                        (card.imagePath == null || existing.imagePath?.let { File(it).isFile } == true)
                    ) continue

                    val path = card.imagePath?.let { staged ->
                        val photo = File(staged)
                        val target = File(cardsDir, "${UUID.randomUUID()}.jpg")
                        if (!CardImageFiles.isInside(preview.staging, staged) || !photo.isFile ||
                            target.exists() || !photo.renameTo(target)
                        ) throw IOException()
                        moved.add(target)
                        target.absolutePath
                    }
                    if (existing != null) {
                        dao.update(existing.copy(imagePath = path))
                        repaired++
                        continue
                    }
                    val owner = ownerIndex?.let { require(owners[it] > 0); owners[it] }
                    val id = dao.insert(card.copy(id = 0, imagePath = path, mergedInto = owner))
                    owners[index] = owner ?: id
                    if (suggestion != null) dao.upsertSuggestion(suggestion.copy(cardId = id))
                    card.sourceUri?.let { uri ->
                        dao.upsertImport(ImportEntity(uri, 0L, 0L, id, ImportStatus.IMPORTED.name, card.createdAt))
                    }
                    if (owner == null) added++ else archived++
                }
                RestoreCounts(added, preview.items.size - added - archived - repaired, repaired, archived)
            }
            committed = true
            result
        } finally {
            if (!committed) moved.forEach { it.delete() }
            preview.close()
        }
    }
}
