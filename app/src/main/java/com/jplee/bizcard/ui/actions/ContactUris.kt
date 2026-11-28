package com.jplee.bizcard.ui.actions

import com.jplee.bizcard.domain.PhoneNumbers
import java.net.URLEncoder

/**
 * 인텐트에 넣을 URI 문자열을 만드는 순수 로직이에요 (android.net.Uri 없이 JVM 테스트 가능).
 * 값이 비어 있어 연결할 수 없으면 null을 돌려줘요.
 */
object ContactUris {

    private val SCHEME_REGEX = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://(.*)$", RegexOption.DOT_MATCHES_ALL)

    /** "tel:" + 숫자와 + 만 남긴 번호 */
    fun tel(number: String): String? =
        PhoneNumbers.dialable(number).takeIf { it.isNotEmpty() }?.let { "tel:$it" }

    /** "smsto:" + 숫자와 + 만 남긴 번호 */
    fun sms(number: String): String? =
        PhoneNumbers.dialable(number).takeIf { it.isNotEmpty() }?.let { "smsto:$it" }

    /** "mailto:" + 공백을 뺀 주소 */
    fun mailto(email: String): String? =
        email.filterNot { it.isWhitespace() }
            .removePrefix("mailto:")
            .takeIf { it.isNotEmpty() }
            ?.let { "mailto:$it" }

    /**
     * 웹 주소를 브라우저가 열 수 있는 형태로 정규화해요.
     * - 앞뒤/중간 공백 제거 (OCR이 "www. example.com"처럼 띄어 쓰는 경우)
     * - 스킴이 없으면 https:// 를 붙임
     * - 스킴은 소문자로 (인텐트 필터는 대소문자를 구분해요)
     */
    fun web(url: String): String? {
        val compact = url.filterNot { it.isWhitespace() }
        if (compact.isEmpty()) return null
        val match = SCHEME_REGEX.matchEntire(compact)
        return if (match != null) {
            val scheme = match.groupValues[1].lowercase()
            val rest = match.groupValues[2]
            if (rest.isEmpty()) null else "$scheme://$rest"
        } else {
            val withoutSlashes = compact.trimStart('/')
            if (withoutSlashes.isEmpty()) null else "https://$withoutSlashes"
        }
    }

    /** "geo:0,0?q=" + URL 인코딩한 주소 (공백은 %20) */
    fun geo(address: String): String? {
        val trimmed = address.trim().replace(Regex("\\s+"), " ")
        if (trimmed.isEmpty()) return null
        return "geo:0,0?q=" + encode(trimmed)
    }

    /** RFC 3986 스타일 퍼센트 인코딩 (공백 → %20) */
    fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")
}
