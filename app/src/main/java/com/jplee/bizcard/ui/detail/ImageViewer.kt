package com.jplee.bizcard.ui.detail

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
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
import kotlinx.coroutines.launch
import java.io.File

/**
 * 명함 이미지 전체 화면 뷰어. 두 손가락으로 확대/이동, 더블탭으로 확대/원래 크기, 닫기 버튼.
 */
@Composable
fun FullScreenImageViewer(
    imagePath: String,
    contentDescription: String?,
    onDismiss: () -> Unit,
) {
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
                model = File(imagePath),
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
            )
            FilledTonalIconButton(
                onClick = onDismiss,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = Color.Black.copy(alpha = 0.5f),
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .safeDrawingPadding()
                    .padding(8.dp),
            ) {
                Icon(Icons.Filled.Close, contentDescription = "닫기")
            }
        }
    }
}

@Composable
private fun ZoomableImage(
    model: Any,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()

    fun clamp(target: Offset, s: Float) = Offset(
        ZoomMath.clampOffset(target.x, s, containerSize.width.toFloat()),
        ZoomMath.clampOffset(target.y, s, containerSize.height.toFloat()),
    )

    Box(
        modifier = modifier
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { tap ->
                        val startScale = scale
                        val startOffset = offset
                        val targetScale = if (scale > 1.01f) ZoomMath.MIN_SCALE else ZoomMath.DOUBLE_TAP_SCALE
                        val targetOffset = if (targetScale == ZoomMath.MIN_SCALE) {
                            Offset.Zero
                        } else {
                            Offset(
                                ZoomMath.offsetForTap(tap.x, containerSize.width.toFloat(), targetScale),
                                ZoomMath.offsetForTap(tap.y, containerSize.height.toFloat(), targetScale),
                            )
                        }
                        scope.launch {
                            animate(0f, 1f, animationSpec = tween(durationMillis = 250)) { t, _ ->
                                scale = startScale + (targetScale - startScale) * t
                                offset = startOffset + (targetOffset - startOffset) * t
                            }
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val newScale = ZoomMath.clampScale(scale * zoom)
                    val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                    val fromCenter = centroid - center
                    val raw = Offset(
                        ZoomMath.zoomOffset(offset.x, fromCenter.x, scale, newScale, pan.x),
                        ZoomMath.zoomOffset(offset.y, fromCenter.y, scale, newScale, pan.y),
                    )
                    scale = newScale
                    offset = clamp(raw, newScale)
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
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}
