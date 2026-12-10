package com.digino.twinwallpaperchanger.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.digino.twinwallpaperchanger.domain.model.GestureAction
import com.digino.twinwallpaperchanger.domain.model.Interval
import com.digino.twinwallpaperchanger.domain.model.IntervalUnit
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.domain.model.ScreenSize
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** plan.md §4.2 */
data class AppSettings(
    val outerInterval: Interval = Interval.DEFAULT,
    val innerInterval: Interval = Interval.DEFAULT,
    val doubleTapAction: GestureAction = GestureAction.NEXT_IMAGE,
    val tripleTapAction: GestureAction = GestureAction.PREVIOUS_IMAGE,
    val advanceOnHomeVisible: Boolean = false,
    val advanceOnUnlock: Boolean = false,
    /**
     * "화면이 꺼져 있을 때 타이머 정지"(plan-1.1.0.md §1.4). 켜면 1.0.0처럼 지금 쓰는 쪽 화면의 타이머만,
     * 기기 화면이 켜져 있는 동안만 돈다. 끄면(기본) 꺼진 화면(쓰지 않는 쪽 포함)의 타이머도 돌다가 주기에서 멈춘다.
     */
    val pauseWhileScreenOff: Boolean = false,
    val outerScreenSize: ScreenSize? = null,
    val innerScreenSize: ScreenSize? = null,
    val appliedOuter: Boolean = false,
    val appliedInner: Boolean = false,
    /** `COMMAND_TAP`을 보낸 적이 있는 홈 앱 패키지(plan.md §5.3). 홈 앱이 바뀌면 무효. */
    val commandTapLauncher: String? = null,
) {
    fun interval(screen: Screen): Interval = if (screen == Screen.OUTER) outerInterval else innerInterval
    fun screenSize(screen: Screen): ScreenSize? = if (screen == Screen.OUTER) outerScreenSize else innerScreenSize
    fun applied(screen: Screen): Boolean = if (screen == Screen.OUTER) appliedOuter else appliedInner

    /** 할당된 가장 큰 탭 수. 2 미만이면 제스처 감지를 끈다. */
    val maxAssignedTapCount: Int
        get() = when {
            tripleTapAction != GestureAction.NONE -> 3
            doubleTapAction != GestureAction.NONE -> 2
            else -> 0
        }

    fun gestureAction(tapCount: Int): GestureAction = when (tapCount) {
        2 -> doubleTapAction
        3 -> tripleTapAction
        else -> GestureAction.NONE
    }
}

class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    val settings: Flow<AppSettings> = dataStore.data.map { it.toSettings() }

    suspend fun setInterval(screen: Screen, interval: Interval) = dataStore.edit {
        it[Keys.intervalValue(screen)] = interval.value
        it[Keys.intervalUnit(screen)] = interval.unit.name
    }

    suspend fun setGestureAction(tapCount: Int, action: GestureAction) = dataStore.edit {
        when (tapCount) {
            2 -> it[Keys.DOUBLE_TAP] = action.name
            3 -> it[Keys.TRIPLE_TAP] = action.name
            else -> throw IllegalArgumentException("tapCount must be 2 or 3: $tapCount")
        }
    }

    suspend fun setAdvanceOnHomeVisible(enabled: Boolean) = dataStore.edit { it[Keys.ADVANCE_ON_HOME] = enabled }

    suspend fun setAdvanceOnUnlock(enabled: Boolean) = dataStore.edit { it[Keys.ADVANCE_ON_UNLOCK] = enabled }

    suspend fun setPauseWhileScreenOff(enabled: Boolean) = dataStore.edit { it[Keys.PAUSE_WHILE_SCREEN_OFF] = enabled }

    suspend fun setScreenSize(screen: Screen, size: ScreenSize) = dataStore.edit {
        it[Keys.screenWidth(screen)] = size.width
        it[Keys.screenHeight(screen)] = size.height
    }

    suspend fun setApplied(screen: Screen, applied: Boolean) = dataStore.edit { it[Keys.applied(screen)] = applied }

    suspend fun setCommandTapLauncher(packageName: String?) = dataStore.edit {
        if (packageName == null) it.remove(Keys.COMMAND_TAP_LAUNCHER) else it[Keys.COMMAND_TAP_LAUNCHER] = packageName
    }

    private fun Preferences.toSettings(): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            outerInterval = interval(Screen.OUTER) ?: defaults.outerInterval,
            innerInterval = interval(Screen.INNER) ?: defaults.innerInterval,
            doubleTapAction = enumOrNull<GestureAction>(this[Keys.DOUBLE_TAP]) ?: defaults.doubleTapAction,
            tripleTapAction = enumOrNull<GestureAction>(this[Keys.TRIPLE_TAP]) ?: defaults.tripleTapAction,
            advanceOnHomeVisible = this[Keys.ADVANCE_ON_HOME] ?: defaults.advanceOnHomeVisible,
            advanceOnUnlock = this[Keys.ADVANCE_ON_UNLOCK] ?: defaults.advanceOnUnlock,
            pauseWhileScreenOff = this[Keys.PAUSE_WHILE_SCREEN_OFF] ?: defaults.pauseWhileScreenOff,
            outerScreenSize = screenSize(Screen.OUTER),
            innerScreenSize = screenSize(Screen.INNER),
            appliedOuter = this[Keys.applied(Screen.OUTER)] ?: false,
            appliedInner = this[Keys.applied(Screen.INNER)] ?: false,
            commandTapLauncher = this[Keys.COMMAND_TAP_LAUNCHER],
        )
    }

    private fun Preferences.interval(screen: Screen): Interval? {
        val value = this[Keys.intervalValue(screen)] ?: return null
        val unit = enumOrNull<IntervalUnit>(this[Keys.intervalUnit(screen)]) ?: return null
        return Interval(value, unit)
    }

    private fun Preferences.screenSize(screen: Screen): ScreenSize? {
        val width = this[Keys.screenWidth(screen)] ?: return null
        val height = this[Keys.screenHeight(screen)] ?: return null
        return ScreenSize(width, height)
    }

    private inline fun <reified T : Enum<T>> enumOrNull(name: String?): T? =
        name?.let { value -> enumValues<T>().firstOrNull { it.name == value } }

    private object Keys {
        val DOUBLE_TAP = stringPreferencesKey("doubleTapAction")
        val TRIPLE_TAP = stringPreferencesKey("tripleTapAction")
        val ADVANCE_ON_HOME = booleanPreferencesKey("advanceOnHomeVisible")
        val ADVANCE_ON_UNLOCK = booleanPreferencesKey("advanceOnUnlock")
        val PAUSE_WHILE_SCREEN_OFF = booleanPreferencesKey("pauseWhileScreenOff")
        val COMMAND_TAP_LAUNCHER = stringPreferencesKey("commandTapLauncher")

        fun intervalValue(screen: Screen) = intPreferencesKey("${prefix(screen)}IntervalValue")
        fun intervalUnit(screen: Screen) = stringPreferencesKey("${prefix(screen)}IntervalUnit")
        fun screenWidth(screen: Screen) = intPreferencesKey("${prefix(screen)}ScreenWidth")
        fun screenHeight(screen: Screen) = intPreferencesKey("${prefix(screen)}ScreenHeight")
        fun applied(screen: Screen) = booleanPreferencesKey("applied${prefix(screen).replaceFirstChar { it.uppercase() }}")

        private fun prefix(screen: Screen) = if (screen == Screen.OUTER) "outer" else "inner"
    }
}
