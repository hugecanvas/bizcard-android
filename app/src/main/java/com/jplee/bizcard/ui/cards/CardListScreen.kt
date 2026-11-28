package com.jplee.bizcard.ui.cards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.ui.actions.ContactActions
import com.jplee.bizcard.ui.common.CardImage
import com.jplee.bizcard.ui.common.CenteredMessage
import com.jplee.bizcard.ui.common.ErrorBanner
import com.jplee.bizcard.ui.common.FavoriteStar
import com.jplee.bizcard.ui.common.ScanProgressBanner
import com.jplee.bizcard.ui.common.UiTexts
import com.jplee.bizcard.ui.common.rememberFolderPicker

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardListScreen(
    container: AppContainer,
    onOpenCard: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val vm: CardListViewModel = viewModel(factory = CardListViewModel.factory(container))
    val result by vm.result.collectAsStateWithLifecycle()
    val totalCount by vm.totalCount.collectAsStateWithLifecycle()
    val sortOrder by vm.sortOrder.collectAsStateWithLifecycle()
    val scanState by vm.scanState.collectAsStateWithLifecycle()
    val folderStatus by vm.folderStatus.collectAsStateWithLifecycle()
    val isRefreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is CardListEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    val pickFolder = rememberFolderPicker(onPicked = vm::changeFolder)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("명함첩", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "설정")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            OutlinedTextField(
                value = vm.query,
                onValueChange = vm::onQueryChange,
                placeholder = { Text("이름, 회사, 전화번호, 이메일, 초성 검색") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (vm.query.isNotEmpty()) {
                        IconButton(onClick = vm::clearQuery) {
                            Icon(Icons.Filled.Clear, contentDescription = "검색어 지우기")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val total = totalCount
                Text(
                    text = if (total == null) "" else UiTexts.countLabel(
                        total = total,
                        shown = result?.cards?.size ?: 0,
                        query = result?.query ?: vm.query,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                SortToggle(sortOrder = sortOrder, onChange = vm::setSortOrder)
            }

            StatusBanners(
                scanState = scanState,
                folderStatus = folderStatus,
                onPickFolder = pickFolder,
            )

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = vm::refresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                val current = result
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    when {
                        current == null -> Unit // 불러오는 중: 빈 화면
                        current.cards.isEmpty() -> item {
                            val message = if (current.query.isBlank()) {
                                UiTexts.emptyCardsMessage(folderStatus?.name)
                            } else {
                                UiTexts.noSearchResultMessage(current.query)
                            }
                            CenteredMessage(
                                text = message,
                                modifier = Modifier
                                    .fillParentMaxSize()
                                    .padding(bottom = 48.dp),
                            )
                        }
                        else -> items(current.cards, key = { it.id }) { card ->
                            CardRow(
                                card = card,
                                onClick = { onOpenCard(card.id) },
                                onCall = { ContactActions.dial(context, it) },
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 104.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SortToggle(sortOrder: SortOrder, onChange: (SortOrder) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = sortOrder == SortOrder.NAME,
            onClick = { onChange(SortOrder.NAME) },
            label = { Text("이름순") },
        )
        FilterChip(
            selected = sortOrder == SortOrder.RECENT,
            onClick = { onChange(SortOrder.RECENT) },
            label = { Text("최근순") },
        )
    }
}

@Composable
private fun StatusBanners(
    scanState: ScanState,
    folderStatus: FolderStatus?,
    onPickFolder: () -> Unit,
) {
    val bannerModifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    when {
        scanState is ScanState.Running -> ScanProgressBanner(scanState, bannerModifier)
        scanState is ScanState.Failed -> ErrorBanner(
            title = "명함 사진을 불러오지 못했어요",
            message = scanState.message,
            actionLabel = "폴더 다시 지정",
            onAction = onPickFolder,
            modifier = bannerModifier,
        )
        folderStatus != null && !folderStatus.accessible -> ErrorBanner(
            title = if (folderStatus.folderUri == null) "명함 사진 폴더가 지정되지 않았어요" else "명함 사진 폴더에 접근할 수 없어요",
            message = "폴더를 다시 지정하면 새 명함을 계속 등록할 수 있어요.",
            actionLabel = "폴더 다시 지정",
            onAction = onPickFolder,
            modifier = bannerModifier,
        )
    }
}

@Composable
private fun CardRow(
    card: BusinessCard,
    onClick: () -> Unit,
    onCall: (String) -> Unit,
) {
    val subtitle = UiTexts.listSubtitle(card)
    val phone = UiTexts.primaryPhone(card)
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            CardImage(
                imagePath = card.imagePath,
                contentDescription = "${card.displayName} 명함",
                modifier = Modifier
                    .size(width = 72.dp, height = 44.dp)
                    .clip(RoundedCornerShape(6.dp)),
            )
        },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    card.displayName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (card.favorite) {
                    Spacer(Modifier.width(4.dp))
                    FavoriteStar()
                }
            }
        },
        supportingContent = if (subtitle.isEmpty() && phone.isEmpty()) {
            null
        } else {
            {
                Column {
                    if (subtitle.isNotEmpty()) {
                        Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (phone.isNotEmpty()) {
                        Text(phone, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        trailingContent = if (phone.isEmpty()) {
            null
        } else {
            {
                FilledTonalIconButton(onClick = { onCall(phone) }) {
                    Icon(Icons.Filled.Call, contentDescription = "${card.displayName}에게 전화 걸기")
                }
            }
        },
    )
}
