package com.digino.twinwallpaperchanger.ui.albumdetail

import org.junit.Assert.assertEquals
import org.junit.Test

/** plan-autoscroll.md §4. 칸 높이 100, 간격 10, 보이는 높이 550이면 위에 둘 행은 ⌊(550-100)/2/110⌋ = 2. */
class GridScrollTest {
    private fun index(current: Int, viewport: Float = 550f, cell: Float = 100f) =
        GridScroll.initialIndex(current, columns = 3, viewportPx = viewport, cellPx = cell, spacingPx = 10f)

    @Test
    fun `현재 이미지가 앞쪽 행이면 맨 위에서 시작한다`() {
        assertEquals(0, index(0))
        assertEquals(0, index(5)) // 1행
        assertEquals(0, index(8)) // 2행
    }

    @Test
    fun `가운데에 오도록 위에 둘 행 수만큼 앞 행의 첫 칸에서 시작한다`() {
        assertEquals(9, index(15)) // 5행 → 3행부터
    }

    @Test
    fun `행의 둘째 셋째 칸이어도 그 행 기준이다`() {
        assertEquals(9, index(16))
        assertEquals(9, index(17))
    }

    @Test
    fun `현재 이미지가 없으면 0`() {
        assertEquals(0, index(-1))
    }

    @Test
    fun `보이는 높이가 칸보다 작으면 현재 행부터 시작한다`() {
        assertEquals(15, index(16, viewport = 50f))
    }
}
