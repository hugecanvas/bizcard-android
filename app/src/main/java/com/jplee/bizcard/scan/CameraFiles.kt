package com.jplee.bizcard.scan

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/** 카메라가 쓰는 파일과 사용자가 촬영을 확정한 파일을 구분해요. 한 번에 한 장만 처리해요. */
internal class CameraFiles(private val directory: File) {
    fun prepare(): File {
        check(pending() == null)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
        // 결과를 받지 못하고 앱이 종료된 이전 촬영은 가져오지 않아요.
        directory.listFiles()?.filter { validName.matches(it.name) }?.forEach { it.delete() }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val name = "BizCard_${stamp}_${UUID.randomUUID().toString().take(8)}.jpg"
        return File(directory, name).also { if (!it.createNewFile()) throw IOException() }
    }

    fun cancel(name: String) {
        if (validName.matches(name)) File(directory, name).delete()
    }

    fun confirm(name: String, validImage: (File) -> Boolean): File {
        require(validName.matches(name))
        val photo = File(directory, name)
        if (photo.length() == 0L || !validImage(photo)) {
            cancel(name)
            throw IOException()
        }
        val pending = File(directory, name + SUFFIX)
        if (pending.exists() || !photo.renameTo(pending)) throw IOException()
        return pending
    }

    fun pending(): File? = directory.listFiles()?.firstOrNull {
        it.name.endsWith(SUFFIX) && validName.matches(it.name.removeSuffix(SUFFIX))
    }

    companion object {
        private const val SUFFIX = ".pending"
        private val validName = Regex("BizCard_[0-9]{8}_[0-9]{6}_[a-f0-9]{8}[.]jpg")

        /** 저장 직후 앱이 종료돼도 재시도 시 같은 원본을 한 번 더 만들지 않도록 확인해요. */
        fun matches(photo: File, saved: InputStream): Boolean {
            fun digest(input: InputStream): ByteArray {
                val hash = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    hash.update(buffer, 0, count)
                }
                return hash.digest()
            }
            return photo.inputStream().use { digest(it) }.contentEquals(digest(saved))
        }
    }
}
