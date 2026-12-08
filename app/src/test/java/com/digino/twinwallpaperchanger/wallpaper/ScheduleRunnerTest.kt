package com.digino.twinwallpaperchanger.wallpaper

import com.digino.twinwallpaperchanger.domain.model.Interval
import com.digino.twinwallpaperchanger.domain.model.IntervalUnit
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.EnumMap

private class FakeTimerStore(initial: TimerSnapshot = TimerSnapshot(0, false)) : TimerStore {
    val flows = EnumMap<Screen, MutableStateFlow<TimerSnapshot?>>(Screen::class.java).apply {
        Screen.entries.forEach { put(it, MutableStateFlow(initial)) }
    }

    override fun observe(screen: Screen) = flows.getValue(screen)

    override suspend fun saveIfUnchanged(screen: Screen, expected: TimerSnapshot, value: TimerSnapshot): Boolean {
        val flow = flows.getValue(screen)
        if (flow.value != expected) return false
        flow.value = value
        return true
    }

    fun value(screen: Screen) = flows.getValue(screen).value
}

@OptIn(ExperimentalCoroutinesApi::class)
class ScheduleRunnerTest {
    private val oneMinute = Interval(1, IntervalUnit.MINUTES)
    private val switched = mutableListOf<Pair<Screen, Long>>()
    private val pendingMarked = mutableListOf<Screen>()
    private val visible = EnumMap<Screen, Boolean>(Screen::class.java)
    private val intervals = MutableStateFlow(mapOf(Screen.OUTER to oneMinute, Screen.INNER to Interval(5, IntervalUnit.MINUTES)))

    private fun TestScope.createRunner(store: FakeTimerStore = FakeTimerStore()): ScheduleRunner {
        val runner = ScheduleRunner(
            scope = backgroundScope,
            store = store,
            intervals = intervals,
            now = { testScheduler.currentTime },
            switchImage = { screen ->
                switched += screen to testScheduler.currentTime
                // 재생 제어는 넘기면서 DB 타이머를 (0, false)로 초기화한다.
                store.flows.getValue(screen).value = TimerSnapshot(0, false)
            },
            onPendingMarked = { pendingMarked += it },
            isWallpaperVisible = { visible[it] == true },
        )
        runner.setInteractive(true)
        runner.setActiveScreen(Screen.OUTER)
        runner.setHasContent(Screen.OUTER, true)
        runner.setHasContent(Screen.INNER, true)
        runCurrent()
        return runner
    }

    private fun TestScope.advance(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun `배경이 보이면 주기마다 넘긴다`() = runTest {
        visible[Screen.OUTER] = true
        createRunner()
        advance(59_999)
        assertTrue(switched.isEmpty())
        advance(1)
        advance(60_000)
        assertEquals(listOf(Screen.OUTER to 60_000L, Screen.OUTER to 120_000L), switched)
    }

    @Test
    fun `가려져 있으면 전환 대기로 멈추고 다시 보일 때 한 장만 넘긴다`() = runTest {
        visible[Screen.OUTER] = false
        val store = FakeTimerStore()
        val runner = createRunner(store)
        advance(60_000)
        assertTrue(switched.isEmpty())
        assertEquals(listOf(Screen.OUTER), pendingMarked)
        assertEquals(TimerSnapshot(60_000, true), store.value(Screen.OUTER))

        advance(10 * 60_000) // 오래 지나도 대기 중에는 멈춰 있다
        assertTrue(switched.isEmpty())

        visible[Screen.OUTER] = true
        runner.onScreenVisible(Screen.OUTER)
        runCurrent()
        assertEquals(1, switched.size)
        assertEquals(false, runner.isPending(Screen.OUTER))

        advance(60_000) // 다시 0부터 돈다
        assertEquals(2, switched.size)
    }

    @Test
    fun `화면이 꺼져 있는 동안은 시간이 흐르지 않는다`() = runTest {
        visible[Screen.OUTER] = true
        val runner = createRunner()
        advance(30_000)
        runner.setInteractive(false)
        advance(10 * 60_000)
        runner.setInteractive(true)
        runCurrent()
        advance(29_999)
        assertTrue(switched.isEmpty())
        advance(1)
        assertEquals(1, switched.size)
    }

    @Test
    fun `켜진 쪽 화면의 타이머만 돌고 다시 돌아오면 멈춘 지점부터 이어진다`() = runTest {
        visible[Screen.OUTER] = true
        visible[Screen.INNER] = true
        val runner = createRunner()
        advance(40_000)
        runner.setActiveScreen(Screen.INNER)
        runCurrent()
        advance(10 * 60_000)
        assertEquals(listOf(Screen.INNER, Screen.INNER), switched.map { it.first })
        assertEquals(40_000L, runner.elapsed(Screen.OUTER))

        runner.setActiveScreen(Screen.OUTER)
        runCurrent()
        advance(20_000)
        assertEquals(Screen.OUTER, switched.last().first)
    }

    @Test
    fun `현재 이미지가 바뀌면 타이머를 0부터 다시 시작한다`() = runTest {
        visible[Screen.OUTER] = true
        val runner = createRunner()
        advance(50_000)
        runner.onImageChanged(Screen.OUTER) // 앱에서 "다음 사진"을 누른 경우
        runCurrent()
        advance(59_999)
        assertTrue(switched.isEmpty())
        advance(1)
        assertEquals(listOf(Screen.OUTER to 110_000L), switched)
    }

    @Test
    fun `주기를 바꾸면 누적 시간으로 다시 평가한다`() = runTest {
        visible[Screen.OUTER] = true
        intervals.value = mapOf(Screen.OUTER to Interval(1, IntervalUnit.HOURS), Screen.INNER to oneMinute)
        createRunner()
        advance(45_000)
        assertTrue(switched.isEmpty())
        intervals.value = mapOf(Screen.OUTER to Interval(30, IntervalUnit.SECONDS), Screen.INNER to oneMinute)
        runCurrent()
        assertEquals(listOf(Screen.OUTER to 45_000L), switched)
    }

    @Test
    fun `도는 동안 1분마다 저장하고 다시 시작하면 저장된 값부터 이어간다`() = runTest {
        visible[Screen.OUTER] = true
        intervals.value = mapOf(Screen.OUTER to Interval(5, IntervalUnit.MINUTES), Screen.INNER to oneMinute)
        val store = FakeTimerStore()
        createRunner(store)
        advance(ScheduleRunner.CHECKPOINT_INTERVAL_MS)
        assertEquals(TimerSnapshot(60_000, false), store.value(Screen.OUTER))
        advance(ScheduleRunner.CHECKPOINT_INTERVAL_MS)
        assertEquals(TimerSnapshot(120_000, false), store.value(Screen.OUTER))
    }

    @Test
    fun `프로세스 재시작 시 저장된 누적 시간부터 이어간다`() = runTest {
        visible[Screen.OUTER] = true
        createRunner(FakeTimerStore(TimerSnapshot(45_000, false)))
        advance(14_999)
        assertTrue(switched.isEmpty())
        advance(1)
        assertEquals(listOf(Screen.OUTER to 15_000L), switched)
    }

    @Test
    fun `표시할 이미지가 없으면 돌지 않는다`() = runTest {
        visible[Screen.OUTER] = true
        val runner = createRunner()
        runner.setHasContent(Screen.OUTER, false)
        advance(5 * 60_000)
        assertTrue(switched.isEmpty())
    }
}
