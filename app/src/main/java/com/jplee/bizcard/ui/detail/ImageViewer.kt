package com.jplee.bizcard.ui.detail

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

/**
 * 명함 이미지 전체 화면 뷰어. 두 손가락으로 확대/이동, 더블탭으로 확대/원래 크기,
 * 아래 버튼(축소·원래 크기·확대)으로도 확대할 수 있어요(TalkBack 사용자용), 닫기 버튼.
 */
@Composable
fun FullScreenImageViewer(
    imagePath: String,
    contentDescription: String?,
    onDismiss: () -> Unit,
) {
    val zoom = remember { ZoomController() }
    val scope = rememberCoroutineScope()
    val buttonColors = IconButtonDefaults.filledTonalIconButtonColors(
        containerColor = Color.Black.copy(alpha = 0.5f),
        contentColor = Color.White,
        disabledContainerColor = Color.Black.copy(alpha = 0.3f),
        disabledContentColor = Color.White.copy(alpha = 0.4f),
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            ZoomableImage(
                zoom = zoom,
                scope = scope,
                model = File(imagePath),
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
            )
            ViewerButton(
                onClick = onDismiss,
                colors = buttonColors,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .safeDrawingPadding()
                    .padding(8.dp),
            ) {
                Icon(Icons.Filled.Close, contentDescription = "닫기")
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .safeDrawingPadding()
                    .padding(bottom = 16.dp),
            ) {
                ViewerButton(
                    onClick = { zoom.step(scope, zoomIn = false) },
                    enabled = ZoomMath.canZoomOut(zoom.scale),
                    colors = buttonColors,
                ) { Icon(Icons.Filled.ZoomOut, contentDescription = "축소") }
                ViewerButton(
                    onClick = { zoom.reset(scope) },
                    enabled = ZoomMath.canZoomOut(zoom.scale),
                    colors = buttonColors,
                ) { Icon(Icons.Filled.FitScreen, contentDescription = "원래 크기") }
                ViewerButton(
                    onClick = { zoom.step(scope, zoomIn = true) },
                    enabled = ZoomMath.canZoomIn(zoom.scale),
                    colors = buttonColors,
                ) { Icon(Icons.Filled.ZoomIn, contentDescription = "확대") }
            }
        }
    }
}

@Composable
private fun ViewerButton(
    onClick: () -> Unit,
    colors: IconButtonColors,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled, colors = colors, modifier = modifier, content = content)
}

/** 확대 배율·이동량 상태. 배율 계산은 [ZoomMath]에 있어요. */
private class ZoomController {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    var containerSize by mutableStateOf(IntSize.Zero)

    private val width get() = containerSize.width.toFloat()
    private val height get() = containerSize.height.toFloat()

    fun clamp(target: Offset, s: Float) = Offset(
        ZoomMath.clampOffset(target.x, s, width),
        ZoomMath.clampOffset(target.y, s, height),
    )

    fun onTransform(centroid: Offset, pan: Offset, zoom: Float) {
        val newScale = ZoomMath.clampScale(scale * zoom)
        val fromCenter = centroid - Offset(width / 2f, height / 2f)
        val raw = Offset(
            ZoomMath.zoomOffset(offset.x, fromCenter.x, scale, newScale, pan.x),
            ZoomMath.zoomOffset(offset.y, fromCenter.y, scale, newScale, pan.y),
        )
        scale = newScale
        offset = clamp(raw, newScale)
    }

    fun onDoubleTap(scope: CoroutineScope, tap: Offset) {
        val targetScale = if (scale > 1.01f) ZoomMath.MIN_SCALE else ZoomMath.DOUBLE_TAP_SCALE
        val targetOffset = if (targetScale == ZoomMath.MIN_SCALE) {
            Offset.Zero
        } else {
            Offset(
                ZoomMath.offsetForTap(tap.x, width, targetScale),
                ZoomMath.offsetForTap(tap.y, height, targetScale),
            )
        }
        animateTo(scope, targetScale, targetOffset)
    }

    /** 버튼 확대/축소: 화면 가운데를 기준으로 바꿔요. */
    fun step(scope: CoroutineScope, zoomIn: Boolean) {
        val targetScale = ZoomMath.stepScale(scale, zoomIn)
        val ratio = if (scale > 0f) targetScale / scale else 1f
        animateTo(scope, targetScale, clamp(offset * ratio, targetScale))
    }

    fun reset(scope: CoroutineScope) = animateTo(scope, ZoomMath.MIN_SCALE, Offset.Zero)

    private fun animateTo(scope: CoroutineScope, targetScale: Float, targetOffset: Offset) {
        val startScale = scale
        val startOffset = offset
        scope.launch {
            animate(0f, 1f, animationSpec = tween(durationMillis = 250)) { t, _ ->
                scale = startScale + (targetScale - startScale) * t
                offset = startOffset + (targetOffset - startOffset) * t
            }
        }
    }
}

@Composable
private fun ZoomableImage(
    zoom: ZoomController,
    scope: CoroutineScope,
    model: Any,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .onSizeChanged { zoom.containerSize = it }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { tap -> zoom.onDoubleTap(scope, tap) })
            }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, gestureZoom, _ ->
                    zoom.onTransform(centroid, pan, gestureZoom)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offset.x
                    translationY = zoom.offset.y
                },
        )
    }
}
