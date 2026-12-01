package com.jplee.bizcard.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 회사 이름 비교(v1.2, 순수 Kotlin).
 * 표기만 다른 이름("(주)가상전기", "가상전기 주식회사")은 같은 이름으로, 한두 획만 다르게 읽은 이름("가상전기", "가상전거")은
 * 비슷한 이름으로 봐요.
 */
object CompanyNames {

    private val markers = Regex(
        """주식회사|株式會社|유한회사|有限會社|[(（]\s*[주유株]\s*[)）]|[㈜㈱]|""" +
            """(?i:(?<![a-z])(?:co\s*\.?\s*,?\s*ltd\.?|co\.|ltd\.?|inc\.?|corp\.?|corporation)(?![a-z]))""",
    )

    /** 회사 도메인으로 보지 않는 무료 메일·블로그 서비스 */
    private val freeMailProviders = setOf(
        "gmail", "naver", "daum", "hanmail", "kakao", "nate", "hotmail", "outlook", "yahoo", "icloud", "live", "paran", "chol",
        "korea", "empal", "dreamwiz", "lycos", "freechal", "unitel", "hitel", "kornet", "msn", "tistory", "instagram",
        "facebook", "youtube",
    )

    private const val INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private const val VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
    private const val FINALS = "ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"

    /** 무료 메일·블로그 주소인지("naver.com", "blog.naver.com"). 이 도메인으로는 같은 회사인지 알 수 없어요. */
    fun isFreeMailHost(host: String): Boolean = host.lowercase().split('.').any { it in freeMailProviders }

    /** 법인 표시·기호·띄어쓰기·대소문자를 뺀 핵심 이름 */
    fun key(name: String): String = markers.replace(name, "").filter(Char::isLetterOrDigit).lowercase()

    /** 핵심 이름이 같은지. 핵심 이름이 없으면(법인 표시뿐) 같지 않아요. */
    fun isSame(a: String, b: String): Boolean = key(a).let { it.isNotEmpty() && it == key(b) }

    /** 핵심 이름이 다르지만 글자 몇 획만 다르게 읽은 것처럼 비슷한지 */
    fun isSimilar(a: String, b: String): Boolean {
        val x = key(a)
        val y = key(b)
        if (x == y || min(x.length, y.length) < 2 || abs(x.length - y.length) > 1) return false
        return jamoDistance(x, y) <= min(4, max(2, max(x.length, y.length) / 2))
    }

    /** 한글을 자모로 풀어 잰 편집 거리 */
    fun jamoDistance(a: String, b: String): Int {
        val x = toJamo(a)
        val y = toJamo(b)
        var previous = IntArray(y.length + 1) { it }
        for (i in x.indices) {
            val current = IntArray(y.length + 1)
            current[0] = i + 1
            for (j in y.indices) {
                val change = previous[j] + if (x[i] == y[j]) 0 else 1
                current[j + 1] = min(change, min(previous[j + 1], current[j]) + 1)
            }
            previous = current
        }
        return previous[y.length]
    }

    private fun toJamo(text: String): String = buildString {
        for (c in text) {
            if (c !in '가'..'힣') {
                append(c)
                continue
            }
            val code = c - '가'
            append(INITIALS[code / 588])
            append(VOWELS[code % 588 / 28])
            val final = code % 28
            if (final > 0) append(FINALS[final - 1])
        }
    }
}
