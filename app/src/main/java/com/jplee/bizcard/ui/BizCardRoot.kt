package com.jplee.bizcard.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.jplee.bizcard.di.AppContainer

/**
 * [임시 화면 - ui 담당이 온보딩/목록/상세/편집/설정 내비게이션으로 교체해요]
 * MainActivity는 이 함수만 호출하므로 시그니처는 유지해 주세요.
 */
@Composable
fun BizCardRoot(container: AppContainer) {
    val cardsFlow = remember { container.cardRepository.observeCards() }
    val cards by cardsFlow.collectAsState(initial = emptyList())
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Box(contentAlignment = Alignment.Center) {
                Text("명함첩 - 명함 ${cards.size}장")
            }
        }
    }
}
