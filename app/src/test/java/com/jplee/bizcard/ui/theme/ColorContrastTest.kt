package com.jplee.bizcard.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ColorContrastTest {

    private val palettes = mapOf("밝은 화면" to Palette.Light, "어두운 화면" to Palette.Dark)

    @Test
    fun `대비 계산 기준값`() {
        assertEquals(21.0, ColorContrast.ratio(0xFFFFFFFF, 0xFF000000), 0.01)
        assertEquals(1.0, ColorContrast.ratio(0xFF0D4A45, 0xFF0D4A45), 0.001)
    }

    @Test
    fun `글자는 바탕과 4_5대1 이상이에요`() {
        for ((name, p) in palettes) {
            val pairs = mapOf(
                "머리글 글자" to (p.onHeader to p.header),
                "머리글 보조 글자" to (p.onHeaderMuted to p.header),
                "머리글 검색 글자" to (p.onHeaderField to p.headerField),
                "머리글 동그란 버튼 위 글자" to (p.onHeader to p.headerField),
                "시트 글자" to (p.text to p.sheet),
                "시트 보조 글자" to (p.textMuted to p.sheet),
                "설정 바탕의 보조 글자" to (p.textMuted to p.page),
                "카드 글자" to (p.text to p.card),
                "카드 보조 글자" to (p.textMuted to p.card),
                "설정 제목" to (p.primary to p.page),
                "강조 글자" to (p.primary to p.sheet),
                "주요 버튼" to (p.onPrimary to p.primary),
                "옅은 버튼" to (p.onTonal to p.tonal),
                "옅은 바탕의 글자" to (p.text to p.tonal),
                "확인 필요 글자" to (p.attention to p.sheet),
                "확인 필요 표시" to (p.attention to p.attentionContainer),
                "확인이 필요한 입력 칸" to (p.text to p.attentionField),
                "정렬(선택)" to (p.onToggleSelected to p.toggleSelected),
                "정렬(선택 안 함)" to (p.textMuted to p.toggle),
                "알림" to (p.onSnackbar to p.snackbar),
                "알림 버튼" to (p.snackbarAction to p.snackbar),
                "오류 글자" to (p.error to p.sheet),
                "오류 안내" to (p.onErrorContainer to p.errorContainer),
            )
            for ((what, colors) in pairs) {
                val ratio = ColorContrast.ratio(colors.first, colors.second)
                assertTrue("$name $what 대비 %.2f".format(ratio), ratio >= 4.5)
            }
        }
    }

    @Test
    fun `별과 강조 테두리는 바탕과 3대1 이상이에요`() {
        for ((name, p) in palettes) {
            val pairs = mapOf(
                "머리글 별" to (p.headerStar to p.header),
                "시트 별" to (p.star to p.sheet),
                "확인이 필요한 입력 칸 테두리" to (p.attentionBorder to p.sheet),
                "진행 막대" to (p.primary to p.progressTrack),
            )
            for ((what, colors) in pairs) {
                val ratio = ColorContrast.ratio(colors.first, colors.second)
                assertTrue("$name $what 대비 %.2f".format(ratio), ratio >= 3.0)
            }
        }
    }

    @Test
    fun `앱을 열 때의 창 배경은 머리글 색과 같아요`() {
        fun windowBackground(folder: String): String {
            val file = listOf("src/main/res/$folder/colors.xml", "app/src/main/res/$folder/colors.xml").map(::File).first { it.isFile }
            return Regex("""name="window_background">#([0-9A-F]{8})<""").find(file.readText())!!.groupValues[1]
        }
        assertEquals("%08X".format(Palette.Light.header), windowBackground("values"))
        assertEquals("%08X".format(Palette.Dark.header), windowBackground("values-night"))
    }
}
