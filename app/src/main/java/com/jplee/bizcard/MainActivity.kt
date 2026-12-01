package com.jplee.bizcard

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.jplee.bizcard.ui.BizCardRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 머리글이 늘 짙은 색이라 상태바 글자는 밝은 화면에서도 흰색이에요.
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))
        val container = (application as BizCardApplication).container
        setContent {
            BizCardRoot(container)
        }
    }
}
