package com.digino.twinwallpaperchanger.domain

import com.digino.twinwallpaperchanger.domain.model.Screen
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerGateTest {
    @Test
    fun `겹친 자동 트리거는 하나만 통과한다`() {
        val gate = TriggerGate()
        assertTrue(gate.tryAuto(Screen.OUTER, 10_000)) // 잠금 해제
        assertFalse(gate.tryAuto(Screen.OUTER, 10_150)) // 바로 이어진 홈 화면 표시
        assertTrue(gate.tryAuto(Screen.OUTER, 12_000))
    }

    @Test
    fun `다른 원인으로 바뀐 직후에도 자동 트리거를 막는다`() {
        val gate = TriggerGate()
        gate.markSwitched(Screen.INNER, 5_000) // 제스처나 주기 전환
        assertFalse(gate.allowsAuto(Screen.INNER, 6_999))
        assertTrue(gate.allowsAuto(Screen.INNER, 7_000))
    }

    @Test
    fun `화면마다 따로 센다`() {
        val gate = TriggerGate()
        assertTrue(gate.tryAuto(Screen.OUTER, 1_000))
        assertTrue(gate.tryAuto(Screen.INNER, 1_100))
    }
}
