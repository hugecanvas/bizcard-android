package com.jplee.bizcard.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/**
 * 명함서랍 테마(청자, v1.2). 시스템 다크 모드를 따라가요.
 * 휴대폰마다 색이 달라지지 않도록 배경화면에서 뽑은 색(다이내믹 컬러)은 쓰지 않아요.
 */
@Composable
fun BizCardTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalWalletColors provides if (darkTheme) DarkWalletColors else LightWalletColors) {
        MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
    }
}
