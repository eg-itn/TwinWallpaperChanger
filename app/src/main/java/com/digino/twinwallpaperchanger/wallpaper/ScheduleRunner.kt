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
 * 주기 전환 타이머(plan.md §1.5).
 *
 * - 화면(외부/내부)마다 실제로 돈 시간을 누적한다. 마지막 전환 시각과의 차이를 쓰지 않는다.
 * - 화면이 켜져 있고(잠금화면 포함), 지금 켜진 쪽 화면이고, 전환 대기가 아니고, 표시할 이미지가 있을 때만 돈다.
 * - 주기에 도달했을 때 배경이 보이면 바로 넘기고, 가려져 있으면 전환 대기로 표시하고 멈춘다.
 *   대기 중인 화면은 배경이 다시 보일 때([onScreenVisible]) 넘긴다.
 * - 도는 동안 1분마다, 그리고 멈출 때 저장한다. 재생 제어가 타이머를 초기화하면(값이 바깥에서 바뀌면) 그 값을 따른다.
 *
 * 모든 메서드는 같은 스레드(메인)에서 부른다. [now]는 단조 시계(`SystemClock.elapsedRealtime`)다.
 */
class ScheduleRunner(
    private val scope: CoroutineScope,
    private val store: TimerStore,
    intervals: Flow<Map<Screen, Interval>>,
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
    }

    fun setInteractive(value: Boolean) {
        if (interactive == value) return
        interactive = value
        evaluate()
    }

    fun setActiveScreen(screen: Screen?) {
        if (activeScreen == screen) return
        activeScreen = screen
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
     * 화면의 현재 이미지가 바뀌었다(원인과 관계없이). 타이머를 0부터 다시 시작한다(plan.md §1.5).
     * 재생 제어도 DB 값을 (0, false)로 바꾸지만, 이미 그 값이었으면 DB 변화가 없으므로 이 신호로 확실히 초기화한다.
     */
    fun onImageChanged(screen: Screen) {
        val timer = timers.getValue(screen)
        timer.base = 0
        timer.pending = false
        timer.runningSince = if (timer.runningSince != null) now() else null
        timer.lastKnown = TimerSnapshot(0, false)
        evaluate()
    }

    fun isPending(screen: Screen): Boolean = timers.getValue(screen).pending

    /** 테스트·로그용 현재 누적 시간. */
    fun elapsed(screen: Screen): Long = elapsedOf(timers.getValue(screen))

    private fun adopt(screen: Screen, snapshot: TimerSnapshot?) {
        val value = snapshot ?: TimerSnapshot(0, false)
        val timer = timers.getValue(screen)
        if (timer.loaded && value == timer.lastKnown) return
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
        updateCheckpoint()

        tickJob?.cancel()
        tickJob = null
        val screen = activeScreen ?: return
        val timer = timers.getValue(screen)
        if (timer.runningSince == null) return
        val interval = intervals[screen] ?: return
        when (ScheduleEvaluator.evaluate(elapsedOf(timer, current), interval, isWallpaperVisible(screen))) {
            ScheduleDecision.SWITCH_NOW -> resetAndSwitch(screen, timer)
            ScheduleDecision.MARK_PENDING -> {
                timer.base = elapsedOf(timer, current)
                timer.runningSince = null
                timer.pending = true
                persist(screen, timer)
                updateCheckpoint()
                onPendingMarked(screen)
            }
            ScheduleDecision.NOT_DUE -> {
                val remaining = ScheduleEvaluator.remainingMs(elapsedOf(timer, current), interval) ?: return
                tickJob = scope.launch {
                    delay(remaining)
                    evaluate()
                }
            }
            ScheduleDecision.DISABLED -> Unit
        }
    }

    private fun shouldRun(screen: Screen, timer: Timer): Boolean {
        val interval = intervals[screen] ?: return false
        return timer.loaded && interactive && screen == activeScreen && !timer.pending &&
            !interval.isOff && hasContent[screen] == true
    }

    /** 다음 이미지로 넘기고 타이머를 0부터 다시 시작한다. 재생 제어가 DB를 (0, false)로 바꾸므로 그 값을 미리 기억해 둔다. */
    private fun resetAndSwitch(screen: Screen, timer: Timer) {
        timer.base = 0
        timer.pending = false
        timer.runningSince = if (shouldRun(screen, timer)) now() else null
        timer.lastKnown = TimerSnapshot(0, false)
        scope.launch { switchImage(screen) }
        if (timer.runningSince != null) {
            // 새 주기를 예약한다.
            scope.launch { evaluate() }
        }
    }

    private fun persist(screen: Screen, timer: Timer) {
        val expected = timer.lastKnown ?: return
        val value = TimerSnapshot(elapsedOf(timer), timer.pending)
        if (value == expected) return
        timer.lastKnown = value
        scope.launch { store.saveIfUnchanged(screen, expected, value) }
    }

    private fun updateCheckpoint() {
        val anyRunning = timers.values.any { it.runningSince != null }
        if (anyRunning && checkpointJob?.isActive != true) {
            checkpointJob = scope.launch {
                while (isActive) {
                    delay(CHECKPOINT_INTERVAL_MS)
                    timers.forEach { (screen, timer) -> if (timer.runningSince != null) persist(screen, timer) }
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
    }
}
