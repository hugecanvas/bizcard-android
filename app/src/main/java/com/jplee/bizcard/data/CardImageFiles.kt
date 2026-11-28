package com.jplee.bizcard.data

import java.io.File
import java.io.IOException

/** 앱 내부 명함 이미지 파일(filesDir/cards/) 관련 순수 로직. */
object CardImageFiles {

    const val DIR_NAME = "cards"

    /**
     * [path]가 [dir] 안(하위 폴더 포함)의 파일인지. `..` 등은 정규 경로로 풀어서 비교해요.
     * dir 자체이거나 밖이면 false.
     */
    fun isInside(dir: File, path: String): Boolean {
        if (path.isBlank()) return false
        return try {
            val base = dir.canonicalFile
            var parent: File? = File(path).canonicalFile.parentFile
            while (parent != null) {
                if (parent == base) return true
                parent = parent.parentFile
            }
            false
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    /** [dir] 안의 파일이면 지워요. @return 실제로 지웠으면 true */
    fun deleteIfInside(dir: File, path: String?): Boolean {
        if (path == null || !isInside(dir, path)) return false
        val file = File(path)
        return file.isFile && file.delete()
    }
}
