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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.ui.actions.ContactActions
import com.jplee.bizcard.ui.actions.ContactUris
import com.jplee.bizcard.ui.common.CardImage
import com.jplee.bizcard.ui.common.CenteredMessage
import com.jplee.bizcard.ui.common.HeaderBar
import com.jplee.bizcard.ui.common.RoundIconButton
import com.jplee.bizcard.ui.common.SheetShape
import com.jplee.bizcard.ui.common.UiTexts
import com.jplee.bizcard.ui.common.WalletScreen
import com.jplee.bizcard.ui.common.rememberSheetBackdropState
import com.jplee.bizcard.ui.common.sheetBackdrop
import com.jplee.bizcard.ui.common.sheetTop
import com.jplee.bizcard.ui.theme.LocalWalletColors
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

    WalletScreen(
        snackbarHostState = snackbarHostState,
        header = {
            HeaderBar(title = "", onBack = onBack) {
                if (card != null && !deleting) {
                    IconButton(onClick = vm::toggleFavorite) {
                        if (card.favorite) {
                            Icon(Icons.Filled.Star, contentDescription = "즐겨찾기 해제", tint = LocalWalletColors.current.headerStar)
                        } else {
                            Icon(Icons.Outlined.StarBorder, contentDescription = "즐겨찾기 추가")
                        }
                    }
                    IconButton(onClick = onEdit, enabled = !busy) {
                        Icon(Icons.Outlined.Edit, contentDescription = "편집")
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
            }
        },
    ) { bottomPadding ->
        when (val s = state) {
            DetailState.Loading -> Unit
            DetailState.Missing -> if (!deleting) {
                Surface(color = MaterialTheme.colorScheme.surface, shape = SheetShape, modifier = Modifier.fillMaxSize()) {
                    CenteredMessage("명함을 찾을 수 없어요")
                }
            }
            is DetailState.Loaded -> DetailContent(
                card = s.card,
                imageStatus = s.image,
                reprocessing = reprocessing,
                bottomPadding = bottomPadding,
                onImageClick = { showViewer = true },
                onPhoneClick = { sheetNumber = it },
                onCall = { ContactActions.dial(context, it) },
                onSms = { ContactActions.sms(context, it) },
                onEmail = { ContactActions.email(context, it) },
                onWeb = { ContactActions.web(context, it) },
                onMap = { ContactActions.map(context, it) },
                onCopy = copy,
                onConfirmReview = vm::confirmReview,
                onEdit = { if (!busy) onEdit() },
            )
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
    bottomPadding: Dp,
    onImageClick: () -> Unit,
    onPhoneClick: (String) -> Unit,
    onCall: (String) -> Unit,
    onSms: (String) -> Unit,
    onEmail: (String) -> Unit,
    onWeb: (String) -> Unit,
    onMap: (String) -> Unit,
    onCopy: (label: String, text: String) -> Unit,
    onConfirmReview: () -> Unit,
    onEdit: () -> Unit,
) {
    val backdrop = rememberSheetBackdropState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .sheetBackdrop(backdrop, MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HeaderPhoto(card, imageStatus, onImageClick)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = SheetShape,
            modifier = Modifier
                .fillMaxWidth()
                .sheetTop(backdrop),
        ) {
            Box(contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = bottomPadding + 24.dp),
                ) {
                    if (reprocessing) {
                        Column(Modifier.padding(bottom = 16.dp)) {
                            Text("명함을 다시 인식하는 중…", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                trackColor = LocalWalletColors.current.progressTrack,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    Text(card.displayName, fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp)
                    if (card.nameEn.isNotBlank()) {
                        Text(card.nameEn, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (card.name.isNotBlank() && card.company.isNotBlank()) {
                        Text(card.company, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                    }
                    val role = UiTexts.detailRole(card)
                    if (role.isNotEmpty()) {
                        Text(role, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    UiTexts.reviewMessage(card.review)?.let { message ->
                        ReviewNotice(message, onConfirm = onConfirmReview, onEdit = onEdit, modifier = Modifier.padding(top = 16.dp))
                    }
                    ActionButtons(card, onCall, onSms, onEmail, onMap, Modifier.padding(top = 20.dp, bottom = 8.dp))
                    InfoRows(card, onPhoneClick, onCall, onEmail, onWeb, onMap, onCopy)
                    RawText(card.rawText)
                }
            }
        }
    }
}

/** 머리글 위의 명함 사진. 누르면 크게 봐요. */
@Composable
private fun HeaderPhoto(card: BusinessCard, imageStatus: ImageStatus, onClick: () -> Unit) {
    // 파일은 있는데 디코드하지 못한 경우(손상된 사본)도 확대 보기를 막아요.
    var decodeFailed by remember(card.imagePath) { mutableStateOf(false) }
    val canOpen = imageStatus == ImageStatus.AVAILABLE && !decodeFailed
    val note = when {
        imageStatus == ImageStatus.NONE -> "명함 이미지가 없어요"
        imageStatus == ImageStatus.MISSING || decodeFailed -> "이미지를 찾을 수 없어요"
        else -> null
    }
    val colors = LocalWalletColors.current
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 304.dp)
                .fillMaxWidth()
                .padding(bottom = 6.dp)
                .drawBehind {
                    // 명함이 머리글 위에 놓인 것처럼 아래쪽에만 그림자를 둬요.
                    drawRoundRect(colors.cardShadow, topLeft = Offset(0f, 6.dp.toPx()), cornerRadius = CornerRadius(12.dp.toPx()))
                },
        ) {
            CardImage(
                // 파일이 없으면 로드가 실패해 깨진 이미지 아이콘이 보여요.
                imagePath = card.imagePath,
                contentDescription = if (canOpen) "명함 이미지" else null,
                contentScale = ContentScale.Fit,
                placeholderIconSize = 48.dp,
                onError = { decodeFailed = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(304f / 174f)
                    .clip(shape)
                    .clickable(enabled = canOpen, onClickLabel = "크게 보기", onClick = onClick),
            )
        }
        note?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onHeaderMuted, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** 이름이나 회사를 제대로 읽었는지 묻는 안내 */
@Composable
private fun ReviewNotice(message: String, onConfirm: () -> Unit, onEdit: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalWalletColors.current
    Surface(
        color = colors.attentionContainer,
        contentColor = colors.attention,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Row(Modifier.align(Alignment.End)) {
                TextButton(onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = colors.attention)) {
                    Text("맞아요", fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onEdit, colors = ButtonDefaults.textButtonColors(contentColor = colors.attention)) {
                    Text("고치기", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** 전화·문자·메일·지도. 정보가 없는 버튼은 흐리게 두어 자리가 바뀌지 않게 해요. */
@Composable
private fun ActionButtons(
    card: BusinessCard,
    onCall: (String) -> Unit,
    onSms: (String) -> Unit,
    onEmail: (String) -> Unit,
    onMap: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val phone = UiTexts.primaryPhone(card)
    val mobile = listOf(card.mobile, card.phone).firstOrNull { it.isNotBlank() && ContactUris.isMobile(it) }.orEmpty()
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ActionButton(Icons.Filled.Call, "전화", phone.isNotEmpty(), primary = true, Modifier.weight(1f)) { onCall(phone) }
        ActionButton(Icons.Outlined.Sms, "문자", mobile.isNotEmpty(), primary = false, Modifier.weight(1f)) { onSms(mobile) }
        ActionButton(Icons.Outlined.Email, "메일", card.email.isNotBlank(), primary = false, Modifier.weight(1f)) { onEmail(card.email) }
        ActionButton(Icons.Outlined.Place, "지도", card.address.isNotBlank(), primary = false, Modifier.weight(1f)) { onMap(card.address) }
    }
}

@Composable
private fun ActionButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) scheme.primary else scheme.primaryContainer,
            contentColor = if (primary) scheme.onPrimary else scheme.onPrimaryContainer,
        ),
        modifier = modifier.heightIn(min = 70.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun InfoRows(
    card: BusinessCard,
    onPhoneClick: (String) -> Unit,
    onCall: (String) -> Unit,
    onEmail: (String) -> Unit,
    onWeb: (String) -> Unit,
    onMap: (String) -> Unit,
    onCopy: (label: String, text: String) -> Unit,
) {
    val primaryPhone = UiTexts.primaryPhone(card)
    for ((label, number) in listOf("휴대폰" to card.mobile, "유선" to card.phone)) {
        if (number.isBlank()) continue
        val mobile = ContactUris.isMobile(number)
        InfoRow(
            label = label,
            value = number,
            onClick = { onPhoneClick(number) },
            onClickLabel = if (mobile) "전화·문자 선택" else "전화·복사 선택",
            onLongClick = { onCopy(label, number) },
        ) {
            // 대표 번호는 위의 전화 버튼으로 걸어요.
            if (number.trim() != primaryPhone) RoundIconButton(Icons.Filled.Call, "$label 전화 걸기", onClick = { onCall(number) })
        }
    }
    if (card.fax.isNotBlank()) {
        InfoRow("팩스", card.fax, onClick = { onCopy("팩스", card.fax) }, COPY_LABEL, onLongClick = { onCopy("팩스", card.fax) }) {
            IconButton(onClick = { onCopy("팩스", card.fax) }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "팩스 번호 복사", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (card.email.isNotBlank()) {
        InfoRow("이메일", card.email, onClick = { onEmail(card.email) }, "메일 보내기", onLongClick = { onCopy("이메일", card.email) })
    }
    if (card.website.isNotBlank()) {
        InfoRow("웹사이트", card.website, onClick = { onWeb(card.website) }, "브라우저로 열기", onLongClick = { onCopy("웹사이트", card.website) })
    }
    if (card.address.isNotBlank()) {
        InfoRow("주소", card.address, onClick = { onMap(card.address) }, "지도에서 보기", onLongClick = { onCopy("주소", card.address) })
    }
    if (card.memo.isNotBlank()) {
        LongPressOnlyRow("메모", card.memo, onLongClick = { onCopy("메모", card.memo) })
    }
}

/** OCR 원문 (접이식) */
@Composable
private fun RawText(rawText: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClickLabel = if (expanded) "접기" else "펼치기", role = Role.Button) { expanded = !expanded },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "OCR 원문 보기",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Icon(
            if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    AnimatedVisibility(visible = expanded) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            SelectionContainer {
                Text(
                    text = rawText.ifBlank { "인식된 원문이 없어요" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InfoRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    onClickLabel: String,
    onLongClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    LabeledValue(
        label = label,
        value = value,
        modifier = Modifier.combinedClickable(
            onClick = onClick,
            onClickLabel = onClickLabel,
            onLongClick = onLongClick,
            onLongClickLabel = COPY_LABEL,
        ),
        trailing = trailing,
    )
}

/** 누르는 동작 없이 길게 누르기(복사)만 있는 행 (메모). TalkBack에는 "복사" 동작만 알려요. */
@Composable
private fun LongPressOnlyRow(
    label: String,
    value: String,
    onLongClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    LabeledValue(
        label = label,
        value = value,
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
    )
}

@Composable
private fun LabeledValue(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    Column {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            }
            trailing()
        }
        HorizontalDivider()
    }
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
