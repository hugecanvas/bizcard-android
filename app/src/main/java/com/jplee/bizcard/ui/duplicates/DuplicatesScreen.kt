package com.jplee.bizcard.ui.duplicates

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.data.ArchivedCard
import com.jplee.bizcard.data.CardMerges
import com.jplee.bizcard.data.DataModule
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.MergeField
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.ui.common.CardPhoto
import com.jplee.bizcard.ui.common.HeaderBar
import com.jplee.bizcard.ui.common.SheetShape
import com.jplee.bizcard.ui.common.WalletCard
import com.jplee.bizcard.ui.common.WalletScreen
import com.jplee.bizcard.ui.detail.FullScreenImageViewer
import com.jplee.bizcard.ui.theme.LocalWalletColors

@Composable
internal fun DuplicatesScreen(container: AppContainer, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val vm: DuplicatesViewModel = viewModel {
        DuplicatesViewModel(container.cardRepository, CardMerges(DataModule.database(app)))
    }
    val list by vm.list.collectAsStateWithLifecycle()
    val choice by vm.comparison.collectAsStateWithLifecycle()
    val busy by vm.saving.collectAsStateWithLifecycle()
    var showArchive by rememberSaveable { mutableStateOf(false) }
    var photo by remember { mutableStateOf<String?>(null) }
    var restore by remember { mutableStateOf<ArchivedCard?>(null) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.events.collect { snack.showSnackbar(it) } }

    val back: () -> Unit = {
        if (!busy) {
            if (choice != null) vm.comparison.value = null else onBack()
        }
    }
    BackHandler(enabled = choice != null || busy, onBack = back)
    WalletScreen(
        snackbarHostState = snack,
        header = { HeaderBar(if (choice == null) "중복 명함 관리" else "명함 비교", onBack = back) },
    ) { bottom ->
        Surface(Modifier.fillMaxSize(), shape = SheetShape, color = LocalWalletColors.current.page) {
            val current = list
            val editing = choice
            when {
                editing != null -> Compare(
                    editing, bottom, busy, { photo = it }, { vm.comparison.value = it }, { vm.merge(editing) },
                )
                current == null -> Text("명함을 확인하고 있어요.", Modifier.padding(24.dp))
                current.error -> Text("목록을 불러오지 못했어요. 다시 열어 주세요.", Modifier.padding(24.dp))
                else -> LazyColumn(
                    contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, bottom + 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!showArchive, { showArchive = false }, label = { Text("중복 후보") })
                            FilterChip(showArchive, { showArchive = true }, label = { Text("보관함 ${current.archived.size}") })
                        }
                    }
                    if (showArchive) {
                        item {
                            Text(if (current.archived.isEmpty()) "보관한 명함이 없어요."
                                else "병합 때 따로 보관한 명함이에요. 원하면 다시 목록에 꺼낼 수 있어요.")
                        }
                        items(current.archived, key = { "archived-${it.card.id}" }) { item ->
                            WalletCard {
                                CardRow(item.card) { photo = it }
                                Text("대표 명함  " + (current.names[item.owner] ?: "확인 중"),
                                    style = MaterialTheme.typography.bodySmall)
                                TextButton({ restore = item }, enabled = !busy, modifier = Modifier.align(Alignment.End)) {
                                    Text("따로 표시")
                                }
                            }
                        }
                    } else {
                        item {
                            Text(when {
                                current.candidates.isEmpty() -> "지금 확인할 중복 후보가 없어요."
                                current.candidates.size >= 100 -> "후보를 한 번에 최대 100쌍씩 보여 드려요."
                                else -> "같은 사람일 수 있는 명함 ${current.candidates.size}쌍을 찾았어요."
                            })
                            if (current.skipped) TextButton(vm::showAll) { Text("건너뛴 후보 다시 보기") }
                        }
                        items(current.candidates, key = { "pair-${it.key.first}-${it.key.second}" }) { pair ->
                            WalletCard {
                                Text(pair.reasons.joinToString(" · ") { it.label } + " 일치",
                                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                CardRow(pair.first) { photo = it }
                                HorizontalDivider()
                                CardRow(pair.second) { photo = it }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    TextButton({ vm.skip(pair) }, enabled = !busy) { Text("건너뛰기") }
                                    Button({ vm.comparison.value = Comparison(pair.first, pair.second) }, enabled = !busy) {
                                        Text("비교하기")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    photo?.let { FullScreenImageViewer(it, "명함 사진", onDismiss = { photo = null }) }
    restore?.let { item ->
        AlertDialog(
            onDismissRequest = { restore = null },
            title = { Text("명함을 따로 표시할까요?") },
            text = { Text("‘${item.card.displayName}’ 명함과 사진이 목록에 다시 나타나요. 대표 명함에 합쳐 둔 내용은 그대로 남아요.") },
            confirmButton = { TextButton({ restore = null; vm.separate(item) }) { Text("따로 표시") } },
            dismissButton = { TextButton({ restore = null }) { Text("취소") } },
        )
    }
}

@Composable
private fun CardRow(card: BusinessCard, onPhoto: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val image = card.imagePath
        CardPhoto(image, 88.dp, 55.dp, 8.dp,
            if (image == null) Modifier else Modifier.clickable(onClickLabel = "사진 확대") { onPhoto(image) })
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(card.displayName, fontWeight = FontWeight.Bold)
            val detail = listOf(card.company, card.jobTitle).filter { it.isNotBlank() && it != card.displayName }
            if (detail.isNotEmpty()) Text(detail.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            val contact = card.mobile.ifBlank { card.email.ifBlank { card.phone } }
            if (contact.isNotBlank()) Text(contact, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Compare(
    choice: Comparison,
    bottom: Dp,
    busy: Boolean,
    onPhoto: (String) -> Unit,
    onChange: (Comparison) -> Unit,
    onMerge: () -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    val result = choice.result
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(16.dp, 16.dp, 16.dp, bottom + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        WalletCard {
            Text("대표 명함과 사진", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            CardRow(choice.keep, onPhoto)
            HorizontalDivider()
            Text("보관할 명함", Modifier.padding(top = 10.dp), fontWeight = FontWeight.Bold)
            CardRow(choice.other, onPhoto)
            TextButton({ onChange(Comparison(choice.other, choice.keep)) }, enabled = !busy) {
                Text("대표 명함 바꾸기")
            }
        }
        Text("대표 명함에 빈칸을 채웠어요. 서로 다른 값은 원하는 쪽을 선택하세요.")
        WalletCard {
            for (field in MergeField.entries) {
                val first = field.read(choice.keep)
                val second = field.read(choice.other)
                if (first.isBlank() && second.isBlank()) continue
                Text(field.label, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
                if (first.isNotBlank() && second.isNotBlank() && first != second) {
                    Column(Modifier.selectableGroup()) {
                        for (other in listOf(false, true)) {
                            val selected = (field in choice.selected) == other
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .selectable(selected, enabled = !busy, role = Role.RadioButton) {
                                        val fields = if (other) choice.selected + field else choice.selected - field
                                        onChange(choice.copy(selected = fields))
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected, onClick = null, enabled = !busy)
                                Text(if (other) second else first, Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                } else Text(field.read(result), Modifier.padding(vertical = 8.dp))
                HorizontalDivider()
            }
            if (result.memo.isNotBlank()) {
                Text("합친 메모", Modifier.padding(top = 12.dp), fontWeight = FontWeight.Bold)
                Text(result.memo, Modifier.padding(top = 4.dp))
            }
            if (result.favorite) Text("즐겨찾기 유지", Modifier.padding(top = 8.dp))
        }
        Text("대표 명함을 바꾸면 선택이 초기화돼요. 대표 명함에서 교체한 값은 메모에 남아요.",
            style = MaterialTheme.typography.bodySmall)
        Button({ confirm = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "저장 중" else "한 장으로 병합")
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("한 장으로 병합할까요?") },
            text = { Text("‘${result.displayName}’ 명함에 선택한 정보를 저장해요. 다른 명함은 보관함에서 다시 꺼낼 수 있고 폴더의 원본 사진은 그대로 남아요.") },
            confirmButton = { TextButton({ confirm = false; onMerge() }, enabled = !busy) { Text("병합하기") } },
            dismissButton = { TextButton({ confirm = false }) { Text("취소") } },
        )
    }
}
