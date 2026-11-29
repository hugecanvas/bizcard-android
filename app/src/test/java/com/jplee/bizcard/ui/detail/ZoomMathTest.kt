package com.jplee.bizcard.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomMathTest {

    private val eps = 0.001f

    @Test
    fun `배율은 1배에서 5배 사이로 제한한다`() {
        assertEquals(1f, ZoomMath.clampScale(0.3f), eps)
        assertEquals(5f, ZoomMath.clampScale(9f), eps)
        assertEquals(2f, ZoomMath.clampScale(2f), eps)
    }

    @Test
    fun `1배에서는 이동할 수 없다`() {
        assertEquals(0f, ZoomMath.clampOffset(120f, 1f, 1000f), eps)
    }

    @Test
    fun `확대하면 늘어난 만큼의 절반까지 이동할 수 있다`() {
        // 1000px 컨테이너를 2배 확대하면 좌우로 500px씩 이동 가능
        assertEquals(500f, ZoomMath.clampOffset(900f, 2f, 1000f), eps)
        assertEquals(-500f, ZoomMath.clampOffset(-900f, 2f, 1000f), eps)
        assertEquals(200f, ZoomMath.clampOffset(200f, 2f, 1000f), eps)
    }

    @Test
    fun `더블탭한 지점이 손가락 아래에 남도록 이동한다`() {
        // 가운데를 탭하면 이동 없음
        assertEquals(0f, ZoomMath.offsetForTap(500f, 1000f, 2.5f), eps)
        // 중심에서 +200px 지점을 2.5배 확대하면 -300px 이동해야 같은 자리에 보임
        assertEquals(-300f, ZoomMath.offsetForTap(700f, 1000f, 2.5f), eps)
    }

    @Test
    fun `확대 축소 버튼은 한 단계씩 바꾸고 1배와 5배에서 멈춘다`() {
        assertEquals(1.5f, ZoomMath.stepScale(1f, zoomIn = true), eps)
        assertEquals(2.25f, ZoomMath.stepScale(1.5f, zoomIn = true), eps)
        assertEquals(5f, ZoomMath.stepScale(4f, zoomIn = true), eps)
        assertEquals(1.5f, ZoomMath.stepScale(2.25f, zoomIn = false), eps)
        // 거의 1배가 되면 1배로 맞춰요.
        assertEquals(1f, ZoomMath.stepScale(1.5f, zoomIn = false), eps)
        assertEquals(1f, ZoomMath.stepScale(1f, zoomIn = false), eps)
        assertEquals(false, ZoomMath.canZoomOut(1f))
        assertEquals(true, ZoomMath.canZoomOut(1.5f))
        assertEquals(false, ZoomMath.canZoomIn(5f))
        assertEquals(true, ZoomMath.canZoomIn(4.9f))
    }

    @Test
    fun `핀치 중심점은 확대 후에도 제자리에 머문다`() {
        val oldScale = 1f
        val newScale = 2f
        val centroid = 100f
        val offset = ZoomMath.zoomOffset(0f, centroid, oldScale, newScale, pan = 0f)
        // 화면 좌표 = 콘텐츠 좌표 * 배율 + 이동량 → 중심점 콘텐츠 좌표 100은 2배 후에도 화면 100에 있어야 함
        assertEquals(centroid, centroid * newScale + offset, eps)
        // 손가락 이동은 그대로 더해짐
        assertEquals(offset + 30f, ZoomMath.zoomOffset(0f, centroid, oldScale, newScale, pan = 30f), eps)
    }
}
