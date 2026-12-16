package com.jplee.bizcard.ui.cards

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.ui.theme.LocalWalletColors

private object TakeCardPhoto : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent =
        super.createIntent(context, input).apply {
            clipData = ClipData.newRawUri("photo", input)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
}

@Composable
internal fun CameraAction(container: AppContainer, onOpenCard: (Long) -> Unit) {
    val context = LocalContext.current.applicationContext
    val vm: CameraViewModel = viewModel { CameraViewModel(context, container, createSavedStateHandle()) }
    val state by vm.ui.collectAsStateWithLifecycle()
    val camera = rememberLauncherForActivityResult(TakeCardPhoto) { vm.cameraResult(it) }
    val folders = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree(), vm::folderResult)
    val colors = LocalWalletColors.current
    Button(
        onClick = vm::start,
        enabled = state == CameraState.Idle,
        colors = ButtonDefaults.buttonColors(containerColor = colors.onHeader, contentColor = colors.header),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text("명함 촬영", maxLines = 1)
    }

    when (val current = state) {
        is CameraState.Take -> LaunchedEffect(current) {
            vm.launched()
            try {
                camera.launch(current.output)
            } catch (_: RuntimeException) {
                vm.cameraResult(false, unavailable = true)
            }
        }
        is CameraState.OpenCard -> LaunchedEffect(current) {
            vm.dismiss()
            onOpenCard(current.id)
        }
        is CameraState.ChooseFolder -> AlertDialog(
            onDismissRequest = vm::dismiss,
            title = { Text("명함 사진 저장 위치") },
            text = {
                Text(if (current.initial == null) {
                    "촬영한 원본을 저장하고 자동으로 인식할 명함 사진 폴더를 선택해 주세요."
                } else {
                    "촬영한 원본을 저장하려면 기존 ‘${current.name ?: "명함 사진"}’ 폴더를 한 번 더 선택하고 접근을 허용해 주세요."
                })
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.launched()
                    try {
                        folders.launch(current.initial)
                    } catch (_: RuntimeException) {
                        vm.folderResult(null)
                    }
                }) { Text("폴더 선택") }
            },
            dismissButton = { TextButton(onClick = vm::dismiss) { Text("취소") } },
        )
        is CameraState.Busy -> AlertDialog(
            onDismissRequest = { if (current.saved) vm.dismiss() },
            icon = { CircularProgressIndicator() },
            text = { Text(current.message) },
            confirmButton = {
                if (current.saved) TextButton(onClick = vm::dismiss) { Text("목록 보기") }
            },
        )
        is CameraState.Notice -> AlertDialog(
            onDismissRequest = vm::dismiss,
            title = { Text("명함 촬영") },
            text = { Text(current.message) },
            confirmButton = { TextButton(onClick = vm::dismiss) { Text("확인") } },
        )
        is CameraState.Retry -> {
            var deleting by rememberSaveable { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = vm::dismiss,
                title = { Text(if (deleting) "임시 사진을 삭제할까요?" else "아직 저장하지 못한 사진이 있어요") },
                text = {
                    Text(if (deleting) "앱에 임시 보관한 촬영 사진 한 장이 삭제돼요. 이 작업은 되돌릴 수 없어요."
                    else "사진을 앱에 임시 보관했어요. 저장 공간과 폴더 권한을 확인한 뒤 ‘${current.folder ?: "명함 사진"}’ 폴더에 다시 저장할 수 있어요.")
                },
                confirmButton = {
                    if (deleting) TextButton(onClick = { vm.discard() }) { Text("삭제") }
                    else TextButton(onClick = { vm.retry() }) { Text("다시 저장") }
                },
                dismissButton = {
                    TextButton(onClick = { deleting = !deleting }) { Text(if (deleting) "취소" else "사진 삭제") }
                    if (!deleting) TextButton(onClick = vm::dismiss) { Text("나중에") }
                },
            )
        }
        CameraState.Waiting, CameraState.Idle -> Unit
    }
}
