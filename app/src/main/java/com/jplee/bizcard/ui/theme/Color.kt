package com.jplee.bizcard.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Material 색상표에 없는 명함서랍의 색([Palette]). 화면에서는 [BizCardTheme]의 `LocalWalletColors.current`로 써요. */
@Immutable
class WalletColors(palette: Palette) {
    val header = Color(palette.header)
    val onHeader = Color(palette.onHeader)
    val onHeaderMuted = Color(palette.onHeaderMuted)
    val headerField = Color(palette.headerField)
    val onHeaderField = Color(palette.onHeaderField)
    val headerStar = Color(palette.headerStar)
    val page = Color(palette.page)
    val card = Color(palette.card)
    val photoBorder = Color(palette.photoBorder)
    val fieldBorder = Color(palette.fieldBorder)
    val star = Color(palette.star)
    val attention = Color(palette.attention)
    val attentionContainer = Color(palette.attentionContainer)
    val attentionField = Color(palette.attentionField)
    val attentionBorder = Color(palette.attentionBorder)
    val progressTrack = Color(palette.progressTrack)
    val toggle = Color(palette.toggle)
    val toggleSelected = Color(palette.toggleSelected)
    val onToggleSelected = Color(palette.onToggleSelected)
    val cardShadow = Color(palette.cardShadow)
}

internal val LightWalletColors = WalletColors(Palette.Light)
internal val DarkWalletColors = WalletColors(Palette.Dark)

val LocalWalletColors = staticCompositionLocalOf { LightWalletColors }

internal val LightColors: ColorScheme = with(Palette.Light) {
    lightColorScheme().withPalette(
        this,
        // 대화상자·메뉴·아래쪽 시트처럼 떠 있는 바탕
        containers = listOf(0xFFFFFFFF, 0xFFFFFFFF, 0xFFF6FBF9, 0xFFF1F8F5, 0xFFE6F1ED),
        outline = 0xFF6B857E,
    )
}

internal val DarkColors: ColorScheme = with(Palette.Dark) {
    darkColorScheme().withPalette(
        this,
        containers = listOf(0xFF0B1412, 0xFF14211F, 0xFF172522, 0xFF1A2825, 0xFF22322E),
        outline = 0xFF7F9891,
    )
}

/** @param containers surfaceContainerLowest부터 surfaceContainerHighest까지의 색 */
private fun ColorScheme.withPalette(palette: Palette, containers: List<Long>, outline: Long): ColorScheme = copy(
    primary = Color(palette.primary),
    onPrimary = Color(palette.onPrimary),
    primaryContainer = Color(palette.tonal),
    onPrimaryContainer = Color(palette.onTonal),
    inversePrimary = Color(palette.snackbarAction),
    secondary = Color(palette.textMuted),
    onSecondary = Color(palette.sheet),
    secondaryContainer = Color(palette.tonal),
    onSecondaryContainer = Color(palette.onTonal),
    tertiary = Color(palette.attention),
    onTertiary = Color(palette.attentionContainer),
    tertiaryContainer = Color(palette.attentionContainer),
    onTertiaryContainer = Color(palette.attention),
    background = Color(palette.sheet),
    onBackground = Color(palette.text),
    surface = Color(palette.sheet),
    onSurface = Color(palette.text),
    surfaceVariant = Color(palette.page),
    onSurfaceVariant = Color(palette.textMuted),
    surfaceTint = Color(palette.primary),
    inverseSurface = Color(palette.snackbar),
    inverseOnSurface = Color(palette.onSnackbar),
    error = Color(palette.error),
    onError = Color(palette.onError),
    errorContainer = Color(palette.errorContainer),
    onErrorContainer = Color(palette.onErrorContainer),
    outline = Color(outline),
    outlineVariant = Color(palette.divider),
    surfaceBright = Color(palette.sheet),
    surfaceDim = Color(palette.page),
    surfaceContainerLowest = Color(containers[0]),
    surfaceContainerLow = Color(containers[1]),
    surfaceContainer = Color(containers[2]),
    surfaceContainerHigh = Color(containers[3]),
    surfaceContainerHighest = Color(containers[4]),
)
