package com.digino.twinwallpaperchanger.domain

import kotlin.math.hypot

/** 지연 실행. 반환값을 호출하면 취소된다. 테스트에서는 가상 시계로 바꿔 끼운다. */
fun interface TapScheduler {
    fun schedule(delayMs: Long, action: () -> Unit): () -> Unit
}

/**
 * 홈 화면 더블/트리플탭 감지(plan.md §5.3). 시각은 호출하는 쪽이 넘겨준다(ms, 단조 증가).
 *
 * - 탭: DOWN 후 [Config.longPressTimeoutMs] 안에 UP, 이동 거리 [Config.touchSlop] 미만, 손가락 하나.
 * - 연속 탭: 이전 탭 UP 후 [Config.doubleTapTimeoutMs] 안에, [Config.doubleTapSlop] 이내.
 * - [requireCommandTap]이 true면 런처의 `COMMAND_TAP`이 UP 전후 [Config.commandTapWindowMs] 안에
 *   같은 위치 근처로 와야 탭으로 인정한다(아이콘·위젯 위 탭 제외).
 * - [maxTapCount](할당된 가장 큰 탭 수)에 도달하면 즉시, 아니면 [Config.doubleTapTimeoutMs] 뒤에
 *   [onSequence]로 탭 수(2 이상)를 알린다.
 */
class TapSequenceDetector(
    private val config: Config,
    private val scheduler: TapScheduler,
    private val onSequence: (tapCount: Int) -> Unit,
) {
    data class Config(
        val touchSlop: Float,
        val doubleTapSlop: Float,
        val doubleTapTimeoutMs: Long,
        val longPressTimeoutMs: Long,
        val commandTapWindowMs: Long = 100L,
    )

    /** 2 미만이면 감지하지 않는다. */
    var maxTapCount: Int = 3

    var requireCommandTap: Boolean = false

    private class Point(val x: Float, val y: Float, val time: Long)

    private var down: Point? = null
    private var count = 0
    private var lastTap: Point? = null
    private var awaitingCommand: Point? = null
    private var lastCommand: Point? = null
    private var cancelFire: (() -> Unit)? = null
    private var cancelAwait: (() -> Unit)? = null

    fun onDown(x: Float, y: Float, time: Long, pointerCount: Int = 1) {
        cancelFire?.invoke()
        cancelFire = null
        if (pointerCount > 1) {
            down = null
            reset()
            return
        }
        val last = lastTap
        if (count > 0 && last != null &&
            (time - last.time > config.doubleTapTimeoutMs || distance(last, x, y) > config.doubleTapSlop)
        ) {
            flush()
        }
        down = Point(x, y, time)
    }

    fun onMove(x: Float, y: Float) {
        val start = down ?: return
        if (distance(start, x, y) > config.touchSlop) {
            down = null
            reset()
        }
    }

    fun onPointerDown() {
        down = null
        reset()
    }

    fun onCancel() {
        down = null
        reset()
    }

    fun onUp(x: Float, y: Float, time: Long) {
        val start = down ?: return
        down = null
        if (time - start.time > config.longPressTimeoutMs || distance(start, x, y) > config.touchSlop) {
            reset()
            return
        }
        val tap = Point(x, y, time)
        if (!requireCommandTap) {
            accept(tap)
            return
        }
        val command = lastCommand
        if (command != null && matchesCommand(tap, command)) {
            lastCommand = null
            accept(tap)
            return
        }
        cancelAwait?.invoke()
        awaitingCommand = tap
        cancelAwait = scheduler.schedule(config.commandTapWindowMs) {
            if (awaitingCommand === tap) {
                awaitingCommand = null
                cancelAwait = null
                reset()
            }
        }
    }

    /** 런처가 보낸 `COMMAND_TAP`. UP보다 먼저 올 수도 있다. */
    fun onCommandTap(x: Float, y: Float, time: Long) {
        val command = Point(x, y, time)
        val pending = awaitingCommand
        if (pending != null && matchesCommand(pending, command)) {
            awaitingCommand = null
            cancelAwait?.invoke()
            cancelAwait = null
            accept(pending)
        } else {
            lastCommand = command
        }
    }

    fun reset() {
        count = 0
        lastTap = null
        cancelFire?.invoke()
        cancelFire = null
        awaitingCommand = null
        cancelAwait?.invoke()
        cancelAwait = null
    }

    private fun accept(tap: Point) {
        if (maxTapCount < 2) {
            reset()
            return
        }
        val last = lastTap
        count = if (count > 0 && last != null &&
            tap.time - last.time <= config.doubleTapTimeoutMs &&
            distance(last, tap.x, tap.y) <= config.doubleTapSlop
        ) {
            count + 1
        } else {
            1
        }
        lastTap = tap
        cancelFire?.invoke()
        cancelFire = null
        if (count >= maxTapCount) {
            val tapCount = count
            reset()
            onSequence(tapCount)
            return
        }
        cancelFire = scheduler.schedule(config.doubleTapTimeoutMs) {
            cancelFire = null
            flush()
        }
    }

    private fun flush() {
        val tapCount = count
        reset()
        if (tapCount >= 2) onSequence(tapCount)
    }

    private fun matchesCommand(tap: Point, command: Point): Boolean =
        kotlin.math.abs(tap.time - command.time) <= config.commandTapWindowMs &&
            distance(tap, command.x, command.y) <= config.doubleTapSlop

    private fun distance(point: Point, x: Float, y: Float): Float = hypot(point.x - x, point.y - y)
}
