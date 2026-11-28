package com.jplee.bizcard.domain

/** 전화번호 공용 유틸 (parser/data/ui가 함께 써요). */
object PhoneNumbers {

    /** 숫자만 남겨요. "+82 10-1234-5678" → "821012345678" */
    fun digitsOnly(value: String): String = value.filter { it.isDigit() }

    /** 국가번호 82로 시작하면 국내 형식(0으로 시작)으로 바꾼 숫자열을 돌려줘요. */
    fun toDomesticDigits(value: String): String {
        val digits = digitsOnly(value)
        // 국내 번호는 0 또는 1(15xx 등)로 시작하므로 82로 시작하면 국제 형식이에요.
        return if (digits.startsWith("82") && digits.length >= 10) "0" + digits.substring(2) else digits
    }

    /**
     * 한국 전화번호를 보기 좋은 형식으로 바꿔요. 알 수 없는 형식이면 원문을 다듬어 돌려줘요.
     * 010-1234-5678, 02-123-4567, 02-1234-5678, 031-123-4567, 1588-1234
     */
    fun format(value: String): String {
        val d = toDomesticDigits(value)
        return when {
            d.length == 8 && (d.startsWith("15") || d.startsWith("16") || d.startsWith("18")) ->
                "${d.substring(0, 4)}-${d.substring(4)}"
            d.startsWith("02") && d.length == 9 -> "02-${d.substring(2, 5)}-${d.substring(5)}"
            d.startsWith("02") && d.length == 10 -> "02-${d.substring(2, 6)}-${d.substring(6)}"
            d.startsWith("0") && d.length == 10 -> "${d.substring(0, 3)}-${d.substring(3, 6)}-${d.substring(6)}"
            d.startsWith("0") && d.length == 11 -> "${d.substring(0, 3)}-${d.substring(3, 7)}-${d.substring(7)}"
            else -> value.trim()
        }
    }

    /** 다이얼/문자 인텐트에 넣을 번호 (숫자와 + 만) */
    fun dialable(value: String): String = value.filter { it.isDigit() || it == '+' }
}
