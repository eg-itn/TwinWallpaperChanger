package com.digino.twinwallpaperchanger.domain

import com.digino.twinwallpaperchanger.domain.model.Interval
import com.digino.twinwallpaperchanger.domain.model.IntervalParseResult
import com.digino.twinwallpaperchanger.domain.model.IntervalUnit
import com.digino.twinwallpaperchanger.domain.model.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduleEvaluatorTest {
    private val oneMinute = Interval(1, IntervalUnit.MINUTES)

    @Test
    fun `주기 직전까지는 NOT_DUE, 도달하면 보이는지에 따라 전환 또는 대기`() {
        assertEquals(ScheduleDecision.NOT_DUE, ScheduleEvaluator.evaluate(59_999, oneMinute, wallpaperVisible = true))
        assertEquals(ScheduleDecision.SWITCH_NOW, ScheduleEvaluator.evaluate(60_000, oneMinute, wallpaperVisible = true))
        assertEquals(ScheduleDecision.MARK_PENDING, ScheduleEvaluator.evaluate(60_000, oneMinute, wallpaperVisible = false))
    }

    @Test
    fun `주기 끄기`() {
        val off = Interval(0, IntervalUnit.HOURS)
        assertEquals(ScheduleDecision.DISABLED, ScheduleEvaluator.evaluate(10_000_000, off, wallpaperVisible = true))
        assertNull(ScheduleEvaluator.remainingMs(0, off))
    }

    @Test
    fun `주기를 바꾸면 누적 시간으로 다시 평가한다`() {
        val elapsed = 45 * 60_000L
        assertEquals(ScheduleDecision.NOT_DUE, ScheduleEvaluator.evaluate(elapsed, Interval(1, IntervalUnit.HOURS), true))
        assertEquals(ScheduleDecision.SWITCH_NOW, ScheduleEvaluator.evaluate(elapsed, Interval(30, IntervalUnit.MINUTES), true))
        assertEquals(15 * 60_000L, ScheduleEvaluator.remainingMs(elapsed, Interval(1, IntervalUnit.HOURS)))
        assertEquals(0L, ScheduleEvaluator.remainingMs(elapsed, Interval(30, IntervalUnit.MINUTES)))
    }
}

class IntervalTest {
    @Test
    fun `단위별 밀리초 환산`() {
        assertEquals(90 * 60_000L, Interval(90, IntervalUnit.MINUTES).millis)
        assertEquals(2 * 86_400_000L, Interval(2, IntervalUnit.DAYS).millis)
    }

    @Test
    fun `0은 끄기`() {
        assertEquals(IntervalParseResult.Valid(Interval(0, IntervalUnit.SECONDS)), Interval.parse("0", IntervalUnit.SECONDS))
    }

    @Test
    fun `범위는 10초 ~ 365일`() {
        assertEquals(IntervalParseResult.OutOfRange, Interval.parse("9", IntervalUnit.SECONDS))
        assertEquals(IntervalParseResult.Valid(Interval(10, IntervalUnit.SECONDS)), Interval.parse("10", IntervalUnit.SECONDS))
        assertEquals(IntervalParseResult.Valid(Interval(365, IntervalUnit.DAYS)), Interval.parse("365", IntervalUnit.DAYS))
        assertEquals(IntervalParseResult.OutOfRange, Interval.parse("366", IntervalUnit.DAYS))
    }

    @Test
    fun `숫자가 아니면 거부`() {
        for (text in listOf("", "abc", "1.5", "-3", "1234567890")) {
            assertEquals(text, IntervalParseResult.NotANumber, Interval.parse(text, IntervalUnit.MINUTES))
        }
        assertEquals(IntervalParseResult.Valid(Interval(90, IntervalUnit.MINUTES)), Interval.parse(" 90 ", IntervalUnit.MINUTES))
    }
}

class ScreenClassifierTest {
    @Test
    fun `실측 크기로 외부와 내부를 구분하고 회전해도 같다`() {
        assertEquals(Screen.OUTER, ScreenClassifier.classify(1080, 2520))
        assertEquals(Screen.OUTER, ScreenClassifier.classify(2520, 1080))
        assertEquals(Screen.INNER, ScreenClassifier.classify(2256, 2504))
        assertEquals(Screen.INNER, ScreenClassifier.classify(2504, 2256))
    }

    @Test
    fun `크기가 없으면 판별하지 않는다`() {
        assertNull(ScreenClassifier.classify(0, 0))
    }
}
