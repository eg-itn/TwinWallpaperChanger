package com.digino.twinwallpaperchanger.domain.model

/** 배경을 표시하는 화면. 앨범은 둘 중 하나에 속한다(plan.md §12-1). */
enum class Screen { OUTER, INNER }

/** 홈 화면 제스처에 할당하는 동작(plan.md §6.6). */
enum class GestureAction { NONE, NEXT_IMAGE, PREVIOUS_IMAGE }

/** 크롭 편집 가이드(plan-1.1.0.md §2). 크롭 박스를 [divisions]×[divisions]로 나눈다. */
enum class CropGuide(val divisions: Int) {
    /** 3등분. */
    THIRDS(3),

    /** 정중앙 십자. */
    CENTER(2),
}

/** 앨범 정렬 기준(plan.md §6.3). */
enum class SortCriterion { NAME, DATE_TAKEN, DATE_ADDED }

/** 화면의 물리 해상도(세로 기준이 아니라 디스플레이가 보고한 그대로). */
data class ScreenSize(val width: Int, val height: Int) {
    val aspect: Float get() = width.toFloat() / height
}

/** 배경 엔진이 그릴 이미지 하나의 정보(plan.md §5.5). [crop]이 null이면 기본 크롭. */
data class DisplaySpec(
    val imageId: Long,
    val mediaId: Long,
    /** 회전 반영 후 크기. */
    val width: Int,
    val height: Int,
    val orientation: Int,
    val crop: CropRect?,
    val missing: Boolean,
)

/** 이미지 좌표계(회전 반영 후)에서 0~1로 정규화한 표시 범위(plan.md §1.4). */
data class CropRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}
