package com.jplee.bizcard.ui.edit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.ui.common.CenteredMessage

@OptIn(ExperimentalMaterial3Api::class)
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("명함 편집") },
                navigationIcon = {
                    IconButton(onClick = requestClose) {
                        Icon(Icons.Filled.Close, contentDescription = "닫기")
                    }
                },
                actions = {
                    TextButton(
                        onClick = vm::save,
                        enabled = vm.load == EditLoad.READY && !vm.saving,
                    ) {
                        Text("저장", style = MaterialTheme.typography.titleSmall)
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        when (vm.load) {
            EditLoad.LOADING -> Box(Modifier.fillMaxSize().padding(padding))
            EditLoad.MISSING -> CenteredMessage("명함을 찾을 수 없어요", Modifier.padding(padding))
            EditLoad.READY -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                EditForm(
                    form = vm.form,
                    onChange = vm::update,
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth(),
                )
            }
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

private enum class FieldKind { TEXT, NAME, PHONE, EMAIL, URL, MULTILINE }

@Composable
private fun EditForm(
    form: CardForm,
    onChange: (CardForm) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Field("이름", form.name, FieldKind.NAME) { onChange(form.copy(name = it)) }
        Field("회사", form.company, FieldKind.TEXT) { onChange(form.copy(company = it)) }
        Field("부서", form.department, FieldKind.TEXT) { onChange(form.copy(department = it)) }
        Field("직함", form.jobTitle, FieldKind.TEXT) { onChange(form.copy(jobTitle = it)) }
        Field("휴대폰", form.mobile, FieldKind.PHONE) { onChange(form.copy(mobile = it)) }
        Field("유선 전화", form.phone, FieldKind.PHONE) { onChange(form.copy(phone = it)) }
        Field("팩스", form.fax, FieldKind.PHONE) { onChange(form.copy(fax = it)) }
        Field("이메일", form.email, FieldKind.EMAIL) { onChange(form.copy(email = it)) }
        Field("웹사이트", form.website, FieldKind.URL) { onChange(form.copy(website = it)) }
        Field("주소", form.address, FieldKind.TEXT) { onChange(form.copy(address = it)) }
        Field("메모", form.memo, FieldKind.MULTILINE) { onChange(form.copy(memo = it)) }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    kind: FieldKind,
    onValueChange: (String) -> Unit,
) {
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
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = kind != FieldKind.MULTILINE,
        minLines = if (kind == FieldKind.MULTILINE) 3 else 1,
        keyboardOptions = keyboardOptions,
        modifier = Modifier.fillMaxWidth(),
    )
}
