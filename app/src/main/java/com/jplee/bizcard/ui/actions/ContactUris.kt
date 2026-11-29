package com.jplee.bizcard.ui.actions

import com.jplee.bizcard.domain.PhoneNumbers
import java.net.URLEncoder

/**
 * 인텐트에 넣을 URI 문자열을 만드는 순수 로직이에요 (android.net.Uri 없이 JVM 테스트 가능).
 * 값이 비어 있어 연결할 수 없으면 null을 돌려줘요.
 *
 * 정규식은 Android(ICU)와 JVM에서 똑같이 해석되도록 문자 클래스 안에 ':' 같은 기호를 두지 않아요.
 */
object ContactUris {

    private val SCHEME_REGEX = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://(.*)$", RegexOption.DOT_MATCHES_ALL)

    /** "내선 123", "ext. 123", "x123", "#123" 같은 내선 표기 */
    private val EXTENSION_REGEX = Regex(
        "(?:내선|ext\\.?|extension|x|#)\\s*(?:\\.|:)?\\s*(\\d{1,6})",
        RegexOption.IGNORE_CASE,
    )

    /** 대표 번호 뒤에 붙는 다른 번호 구분자 ("02-0000-1234~5", "010-0000-1234 / 010-0000-5678") */
    private val ALTERNATE_SEPARATORS = charArrayOf('~', '/', ',', ';')

    /** 웹 지도 검색 주소 (지도 앱이 없을 때 브라우저로 열어요) */
    const val WEB_MAP_SEARCH = "https://map.naver.com/p/search/"

    /** 번호 문자열을 대표 번호와 내선 번호로 나눠요. */
    data class DialNumber(val main: String, val extension: String?)

    fun parseNumber(number: String): DialNumber {
        val extMatch = EXTENSION_REGEX.find(number)
        val beforeExt = if (extMatch != null) number.substring(0, extMatch.range.first) else number
        val main = firstNumber(beforeExt)
        return DialNumber(main = PhoneNumbers.dialable(main), extension = extMatch?.groupValues?.get(1))
    }

    /**
     * "tel:" + 대표 번호(숫자와 +). 내선이 있으면 쉼표(잠시 대기) 뒤에 붙여요.
     * 예: "02-0000-1234 내선 123" → "tel:0200001234,123"
     */
    fun tel(number: String): String? {
        val parsed = parseNumber(number)
        if (parsed.main.isEmpty()) return null
        return if (parsed.extension.isNullOrEmpty()) "tel:${parsed.main}" else "tel:${parsed.main},${parsed.extension}"
    }

    /** "smsto:" + 대표 번호 (내선은 빼요) */
    fun sms(number: String): String? =
        parseNumber(number).main.takeIf { it.isNotEmpty() }?.let { "smsto:$it" }

    /** 휴대폰 번호(010, 011, 016~019, +82 10…)인지. 문자 보내기는 휴대폰 번호에만 보여요. */
    fun isMobile(number: String): Boolean {
        val digits = PhoneNumbers.toDomesticDigits(parseNumber(number).main)
        return digits.startsWith("01") && digits.length in 10..11
    }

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
    fun geo(address: String): String? = normalizeAddress(address)?.let { "geo:0,0?q=" + encode(it) }

    /** 지도 앱이 없을 때 여는 웹 지도 검색 주소 */
    fun webMap(address: String): String? = normalizeAddress(address)?.let { WEB_MAP_SEARCH + encode(it) }

    /** RFC 3986 스타일 퍼센트 인코딩 (공백 → %20) */
    fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")

    private fun normalizeAddress(address: String): String? =
        address.trim().replace(Regex("\\s+"), " ").takeIf { it.isNotEmpty() }

    /** 구분자 앞부분이 전화번호로 충분히 길면(숫자 7자리 이상) 그 부분만 대표 번호로 써요. */
    private fun firstNumber(value: String): String {
        val cut = value.indexOfAny(ALTERNATE_SEPARATORS)
        if (cut < 0) return value
        val head = value.substring(0, cut)
        return if (PhoneNumbers.digitsOnly(head).length >= 7) head else value
    }
}
