package com.jplee.bizcard.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jplee.bizcard.ui.theme.LocalWalletColors

/* 청자 디자인(v1.2)의 공용 부품: 짙은 머리글 위로 위쪽이 둥근 시트가 올라온 "지갑" 모양이에요. */

val SheetRadius = 28.dp
val SheetShape: Shape = RoundedCornerShape(topStart = SheetRadius, topEnd = SheetRadius)

/**
 * 짙은 머리글 바탕의 화면 틀. [content]는 머리글 아래에서 화면 맨 아래(내비게이션 바 뒤)까지 차지하고,
 * 가려지지 않게 비울 아래쪽 여백을 받아요.
 */
@Composable
fun WalletScreen(
    snackbarHostState: SnackbarHostState,
    header: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit = {},
    content: @Composable BoxScope.(bottomPadding: Dp) -> Unit,
) {
    Scaffold(
        containerColor = LocalWalletColors.current.header,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                CompositionLocalProvider(LocalContentColor provides LocalWalletColors.current.onHeader, content = header)
            }
        },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) { content(padding.calculateBottomPadding()) }
    }
}

/** 머리글의 제목 줄. [onBack]이 있으면 뒤로 버튼을 보여줘요. */
@Composable
fun HeaderBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    navigationIcon: ImageVector = Icons.AutoMirrored.Filled.ArrowBack,
    navigationLabel: String = "뒤로",
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(start = if (onBack == null) 20.dp else 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(navigationIcon, contentDescription = navigationLabel) }
            Spacer(Modifier.width(4.dp))
        }
        if (title.isEmpty()) {
            Spacer(Modifier.weight(1f))
        } else {
            Text(
                text = title,
                fontSize = if (onBack == null) 28.sp else 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
        }
        actions()
    }
}

/** 스크롤되는 화면에서 시트가 짧아도 화면 끝까지 시트 색이 이어지게 하는 상태([sheetBackdrop], [sheetTop]) */
@Stable
class SheetBackdropState {
    internal var container by mutableFloatStateOf(0f)
    internal var sheet by mutableFloatStateOf(Float.POSITIVE_INFINITY)
}

@Composable
fun rememberSheetBackdropState(): SheetBackdropState = remember { SheetBackdropState() }

/** 시트([sheetTop])의 둥근 모서리 아래부터 끝까지 [color]를 칠해요. 스크롤하는 요소의 바깥에 붙여요. */
fun Modifier.sheetBackdrop(state: SheetBackdropState, color: Color): Modifier = this
    .onGloballyPositioned { state.container = it.positionInRoot().y }
    .drawBehind {
        val top = (state.sheet - state.container + SheetRadius.toPx()).coerceAtLeast(0f)
        if (top < size.height) drawRect(color, Offset(0f, top), Size(size.width, size.height - top))
    }

/** 시트의 위쪽 자리를 알려줘요. */
fun Modifier.sheetTop(state: SheetBackdropState): Modifier =
    onGloballyPositioned { state.sheet = it.positionInRoot().y }

/** 동그란 버튼(전화 등) */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    content: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    size: Dp = 48.dp,
) {
    FilledIconButton(
        onClick = onClick,
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = content),
        modifier = modifier.size(size),
    ) {
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(22.dp))
    }
}

/** 테두리만 있는 버튼. Material 기본값은 글자가 회색이고 테두리가 거의 보이지 않아 색을 정해 둬요. */
@Composable
fun LineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    border: BorderStroke = BorderStroke(1.dp, LocalWalletColors.current.fieldBorder),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
        border = border,
        contentPadding = contentPadding,
        modifier = modifier,
    ) { Text(text, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
}

/** 화면이 좁거나 글자가 커서 나란히 둔 버튼의 글자가 넘칠 수 있는지. 그러면 버튼을 위아래로 놓아요. */
@Composable
fun isCrowded(): Boolean {
    val density = LocalDensity.current
    val widthInDp = LocalWindowInfo.current.containerSize.width / density.density
    return widthInDp / density.fontScale < 300f
}

/** "확인 필요" 표시 */
@Composable
fun ReviewChip(modifier: Modifier = Modifier) {
    val colors = LocalWalletColors.current
    Text(
        text = "확인 필요",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = colors.attention,
        maxLines = 1,
        modifier = modifier
            .background(colors.attentionContainer, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** 테두리가 있는 명함 사진 */
@Composable
fun CardPhoto(imagePath: String?, width: Dp, height: Dp, radius: Dp, modifier: Modifier = Modifier, border: Boolean = true) {
    val shape = RoundedCornerShape(radius)
    CardImage(
        // 이름이 바로 옆에 있으므로 사진은 따로 읽지 않아요.
        imagePath = imagePath,
        contentDescription = null,
        modifier = modifier
            .size(width, height)
            .clip(shape)
            .then(if (border) Modifier.border(1.dp, LocalWalletColors.current.photoBorder, shape) else Modifier),
    )
}

/**
 * 머리글 위에 놓는 명함 사진. [width] x [height] 자리 안에서 사진 비율에 맞춰, 잘리거나 옆이 비지 않게 보여줘요.
 * 누르면 [onClick]을 불러요. 사진을 열지 못하면 아이콘을 보여주고 누를 수 없어요.
 * 그림자가 아래로 6dp 나오므로 아래쪽에 그만큼 여백이 있어야 해요.
 */
@Composable
fun HeaderCardPhoto(
    imagePath: String?,
    width: Dp,
    height: Dp,
    radius: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onError: () -> Unit = {},
) {
    var loaded by remember(imagePath) { mutableStateOf(false) }
    var failed by remember(imagePath) { mutableStateOf(imagePath.isNullOrBlank()) }
    var ratio by remember(imagePath) { mutableFloatStateOf(width / height) }
    val shadow = LocalWalletColors.current.cardShadow
    Box(
        modifier = modifier
            .widthIn(max = width)
            .fillMaxWidth()
            .aspectRatio(width / height),
        contentAlignment = Alignment.Center,
    ) {
        CardImage(
            imagePath = imagePath,
            contentDescription = if (loaded) "명함 이미지" else null,
            contentScale = ContentScale.Fit,
            placeholderIconSize = 48.dp,
            onLoaded = {
                if (it != null) ratio = it
                loaded = true
            },
            onError = {
                failed = true
                onError()
            },
            modifier = Modifier
                .aspectRatio(ratio)
                // 사진의 비율을 알기 전에는 숨겨서, 빈 틀이 보였다가 크기가 바뀌지 않게 해요.
                .alpha(if (loaded || failed) 1f else 0f)
                .drawBehind {
                    // 명함이 머리글 위에 놓인 것처럼 아래쪽에만 그림자를 둬요.
                    drawRoundRect(shadow, topLeft = Offset(0f, 6.dp.toPx()), cornerRadius = CornerRadius(radius.toPx()))
                }
                .clip(RoundedCornerShape(radius))
                .clickable(enabled = loaded, onClickLabel = "크게 보기", onClick = onClick),
        )
    }
}

/** 목록 위의 한 줄 안내. 줄 전체가 버튼이에요. */
@Composable
fun NoticeRow(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    action: String = "보기",
    color: Color = MaterialTheme.colorScheme.primary,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = action, role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = color, modifier = Modifier.weight(1f))
        Text(action, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = color)
    }
}

/** 설정처럼 바탕 위에 놓는 카드 */
@Composable
fun WalletCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = LocalWalletColors.current.card,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.fillMaxWidth(),
    ) { Column(Modifier.padding(16.dp)) { content() } }
}

/** 검색어와 일치하는 부분을 옅은 바탕과 굵은 글자로 보여줘요. */
@Composable
fun highlighted(text: String, range: IntRange?): AnnotatedString {
    if (range == null) return AnnotatedString(text)
    val style = SpanStyle(
        background = MaterialTheme.colorScheme.primaryContainer,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        fontWeight = FontWeight.Bold,
    )
    return buildAnnotatedString {
        append(text)
        addStyle(style, range.first, range.last + 1)
    }
}
