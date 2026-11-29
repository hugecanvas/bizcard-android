package com.jplee.bizcard.ui.settings

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhonelinkErase
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.ui.common.ScanProgressBanner
import com.jplee.bizcard.ui.common.StatusBanner
import com.jplee.bizcard.ui.common.StatusBanners
import com.jplee.bizcard.ui.common.UiTexts
import com.jplee.bizcard.ui.common.rememberFolderPicker

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    val settings by vm.settings.collectAsStateWithLifecycle()
    val folder by vm.folder.collectAsStateWithLifecycle()
    val cardCount by vm.cardCount.collectAsStateWithLifecycle()
    val scanState by vm.scanState.collectAsStateWithLifecycle()
    val unrecognized by vm.unrecognized.collectAsStateWithLifecycle()
    val rescanPreview by vm.rescanPreview.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val versionName = remember(context) { appVersionName(context) }
    var showUnrecognized by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(vm) {
        vm.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    val pickFolder = rememberFolderPicker(onPicked = vm::changeFolder)
    val running = scanState is ScanState.Running
    val progress = StatusBanners.from(scanState, folder = null) as? StatusBanner.Progress

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("설정") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 32.dp),
            ) {
                SectionHeader("명함 사진 폴더")
                val folderInfo = folder
                ListItem(
                    leadingContent = { Icon(Icons.Filled.Folder, contentDescription = null) },
                    headlineContent = {
                        Text(
                            when {
                                folderInfo == null -> ""
                                folderInfo.folderUri == null -> "지정된 폴더가 없어요"
                                else -> folderInfo.name ?: "이름을 알 수 없는 폴더"
                            },
                        )
                    },
                    supportingContent = { Text("이 폴더에 들어오는 명함 사진을 자동으로 등록해요") },
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = pickFolder,
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text("폴더 변경")
                    }
                    FilledTonalButton(
                        onClick = vm::requestRescan,
                        enabled = !running,
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text("전체 다시 스캔")
                    }
                }
                Text(
                    "전체 다시 스캔은 지운 명함이나 인식에 실패한 사진까지 다시 확인해요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                progress?.let { ScanProgressBanner(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                (scanState as? ScanState.Failed)?.let {
                    Text(
                        "최근 스캔 실패: ${StatusBanners.forFailure(it.kind).title}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }

                SectionDivider()
                SectionHeader("명함")
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.Badge, contentDescription = null) },
                    headlineContent = { Text("저장된 명함") },
                    trailingContent = {
                        Text(cardCount?.let { "${it}장" } ?: "", style = MaterialTheme.typography.bodyLarge)
                    },
                )
                if (unrecognized.isNotEmpty()) {
                    ListItem(
                        modifier = Modifier.clickable(onClickLabel = "목록 보기") { showUnrecognized = true },
                        leadingContent = { Icon(Icons.Outlined.ImageSearch, contentDescription = null) },
                        headlineContent = { Text(UiTexts.unrecognizedLabel(unrecognized.size)) },
                        supportingContent = { Text("명함으로 인식하지 못했거나 처리하지 못한 사진") },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    )
                }
                ListItem(
                    leadingContent = { Icon(Icons.Filled.Schedule, contentDescription = null) },
                    headlineContent = { Text("마지막 스캔") },
                    supportingContent = {
                        Text(settings?.let { UiTexts.lastScanText(it.lastScanAt) } ?: "")
                    },
                )

                SectionDivider()
                SectionHeader("개인정보")
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.PrivacyTip, contentDescription = null) },
                    headlineContent = { Text(UiTexts.PRIVACY_NOTICE, style = MaterialTheme.typography.bodyMedium) },
                )
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.PhonelinkErase, contentDescription = null) },
                    headlineContent = { Text(UiTexts.BACKUP_NOTICE, style = MaterialTheme.typography.bodyMedium) },
                )

                SectionDivider()
                SectionHeader("앱 정보")
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null) },
                    headlineContent = { Text("앱 버전") },
                    trailingContent = { Text(versionName, style = MaterialTheme.typography.bodyLarge) },
                )
            }
        }
    }

    rescanPreview?.let { preview ->
        AlertDialog(
            onDismissRequest = vm::dismissRescan,
            title = { Text("전체 다시 스캔할까요?") },
            text = { Text(UiTexts.rescanConfirmMessage(preview)) },
            confirmButton = { TextButton(onClick = vm::confirmRescan) { Text("다시 스캔") } },
            dismissButton = { TextButton(onClick = vm::dismissRescan) { Text("취소") } },
        )
    }

    if (showUnrecognized) {
        UnrecognizedSheet(
            records = unrecognized,
            onDismiss = { showUnrecognized = false },
            onRescan = {
                showUnrecognized = false
                vm.requestRescan()
            },
            rescanEnabled = !running,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnrecognizedSheet(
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

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SectionDivider() {
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
}

private fun appVersionName(context: Context): String = try {
    val pm = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(context.packageName, 0)
    }
    info.versionName ?: "-"
} catch (_: PackageManager.NameNotFoundException) {
    "-"
}
