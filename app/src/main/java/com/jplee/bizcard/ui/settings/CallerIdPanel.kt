package com.jplee.bizcard.ui.settings

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jplee.bizcard.caller.CallerAccess
import com.jplee.bizcard.caller.CallerNotifications
import com.jplee.bizcard.caller.IncomingCaller

@Composable
internal fun CallerIdPanel(saved: Boolean?, save: (Boolean) -> Unit) {
    val context = LocalContext.current
    var access by remember(context) { mutableStateOf(CallerAccess.read(context)) }
    var explain by rememberSaveable { mutableStateOf(false) }
    var notice by rememberSaveable { mutableStateOf<String?>(null) }
    val active = saved == true && access.ready

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val current = CallerAccess.read(context)
        if (current != access) notice = null
        access = current
    }
    LaunchedEffect(saved, access) {
        if (saved == true && !access.ready) {
            IncomingCaller.clear(context)
            save(false)
            notice = "시스템 설정이 바뀌어 표시를 껐어요. 계속 사용하려면 다시 켜 주세요."
        }
    }

    fun openSettings(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: RuntimeException) {
            notice = "휴대폰 설정에서 기본 앱과 명함서랍의 알림을 확인해 주세요."
        }
    }

    val roleRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        access = CallerAccess.read(context)
        if (access.ready && it.resultCode == android.app.Activity.RESULT_OK) {
            notice = null
            save(true)
        } else {
            notice = "발신자 확인 앱으로 지정되지 않아 표시를 켜지 않았어요."
        }
    }

    fun requestRole() {
        access = CallerAccess.read(context)
        when {
            !access.canNotify -> notice = "알림이 꺼져 있어요. 알림 설정에서 허용한 뒤 다시 켜 주세요."
            access.ready -> save(true)
            Build.VERSION.SDK_INT >= 29 && access.available -> {
                try {
                    val roles = requireNotNull(context.getSystemService(RoleManager::class.java))
                    roleRequest.launch(roles.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
                } catch (_: RuntimeException) {
                    notice = "발신자 확인 앱 선택 화면을 열 수 없어요. 기본 앱 설정을 확인해 주세요."
                }
            }
            else -> notice = "이 기기에서는 발신자 확인 앱을 설정할 수 없어요."
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        access = CallerAccess.read(context)
        if (granted) requestRole()
        else notice = "알림을 허용하지 않아 표시를 켜지 않았어요."
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().toggleable(
                value = active,
                enabled = saved != null && access.available,
                role = Role.Switch,
                onValueChange = { enable ->
                    notice = null
                    if (enable) {
                        explain = true
                    } else {
                        IncomingCaller.clear(context)
                        save(false)
                    }
                },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "전화가 오면 명함 표시",
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Switch(checked = active, onCheckedChange = null, enabled = saved != null && access.available)
        }
        Text(
            when {
                Build.VERSION.SDK_INT < 29 -> "Android 10 이상에서 사용할 수 있어요."
                !access.available -> "이 기기는 발신자 확인 앱 선택을 지원하지 않아요."
                active -> "기본 주소록에 없는 번호가 명함 한 장과 일치하면 20초간 알림을 표시해요. 알림을 누르면 명함이 열려요."
                else -> "기본 주소록에 없는 번호를 명함에서 찾아 이름·회사·직함을 알림으로 보여 줘요."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
        if (access.available && !access.canNotify && (notice != null || !access.permissionNeeded)) {
            TextButton(onClick = {
                openSettings(CallerNotifications.settings(context, access.channelBlocked && access.notificationsEnabled))
            }) { Text("알림 설정 열기") }
        }
        if (access.roleHeld) {
            if (!active) Text(
                "표시를 꺼도 시스템의 발신자 확인 앱은 명함서랍으로 남아요. 이전 앱은 기본 앱 설정에서 다시 선택하세요.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { openSettings(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }) {
                Text("기본 앱 설정 열기")
            }
        }
    }

    if (explain) {
        AlertDialog(
            onDismissRequest = { explain = false },
            title = { Text("수신 명함을 표시할까요?") },
            text = {
                Text(
                    "시스템에서 명함서랍을 발신자 확인 및 스팸 앱으로 선택하면 기존 앱이 바뀔 수 있어요. 명함서랍은 전화를 차단하지 않아요.\n\n" +
                        "기본 주소록에 없는 수신 번호만 기기 안에서 대조해요. 통화 기록을 읽거나 수신 번호를 저장하지 않아요.\n\n" +
                        "한 장만 일치하면 이름·회사·직함을 최대 20초간 알림으로 표시해요. 잠금화면에는 숨겨요.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    explain = false
                    access = CallerAccess.read(context)
                    if (Build.VERSION.SDK_INT >= 33 && access.permissionNeeded) {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else requestRole()
                }) { Text("계속") }
            },
            dismissButton = { TextButton(onClick = { explain = false }) { Text("취소") } },
        )
    }
}
