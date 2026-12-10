package com.digino.twinwallpaperchanger.domain

import com.digino.twinwallpaperchanger.domain.model.Screen
import org.junit.Assert.assertEquals
import org.junit.Test

/** plan-1.1.0.md §5.1 표. */
class ApplyRulesTest {
    @Test
    fun `지금 켜진 화면의 앨범이고 적용되어 있으면 아무것도 하지 않는다`() {
        assertEquals(ApplyAction.NONE, ApplyRules.afterPlay(Screen.OUTER, Screen.OUTER, appliedOnCurrent = true, appliedSaved = false))
    }

    @Test
    fun `지금 켜진 화면의 앨범이고 적용되지 않았으면 적용 화면을 연다`() {
        // 엔진이 기록해 둔 값보다 시스템 값을 따른다.
        assertEquals(
            ApplyAction.OPEN_APPLY_SCREEN,
            ApplyRules.afterPlay(Screen.INNER, Screen.INNER, appliedOnCurrent = false, appliedSaved = true),
        )
    }

    @Test
    fun `반대쪽 화면의 앨범이고 적용되지 않았으면 접기 펴기를 안내한다`() {
        assertEquals(ApplyAction.ASK_FOLD, ApplyRules.afterPlay(Screen.OUTER, Screen.INNER, appliedOnCurrent = true, appliedSaved = false))
        assertEquals(ApplyAction.ASK_UNFOLD, ApplyRules.afterPlay(Screen.INNER, Screen.OUTER, appliedOnCurrent = false, appliedSaved = false))
    }

    @Test
    fun `반대쪽 화면의 앨범이고 적용되어 있으면 아무것도 하지 않는다`() {
        assertEquals(ApplyAction.NONE, ApplyRules.afterPlay(Screen.INNER, Screen.OUTER, appliedOnCurrent = false, appliedSaved = true))
    }

    @Test
    fun `지금 화면을 판별하지 못하면 아무것도 하지 않는다`() {
        assertEquals(ApplyAction.NONE, ApplyRules.afterPlay(Screen.OUTER, null, appliedOnCurrent = false, appliedSaved = false))
    }
}
