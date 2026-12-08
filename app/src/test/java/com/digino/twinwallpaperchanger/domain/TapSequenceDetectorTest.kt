package com.digino.twinwallpaperchanger.domain

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** 가상 시계. [advanceTo]로 시각을 옮기면 그 시각까지 예약된 작업을 실행한다. */
private class FakeScheduler : TapScheduler {
    private class Task(val due: Long, val action: () -> Unit) {
        var cancelled = false
    }

    private val tasks = mutableListOf<Task>()
    var now = 0L
        private set

    override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
        val task = Task(now + delayMs, action)
        tasks += task
        return { task.cancelled = true }
    }

    fun advanceTo(time: Long) {
        while (true) {
            val next = tasks.filter { !it.cancelled && it.due <= time }.minByOrNull { it.due } ?: break
            tasks.remove(next)
            now = next.due
            next.action()
        }
        now = time
    }
}

class TapSequenceDetectorTest {
    private lateinit var scheduler: FakeScheduler
    private lateinit var detector: TapSequenceDetector
    private val fired = mutableListOf<Pair<Int, Long>>()

    private val config = TapSequenceDetector.Config(
        touchSlop = 20f,
        doubleTapSlop = 100f,
        doubleTapTimeoutMs = 300,
        longPressTimeoutMs = 400,
        commandTapWindowMs = 100,
    )

    @Before
    fun setUp() {
        scheduler = FakeScheduler()
        detector = TapSequenceDetector(config, scheduler) { count -> fired += count to scheduler.now }
    }

    /** [downAt]에 누르고 60ms 뒤에 뗀다. */
    private fun tap(downAt: Long, x: Float = 500f, y: Float = 1000f, command: Boolean = false) {
        scheduler.advanceTo(downAt)
        detector.onDown(x, y, downAt)
        val upAt = downAt + 60
        scheduler.advanceTo(upAt)
        detector.onUp(x, y, upAt)
        if (command) {
            scheduler.advanceTo(upAt + 8)
            detector.onCommandTap(x, y, upAt + 8)
        }
    }

    @Test
    fun `더블탭만 할당되면 두 번째 탭에서 바로 발화`() {
        detector.maxTapCount = 2
        tap(0)
        tap(150)
        assertEquals(listOf(2 to 210L), fired)
    }

    @Test
    fun `트리플탭이 할당되면 더블탭은 타임아웃 뒤에, 트리플탭은 바로 발화`() {
        detector.maxTapCount = 3
        tap(0)
        tap(150)
        scheduler.advanceTo(1_000)
        assertEquals(listOf(2 to 510L), fired) // 두 번째 UP(210) + 300

        fired.clear()
        tap(2_000)
        tap(2_150)
        tap(2_300)
        assertEquals(listOf(3 to 2_360L), fired)
    }

    @Test
    fun `간격이 길면 연속 탭이 아니다`() {
        detector.maxTapCount = 2
        tap(0)
        tap(500)
        scheduler.advanceTo(2_000)
        assertEquals(emptyList<Pair<Int, Long>>(), fired)
    }

    @Test
    fun `멀리 떨어진 탭은 연속 탭이 아니다`() {
        detector.maxTapCount = 2
        tap(0, x = 100f)
        tap(150, x = 400f)
        scheduler.advanceTo(2_000)
        assertEquals(emptyList<Pair<Int, Long>>(), fired)
    }

    @Test
    fun `슬롭을 넘게 움직이면 탭이 아니다`() {
        detector.maxTapCount = 2
        tap(0)
        detector.onDown(500f, 1000f, 150)
        detector.onMove(500f, 1050f)
        detector.onUp(500f, 1050f, 210)
        scheduler.advanceTo(2_000)
        assertEquals(emptyList<Pair<Int, Long>>(), fired)
    }

    @Test
    fun `길게 누르면 탭이 아니다`() {
        detector.maxTapCount = 2
        tap(0)
        detector.onDown(500f, 1000f, 150)
        detector.onUp(500f, 1000f, 600)
        scheduler.advanceTo(2_000)
        assertEquals(emptyList<Pair<Int, Long>>(), fired)
    }

    @Test
    fun `두 손가락이면 시퀀스를 취소한다`() {
        detector.maxTapCount = 2
        tap(0)
        detector.onDown(500f, 1000f, 150)
        detector.onPointerDown()
        detector.onUp(500f, 1000f, 210)
        tap(260)
        scheduler.advanceTo(2_000)
        assertEquals(emptyList<Pair<Int, Long>>(), fired)
    }

    @Test
    fun `할당된 동작이 없으면 감지하지 않는다`() {
        detector.maxTapCount = 0
        tap(0)
        tap(150)
        tap(300)
        scheduler.advanceTo(2_000)
        assertEquals(emptyList<Pair<Int, Long>>(), fired)
    }

    @Test
    fun `COMMAND_TAP을 요구하면 명령이 없는 탭은 무시한다`() {
        detector.maxTapCount = 2
        detector.requireCommandTap = true
        tap(0)
        tap(150)
        scheduler.advanceTo(2_000)
        assertEquals(emptyList<Pair<Int, Long>>(), fired)
    }

    @Test
    fun `COMMAND_TAP이 UP 직후에 오면 탭으로 인정한다`() {
        detector.maxTapCount = 2
        detector.requireCommandTap = true
        tap(0, command = true)
        tap(150, command = true)
        assertEquals(listOf(2 to 218L), fired)
    }

    @Test
    fun `COMMAND_TAP이 UP보다 먼저 와도 인정한다`() {
        detector.maxTapCount = 2
        detector.requireCommandTap = true
        for (downAt in listOf(0L, 150L)) {
            scheduler.advanceTo(downAt)
            detector.onDown(500f, 1000f, downAt)
            scheduler.advanceTo(downAt + 60)
            detector.onCommandTap(500f, 1000f, downAt + 60)
            detector.onUp(500f, 1000f, downAt + 60)
        }
        assertEquals(listOf(2 to 210L), fired)
    }

    @Test
    fun `COMMAND_TAP이 창보다 늦게 오면 탭이 아니다`() {
        detector.maxTapCount = 2
        detector.requireCommandTap = true
        tap(0, command = true)
        scheduler.advanceTo(150)
        detector.onDown(500f, 1000f, 150)
        scheduler.advanceTo(210)
        detector.onUp(500f, 1000f, 210)
        scheduler.advanceTo(400)
        detector.onCommandTap(500f, 1000f, 400)
        scheduler.advanceTo(2_000)
        assertEquals(emptyList<Pair<Int, Long>>(), fired)
    }
}
