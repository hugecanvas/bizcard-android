package com.jplee.bizcard.ui.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** 즐겨찾기 별 색 (진한 앰버). 흰 배경 대비 약 3.8:1, 다크 배경 대비 약 4.9:1이라 비텍스트 기준 3:1을 넘어요. */
const val FAVORITE_STAR_ARGB: Long = 0xFFB07800

/** WCAG 2.x 대비 계산 (순수 로직, 단위 테스트용). 색은 0xAARRGGBB, 알파는 무시해요. */
object ColorContrast {

    fun relativeLuminance(argb: Long): Double {
        fun channel(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF).toDouble() / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    fun ratio(a: Long, b: Long): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }
}
