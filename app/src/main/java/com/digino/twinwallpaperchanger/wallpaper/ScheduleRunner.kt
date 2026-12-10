package com.digino.twinwallpaperchanger.wallpaper

import com.digino.twinwallpaperchanger.domain.ScheduleDecision
import com.digino.twinwallpaperchanger.domain.ScheduleEvaluator
import com.digino.twinwallpaperchanger.domain.model.Interval
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.EnumMap

/** 화면별 타이머 값(plan.md §4.1 `ScreenState`). */
data class TimerSnapshot(val elapsedMs: Long, val pending: Boolean)

/** 타이머 값 저장소. DB 구현은 [RoomTimerStore]. */
interface TimerStore {
    /** 행이 없으면 null. 다른 곳(재생 제어)에서 바꾼 값도 흘러온다. */
    fun observe(screen: Screen): Flow<TimerSnapshot?>

    /** 저장된 값이 [expected]일 때만 [value]로 바꾼다. 바꿨으면 true. */
    suspend fun saveIfUnchanged(screen: Screen, expected: TimerSnapshot, value: TimerSnapshot): Boolean
}

/**
 * 주기 전환 타이머(plan.md §1.5, plan-1.1.0.md §1).
 *
 * - 화면(외부/내부)마다 실제로 돈 시간을 누적한다. 마지막 전환 시각과의 차이를 쓰지 않는다.
 * - 그 화면이 켜져 있거나(기기 화면이 켜져 있고 지금 쓰는 쪽) "화면이 꺼져 있을 때 타이머 정지"가 꺼져 있고,
 *   전환 대기가 아니고, 표시할 이미지가 있을 때만 돈다. 기기 화면이 꺼진 것과 쓰지 않는 쪽 화면을 구별하지 않는다.
 *   타이머 정지가 켜져 있으면 1.0.0처럼 지금 쓰는 쪽 화면의 타이머만, 기기 화면이 켜져 있는 동안만 돈다.
 * - 두 화면을 모두 판정한다. 주기에 도달했을 때 배경이 보이면 바로 넘기고, 가려져 있거나 꺼져 있으면 전환 대기로 표시하고 멈춘다.
 *   대기 중인 화면은 배경이 다시 보일 때([onScreenVisible]) 넘긴다.
 * - 화면이 꺼지면 CPU 절전으로 예약(`delay`)이 늦어진다. 누적 시간은 절전 중에도 흐르는 [now]로 계산하므로,
 *   늦게 평가해도 지난 시간이 한 번에 반영된다. 배경이 보이게 되는 순간 [refresh]로 먼저 평가한다.
 * - 도는 동안 1분마다, 멈출 때, 화면이 꺼진 것으로 바뀔 때 저장한다. 재생 제어가 타이머를 초기화하면(값이 바깥에서 바뀌면) 그 값을 따른다.
 *
 * 모든 메서드는 같은 스레드(메인)에서 부른다. [now]는 단조 시계(`SystemClock.elapsedRealtime`)다.
 */
class ScheduleRunner(
    private val scope: CoroutineScope,
    private val store: TimerStore,
    intervals: Flow<Map<Screen, Interval>>,
    /** 설정 "화면이 꺼져 있을 때 타이머 정지"(plan-1.1.0.md §1.4). */
    pauseWhileScreenOff: Flow<Boolean>,
    private val now: () -> Long,
    /** 다음 이미지로 넘긴다(재생 제어가 타이머를 0으로 초기화한다). */
    private val switchImage: suspend (Screen) -> Unit,
    /** 전환 대기로 표시됐다. 다음 이미지를 미리 디코드할 때 쓴다. */
    private val onPendingMarked: (Screen) -> Unit = {},
    private val isWallpaperVisible: (Screen) -> Boolean,
) {
    private class Timer {
        /** 멈춰 있을 때의 누적 시간, 또는 [runningSince] 시점까지의 누적 시간. */
        var base = 0L
        var runningSince: Long? = null
        var pending = false
        var loaded = false

        /** DB에 마지막으로 읽거나 쓴 값. 이와 다른 값이 흘러오면 바깥에서 바꾼 것이다. */
        var lastKnown: TimerSnapshot? = null
    }

    private val timers = EnumMap<Screen, Timer>(Screen::class.java).apply { Screen.entries.forEach { put(it, Timer()) } }
    private val hasContent = EnumMap<Screen, Boolean>(Screen::class.java)
    private var intervals: Map<Screen, Interval> = emptyMap()

    /** 설정을 읽기 전에는 null이고, 그동안은 돌지 않는다. */
    private var pauseWhileScreenOff: Boolean? = null
    private var interactive = false
    private var activeScreen: Screen? = null
    private var tickJob: Job? = null
    private var checkpointJob: Job? = null

    init {
        Screen.entries.forEach { screen ->
            scope.launch { store.observe(screen).collect { adopt(screen, it) } }
        }
        scope.launch {
            intervals.collect {
                this@ScheduleRunner.intervals = it
                evaluate()
            }
        }
        scope.launch {
            pauseWhileScreenOff.collect {
                this@ScheduleRunner.pauseWhileScreenOff = it
                evaluate()
            }
        }
    }

    /** 기기 화면이 켜졌거나 꺼졌다. 꺼지면 지금 쓰던 쪽 화면도 꺼진 화면이 되므로 누적 시간을 저장한다. */
    fun setInteractive(value: Boolean) {
        if (interactive == value) return
        interactive = value
        if (!value) checkpointRunning()
        evaluate()
    }

    /** 지금 쓰는 쪽 화면이 바뀌었다(접기/펼치기). 이전 쪽은 꺼진 화면이 되므로 누적 시간을 저장한다. */
    fun setActiveScreen(screen: Screen?) {
        if (activeScreen == screen) return
        activeScreen = screen
        checkpointRunning()
        evaluate()
    }

    fun setHasContent(screen: Screen, value: Boolean) {
        if (hasContent[screen] == value) return
        hasContent[screen] = value
        evaluate()
    }

    /** 배경이 (디바운스 후) 보이게 됐다. 전환 대기 중이면 넘긴다. */
    fun onScreenVisible(screen: Screen) {
        val timer = timers.getValue(screen)
        if (timer.pending) {
            resetAndSwitch(screen, timer)
        }
        evaluate()
    }

    /**
     * 지금 시각으로 다시 평가한다. 배경이 보이게 되는 순간(디바운스 전) 불러서,
     * 절전으로 늦어진 주기 도달을 전환 대기로 먼저 반영한다(plan-1.1.0.md §1.3).
     */
    fun refresh() = evaluate()

    /**
     * 화면의 현재 이미지가 바뀌었다(원인과 관계없이). 타이머를 0부터 다시 시작한다(plan.md §1.5).
     * 재생 제어도 DB 값을 (0, false)로 바꾸지만, 이미 그 값이었으면 DB 변화가 없으므로 이 신호로 확실히 초기화한다.
     */
    fun onImageChanged(screen: Screen) {
        val timer = timers.getValue(screen)
        timer.base = 0
        timer.pending = false
        timer.runningSince = if (timer.runningSince != null) now() else null
        timer.lastKnown = RESET
        evaluate()
    }

    fun isPending(screen: Screen): Boolean = timers.getValue(screen).pending

    fun isRunning(screen: Screen): Boolean = timers.getValue(screen).runningSince != null

    /** 테스트·로그용 현재 누적 시간. */
    fun elapsed(screen: Screen): Long = elapsedOf(timers.getValue(screen))

    private fun adopt(screen: Screen, snapshot: TimerSnapshot?) {
        val value = snapshot ?: RESET
        val timer = timers.getValue(screen)
        if (timer.loaded) {
            if (value == timer.lastKnown) return
            // 불러온 뒤 바깥(재생 제어)에서 바꾸는 값은 초기화(0, false)뿐이다. 그 밖의 값은 이 러너가 앞서 쓴 값이
            // 늦게 흘러온 것이므로 무시한다. 받아들이면 이미 대기로 멈춘 타이머가 예전 값으로 되돌아가 다시 대기로 표시된다.
            if (value != RESET) return
        }
        timer.base = value.elapsedMs
        timer.pending = value.pending
        if (timer.runningSince != null) timer.runningSince = now()
        timer.lastKnown = value
        timer.loaded = true
        evaluate()
    }

    private fun evaluate() {
        val current = now()
        for (screen in Screen.entries) {
            val timer = timers.getValue(screen)
            val running = timer.runningSince != null
            val shouldRun = shouldRun(screen, timer)
            if (shouldRun && !running) {
                timer.runningSince = current
            } else if (!shouldRun && running) {
                timer.base = elapsedOf(timer, current)
                timer.runningSince = null
                persist(screen, timer)
            }
        }

        // 두 화면을 모두 판정하고, 예약은 남은 시간이 가장 짧은 것 하나만 건다.
        tickJob?.cancel()
        tickJob = null
        var nextCheck: Long? = null
        for (screen in Screen.entries) {
            val timer = timers.getValue(screen)
            if (timer.runningSince == null) continue
            val interval = intervals[screen] ?: continue
            val elapsed = elapsedOf(timer, current)
            val remaining = when (ScheduleEvaluator.evaluate(elapsed, interval, isWallpaperVisible(screen))) {
                ScheduleDecision.SWITCH_NOW -> {
                    resetAndSwitch(screen, timer)
                    if (timer.runningSince != null) interval.millis else null
                }
                ScheduleDecision.MARK_PENDING -> {
                    markPending(screen, timer, interval, current)
                    null
                }
                ScheduleDecision.NOT_DUE -> ScheduleEvaluator.remainingMs(elapsed, interval)
                ScheduleDecision.DISABLED -> null
            }
            if (remaining != null) nextCheck = minOf(nextCheck ?: remaining, remaining)
        }
        updateCheckpoint()
        nextCheck?.let { delayMs ->
            tickJob = scope.launch {
                delay(delayMs)
                evaluate()
            }
        }
    }

    private fun shouldRun(screen: Screen, timer: Timer): Boolean {
        val interval = intervals[screen] ?: return false
        val pause = pauseWhileScreenOff ?: return false
        // 화면 종류를 구별하지 않는다: 기기 화면이 꺼진 것과 쓰지 않는 쪽 화면을 똑같이 "꺼진 화면"으로 본다.
        val screenOn = interactive && screen == activeScreen
        return timer.loaded && (screenOn || !pause) && !timer.pending &&
            !interval.isOff && hasContent[screen] == true
    }

    /** 주기에 도달했지만 배경이 보이지 않는다. 대기로 표시하고 멈춘다. */
    private fun markPending(screen: Screen, timer: Timer, interval: Interval, current: Long) {
        // "주기에서 멈췄다"는 뜻으로, 절전 등으로 늦게 평가해서 더 지났어도 주기 값으로 자른다.
        timer.base = minOf(elapsedOf(timer, current), interval.millis)
        timer.runningSince = null
        timer.pending = true
        persist(screen, timer)
        onPendingMarked(screen)
    }

    /**
     * 다음 이미지로 넘기고 타이머를 0부터 다시 시작한다. 재생 제어가 DB를 (0, false)로 바꾸므로 그 값을 미리 기억해 둔다.
     * 다음 예약은 부른 쪽이 [evaluate]로 건다.
     */
    private fun resetAndSwitch(screen: Screen, timer: Timer) {
        timer.base = 0
        timer.pending = false
        timer.runningSince = if (shouldRun(screen, timer)) now() else null
        timer.lastKnown = RESET
        scope.launch { switchImage(screen) }
    }

    private fun persist(screen: Screen, timer: Timer) {
        val expected = timer.lastKnown ?: return
        val value = TimerSnapshot(elapsedOf(timer), timer.pending)
        if (value == expected) return
        timer.lastKnown = value
        scope.launch { store.saveIfUnchanged(screen, expected, value) }
    }

    private fun checkpointRunning() {
        timers.forEach { (screen, timer) -> if (timer.runningSince != null) persist(screen, timer) }
    }

    private fun updateCheckpoint() {
        val anyRunning = timers.values.any { it.runningSince != null }
        if (anyRunning && checkpointJob?.isActive != true) {
            checkpointJob = scope.launch {
                while (isActive) {
                    delay(CHECKPOINT_INTERVAL_MS)
                    checkpointRunning()
                }
            }
        } else if (!anyRunning) {
            checkpointJob?.cancel()
            checkpointJob = null
        }
    }

    private fun elapsedOf(timer: Timer, current: Long = now()): Long =
        timer.base + (timer.runningSince?.let { current - it } ?: 0L)

    companion object {
        const val CHECKPOINT_INTERVAL_MS = 60_000L
        private val RESET = TimerSnapshot(0, false)
    }
}
