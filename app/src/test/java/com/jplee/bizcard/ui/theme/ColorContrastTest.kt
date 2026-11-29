package com.jplee.bizcard.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorContrastTest {

    @Test
    fun `대비 계산 기준값`() {
        assertEquals(21.0, ColorContrast.ratio(0xFFFFFFFF, 0xFF000000), 0.01)
        assertEquals(1.0, ColorContrast.ratio(0xFF1F4FD8, 0xFF1F4FD8), 0.001)
    }

    @Test
    fun `즐겨찾기 별은 흰 배경과 다크 배경 모두 3대1 이상`() {
        val onWhite = ColorContrast.ratio(FAVORITE_STAR_ARGB, 0xFFFFFFFF)
        val onLightSurface = ColorContrast.ratio(FAVORITE_STAR_ARGB, 0xFFFAF8FF)
        val onDark = ColorContrast.ratio(FAVORITE_STAR_ARGB, 0xFF121318)
        assertTrue("흰 배경 대비 $onWhite", onWhite >= 3.0)
        assertTrue("밝은 표면 대비 $onLightSurface", onLightSurface >= 3.0)
        assertTrue("다크 배경 대비 $onDark", onDark >= 3.0)
    }

    @Test
    fun `이전 별 색은 기준에 못 미쳤다`() {
        assertTrue(ColorContrast.ratio(0xFFF2B200, 0xFFFFFFFF) < 3.0)
    }
}
