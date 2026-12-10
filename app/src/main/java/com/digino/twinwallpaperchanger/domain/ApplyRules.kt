package com.digino.twinwallpaperchanger.domain

import com.digino.twinwallpaperchanger.domain.model.Screen

/** 시작·배경으로 설정 뒤 할 일(plan-1.1.0.md §5). */
enum class ApplyAction {
    NONE,

    /** 지금 켜진 화면에 우리 배경이 없다. 시스템 적용 화면을 연다. */
    OPEN_APPLY_SCREEN,

    /** 외부 화면 앨범인데 지금은 내부 화면이고, 외부 화면에 우리 배경이 없다. 접어서 적용하라고 안내한다. */
    ASK_FOLD,

    /** 내부 화면 앨범인데 지금은 외부 화면이고, 내부 화면에 우리 배경이 없다. 펴서 적용하라고 안내한다. */
    ASK_UNFOLD,
}

object ApplyRules {
    /**
     * [target]: 시작하거나 배경으로 설정한 앨범의 화면 종류. [current]: 지금 켜진 화면(판별하지 못하면 null).
     * [appliedOnCurrent]: 지금 켜진 화면의 시스템 값. [appliedSaved]: [target] 화면에 대해 엔진이 기록해 둔 값.
     */
    fun afterPlay(target: Screen, current: Screen?, appliedOnCurrent: Boolean, appliedSaved: Boolean): ApplyAction = when {
        current == null -> ApplyAction.NONE
        target == current -> if (appliedOnCurrent) ApplyAction.NONE else ApplyAction.OPEN_APPLY_SCREEN
        appliedSaved -> ApplyAction.NONE
        target == Screen.OUTER -> ApplyAction.ASK_FOLD
        else -> ApplyAction.ASK_UNFOLD
    }
}
