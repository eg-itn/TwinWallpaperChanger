package com.digino.twinwallpaperchanger.data.display

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import com.digino.twinwallpaperchanger.domain.ScreenClassifier
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.domain.model.ScreenSize
import kotlin.math.max
import kotlin.math.min

/**
 * 외부/내부 화면 크기(plan.md §1.2). `DisplayManager`에 두 패널이 모두 보이므로
 * (id 0 = 지금 켜진 화면, id 1 = 다른 화면) 각 디스플레이의 모드 해상도를 비율로 판별한다.
 * 크기는 세로 기준(짧은 변 × 긴 변)으로 돌려준다.
 */
object DisplaySizes {
    /** 다른 패널이 보이지 않는 기기에서 쓰는 일반적인 폴드 크기. */
    private val FALLBACK = mapOf(
        Screen.OUTER to ScreenSize(1080, 2520),
        Screen.INNER to ScreenSize(2256, 2504),
    )

    fun read(context: Context): Map<Screen, ScreenSize> {
        val manager = context.getSystemService(DisplayManager::class.java)
        val displays = manager.displays.sortedBy { if (it.displayId == Display.DEFAULT_DISPLAY) 0 else 1 }
        val result = HashMap<Screen, ScreenSize>()
        for (display in displays) {
            val mode = display.mode
            val screen = ScreenClassifier.classify(mode.physicalWidth, mode.physicalHeight) ?: continue
            result.putIfAbsent(screen, portrait(mode.physicalWidth, mode.physicalHeight))
        }
        return FALLBACK + result
    }

    private fun portrait(width: Int, height: Int) = ScreenSize(min(width, height), max(width, height))
}
