package com.jplee.bizcard.ui.suggestions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.model.CardSuggestion
import com.jplee.bizcard.domain.model.SuggestedField
import com.jplee.bizcard.domain.model.valueOf
import com.jplee.bizcard.domain.model.wasChanged
import com.jplee.bizcard.ui.common.CardPhoto
import com.jplee.bizcard.ui.common.CenteredMessage
import com.jplee.bizcard.ui.common.HeaderBar
import com.jplee.bizcard.ui.common.LineButton
import com.jplee.bizcard.ui.common.SheetShape
import com.jplee.bizcard.ui.common.UiTexts
import com.jplee.bizcard.ui.common.WalletCard
import com.jplee.bizcard.ui.common.WalletScreen
import com.jplee.bizcard.ui.common.isCrowded
import com.jplee.bizcard.ui.detail.FullScreenImageViewer
import com.jplee.bizcard.ui.theme.LocalWalletColors

/** 저장된 명함을 다시 확인해 찾은 값을 지금 값과 비교하고 골라요(v1.2). */
@Composable
fun SuggestionsScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: SuggestionsViewModel = viewModel(factory = SuggestionsViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmKeepAll by rememberSaveable { mutableStateOf(false) }
    var viewerId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(vm) {
        vm.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    val current = state
    val hasItems = current != null && current.suggestions.isNotEmpty()
    WalletScreen(
        snackbarHostState = snackbarHostState,
        header = { HeaderBar(title = "바뀔 값 고르기", onBack = onBack) },
        bottomBar = {
            if (hasItems) {
                BottomActions(
                    selectedCount = current.selectedCount,
                    enabled = !saving,
                    onKeepAll = { confirmKeepAll = true },
                    onApply = vm::apply,
                )
            }
        },
    ) { bottomPadding ->
        Surface(
            color = LocalWalletColors.current.page,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = SheetShape,
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                current == null -> Unit
                !hasItems -> CenteredMessage("바꿀 값이 없어요")
                else -> Box(contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        modifier = Modifier
                            .widthIn(max = 640.dp)
                            .fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomPadding + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item("guide") {
                            Guide(
                                state = current,
                                onSelectAll = vm::selectAll,
                                onClear = vm::clearSelection,
                            )
                        }
                        items(current.suggestions, key = { it.card.id }) { suggestion ->
                            SuggestionCard(
                                suggestion = suggestion,
                                selected = current.selected[suggestion.card.id].orEmpty(),
                                enabled = !saving,
                                onToggle = { vm.toggle(suggestion.card.id, it) },
                                onKeep = { vm.keep(setOf(suggestion.card.id)) },
                                onOpenPhoto = { viewerId = suggestion.card.id },
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmKeepAll) {
        val count = current?.suggestions?.size ?: 0
        AlertDialog(
            onDismissRequest = { confirmKeepAll = false },
            title = { Text("남은 명함을 그대로 둘까요?") },
            text = { Text("명함 ${count}장의 바뀔 값을 목록에서 빼요. 명함은 지금 그대로 남고, 고른 값도 저장하지 않아요.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmKeepAll = false
                    vm.keepAll()
                }) { Text("그대로 두기") }
            },
            dismissButton = { TextButton(onClick = { confirmKeepAll = false }) { Text("취소") } },
        )
    }

    val viewing = current?.suggestions?.firstOrNull { it.card.id == viewerId }?.card
    val path = viewing?.imagePath
    if (viewing != null && !path.isNullOrBlank()) {
        FullScreenImageViewer(
            imagePath = path,
            contentDescription = "${viewing.displayName} 명함 이미지",
            onDismiss = { viewerId = null },
        )
    }
}

@Composable
private fun Guide(state: SuggestionsState, onSelectAll: () -> Unit, onClear: () -> Unit) {
    Column(Modifier.padding(horizontal = 4.dp)) {
        Text(
            "바꾸고 싶은 값만 고르세요. 고르지 않은 값과 메모·즐겨찾기는 그대로예요. 사진을 누르면 크게 볼 수 있어요.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "명함 ${state.suggestions.size}장 · 바뀔 값 ${state.totalCount}개",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            when {
                state.allSelected -> TextButton(onClick = onClear) { Text("모두 선택 해제") }
                state.selectable.isNotEmpty() -> TextButton(onClick = onSelectAll) { Text("모두 선택") }
                state.selectedCount > 0 -> TextButton(onClick = onClear) { Text("선택 해제") }
            }
        }
    }
}

@Composable
private fun SuggestionCard(
    suggestion: CardSuggestion,
    selected: Set<SuggestedField>,
    enabled: Boolean,
    onToggle: (SuggestedField) -> Unit,
    onKeep: () -> Unit,
    onOpenPhoto: () -> Unit,
) {
    val card = suggestion.card
    WalletCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clickable(
                        enabled = !card.imagePath.isNullOrBlank(),
                        onClickLabel = "사진 크게 보기",
                        role = Role.Button,
                        onClick = onOpenPhoto,
                    )
                    .semantics { contentDescription = "${card.displayName} 명함 사진" },
            ) { CardPhoto(card.imagePath, width = 112.dp, height = 64.dp, radius = 8.dp) }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 14.dp),
            ) {
                Text(
                    card.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = UiTexts.listSubtitle(card)
                if (subtitle.isNotEmpty()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (card.wasChanged) {
            Text(
                UiTexts.CHANGED_CARD_NOTE,
                style = MaterialTheme.typography.bodySmall,
                color = LocalWalletColors.current.attention,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        Column(Modifier.padding(top = 12.dp)) {
            for ((field, value) in suggestion.changes) {
                HorizontalDivider()
                ChangeRow(field, card.valueOf(field), value, field in selected, enabled) { onToggle(field) }
            }
        }
        TextButton(onClick = onKeep, enabled = enabled, modifier = Modifier.align(Alignment.End)) { Text("이 명함은 그대로 두기") }
    }
}

/** 지금 값 아래에 새 값을 보여주는 줄. 줄 전체를 누르면 고르거나 뺄 수 있어요. */
@Composable
private fun ChangeRow(
    field: SuggestedField,
    old: String,
    new: String,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val oldText = old.ifBlank { UiTexts.EMPTY_VALUE }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics(mergeDescendants = true) {
                contentDescription = "${UiTexts.fieldLabel(field)}, 지금 값 $oldText, 새 값 $new"
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(end = 14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "${UiTexts.fieldLabel(field)} · 지금 $oldText",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(new, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun BottomActions(selectedCount: Int, enabled: Boolean, onKeepAll: () -> Unit, onApply: () -> Unit) {
    val keep: @Composable (Modifier) -> Unit = { modifier ->
        LineButton(
            text = "모두 그대로 두기",
            onClick = onKeepAll,
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            modifier = modifier.heightIn(min = 52.dp),
        )
    }
    val apply: @Composable (Modifier) -> Unit = { modifier ->
        Button(
            onClick = onApply,
            enabled = enabled && selectedCount > 0,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            modifier = modifier.heightIn(min = 52.dp),
        ) {
            Text(
                if (selectedCount > 0) "고른 값 ${selectedCount}개 저장" else "바꿀 값을 고르세요",
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
    Surface(color = LocalWalletColors.current.card, shadowElevation = 8.dp) {
        val modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
        if (isCrowded()) {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                apply(Modifier.fillMaxWidth())
                keep(Modifier.fillMaxWidth())
            }
        } else {
            Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                keep(Modifier)
                apply(Modifier.weight(1f))
            }
        }
    }
}
