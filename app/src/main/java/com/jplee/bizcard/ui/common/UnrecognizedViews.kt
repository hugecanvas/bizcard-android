package com.jplee.bizcard.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jplee.bizcard.domain.model.ImportRecord

/** 목록 화면 한 줄: "인식하지 못한 사진 N장 · 보기". 누르면 그 목록 시트를 열어요. */
@Composable
fun UnrecognizedNotice(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = "목록 보기", role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.ImageSearch,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** 인식하지 못한 사진 목록 시트 (목록·설정 화면 공용) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnrecognizedSheet(
    records: List<ImportRecord>,
    onDismiss: () -> Unit,
    onRescan: () -> Unit,
    rescanEnabled: Boolean,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Text(
            UiTexts.unrecognizedLabel(records.size),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Text(
            UiTexts.UNRECOGNIZED_GUIDE,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
            items(records, key = { it.sourceUri }) { record ->
                ListItem(
                    colors = itemColors,
                    leadingContent = { Icon(Icons.Outlined.BrokenImage, contentDescription = null) },
                    headlineContent = { Text(UiTexts.fileNameOf(record)) },
                    supportingContent = {
                        Text(UiTexts.joinDot(UiTexts.unrecognizedReason(record.status), UiTexts.dateTimeText(record.importedAt)))
                    },
                )
            }
        }
        TextButton(
            onClick = onRescan,
            enabled = rescanEnabled,
            modifier = Modifier
                .align(Alignment.End)
                .padding(horizontal = 16.dp),
        ) { Text("전체 다시 스캔") }
        Spacer(Modifier.height(16.dp))
    }
}

/** "전체 다시 스캔" 확인 다이얼로그 (목록·설정 화면 공용) */
@Composable
fun RescanConfirmDialog(preview: RescanPreview, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("전체 다시 스캔할까요?") },
        text = { Text(UiTexts.rescanConfirmMessage(preview)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("다시 스캔") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
