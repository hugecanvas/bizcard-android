package com.jplee.bizcard.ui.edit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.ui.common.CenteredMessage
import com.jplee.bizcard.ui.common.HeaderBar
import com.jplee.bizcard.ui.common.HeaderCardPhoto
import com.jplee.bizcard.ui.common.LineButton
import com.jplee.bizcard.ui.common.SheetShape
import com.jplee.bizcard.ui.common.UiTexts
import com.jplee.bizcard.ui.common.WalletScreen
import com.jplee.bizcard.ui.common.rememberSheetBackdropState
import com.jplee.bizcard.ui.common.sheetBackdrop
import com.jplee.bizcard.ui.common.sheetTop
import com.jplee.bizcard.ui.detail.FullScreenImageViewer
import com.jplee.bizcard.ui.theme.LocalWalletColors

@Composable
fun CardEditScreen(
    container: AppContainer,
    cardId: Long,
    onDone: () -> Unit,
) {
    val vm: CardEditViewModel = viewModel(factory = CardEditViewModel.factory(container, cardId))
    val snackbarHostState = remember { SnackbarHostState() }
    val currentOnDone by rememberUpdatedState(onDone)
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                EditEvent.Saved -> currentOnDone()
                is EditEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    val requestClose: () -> Unit = {
        if (vm.isDirty && !vm.saving) {
            showDiscardDialog = true
        } else {
            onDone()
        }
    }

    // 바뀐 내용이 있으면 시스템 뒤로 가기도 확인을 거쳐요.
    BackHandler(enabled = vm.isDirty && !vm.saving) { showDiscardDialog = true }

    WalletScreen(
        snackbarHostState = snackbarHostState,
        header = {
            HeaderBar(
                title = "명함 편집",
                onBack = requestClose,
                navigationIcon = Icons.Filled.Close,
                navigationLabel = "닫기",
            ) {
                Button(
                    onClick = vm::save,
                    enabled = vm.load == EditLoad.READY && !vm.saving,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LocalWalletColors.current.onHeader,
                        contentColor = LocalWalletColors.current.header,
                    ),
                    modifier = Modifier.padding(end = 8.dp),
                ) { Text("저장", fontWeight = FontWeight.Bold) }
            }
        },
    ) { bottomPadding ->
        when (vm.load) {
            EditLoad.LOADING -> Unit
            EditLoad.MISSING -> Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = SheetShape,
                modifier = Modifier.fillMaxSize(),
            ) { CenteredMessage("명함을 찾을 수 없어요") }
            EditLoad.READY -> EditContent(vm, bottomPadding)
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("변경 내용을 저장하지 않을까요?") },
            text = { Text("지금 나가면 수정한 내용이 사라져요.") },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardDialog = false
                    onDone()
                }) { Text("저장 안 함", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) { Text("계속 편집") }
            },
        )
    }
}

@Composable
private fun EditContent(vm: CardEditViewModel, bottomPadding: Dp) {
    val backdrop = rememberSheetBackdropState()
    var showPhoto by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .sheetBackdrop(backdrop, MaterialTheme.colorScheme.surface)
            .imePadding()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 사진을 보면서 고칠 수 있게 위에 두고, 아래를 고칠 때는 함께 스크롤돼요. 누르면 크게 봐요.
        HeaderCardPhoto(
            imagePath = vm.imagePath,
            width = 204.dp,
            height = 118.dp,
            radius = 10.dp,
            onClick = { showPhoto = true },
            modifier = Modifier.padding(bottom = 22.dp),
        )
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = SheetShape,
            modifier = Modifier
                .fillMaxWidth()
                .sheetTop(backdrop),
        ) {
            Box(contentAlignment = Alignment.TopCenter) {
                EditForm(
                    vm = vm,
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = bottomPadding + 24.dp),
                )
            }
        }
    }

    val path = vm.imagePath
    if (showPhoto && !path.isNullOrBlank()) {
        FullScreenImageViewer(imagePath = path, contentDescription = "명함 이미지", onDismiss = { showPhoto = false })
    }
}

private enum class FieldKind { TEXT, NAME, PHONE, EMAIL, URL, MULTILINE }

@Composable
private fun EditForm(vm: CardEditViewModel, modifier: Modifier = Modifier) {
    val form = vm.form
    val onChange = vm::update
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Field("이름", form.name, FieldKind.NAME, flagged = vm.isFlagged(ReviewField.NAME)) { onChange(form.copy(name = it)) }
            Candidates(vm, ReviewField.NAME)
        }
        FilledTonalButton(
            onClick = vm::swapNameAndCompany,
            enabled = form.name.isNotBlank() || form.company.isNotBlank(),
            contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Icon(Icons.Filled.SwapVert, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text("이름과 회사 바꾸기", fontWeight = FontWeight.SemiBold)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Field("회사", form.company, FieldKind.TEXT, flagged = vm.isFlagged(ReviewField.COMPANY)) { onChange(form.copy(company = it)) }
            Candidates(vm, ReviewField.COMPANY)
        }
        Field("영문 이름", form.nameEn, FieldKind.NAME) { onChange(form.copy(nameEn = it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Field("부서", form.department, FieldKind.TEXT, Modifier.weight(1f)) { onChange(form.copy(department = it)) }
            Field("직함", form.jobTitle, FieldKind.TEXT, Modifier.weight(1f)) { onChange(form.copy(jobTitle = it)) }
        }
        Field("휴대폰", form.mobile, FieldKind.PHONE) { onChange(form.copy(mobile = it)) }
        Field("유선 전화", form.phone, FieldKind.PHONE) { onChange(form.copy(phone = it)) }
        Field("팩스", form.fax, FieldKind.PHONE) { onChange(form.copy(fax = it)) }
        Field("이메일", form.email, FieldKind.EMAIL) { onChange(form.copy(email = it)) }
        Field("웹사이트", form.website, FieldKind.URL) { onChange(form.copy(website = it)) }
        Field("주소", form.address, FieldKind.TEXT) { onChange(form.copy(address = it)) }
        Field("메모", form.memo, FieldKind.MULTILINE) { onChange(form.copy(memo = it)) }
    }
}

/** 같은 회사 명함의 이름이나 다르게 읽은 후보. 누르면 그 값이 칸에 들어가고, 저장해야 바뀌어요. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Candidates(vm: CardEditViewModel, field: ReviewField) {
    val colors = LocalWalletColors.current
    val flagged = vm.isFlagged(field)
    val peer = if (field == ReviewField.COMPANY) vm.peerName else null
    val candidates = vm.candidates(field).filterNot { it == peer?.company }
    var expanded by rememberSaveable { mutableStateOf(false) }

    if (peer != null || flagged) {
        Text(
            text = if (peer != null) UiTexts.peerMessage(peer) else "위 사진을 눌러 크게 보고 맞는지 확인해 주세요",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.attention,
        )
    }
    if (peer == null && candidates.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (peer != null) {
            Button(onClick = { vm.choose(field, peer.company) }) {
                Text("${UiTexts.toward(peer.company)} 바꾸기", fontWeight = FontWeight.SemiBold)
            }
        }
        if (candidates.isNotEmpty() && !expanded) {
            LineButton("다른 후보 보기", onClick = { expanded = true })
        }
        if (expanded) {
            for (candidate in candidates) {
                LineButton(candidate, onClick = { vm.choose(field, candidate) })
            }
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    kind: FieldKind,
    modifier: Modifier = Modifier,
    flagged: Boolean = false,
    onValueChange: (String) -> Unit,
) {
    val colors = LocalWalletColors.current
    val keyboardOptions = when (kind) {
        FieldKind.PHONE -> KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next)
        FieldKind.EMAIL -> KeyboardOptions(
            keyboardType = KeyboardType.Email,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next,
        )
        FieldKind.URL -> KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next,
        )
        FieldKind.NAME -> KeyboardOptions(
            capitalization = KeyboardCapitalization.Words,
            imeAction = ImeAction.Next,
        )
        FieldKind.MULTILINE -> KeyboardOptions(imeAction = ImeAction.Default)
        FieldKind.TEXT -> KeyboardOptions(imeAction = ImeAction.Next)
    }
    Column(modifier) {
        // 제목은 입력 칸의 설명으로 읽어 주므로 따로 읽지 않아요.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .clearAndSetSemantics {},
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (flagged) {
                Text("확인 필요", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = colors.attention)
            }
        }
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = kind != FieldKind.MULTILINE,
            minLines = if (kind == FieldKind.MULTILINE) 3 else 1,
            keyboardOptions = keyboardOptions,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = if (flagged) colors.attentionField else MaterialTheme.colorScheme.surface,
                focusedContainerColor = if (flagged) colors.attentionField else MaterialTheme.colorScheme.surface,
                unfocusedBorderColor = if (flagged) colors.attentionBorder else colors.fieldBorder,
                focusedBorderColor = if (flagged) colors.attentionBorder else MaterialTheme.colorScheme.primary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = if (flagged) "$label, 확인 필요" else label },
        )
    }
}
