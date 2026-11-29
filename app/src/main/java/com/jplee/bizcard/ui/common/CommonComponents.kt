package com.jplee.bizcard.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.jplee.bizcard.ui.theme.FAVORITE_STAR_ARGB
import java.io.File

/** 즐겨찾기 별 색 (흰 배경 대비 3:1 이상인 진한 앰버) */
val FavoriteStarColor = Color(FAVORITE_STAR_ARGB)

/**
 * 앱 내부에 복사된 명함 이미지를 보여줘요. 경로가 없거나 파일을 읽지 못하면 아이콘을 보여줘요.
 * @param onError 파일을 읽지 못했을 때 (상세 화면이 확대 보기를 막는 데 써요)
 */
@Composable
fun CardImage(
    imagePath: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    placeholderIconSize: Dp = 24.dp,
    onError: () -> Unit = {},
) {
    var failed by remember(imagePath) { mutableStateOf(false) }
    val currentOnError by rememberUpdatedState(onError)
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (imagePath.isNullOrBlank() || failed) {
            Icon(
                imageVector = if (imagePath.isNullOrBlank()) Icons.Outlined.Badge else Icons.Outlined.BrokenImage,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(placeholderIconSize),
            )
        } else {
            AsyncImage(
                model = File(imagePath),
                contentDescription = contentDescription,
                contentScale = contentScale,
                onError = {
                    failed = true
                    currentOnError()
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun FavoriteStar(modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Icon(
        imageVector = Icons.Filled.Star,
        contentDescription = "즐겨찾기",
        tint = FavoriteStarColor,
        modifier = modifier.size(size),
    )
}

/** 스캔 진행/오류 배너. TalkBack이 바뀐 내용을 읽도록 liveRegion(Polite)을 둬요. */
@Composable
fun StatusBannerView(
    banner: StatusBanner,
    onAction: (BannerAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (banner) {
        is StatusBanner.Progress -> ScanProgressBanner(banner, modifier)
        is StatusBanner.Error -> ErrorBanner(
            title = banner.title,
            message = banner.message,
            actionLabel = banner.action.label,
            onAction = { onAction(banner.action) },
            modifier = modifier,
        )
    }
}

/** 스캔 진행 배너 ("명함 분석 중 3/10") */
@Composable
fun ScanProgressBanner(banner: StatusBanner.Progress, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(banner.text, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.size(8.dp))
            LinearProgressIndicator(
                progress = { (banner.processed.toFloat() / banner.total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 오류 배너 + 동작 버튼 (예: "폴더 다시 지정", "다시 시도") */
@Composable
fun ErrorBanner(
    title: String,
    message: String?,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(Icons.Filled.ErrorOutline, contentDescription = null, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (!message.isNullOrBlank()) {
                    Text(message, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = onAction, modifier = Modifier.align(Alignment.End)) {
                    Text(actionLabel)
                }
            }
        }
    }
}

/** 화면 가운데 안내 문구 */
@Composable
fun CenteredMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
