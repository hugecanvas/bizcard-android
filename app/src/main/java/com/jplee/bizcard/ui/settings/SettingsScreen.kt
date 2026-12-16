package com.jplee.bizcard.ui.settings

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.model.RecheckState
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.ui.backup.BackupPanel
import com.jplee.bizcard.ui.common.HeaderBar
import com.jplee.bizcard.ui.common.LineButton
import com.jplee.bizcard.ui.common.ProgressLine
import com.jplee.bizcard.ui.common.RescanConfirmDialog
import com.jplee.bizcard.ui.common.ScanProgressBanner
import com.jplee.bizcard.ui.common.SheetShape
import com.jplee.bizcard.ui.common.StatusBanner
import com.jplee.bizcard.ui.common.StatusBanners
import com.jplee.bizcard.ui.common.UiTexts
import com.jplee.bizcard.ui.common.UnrecognizedSheet
import com.jplee.bizcard.ui.common.WalletCard
import com.jplee.bizcard.ui.common.WalletScreen
import com.jplee.bizcard.ui.common.isCrowded
import com.jplee.bizcard.ui.common.rememberFolderPicker
import com.jplee.bizcard.ui.theme.LocalWalletColors

@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenSuggestions: () -> Unit,
    onOpenDuplicates: () -> Unit,
) {
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    val settings by vm.settings.collectAsStateWithLifecycle()
    val folder by vm.folder.collectAsStateWithLifecycle()
    val cardCount by vm.cardCount.collectAsStateWithLifecycle()
    val scanState by vm.scanState.collectAsStateWithLifecycle()
    val unrecognized by vm.unrecognized.collectAsStateWithLifecycle()
    val rescanPreview by vm.rescanPreview.collectAsStateWithLifecycle()
    val recheck by vm.recheck.collectAsStateWithLifecycle()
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

    WalletScreen(
        snackbarHostState = snackbarHostState,
        header = { HeaderBar(title = "설정", onBack = onBack) },
    ) { bottomPadding ->
        Surface(
            color = LocalWalletColors.current.page,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = SheetShape,
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding + 24.dp),
                ) {
                    SectionHeader("명함 사진 폴더")
                    WalletCard { FolderSection(folder, running, pickFolder, vm::requestRescan) }
                    progress?.let { ScanProgressBanner(it, Modifier.padding(top = 12.dp)) }
                    (scanState as? ScanState.Failed)?.takeIf { folder?.folderUri != null }?.let {
                        Text(
                            "최근 스캔 실패: ${StatusBanners.forFailure(it.kind).title}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 12.dp),
                        )
                    }

                    if (recheck.isVisible) {
                        SectionHeader("저장된 명함 다시 확인")
                        WalletCard {
                            RecheckSection(recheck, onStart = vm::startRecheck, onStop = vm::stopRecheck, onOpenSuggestions = onOpenSuggestions)
                        }
                    }

                    SectionHeader("전화 수신")
                    WalletCard {
                        CallerIdPanel(settings?.callerIdEnabled, vm::setCallerIdEnabled)
                    }

                    SectionHeader("명함")
                    WalletCard {
                        ValueRow("저장된 명함") {
                            Text(
                                cardCount?.let { "${it}장" } ?: "",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        HorizontalDivider()
                        SettingRow(
                            title = "중복 명함 관리",
                            body = "비슷한 명함을 비교하거나 병합한 명함을 다시 꺼내요.",
                            onClick = onOpenDuplicates,
                            onClickLabel = "중복 명함 관리 열기",
                        ) { Chevron() }
                        if (unrecognized.isNotEmpty()) {
                            HorizontalDivider()
                            SettingRow(
                                title = UiTexts.unrecognizedLabel(unrecognized.size),
                                body = "명함으로 인식하지 못했거나 처리하지 못한 사진",
                                onClick = { showUnrecognized = true },
                                onClickLabel = "목록 보기",
                            ) { Chevron() }
                        }
                        HorizontalDivider()
                        ValueRow("마지막 스캔") {
                            Text(
                                settings?.let { UiTexts.lastScanText(it.lastScanAt) } ?: "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    SectionHeader("백업 및 복원")
                    WalletCard {
                        val available = !running && recheck.state !is RecheckState.Running
                        BackupPanel(enabled = available, canExport = (cardCount ?: 0) > 0)
                        if (!available) Note("명함 인식이 끝나면 백업과 복원을 할 수 있어요.")
                    }

                    SectionHeader("개인정보")
                    WalletCard {
                        PrivacyRow(Icons.Outlined.VerifiedUser, UiTexts.PRIVACY_NOTICE)
                        Spacer(Modifier.height(14.dp))
                        PrivacyRow(Icons.Outlined.PhoneAndroid, UiTexts.BACKUP_NOTICE)
                    }

                    Text(
                        "앱 버전 $versionName",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 20.dp),
                    )
                }
            }
        }
    }

    rescanPreview?.let { preview ->
        RescanConfirmDialog(preview = preview, onConfirm = vm::confirmRescan, onDismiss = vm::dismissRescan)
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

@Composable
private fun FolderSection(folder: FolderInfo?, running: Boolean, onPick: () -> Unit, onRescan: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)),
        ) {
            Icon(Icons.Outlined.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(
                when {
                    folder == null -> ""
                    folder.folderUri == null -> "지정된 폴더가 없어요"
                    else -> folder.name ?: "이름을 알 수 없는 폴더"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "앱에서 촬영한 원본을 이 폴더에 저장하고 새 명함을 자동으로 등록해요.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val pick: @Composable (Modifier) -> Unit = { modifier ->
        LineButton(
            text = "폴더 변경",
            onClick = onPick,
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = modifier.heightIn(min = 48.dp),
        )
    }
    val rescan: @Composable (Modifier) -> Unit = { modifier ->
        Button(
            onClick = onRescan,
            enabled = !running,
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = modifier.heightIn(min = 48.dp),
        ) { Text("전체 다시 스캔", fontWeight = FontWeight.Bold) }
    }
    if (isCrowded()) {
        Column(modifier = Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            pick(Modifier.fillMaxWidth())
            rescan(Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier = Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pick(Modifier.weight(1f))
            rescan(Modifier.weight(1f))
        }
    }
    Text(
        "전체 다시 스캔은 지운 명함이나 인식에 실패한 사진까지 다시 확인해요.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 10.dp),
    )
}

/** 예전 방식으로 읽은 명함을 다시 읽고, 바뀔 값을 고르러 가는 곳 */
@Composable
private fun RecheckSection(recheck: RecheckInfo, onStart: () -> Unit, onStop: () -> Unit, onOpenSuggestions: () -> Unit) {
    val state = recheck.state
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state is RecheckState.Running) {
            ProgressLine("명함을 다시 확인하는 중", state.processed, state.total, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Note(UiTexts.RECHECK_RUNNING_NOTE)
            LineButton("멈추기", onClick = onStop, modifier = Modifier.align(Alignment.End))
        } else {
            if (state is RecheckState.Finished) {
                Text(
                    UiTexts.recheckResult(state, recheck.suggestions),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (recheck.remaining > 0) {
                Note(UiTexts.recheckIntro(recheck.remaining))
                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) { Text("다시 확인 시작", fontWeight = FontWeight.Bold) }
            }
        }
        UiTexts.suggestionLabel(recheck.suggestions)?.let { label ->
            // 앱을 다시 켜면 위에 보여줄 내용이 없을 수 있어요.
            if (state !is RecheckState.Idle || recheck.remaining > 0) HorizontalDivider()
            SettingRow(title = label, body = "지금 값과 비교하고 고를 수 있어요", onClick = onOpenSuggestions, onClickLabel = "바뀔 값 보기") { Chevron() }
        }
    }
}

/** 이름과 값을 양쪽에 놓은 줄. 글자가 커서 한 줄에 들어가지 않으면 값을 아래에 놓아요. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ValueRow(title: String, value: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .heightIn(min = 52.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .padding(end = 12.dp)
                .align(Alignment.CenterVertically),
        )
        Box(Modifier.align(Alignment.CenterVertically)) { value() }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SettingRow(
    title: String,
    body: String? = null,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    trailing: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 52.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (body != null) Note(body)
        }
        trailing()
    }
}

@Composable
private fun Chevron() {
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PrivacyRow(icon: ImageVector, text: String) {
    Row {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = 6.dp, end = 6.dp, top = 18.dp, bottom = 8.dp)
            .semantics { heading() },
    )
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
