package com.jplee.bizcard.ui.detail

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fax
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.ui.actions.ContactActions
import com.jplee.bizcard.ui.actions.ContactUris
import com.jplee.bizcard.ui.common.CardImage
import com.jplee.bizcard.ui.common.CenteredMessage
import com.jplee.bizcard.ui.common.FavoriteStarColor
import com.jplee.bizcard.ui.common.UiTexts
import kotlinx.coroutines.launch

private const val COPIED_MESSAGE = "클립보드에 복사했어요"
private const val COPY_LABEL = "복사"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardDetailScreen(
    container: AppContainer,
    cardId: Long,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDeleted: () -> Unit,
) {
    val vm: CardDetailViewModel = viewModel(factory = CardDetailViewModel.factory(container, cardId))
    val state by vm.state.collectAsStateWithLifecycle()
    val reprocessing by vm.reprocessing.collectAsStateWithLifecycle()
    val deleting by vm.deleting.collectAsStateWithLifecycle()
    val pendingConfirm by vm.pendingConfirm.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnDeleted by rememberUpdatedState(onDeleted)
    val busy = reprocessing || deleting

    var showMenu by remember { mutableStateOf(false) }
    var showViewer by rememberSaveable { mutableStateOf(false) }
    var sheetNumber by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is DetailEvent.Message -> snackbarHostState.showSnackbar(event.text)
                DetailEvent.Deleted -> currentOnDeleted()
            }
        }
    }

    val copy: (String, String) -> Unit = { label, text ->
        ContactActions.copy(context, label, text)
        // Android 13부터는 시스템이 복사 알림을 띄우므로 앱 알림은 생략해요.
        if (UiTexts.showsCopySnackbar(Build.VERSION.SDK_INT)) {
            scope.launch { snackbarHostState.showSnackbar(COPIED_MESSAGE) }
        }
    }

    val loaded = state as? DetailState.Loaded
    val card = loaded?.card

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (card != null) {
                        Text(card.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                },
                actions = {
                    if (card != null && !deleting) {
                        IconButton(onClick = vm::toggleFavorite) {
                            if (card.favorite) {
                                Icon(Icons.Filled.Star, contentDescription = "즐겨찾기 해제", tint = FavoriteStarColor)
                            } else {
                                Icon(Icons.Outlined.StarBorder, contentDescription = "즐겨찾기 추가")
                            }
                        }
                        IconButton(onClick = onEdit, enabled = !busy) {
                            Icon(Icons.Filled.Edit, contentDescription = "편집")
                        }
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "더보기")
                            }
                            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("다시 인식") },
                                    leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                                    enabled = !busy && (card.sourceUri != null || !card.imagePath.isNullOrBlank()),
                                    onClick = {
                                        showMenu = false
                                        vm.requestReprocess()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("삭제") },
                                    leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
                                    enabled = !busy,
                                    onClick = {
                                        showMenu = false
                                        vm.requestDelete()
                                    },
                                )
                            }
                        }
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
        ) {
            when (val s = state) {
                DetailState.Loading -> Unit
                DetailState.Missing -> if (!deleting) CenteredMessage("명함을 찾을 수 없어요")
                is DetailState.Loaded -> DetailContent(
                    card = s.card,
                    imageStatus = s.image,
                    reprocessing = reprocessing,
                    onImageClick = { showViewer = true },
                    onPhoneClick = { sheetNumber = it },
                    onCall = { ContactActions.dial(context, it) },
                    onSms = { ContactActions.sms(context, it) },
                    onEmail = { ContactActions.email(context, it) },
                    onWeb = { ContactActions.web(context, it) },
                    onMap = { ContactActions.map(context, it) },
                    onCopy = copy,
                )
            }
        }
    }

    if (card != null) {
        when (pendingConfirm) {
            DetailConfirm.REPROCESS -> AlertDialog(
                onDismissRequest = vm::dismissConfirm,
                title = { Text("다시 인식할까요?") },
                text = { Text(UiTexts.REPROCESS_CONFIRM) },
                confirmButton = { TextButton(onClick = vm::confirm) { Text("다시 인식") } },
                dismissButton = { TextButton(onClick = vm::dismissConfirm) { Text("취소") } },
            )
            DetailConfirm.DELETE -> AlertDialog(
                onDismissRequest = vm::dismissConfirm,
                title = { Text("명함을 삭제할까요?") },
                text = {
                    Text("'${card.displayName}' 명함을 삭제해요. 삭제한 명함은 되돌릴 수 없고, 폴더의 원본 사진은 지워지지 않아요.")
                },
                confirmButton = {
                    TextButton(onClick = vm::confirm) {
                        Text("삭제", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = { TextButton(onClick = vm::dismissConfirm) { Text("취소") } },
            )
            null -> Unit
        }
    }

    val viewerPath = card?.imagePath
    if (showViewer && card != null && loaded?.image == ImageStatus.AVAILABLE && !viewerPath.isNullOrBlank()) {
        FullScreenImageViewer(
            imagePath = viewerPath,
            contentDescription = "${card.displayName} 명함 이미지",
            onDismiss = { showViewer = false },
        )
    }

    sheetNumber?.let { number ->
        PhoneActionSheet(
            number = number,
            showSms = ContactUris.isMobile(number),
            onDismiss = { sheetNumber = null },
            onCall = { ContactActions.dial(context, number) },
            onSms = { ContactActions.sms(context, number) },
            onCopy = { copy("전화번호", number) },
        )
    }
}

@Composable
private fun DetailContent(
    card: BusinessCard,
    imageStatus: ImageStatus,
    reprocessing: Boolean,
    onImageClick: () -> Unit,
    onPhoneClick: (String) -> Unit,
    onCall: (String) -> Unit,
    onSms: (String) -> Unit,
    onEmail: (String) -> Unit,
    onWeb: (String) -> Unit,
    onMap: (String) -> Unit,
    onCopy: (label: String, text: String) -> Unit,
) {
    var rawExpanded by rememberSaveable { mutableStateOf(false) }
    // 파일은 있는데 디코드하지 못한 경우(손상된 사본)도 확대 보기를 막아요.
    var decodeFailed by remember(card.imagePath) { mutableStateOf(false) }
    val canOpenImage = imageStatus == ImageStatus.AVAILABLE && !decodeFailed
    val imageNote = when {
        imageStatus == ImageStatus.NONE -> "명함 이미지가 없어요"
        imageStatus == ImageStatus.MISSING || decodeFailed -> "이미지를 찾을 수 없어요"
        else -> null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 명함 이미지 프리뷰 (가로형 비율, 전체가 보이게 Fit)
        CardImage(
            // 파일이 없으면 로드가 실패해 깨진 이미지 아이콘이 보여요.
            imagePath = card.imagePath,
            contentDescription = if (canOpenImage) "명함 이미지" else null,
            contentScale = ContentScale.Fit,
            placeholderIconSize = 48.dp,
            onError = { decodeFailed = true },
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .aspectRatio(1.75f)
                .clip(RoundedCornerShape(16.dp))
                .clickable(enabled = canOpenImage, onClickLabel = "크게 보기", onClick = onImageClick),
        )
        imageNote?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (reprocessing) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Text("명함을 다시 인식하는 중…", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        // 이름 / 소속
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                card.displayName,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            if (card.name.isNotBlank() && card.company.isNotBlank()) {
                Text(card.company, style = MaterialTheme.typography.titleMedium)
            }
            val role = UiTexts.detailRole(card)
            if (role.isNotEmpty()) {
                Text(role, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        HorizontalDivider(Modifier.padding(horizontal = 16.dp))

        if (card.mobile.isNotBlank()) {
            PhoneRow(Icons.Filled.PhoneAndroid, "휴대폰", card.mobile, onPhoneClick, onCall, onSms, onCopy)
        }
        if (card.phone.isNotBlank()) {
            PhoneRow(Icons.Outlined.Phone, "유선", card.phone, onPhoneClick, onCall, onSms, onCopy)
        }
        if (card.fax.isNotBlank()) {
            InfoRow(
                icon = Icons.Filled.Fax,
                label = "팩스",
                value = card.fax,
                onClick = { onCopy("팩스", card.fax) },
                onClickLabel = COPY_LABEL,
                onLongClick = { onCopy("팩스", card.fax) },
                trailing = {
                    IconButton(onClick = { onCopy("팩스", card.fax) }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "팩스 번호 복사")
                    }
                },
            )
        }
        if (card.email.isNotBlank()) {
            InfoRow(
                icon = Icons.Outlined.Email,
                label = "이메일",
                value = card.email,
                onClick = { onEmail(card.email) },
                onClickLabel = "메일 보내기",
                onLongClick = { onCopy("이메일", card.email) },
            )
        }
        if (card.website.isNotBlank()) {
            InfoRow(
                icon = Icons.Filled.Language,
                label = "웹사이트",
                value = card.website,
                onClick = { onWeb(card.website) },
                onClickLabel = "브라우저로 열기",
                onLongClick = { onCopy("웹사이트", card.website) },
            )
        }
        if (card.address.isNotBlank()) {
            InfoRow(
                icon = Icons.Filled.Place,
                label = "주소",
                value = card.address,
                onClick = { onMap(card.address) },
                onClickLabel = "지도에서 보기",
                onLongClick = { onCopy("주소", card.address) },
            )
        }
        if (card.memo.isNotBlank()) {
            LongPressOnlyRow(
                icon = Icons.AutoMirrored.Filled.Notes,
                label = "메모",
                value = card.memo,
                onLongClick = { onCopy("메모", card.memo) },
            )
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))

        // OCR 원문 (접이식)
        ListItem(
            modifier = Modifier.clickable(onClickLabel = if (rawExpanded) "접기" else "펼치기") {
                rawExpanded = !rawExpanded
            },
            leadingContent = { Icon(Icons.Filled.DocumentScanner, contentDescription = null) },
            headlineContent = { Text("OCR 원문 보기") },
            trailingContent = {
                Icon(
                    if (rawExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                )
            },
        )
        AnimatedVisibility(visible = rawExpanded) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = card.rawText.ifBlank { "인식된 원문이 없어요" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

/** 휴대폰·유선 행. 문자 버튼은 휴대폰 번호(010 등)에만 보여요. */
@Composable
private fun PhoneRow(
    icon: ImageVector,
    label: String,
    number: String,
    onPhoneClick: (String) -> Unit,
    onCall: (String) -> Unit,
    onSms: (String) -> Unit,
    onCopy: (String, String) -> Unit,
) {
    val mobile = ContactUris.isMobile(number)
    InfoRow(
        icon = icon,
        label = label,
        value = number,
        onClick = { onPhoneClick(number) },
        onClickLabel = if (mobile) "전화·문자 선택" else "전화·복사 선택",
        onLongClick = { onCopy(label, number) },
        trailing = {
            Row {
                IconButton(onClick = { onCall(number) }) {
                    Icon(Icons.Filled.Call, contentDescription = "$label 전화 걸기", tint = MaterialTheme.colorScheme.primary)
                }
                if (mobile) {
                    IconButton(onClick = { onSms(number) }) {
                        Icon(Icons.Filled.Sms, contentDescription = "$label 문자 보내기", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InfoRow(
    icon: ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit,
    onClickLabel: String,
    onLongClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        modifier = Modifier.combinedClickable(
            onClick = onClick,
            onClickLabel = onClickLabel,
            onLongClick = onLongClick,
            onLongClickLabel = COPY_LABEL,
        ),
        leadingContent = { Icon(icon, contentDescription = null) },
        overlineContent = { Text(label) },
        headlineContent = { Text(value, style = MaterialTheme.typography.bodyLarge) },
        trailingContent = trailing,
    )
}

/** 누르는 동작 없이 길게 누르기(복사)만 있는 행 (메모). TalkBack에는 "복사" 동작만 알려요. */
@Composable
private fun LongPressOnlyRow(
    icon: ImageVector,
    label: String,
    value: String,
    onLongClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    ListItem(
        modifier = Modifier
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    currentOnLongClick()
                })
            }
            .semantics(mergeDescendants = true) {
                onLongClick(label = COPY_LABEL) {
                    currentOnLongClick()
                    true
                }
            },
        leadingContent = { Icon(icon, contentDescription = null) },
        overlineContent = { Text(label) },
        headlineContent = { Text(value, style = MaterialTheme.typography.bodyLarge) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneActionSheet(
    number: String,
    showSms: Boolean,
    onDismiss: () -> Unit,
    onCall: () -> Unit,
    onSms: () -> Unit,
    onCopy: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)

    fun choose(action: () -> Unit) {
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            onDismiss()
            action()
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Text(
            number,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        ListItem(
            colors = itemColors,
            modifier = Modifier.clickable { choose(onCall) },
            leadingContent = { Icon(Icons.Filled.Call, contentDescription = null) },
            headlineContent = { Text("전화 걸기") },
        )
        if (showSms) {
            ListItem(
                colors = itemColors,
                modifier = Modifier.clickable { choose(onSms) },
                leadingContent = { Icon(Icons.Filled.Sms, contentDescription = null) },
                headlineContent = { Text("문자 보내기") },
            )
        }
        ListItem(
            colors = itemColors,
            modifier = Modifier.clickable { choose(onCopy) },
            leadingContent = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
            headlineContent = { Text("복사") },
        )
        Spacer(Modifier.height(16.dp))
    }
}
