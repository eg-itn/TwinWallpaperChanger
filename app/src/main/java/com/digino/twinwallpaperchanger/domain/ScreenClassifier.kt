package com.digino.twinwallpaperchanger.domain

import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlin.math.max
import kotlin.math.min

/**
 * 디스플레이 비율로 외부/내부 화면을 판별한다(plan.md §1.2).
 * 실측: 외부 1080×2520(0.429), 내부 2256×2504(0.901). 회전해도 짧은 변/긴 변 비율은 같다.
 */
object ScreenClassifier {
    const val INNER_RATIO_THRESHOLD = 0.7f

    fun ratio(width: Int, height: Int): Float =
        if (width <= 0 || height <= 0) 0f else min(width, height).toFloat() / max(width, height)

    /** 크기를 알 수 없으면(0×0 표면 등) null. */
    fun classify(width: Int, height: Int): Screen? = when {
        width <= 0 || height <= 0 -> null
        ratio(width, height) >= INNER_RATIO_THRESHOLD -> Screen.INNER
        else -> Screen.OUTER
    }
}
