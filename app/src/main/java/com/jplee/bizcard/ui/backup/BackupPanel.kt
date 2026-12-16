package com.jplee.bizcard.ui.backup

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.ui.common.LineButton

/** 설정과 새 기기 첫 화면에서 같은 복원 절차를 사용한다. */
@Composable
internal fun BackupPanel(
    enabled: Boolean,
    canExport: Boolean = false,
    onFirstRestore: (() -> Unit)? = null,
) {
    val app = LocalContext.current.applicationContext
    val vm: BackupViewModel = viewModel { BackupViewModel(app) }
    val state by vm.state.collectAsStateWithLifecycle()
    val create = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
        vm::save,
    )
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) vm.askPassword(file)
    }
    val available = enabled && state == BackupState.Idle
    val button = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onFirstRestore == null) {
            Text(
                "사진 사본, 연락처, 메모와 즐겨찾기를 비밀번호로 보호한 파일 하나에 저장해요.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { vm.askPassword(null) }, enabled = available && canExport, modifier = button) {
                Text("전체 백업하기", fontWeight = FontWeight.Bold)
            }
        }
        LineButton(
            text = "백업 파일에서 복원",
            onClick = {
                try {
                    open.launch(arrayOf("*/*"))
                } catch (_: ActivityNotFoundException) {
                    vm.pickerFailed()
                }
            },
            enabled = available,
            modifier = button,
        )
    }

    when (val step = state) {
        BackupState.Idle -> Unit
        is BackupState.Password -> PasswordPrompt(step.source == null, vm::prepare, vm::cancel)
        is BackupState.Working -> AlertDialog(
            onDismissRequest = {},
            title = { Text(step.message) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (step.total > 0) Text("${step.done + 1} / ${step.total}장")
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {},
        )
        is BackupState.SaveAs -> AlertDialog(
            onDismissRequest = vm::cancel,
            title = { Text("백업 위치 선택") },
            text = {
                Text("${step.counts.label}을 준비했어요. 앱을 지워도 남는 안전한 곳에 저장하세요.\n\n${step.name}")
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        create.launch(step.name)
                    } catch (_: ActivityNotFoundException) {
                        vm.pickerFailed()
                    }
                }) { Text("저장 위치 선택") }
            },
            dismissButton = { TextButton(onClick = vm::cancel) { Text("취소") } },
        )
        is BackupState.Confirm -> AlertDialog(
            onDismissRequest = vm::cancel,
            title = { Text("명함을 복원할까요?") },
            text = {
                Text(
                    "백업에 ${step.counts.label}이 있어요.\n\n" +
                        "같은 원본의 명함은 현재 내용을 유지하고, 사진이 없을 때만 채워요. " +
                        "기존 명함과 갤러리 원본은 지우지 않아요.",
                )
            },
            confirmButton = { Button(onClick = vm::restore) { Text("복원하기") } },
            dismissButton = { TextButton(onClick = vm::cancel) { Text("취소") } },
        )
        is BackupState.Result -> {
            val finish = {
                vm.cancel()
                if (step.restored) onFirstRestore?.invoke()
                Unit
            }
            AlertDialog(
                onDismissRequest = finish,
                title = { Text(step.title) },
                text = {
                    Text(
                        step.message + if (step.restored && onFirstRestore != null) {
                            "\n\n새 사진 자동 등록을 쓰려면 설정에서 명함 사진 폴더를 지정하세요."
                        } else "",
                    )
                },
                confirmButton = { TextButton(onClick = finish) { Text("확인") } },
            )
        }
    }
}

@Composable
private fun PasswordPrompt(creating: Boolean, onConfirm: (CharArray) -> Unit, onCancel: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val mismatch = repeat.isNotEmpty() && repeat != password
    val keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (creating) "백업 비밀번호 설정" else "백업 비밀번호 입력") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (creating) "8자 이상 입력하세요. 비밀번호를 잊으면 백업을 복원할 수 없어요."
                    else "백업할 때 정한 비밀번호로 파일을 확인해요. 확인 후 복원 여부를 선택할 수 있어요.",
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("비밀번호") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = keyboard,
                    visualTransformation = PasswordVisualTransformation(),
                )
                if (creating) {
                    OutlinedTextField(
                        value = repeat,
                        onValueChange = { repeat = it },
                        label = { Text("비밀번호 확인") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = mismatch,
                        keyboardOptions = keyboard,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    if (mismatch) Text("비밀번호가 일치하지 않아요.", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = password.isNotBlank() && (!creating || (password.length >= 8 && password == repeat)),
                onClick = {
                    onConfirm(password.toCharArray())
                    password = ""
                    repeat = ""
                },
            ) { Text(if (creating) "백업 준비" else "파일 확인") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("취소") } },
    )
}
