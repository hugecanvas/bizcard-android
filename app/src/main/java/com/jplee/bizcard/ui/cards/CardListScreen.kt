package com.jplee.bizcard.ui.cards

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star

import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jplee.bizcard.R
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.domain.DuplicateCards
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.SortOrder
import com.jplee.bizcard.ui.actions.ContactActions
import com.jplee.bizcard.ui.common.BannerAction
import com.jplee.bizcard.ui.common.CardPhoto
import com.jplee.bizcard.ui.common.FavoriteStar
import com.jplee.bizcard.ui.common.HeaderBar
import com.jplee.bizcard.ui.common.NoticeRow
import com.jplee.bizcard.ui.common.RescanConfirmDialog
import com.jplee.bizcard.ui.common.ReviewChip
import com.jplee.bizcard.ui.common.RoundIconButton
import com.jplee.bizcard.ui.common.SheetRadius
import com.jplee.bizcard.ui.common.SheetShape
import com.jplee.bizcard.ui.common.StatusBannerView
import com.jplee.bizcard.ui.common.StatusBanners
import com.jplee.bizcard.ui.common.UiTexts
import com.jplee.bizcard.ui.common.UnrecognizedSheet
import com.jplee.bizcard.ui.common.WalletScreen
import com.jplee.bizcard.ui.common.highlighted
import com.jplee.bizcard.ui.common.rememberFolderPicker
import com.jplee.bizcard.ui.theme.LocalWalletColors

private const val FAVORITES_KEY = "favorites"
private const val SHEET_KEY = "sheet"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardListScreen(
    container: AppContainer,
    onOpenCard: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDuplicates: () -> Unit,
) {
    val vm: CardListViewModel = viewModel(factory = CardListViewModel.factory(container))
    val result by vm.result.collectAsStateWithLifecycle()
    val summary by vm.summary.collectAsStateWithLifecycle()
    val sortOrder by vm.sortOrder.collectAsStateWithLifecycle()
    val scanState by vm.scanState.collectAsStateWithLifecycle()
    val folderStatus by vm.folderStatus.collectAsStateWithLifecycle()
    val isRefreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val scrollToTopRequested by vm.scrollToTopRequested.collectAsStateWithLifecycle()
    val unrecognized by vm.unrecognized.collectAsStateWithLifecycle()
    val showUnrecognized by vm.showUnrecognized.collectAsStateWithLifecycle()
    val rescanPreview by vm.rescanPreview.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val call: (String) -> Unit = { ContactActions.dial(context, it) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }

    // 시트를 연 채로 목록이 비면(다시 스캔으로 모두 등록됨 등) 시트를 닫아요.
    LaunchedEffect(showUnrecognized, unrecognized.isEmpty()) {
        if (showUnrecognized && unrecognized.isEmpty()) vm.closeUnrecognized()
    }

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is CardListEvent.Message -> {
                    val action = event.action
                    val snack = snackbarHostState.showSnackbar(
                        message = event.text,
                        actionLabel = action?.label,
                        withDismissAction = action != null,
                        duration = if (action != null) SnackbarDuration.Long else SnackbarDuration.Short,
                    )
                    if (snack == SnackbarResult.ActionPerformed && action != null) vm.onSnackAction(action)
                }
            }
        }
    }

    // "보기"를 누른 뒤 최근순 전체 목록이 도착하면 맨 위로 옮겨요.
    LaunchedEffect(scrollToTopRequested, result) {
        val current = result
        if (scrollToTopRequested && current != null && current.sortOrder == SortOrder.RECENT && current.isFullList) {
            listState.scrollToItem(0)
            vm.onScrolledToTop()
        }
    }

    // "확인 필요" 목록에서 뒤로 가면 앱을 닫지 않고 전체 목록으로 돌아가요.
    BackHandler(enabled = result?.reviewOnly == true) { vm.showAll() }

    val pickFolder = rememberFolderPicker(onPicked = vm::changeFolder)
    val banner = StatusBanners.from(scanState, folderStatus)
    val allCards = result?.takeIf { it.isFullList }?.cards
    val hasDuplicates by produceState(false, allCards) {
        value = !allCards.isNullOrEmpty() && withContext(Dispatchers.Default) {
            DuplicateCards.find(allCards, limit = 1).isNotEmpty()
        }
    }
    val overview = summary
    val favorites = if (result?.isFullList == true) overview?.favorites.orEmpty() else emptyList()
    KeepTopInView(listState, result, hasFavorites = favorites.isNotEmpty())

    WalletScreen(
        snackbarHostState = snackbarHostState,
        header = {
            Column(Modifier.padding(bottom = if (favorites.isEmpty()) 16.dp else 20.dp)) {
                HeaderBar(title = "명함서랍") {
                    CameraAction(container, onOpenCard)
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Outlined.Settings, contentDescription = "설정") }
                }
                SearchField(query = vm.query, onQueryChange = vm::onQueryChange, onClear = vm::clearQuery)
            }
        },
    ) { bottomPadding ->
        PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            val current = result
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .listSheetBackdrop(listState, MaterialTheme.colorScheme.surface),
                contentPadding = PaddingValues(bottom = bottomPadding + 24.dp),
            ) {
                if (favorites.isNotEmpty()) {
                    item(FAVORITES_KEY) { FavoriteStrip(favorites, onOpen = onOpenCard, onCall = call) }
                }
                item(SHEET_KEY) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = SheetShape,
                        // 안에 아무것도 없어도 둥근 모서리만큼은 차지해야 아래 시트 색(listSheetBackdrop)과 이어져요.
                        modifier = Modifier.heightIn(min = SheetRadius),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, top = 16.dp),
                        ) {
                            banner?.let {
                                StatusBannerView(
                                    banner = it,
                                    onAction = { action ->
                                        if (action == BannerAction.REPICK_FOLDER) pickFolder() else vm.onBannerAction(action)
                                    },
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                            // 인식하지 못한 사진이 있으면 (빈 목록일 때도) 한 줄로 알리고, 누르면 그 목록 시트를 바로 열어요.
                            if (unrecognized.isNotEmpty()) {
                                NoticeRow(Icons.Outlined.ImageSearch, UiTexts.unrecognizedLabel(unrecognized.size), vm::openUnrecognized)
                            }
                            if (hasDuplicates && current?.isFullList == true) {
                                NoticeRow(Icons.Outlined.ContentCopy, "같은 사람일 수 있는 명함이 있어요", onOpenDuplicates, action = "비교")
                            }
                            val review = UiTexts.reviewNotice(overview?.reviewCount ?: 0)
                            if (review != null && current?.isFullList == true) {
                                NoticeRow(
                                    icon = Icons.AutoMirrored.Outlined.FactCheck,
                                    text = review,
                                    onClick = vm::showReviewOnly,
                                    color = LocalWalletColors.current.attention,
                                )
                            }
                            if (current != null && overview != null && (overview.total > 0 || !current.isFullList)) {
                                ListTitle(
                                    result = current,
                                    total = overview.total,
                                    sortOrder = sortOrder,
                                    onSortChange = vm::setSortOrder,
                                    onShowAll = vm::showAll,
                                )
                            }
                        }
                    }
                }
                when {
                    current == null -> Unit // 불러오는 중: 빈 시트
                    current.cards.isNotEmpty() -> items(current.cards, key = { it.id }) { card ->
                        CardRow(card = card, query = current.query, onClick = { onOpenCard(card.id) }, onCall = call)
                    }
                    current.query.isNotBlank() -> item { NoSearchResult(UiTexts.noSearchResultMessage(current.query)) }
                    else -> item { EmptyCards(folderName = folderStatus?.name) }
                }
            }
        }
    }

    if (showUnrecognized && unrecognized.isNotEmpty()) {
        UnrecognizedSheet(
            records = unrecognized,
            onDismiss = vm::closeUnrecognized,
            onRescan = vm::requestRescan,
            rescanEnabled = scanState !is ScanState.Running,
        )
    }

    rescanPreview?.let { preview ->
        RescanConfirmDialog(preview = preview, onConfirm = vm::confirmRescan, onDismiss = vm::dismissRescan)
    }
}

/**
 * - 검색어나 "확인 필요" 조건이 바뀌면 새 목록을 맨 위부터 보여줘요.
 * - 즐겨찾기 줄은 시트보다 늦게 생길 수 있어요(앱을 켤 때, 검색을 지울 때, 처음 즐겨찾기를 더할 때). LazyColumn은 보고 있던
 *   줄을 그 자리에 두므로, 맨 위를 보고 있었다면 새로 생긴 즐겨찾기가 위에 가려지지 않게 맨 위로 맞춰요.
 */
@Composable
private fun KeepTopInView(state: LazyListState, result: CardListResult?, hasFavorites: Boolean) {
    val condition = result?.let { "${it.reviewOnly}|${it.query}" }
    // 상세 화면에 다녀와도 보던 자리를 잃지 않게, 마지막으로 보여준 조건을 저장해 둬요.
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    DisposableEffect(condition, hasFavorites) {
        // 새 목록을 배치하기 전이라 목록 위치는 아직 바뀌기 전 값이에요.
        if (condition != null) {
            val isNewCondition = shown != null && shown != condition
            val wasAtTop = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0
            if (isNewCondition || (hasFavorites && wasAtTop)) state.requestScrollToItem(0)
            shown = condition
        }
        onDispose {}
    }
}

/** 시트가 시작되는 곳부터 화면 끝까지 시트 색을 칠해요(명함이 적어도 아래가 비어 보이지 않게). */
private fun Modifier.listSheetBackdrop(state: LazyListState, color: Color): Modifier = drawBehind {
    val info = state.layoutInfo
    val sheet = info.visibleItemsInfo.firstOrNull { it.key == SHEET_KEY }
    val top = when {
        sheet != null -> (sheet.offset - info.viewportStartOffset + SheetRadius.toPx()).coerceAtLeast(0f)
        // 시트 줄을 지나 스크롤했으면 모두 시트예요. 즐겨찾기만 보이는 동안에는 칠하지 않아요.
        info.visibleItemsInfo.any { it.key != FAVORITES_KEY } -> 0f
        else -> return@drawBehind
    }
    if (top < size.height) drawRect(color, Offset(0f, top), Size(size.width, size.height - top))
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, onClear: () -> Unit) {
    val colors = LocalWalletColors.current
    val focusManager = LocalFocusManager.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    // 검색 중에는 글자가 잘 보이게 시트와 같은 색으로 바꿔요.
    val active = focused || query.isNotEmpty()
    val container = if (active) MaterialTheme.colorScheme.surface else colors.headerField
    val content = if (active) MaterialTheme.colorScheme.onSurface else colors.onHeaderField
    val hint = "이름, 회사, 전화번호, 이메일, 초성 검색"
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        interactionSource = interaction,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = content),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .semantics { contentDescription = hint },
        decorationBox = { field ->
            Row(
                modifier = Modifier
                    .heightIn(min = 52.dp)
                    .background(container, RoundedCornerShape(26.dp))
                    .padding(start = 18.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = if (active) MaterialTheme.colorScheme.primary else content)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            hint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (active) MaterialTheme.colorScheme.onSurfaceVariant else content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = onClear) { Icon(Icons.Filled.Clear, contentDescription = "검색어 지우기", tint = content) }
                } else {
                    Spacer(Modifier.width(14.dp))
                }
            }
        },
    )
}

/** 머리글 위에 가로로 놓인 즐겨찾기 명함 */
@Composable
private fun FavoriteStrip(cards: List<BusinessCard>, onOpen: (Long) -> Unit, onCall: (String) -> Unit) {
    val colors = LocalWalletColors.current
    Column(Modifier.padding(bottom = 20.dp)) {
        Row(
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Star, contentDescription = null, tint = colors.headerStar, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "즐겨찾기",
                style = MaterialTheme.typography.titleSmall,
                color = colors.onHeader,
                modifier = Modifier.semantics { heading() },
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(cards, key = { it.id }) { card ->
                val phone = UiTexts.primaryPhone(card)
                Column(
                    modifier = Modifier
                        .width(FavoritePhotoWidth)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClickLabel = "상세 보기") { onOpen(card.id) },
                ) {
                    CardPhoto(card.imagePath, width = FavoritePhotoWidth, height = 88.dp, radius = 10.dp, border = false)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                card.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.onHeader,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subtitle = UiTexts.listSubtitle(card)
                            if (subtitle.isNotEmpty()) {
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onHeaderMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (phone.isNotEmpty()) {
                            RoundIconButton(
                                icon = Icons.Filled.Call,
                                contentDescription = "${card.displayName}에게 전화 걸기",
                                onClick = { onCall(phone) },
                                container = colors.headerField,
                                content = colors.onHeader,
                                size = 44.dp,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private val FavoritePhotoWidth: Dp = 154.dp

/** 개수와 정렬(또는 "전체 보기") */
@Composable
private fun ListTitle(
    result: CardListResult,
    total: Int,
    sortOrder: SortOrder,
    onSortChange: (SortOrder) -> Unit,
    onShowAll: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val label = if (result.reviewOnly) {
            UiTexts.reviewCountLabel(total, result.cards.size)
        } else {
            UiTexts.countLabel(total = total, shown = result.cards.size, query = result.query)
        }
        Text(
            text = buildAnnotatedString {
                val strong = if (result.isFullList) "" else label.substringBefore(" · ")
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)) { append(strong) }
                append(label.removePrefix(strong))
            },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        when {
            result.reviewOnly -> TextButton(onClick = onShowAll) { Text("전체 보기") }
            result.query.isBlank() -> SortToggle(sortOrder = sortOrder, onChange = onSortChange)
        }
    }
}

@Composable
private fun SortToggle(sortOrder: SortOrder, onChange: (SortOrder) -> Unit) {
    val colors = LocalWalletColors.current
    Row(
        modifier = Modifier
            .background(colors.toggle, CircleShape)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        for ((order, label) in listOf(SortOrder.NAME to "이름순", SortOrder.RECENT to "최근순")) {
            val selected = order == sortOrder
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .clip(CircleShape)
                    .background(if (selected) colors.toggleSelected else Color.Transparent)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onChange(order) })
                    .padding(horizontal = 16.dp),
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) colors.onToggleSelected else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CardRow(
    card: BusinessCard,
    query: String,
    onClick: () -> Unit,
    onCall: (String) -> Unit,
) {
    val subtitle = UiTexts.listSubtitle(card)
    val phone = UiTexts.primaryPhone(card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "상세 보기", onClick = onClick)
            .padding(horizontal = 20.dp),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 88.dp)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CardPhoto(card.imagePath, width = 88.dp, height = 50.dp, radius = 8.dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        highlighted(card.displayName, UiTexts.matchRange(card.displayName, query)),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (card.favorite) FavoriteStar(size = 16.dp)
                    if (card.review.isNeeded) ReviewChip()
                }
                if (subtitle.isNotEmpty()) {
                    Text(
                        highlighted(subtitle, UiTexts.matchRange(subtitle, query)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (phone.isNotEmpty()) {
                    Text(
                        highlighted(phone, UiTexts.phoneMatchRange(phone, query)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            if (phone.isNotEmpty()) {
                RoundIconButton(Icons.Filled.Call, "${card.displayName}에게 전화 걸기", onClick = { onCall(phone) })
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun NoSearchResult(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 72.dp),
    )
}

/** 아직 명함이 없을 때 */
@Composable
private fun EmptyCards(folderName: String?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(painterResource(R.drawable.img_empty_wallet), contentDescription = null, modifier = Modifier.size(176.dp))
        Spacer(Modifier.height(32.dp))
        Text(UiTexts.EMPTY_TITLE, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(
            "위의 ‘명함 촬영’을 눌러 첫 명함을 찍어 보세요.\n" + UiTexts.galleryHint(folderName),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Row(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(24.dp))
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.ArrowDownward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                UiTexts.PULL_HINT,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
