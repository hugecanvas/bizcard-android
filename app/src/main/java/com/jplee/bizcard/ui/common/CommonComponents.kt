package com.jplee.bizcard.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.jplee.bizcard.ui.theme.LocalWalletColors
import java.io.File

/**
 * 앱 내부에 복사된 명함 이미지를 보여줘요. 경로가 없거나 파일을 읽지 못하면 아이콘을 보여줘요.
 * @param onLoaded 사진을 읽었을 때. 가로를 세로로 나눈 비율을 주고, 크기를 모르면 null이에요.
 * @param onError 파일을 읽지 못했을 때 (상세 화면이 확대 보기를 막는 데 써요)
 */
@Composable
fun CardImage(
    imagePath: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    placeholderIconSize: Dp = 24.dp,
    onLoaded: (ratio: Float?) -> Unit = {},
    onError: () -> Unit = {},
) {
    var failed by remember(imagePath) { mutableStateOf(false) }
    val currentOnLoaded by rememberUpdatedState(onLoaded)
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
                onSuccess = { state ->
                    val size = state.painter.intrinsicSize
                    currentOnLoaded(if (size.isSpecified && size.width > 0f && size.height > 0f) size.width / size.height else null)
                },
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
fun FavoriteStar(modifier: Modifier = Modifier, size: Dp = 18.dp, tint: Color = LocalWalletColors.current.star) {
    Icon(
        imageVector = Icons.Filled.Star,
        contentDescription = "즐겨찾기",
        tint = tint,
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
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        ProgressLine(
            title = banner.text.substringBeforeLast(' '),
            processed = banner.processed,
            total = banner.total,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        )
    }
}

/** 제목과 "3/10", 그 아래의 진행 막대. TalkBack은 한 번에 읽어요. */
@Composable
fun ProgressLine(title: String, processed: Int, total: Int, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Row(Modifier.fillMaxWidth()) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (total > 0) {
                Text("$processed/$total", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { if (total > 0) (processed.toFloat() / total).coerceIn(0f, 1f) else 0f },
            color = MaterialTheme.colorScheme.primary,
            trackColor = LocalWalletColors.current.progressTrack,
            gapSize = 0.dp,
            drawStopIndicator = {},
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
        )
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
        shape = RoundedCornerShape(18.dp),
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
