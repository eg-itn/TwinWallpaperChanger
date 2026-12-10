package com.digino.twinwallpaperchanger.ui

import com.digino.twinwallpaperchanger.data.db.AlbumSummary
import com.digino.twinwallpaperchanger.data.prefs.AppSettings
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ActiveAlbumsTest {
    private fun album(id: Long, screen: Screen, active: Boolean) = AlbumSummary(
        id = id, screen = screen, name = "a$id", createdAt = 0, currentImageId = null, imageCount = 1, isActive = active,
        coverMediaId = null, coverWidth = null, coverHeight = null,
        coverCropLeft = null, coverCropTop = null, coverCropRight = null, coverCropBottom = null,
    )

    @Test
    fun `배경이 적용되지 않은 화면 종류의 앨범은 표시 중이 아니다`() = runTest {
        val albums = listOf(album(1, Screen.OUTER, true), album(2, Screen.OUTER, false), album(3, Screen.INNER, true))
        val settings = AppSettings(appliedOuter = false, appliedInner = true)

        val result = flowOf(albums).activeOnlyWhereApplied(flowOf(settings)).first()

        assertEquals(listOf(false, false, true), result.map { it.isActive })
    }
}
