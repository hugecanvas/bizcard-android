package com.jplee.bizcard.scan

import java.io.ByteArrayOutputStream

/**
 * 명함 원본의 중복 방지 키(BusinessCard.sourceUri / ImportRecord.sourceUri) 규칙이에요.
 *
 * 키는 선택한 폴더(tree)와 무관한 document URI예요:
 * `content://<authority>/document/<documentId>` = DocumentsContract.buildDocumentUri(authority, documentId)
 * 그래서 `Pictures/명함`을 쓰다가 `Pictures`로 폴더를 바꿔도 같은 파일은 같은 키가 돼요.
 * 파일을 열 때는 현재 폴더 tree URI와 documentId로 접근 URI를 다시 만들어요.
 *
 * Android API 없이 문자열만 다뤄서 JVM 단위 테스트로 검증해요.
 * 인코딩은 android.net.Uri.encode와 같아요(영문·숫자·`_-!.~'()*`만 그대로, 나머지는 UTF-8 %XX 대문자).
 * 이 형식을 바꾸면 DB 마이그레이션(data/db/Migrations)도 새로 만들어야 해요.
 */
object DocumentKeys {

    private const val SCHEME_PREFIX = "content://"
    private const val PATH_TREE = "tree"
    private const val PATH_DOCUMENT = "document"
    private const val UNRESERVED = "_-!.~'()*"
    private const val HEX = "0123456789ABCDEF"

    /** authority + documentId → 정규화 키 */
    fun documentKey(authority: String, documentId: String): String =
        "$SCHEME_PREFIX$authority/$PATH_DOCUMENT/${encode(documentId)}"

    /**
     * tree 기반 document URI(`content://a/tree/T/document/D`)나 이미 정규화된 URI(`content://a/document/D`)를
     * 정규화 키로 바꿔요. 해석할 수 없으면(tree URI 자체, 다른 형식) null이에요.
     */
    fun normalize(uri: String): String? {
        val parsed = parse(uri) ?: return null
        return documentKey(parsed.authority, parsed.documentId)
    }

    /** 키(또는 tree 기반 URI)의 documentId (예: "primary:Pictures/명함/a.jpg") */
    fun documentIdOf(uri: String): String? = parse(uri)?.documentId

    /** 키(또는 tree 기반 URI)의 authority (예: "com.android.externalstorage.documents") */
    fun authorityOf(uri: String): String? = parse(uri)?.authority

    /** 예전 기록에 파일 이름이 없을 때 documentId의 마지막 경로 조각으로 채워요. 경로 형식이 아니면 "" */
    fun fileNameOf(uri: String): String {
        val documentId = documentIdOf(uri) ?: return ""
        if ('/' !in documentId) return ""
        return documentId.trimEnd('/').substringAfterLast('/')
    }

    private class Parsed(val authority: String, val documentId: String)

    private fun parse(uri: String): Parsed? {
        if (!uri.startsWith(SCHEME_PREFIX, ignoreCase = true)) return null
        val rest = uri.substring(SCHEME_PREFIX.length).substringBefore('#').substringBefore('?')
        val slash = rest.indexOf('/')
        if (slash <= 0) return null
        val authority = rest.substring(0, slash)
        val segments = rest.substring(slash + 1).split('/')
        val encodedDocumentId = when {
            segments.size == 4 && segments[0] == PATH_TREE && segments[2] == PATH_DOCUMENT -> segments[3]
            segments.size == 2 && segments[0] == PATH_DOCUMENT -> segments[1]
            else -> return null
        }
        val documentId = decode(encodedDocumentId)
        if (documentId.isEmpty()) return null
        return Parsed(authority, documentId)
    }

    /** android.net.Uri.encode(value)와 같은 규칙 */
    internal fun encode(value: String): String {
        val out = StringBuilder(value.length + 16)
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val b = byte.toInt() and 0xFF
            val c = b.toChar()
            if (b < 0x80 && (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in UNRESERVED)) {
                out.append(c)
            } else {
                out.append('%').append(HEX[b shr 4]).append(HEX[b and 0x0F])
            }
        }
        return out.toString()
    }

    /** %XX를 UTF-8로 풀어요. `+`는 공백으로 바꾸지 않아요(android.net.Uri.decode와 같음). */
    internal fun decode(value: String): String {
        if ('%' !in value) return value
        val bytes = ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            if (value[i] == '%' && i + 2 < value.length) {
                val hi = Character.digit(value[i + 1], 16)
                val lo = Character.digit(value[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    bytes.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            val codePoint = value.codePointAt(i)
            val chunk = String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8)
            bytes.write(chunk, 0, chunk.size)
            i += Character.charCount(codePoint)
        }
        return bytes.toString(Charsets.UTF_8.name())
    }
}
