package com.jplee.bizcard.ui.common

import android.content.ActivityNotFoundException
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

/** 폴더 선택 화면을 사진(Pictures) 폴더에서 시작하도록 힌트를 줘요. 기기에 따라 무시될 수 있어요. */
private fun picturesInitialUri(): Uri? =
    runCatching { DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, "primary:Pictures") }
        .getOrNull()

/**
 * SAF 폴더 선택기(OPEN_DOCUMENT_TREE)를 띄우는 함수를 돌려줘요.
 * @param onPicked 사용자가 폴더를 고른 경우에만 불려요.
 * @param onCancelled 선택 없이 돌아온 경우
 */
@Composable
fun rememberFolderPicker(
    onCancelled: () -> Unit = {},
    onPicked: (Uri) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val currentOnPicked by rememberUpdatedState(onPicked)
    val currentOnCancelled by rememberUpdatedState(onCancelled)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) currentOnPicked(uri) else currentOnCancelled()
    }
    return remember(launcher, context) {
        {
            try {
                launcher.launch(picturesInitialUri())
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, "폴더를 선택할 수 있는 앱이 없어요", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
