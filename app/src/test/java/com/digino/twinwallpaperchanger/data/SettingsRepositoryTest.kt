package com.digino.twinwallpaperchanger.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.digino.twinwallpaperchanger.data.prefs.AppSettings
import com.digino.twinwallpaperchanger.data.prefs.SettingsRepository
import com.digino.twinwallpaperchanger.domain.model.GestureAction
import com.digino.twinwallpaperchanger.domain.model.Interval
import com.digino.twinwallpaperchanger.domain.model.IntervalUnit
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.domain.model.ScreenSize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SettingsRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `저장한 적이 없으면 plan의 기본값`() = runTest {
        val repo = SettingsRepository(PreferenceDataStoreFactory.create(scope = backgroundScope) { File(folder.root, "a.preferences_pb") })
        val settings = repo.settings.first()
        assertEquals(AppSettings(), settings)
        assertEquals(Interval(1, IntervalUnit.MINUTES), settings.outerInterval)
        assertEquals(3, settings.maxAssignedTapCount)
    }

    @Test
    fun `입력한 숫자와 단위를 그대로 보관한다`() = runTest {
        val repo = SettingsRepository(PreferenceDataStoreFactory.create(scope = backgroundScope) { File(folder.root, "b.preferences_pb") })

        repo.setInterval(Screen.INNER, Interval(90, IntervalUnit.MINUTES))
        repo.setGestureAction(3, GestureAction.NONE)
        repo.setScreenSize(Screen.OUTER, ScreenSize(1080, 2520))
        repo.setApplied(Screen.INNER, true)
        repo.setCommandTapLauncher("com.ss.launcher2")

        val settings = repo.settings.first()
        assertEquals(Interval(90, IntervalUnit.MINUTES), settings.interval(Screen.INNER))
        assertEquals(Interval.DEFAULT, settings.interval(Screen.OUTER))
        assertEquals(GestureAction.NONE, settings.gestureAction(3))
        assertEquals(2, settings.maxAssignedTapCount)
        assertEquals(ScreenSize(1080, 2520), settings.screenSize(Screen.OUTER))
        assertEquals(true, settings.applied(Screen.INNER))
        assertEquals("com.ss.launcher2", settings.commandTapLauncher)

        repo.setCommandTapLauncher(null)
        assertEquals(null, repo.settings.first().commandTapLauncher)
    }

    @Test
    fun `타이머 정지는 저장한 적이 없으면 꺼짐이고 바꾼 값이 유지된다`() = runTest {
        val repo = SettingsRepository(PreferenceDataStoreFactory.create(scope = backgroundScope) { File(folder.root, "c.preferences_pb") })
        assertEquals(false, repo.settings.first().pauseWhileScreenOff)
        repo.setPauseWhileScreenOff(true)
        assertEquals(true, repo.settings.first().pauseWhileScreenOff)
    }
}
