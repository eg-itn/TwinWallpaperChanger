package com.digino.twinwallpaperchanger.domain.model

enum class IntervalUnit(val millis: Long) {
    SECONDS(1_000L),
    MINUTES(60_000L),
    HOURS(3_600_000L),
    DAYS(86_400_000L),
}

/**
 * 전환 주기. 입력한 숫자와 단위를 그대로 보관한다(plan.md §4.2).
 * 예: 90분은 1.5시간으로 바꾸지 않고 90분으로 둔다.
 */
data class Interval(val value: Int, val unit: IntervalUnit) {
    val isOff: Boolean get() = value == 0
    val millis: Long get() = value.toLong() * unit.millis

    companion object {
        const val MIN_MILLIS = 10_000L
        val MAX_MILLIS = 365L * IntervalUnit.DAYS.millis
        val DEFAULT = Interval(1, IntervalUnit.MINUTES)

        /** 설정 화면의 입력값을 검증한다. 0은 끄기, 그 외는 10초 ~ 365일. */
        fun parse(text: String, unit: IntervalUnit): IntervalParseResult {
            val trimmed = text.trim()
            if (!DIGITS.matches(trimmed)) return IntervalParseResult.NotANumber
            val value = trimmed.toInt()
            val interval = Interval(value, unit)
            return when {
                interval.isOff -> IntervalParseResult.Valid(interval)
                interval.millis < MIN_MILLIS || interval.millis > MAX_MILLIS -> IntervalParseResult.OutOfRange
                else -> IntervalParseResult.Valid(interval)
            }
        }

        // 9자리까지만 받아 Int 범위를 넘지 않게 한다.
        private val DIGITS = Regex("^\\d{1,9}$")
    }
}

sealed interface IntervalParseResult {
    data class Valid(val interval: Interval) : IntervalParseResult
    data object NotANumber : IntervalParseResult
    data object OutOfRange : IntervalParseResult
}
