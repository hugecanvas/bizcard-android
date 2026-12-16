package com.jplee.bizcard.data.backup

import java.io.File
import java.util.UUID

/** 강제 종료로 남은 임시 사본은 다음 실행 때 정리한다. 새 작업과 폴더를 공유하지 않는다. */
internal object TransferFiles {
    private val session = UUID.randomUUID().toString()

    fun folder(cacheDir: File) = File(File(cacheDir, "card-transfer"), session)

    fun clearPreviousSessions(cacheDir: File) {
        val active = folder(cacheDir)
        active.parentFile?.listFiles()?.filter { it != active && it.isDirectory }?.forEach {
            it.deleteRecursively()
        }
    }
}
