package com.digino.twinwallpaperchanger.domain

import com.digino.twinwallpaperchanger.domain.model.Screen
import java.util.EnumMap

/**
 * 자동 트리거 중복 방지(plan.md §5.2). 직전 전환 후 [windowMs] 안에 오는 자동 트리거
 * (전환 대기 적용, 홈 화면 표시, 잠금 해제)는 무시한다. 제스처와 수동 조작에는 쓰지 않는다.
 * 시각은 단조 시계(ms)다.
 */
class TriggerGate(private val windowMs: Long = DEFAULT_WINDOW_MS) {
    private val lastSwitch = EnumMap<Screen, Long>(Screen::class.java)

    /** 원인과 관계없이 그 화면의 이미지가 바뀌었거나, 자동 트리거가 바꾸기 시작했다. */
    fun markSwitched(screen: Screen, now: Long) {
        lastSwitch[screen] = now
    }

    fun allowsAuto(screen: Screen, now: Long): Boolean {
        val last = lastSwitch[screen] ?: return true
        return now - last >= windowMs
    }

    /** 허용되면 바로 전환으로 기록하고 true. 같은 순간 겹친 트리거 중 하나만 통과한다. */
    fun tryAuto(screen: Screen, now: Long): Boolean {
        if (!allowsAuto(screen, now)) return false
        markSwitched(screen, now)
        return true
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 2_000L
    }
}
