package com.digino.twinwallpaperchanger.wallpaper

import com.digino.twinwallpaperchanger.data.db.AppDatabase
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** [TimerStore]의 DB 구현(`screen_states` 테이블). */
class RoomTimerStore(db: AppDatabase) : TimerStore {
    private val screenStateDao = db.screenStateDao()
    private val wallpaperDao = db.wallpaperDao()

    override fun observe(screen: Screen): Flow<TimerSnapshot?> =
        screenStateDao.observe(screen)
            .map { row -> row?.let { TimerSnapshot(it.elapsedMs, it.pendingSwitch) } }
            .distinctUntilChanged()

    override suspend fun saveIfUnchanged(screen: Screen, expected: TimerSnapshot, value: TimerSnapshot): Boolean =
        wallpaperDao.saveTimerIfUnchanged(screen, expected.elapsedMs, expected.pending, value.elapsedMs, value.pending) > 0
}
