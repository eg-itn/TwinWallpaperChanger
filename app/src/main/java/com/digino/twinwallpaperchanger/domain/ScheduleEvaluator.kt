package com.digino.twinwallpaperchanger.domain

import com.digino.twinwallpaperchanger.domain.model.Interval

enum class ScheduleDecision {
    /** 주기가 꺼져 있다. */
    DISABLED,

    /** 아직 주기에 도달하지 않았다. */
    NOT_DUE,

    /** 주기에 도달했고 배경이 보인다 → 바로 넘긴다. */
    SWITCH_NOW,

    /** 주기에 도달했지만 배경이 가려져 있다 → 전환 대기로 두고 타이머를 멈춘다. */
    MARK_PENDING,
}

/** 주기 전환 판정(plan.md §1.5). 타이머가 실제로 돈 시간([elapsedMs])만 본다. */
object ScheduleEvaluator {

    fun evaluate(elapsedMs: Long, interval: Interval, wallpaperVisible: Boolean): ScheduleDecision = when {
        interval.isOff -> ScheduleDecision.DISABLED
        elapsedMs < interval.millis -> ScheduleDecision.NOT_DUE
        wallpaperVisible -> ScheduleDecision.SWITCH_NOW
        else -> ScheduleDecision.MARK_PENDING
    }

    /** 다음 판정까지 남은 시간. 주기가 꺼져 있으면 null. */
    fun remainingMs(elapsedMs: Long, interval: Interval): Long? =
        if (interval.isOff) null else (interval.millis - elapsedMs).coerceAtLeast(0L)
}
