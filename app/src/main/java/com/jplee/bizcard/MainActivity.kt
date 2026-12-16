package com.jplee.bizcard

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jplee.bizcard.ui.BizCardRoot

class MainActivity : ComponentActivity() {
    private var callerCardId by mutableStateOf<Long?>(null)

    private fun readCallerCard(source: Intent) {
        // 내보내지 않은 명함 알림 전용 별칭으로 연 경우에만 상세 화면으로 이동한다.
        if (source.component?.className == "$packageName.CallerCard") {
            callerCardId = source.getLongExtra("caller_card_id", 0L).takeIf { it > 0 }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readCallerCard(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 머리글이 늘 짙은 색이라 상태바 글자는 밝은 화면에서도 흰색이에요.
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))
        val container = (application as BizCardApplication).container
        if (savedInstanceState == null) readCallerCard(intent)
        setContent {
            BizCardRoot(container, callerCardId) { callerCardId = null }
        }
    }
}
