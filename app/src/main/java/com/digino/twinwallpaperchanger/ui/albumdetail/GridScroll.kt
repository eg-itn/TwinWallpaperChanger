package com.digino.twinwallpaperchanger.ui.albumdetail

import kotlin.math.floor

/** 앨범 상세를 열 때 현재 이미지가 보이는 처음 위치(plan-autoscroll.md §2). */
object GridScroll {
    /**
     * 현재 이미지가 있는 행이 보이는 영역의 세로 가운데쯤 오도록, 맨 위에 둘 칸의 인덱스. 행 단위로 맞춘다.
     * [currentIndex]가 -1(없음)이면 0. [viewportPx]는 위아래 콘텐츠 여백을 뺀 보이는 높이다.
     */
    fun initialIndex(currentIndex: Int, columns: Int, viewportPx: Float, cellPx: Float, spacingPx: Float): Int {
        if (currentIndex < 0 || columns <= 0 || cellPx <= 0f) return 0
        val row = currentIndex / columns
        val rowsAbove = floor((viewportPx - cellPx) / 2f / (cellPx + spacingPx)).toInt().coerceAtLeast(0)
        return (row - rowsAbove).coerceAtLeast(0) * columns
    }
}
