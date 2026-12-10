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

    /** 설정 "화면이 꺼져 있을 때 타이머 정지". 기본은 꺼짐. */
    private val pause = MutableStateFlow(false)

    /** CPU 절전 흉내: 시계(elapsedRealtime)는 흐르지만 예약(delay)은 실행되지 않은 시간. */
    private var sleptMs = 0L

    private fun TestScope.createRunner(store: FakeTimerStore = FakeTimerStore()): ScheduleRunner {
        val runner = ScheduleRunner(
            scope = backgroundScope,
            store = store,
            intervals = intervals,
            pauseWhileScreenOff = pause,
            now = { testScheduler.currentTime + sleptMs },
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

    /** 기기 화면이 꺼지면 배경도 보이지 않는다. */
    private fun TestScope.screenOff(runner: ScheduleRunner) {
        Screen.entries.forEach { visible[it] = false }
        runner.setInteractive(false)
        runCurrent()
    }

    /** 기기 화면이 켜지고 [screen]의 배경이 (디바운스 후) 보이게 된다. */
    private fun TestScope.screenOn(runner: ScheduleRunner, screen: Screen = Screen.OUTER) {
        runner.setInteractive(true)
        visible[screen] = true
        runner.onScreenVisible(screen)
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
    fun `타이머 정지를 켜면 화면이 꺼져 있는 동안 시간이 흐르지 않는다`() = runTest {
        pause.value = true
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
    fun `타이머 정지를 켜면 켜진 쪽 화면의 타이머만 돌고 다시 돌아오면 멈춘 지점부터 이어진다`() = runTest {
        pause.value = true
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

    // --- 1.1.0: 화면이 꺼져 있어도 주기 세기(plan-1.1.0.md §1) ---

    @Test
    fun `화면이 꺼져 있어도 시간이 흐르고 주기가 되면 대기로 멈춘다`() = runTest {
        visible[Screen.OUTER] = true
        val store = FakeTimerStore()
        val runner = createRunner(store)
        advance(30_000)
        screenOff(runner)
        advance(30_000)
        assertTrue(switched.isEmpty())
        assertTrue(runner.isPending(Screen.OUTER))
        assertEquals(Screen.OUTER, pendingMarked.first())
        assertEquals(TimerSnapshot(60_000, true), store.value(Screen.OUTER))
    }

    @Test
    fun `꺼진 동안 아무리 오래 지나도 켜지면 한 장만 넘어간다`() = runTest {
        visible[Screen.OUTER] = true
        val runner = createRunner()
        screenOff(runner)
        advance(8 * 60 * 60_000L)
        assertTrue(switched.isEmpty())

        screenOn(runner)
        assertEquals(listOf(Screen.OUTER to 8 * 60 * 60_000L), switched)
        advance(59_999) // 다시 0부터 돈다
        assertEquals(1, switched.size)
        advance(1)
        assertEquals(2, switched.size)
    }

    @Test
    fun `쓰지 않는 쪽 화면의 타이머도 돌고 주기가 되면 대기로 멈춘다`() = runTest {
        visible[Screen.OUTER] = true
        val store = FakeTimerStore()
        val runner = createRunner(store) // 외부 화면을 쓰는 중. 내부 화면(5분)은 꺼진 화면이다.
        advance(5 * 60_000)
        assertEquals(5, switched.size)
        assertTrue(switched.all { it.first == Screen.OUTER })
        assertTrue(runner.isPending(Screen.INNER))
        assertEquals(listOf(Screen.INNER), pendingMarked)
        assertEquals(TimerSnapshot(5 * 60_000, true), store.value(Screen.INNER))
    }

    @Test
    fun `쓰지 않던 쪽 화면이 보이게 되면 대기 중인 이미지로 한 장만 넘어간다`() = runTest {
        val runner = createRunner() // 외부 화면을 쓰는 중이지만 다른 앱에 가려져 있다
        advance(30 * 60_000)
        assertTrue(runner.isPending(Screen.INNER))

        runner.setActiveScreen(Screen.INNER) // 펼친다
        visible[Screen.INNER] = true
        runner.onScreenVisible(Screen.INNER)
        runCurrent()
        assertEquals(listOf(Screen.INNER to 30 * 60_000L), switched)

        advance(5 * 60_000) // 내부 화면은 0부터 다시 돈다
        assertEquals(listOf(Screen.INNER, Screen.INNER), switched.map { it.first })
    }

    @Test
    fun `두 화면 중 남은 시간이 짧은 쪽에 맞춰 예약한다`() = runTest {
        visible[Screen.OUTER] = true
        intervals.value = mapOf(Screen.OUTER to Interval(5, IntervalUnit.MINUTES), Screen.INNER to oneMinute)
        createRunner()
        advance(59_999)
        assertTrue(pendingMarked.isEmpty())
        advance(1)
        assertEquals(listOf(Screen.INNER), pendingMarked)
        assertTrue(switched.isEmpty())
    }

    @Test
    fun `절전으로 예약이 늦어져도 지난 시간으로 판정하고 누적 시간은 주기 값으로 자른다`() = runTest {
        visible[Screen.OUTER] = true
        val store = FakeTimerStore()
        val runner = createRunner(store)
        advance(30_000)
        screenOff(runner)
        sleptMs = 10 * 60_000 // 시계는 10분 흘렀지만 예약은 한 번도 실행되지 않았다
        runner.setInteractive(true)
        runCurrent()
        assertTrue(switched.isEmpty())
        assertTrue(runner.isPending(Screen.OUTER))
        assertEquals(TimerSnapshot(60_000, true), store.value(Screen.OUTER))
    }

    @Test
    fun `refresh는 주기가 지났으면 배경이 보이기 전에 대기로 표시한다`() = runTest {
        visible[Screen.OUTER] = true
        val runner = createRunner()
        screenOff(runner)
        sleptMs = 2 * 60_000
        runner.refresh() // 엔진이 보이게 되는 순간. SCREEN_ON보다 먼저 올 수 있다.
        assertTrue(runner.isPending(Screen.OUTER))
        assertEquals(listOf(Screen.OUTER), pendingMarked)
        assertTrue(switched.isEmpty())
    }

    @Test
    fun `화면이 꺼진 것으로 바뀌면 누적 시간을 저장한다`() = runTest {
        visible[Screen.OUTER] = true
        val store = FakeTimerStore()
        val runner = createRunner(store)
        advance(10_000)
        runner.setInteractive(false) // 기기 화면이 꺼진다
        runCurrent()
        assertEquals(TimerSnapshot(10_000, false), store.value(Screen.OUTER))

        runner.setInteractive(true)
        advance(10_000)
        runner.setActiveScreen(Screen.INNER) // 펼친다: 외부 화면이 꺼진 화면이 된다
        runCurrent()
        assertEquals(TimerSnapshot(20_000, false), store.value(Screen.OUTER))
        assertTrue(runner.isRunning(Screen.OUTER))
    }

    @Test
    fun `타이머 정지를 켜면 꺼진 화면의 타이머가 멈추고 저장하며 끄면 다시 돈다`() = runTest {
        val store = FakeTimerStore()
        val runner = createRunner(store) // 내부 화면(5분)은 쓰지 않는 쪽
        advance(2 * 60_000)
        pause.value = true
        runCurrent()
        assertEquals(false, runner.isRunning(Screen.INNER))
        assertEquals(TimerSnapshot(2 * 60_000, false), store.value(Screen.INNER))

        advance(10 * 60_000)
        assertEquals(2 * 60_000L, runner.elapsed(Screen.INNER))

        pause.value = false
        runCurrent()
        advance(3 * 60_000)
        assertTrue(runner.isPending(Screen.INNER))
    }

    @Test
    fun `늦게 흘러온 예전 저장값은 무시하고 바깥의 초기화는 따른다`() = runTest {
        val store = FakeTimerStore()
        val runner = createRunner(store) // 외부 화면은 가려져 있다
        advance(60_000)
        assertTrue(runner.isPending(Screen.OUTER))
        assertEquals(listOf(Screen.OUTER), pendingMarked)

        // 앞서 쓴 체크포인트 값이 대기 표시 뒤에 늦게 흘러온 경우
        store.flows.getValue(Screen.OUTER).value = TimerSnapshot(90_000, false)
        runCurrent()
        assertTrue(runner.isPending(Screen.OUTER))
        assertEquals(listOf(Screen.OUTER), pendingMarked)

        // 재생 제어가 초기화한 경우
        store.flows.getValue(Screen.OUTER).value = TimerSnapshot(0, false)
        runCurrent()
        assertEquals(false, runner.isPending(Screen.OUTER))
        assertEquals(0L, runner.elapsed(Screen.OUTER))
    }
}
