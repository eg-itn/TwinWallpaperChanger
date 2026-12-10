package com.digino.twinwallpaperchanger.ui

import com.digino.twinwallpaperchanger.data.db.AlbumSummary
import com.digino.twinwallpaperchanger.data.prefs.AppSettings
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 우리 배경이 적용되지 않은 화면 종류의 앨범은 "표시 중"으로 보지 않는다. 배경에 실제로 보이지 않기 때문이다.
 * 그 화면의 활성 앨범 기록(DB)은 그대로 두므로, 다시 적용하면 이어서 표시된다.
 * 적용 여부는 배너와 같은 값(지금 켜진 화면은 앱으로 돌아올 때 시스템 값으로 갱신)을 쓴다.
 */
fun Flow<List<AlbumSummary>>.activeOnlyWhereApplied(settings: Flow<AppSettings>): Flow<List<AlbumSummary>> {
    val applied = settings.map { s -> Screen.entries.filter { s.applied(it) }.toSet() }.distinctUntilChanged()
    return combine(applied) { list, appliedScreens ->
        list.map { if (it.isActive && it.screen !in appliedScreens) it.copy(isActive = false) else it }
    }
}
