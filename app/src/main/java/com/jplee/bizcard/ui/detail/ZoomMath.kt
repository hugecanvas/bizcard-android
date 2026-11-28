package com.jplee.bizcard.ui.detail

import kotlin.math.max
import kotlin.math.min

/** 전체 화면 뷰어의 확대/이동 계산 (순수 로직). 좌표는 화면 중심 기준 이동량이에요. */
object ZoomMath {
    const val MIN_SCALE = 1f
    const val MAX_SCALE = 5f
    const val DOUBLE_TAP_SCALE = 2.5f

    fun clampScale(scale: Float): Float = scale.coerceIn(MIN_SCALE, MAX_SCALE)

    /** 확대했을 때 콘텐츠가 화면 밖으로 완전히 벗어나지 않도록 이동량을 제한해요. */
    fun clampOffset(offset: Float, scale: Float, containerSize: Float): Float {
        val maxOffset = max(0f, (containerSize * scale - containerSize) / 2f)
        return min(maxOffset, max(-maxOffset, offset))
    }

    /**
     * 더블탭한 지점이 확대 후에도 손가락 아래 머물도록 이동량을 계산해요.
     * @param tap 탭 좌표(컨테이너 왼쪽 위 기준)
     * @param containerSize 컨테이너 길이
     */
    fun offsetForTap(tap: Float, containerSize: Float, scale: Float): Float {
        val fromCenter = tap - containerSize / 2f
        return clampOffset(fromCenter * (1f - scale), scale, containerSize)
    }

    /**
     * 핀치 줌: 두 손가락 중심(centroidFromCenter)이 화면에서 제자리에 머물도록 이동량을 다시 계산하고
     * 손가락 이동(pan)을 더해요. (제한은 호출한 쪽에서 [clampOffset]으로 해요)
     */
    fun zoomOffset(offset: Float, centroidFromCenter: Float, oldScale: Float, newScale: Float, pan: Float): Float {
        if (oldScale <= 0f) return offset + pan
        val ratio = newScale / oldScale
        return centroidFromCenter * (1f - ratio) + offset * ratio + pan
    }
}
