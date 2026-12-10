package com.digino.twinwallpaperchanger.ui.albums

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.digino.twinwallpaperchanger.data.db.AlbumSummary
import com.digino.twinwallpaperchanger.data.prefs.AppSettings
import com.digino.twinwallpaperchanger.data.repo.AlbumRepository
import com.digino.twinwallpaperchanger.data.repo.PlaybackController
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.ui.activeOnlyWhereApplied
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AlbumListViewModel(
    private val screen: Screen,
    private val albums: AlbumRepository,
    private val playback: PlaybackController,
    settings: Flow<AppSettings>,
) : ViewModel() {

    /** 불러오기 전에는 null. */
    val albumList: StateFlow<List<AlbumSummary>?> = albums.observeAlbums(screen)
        .activeOnlyWhereApplied(settings)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun createAlbum(name: String, onCreated: (Long) -> Unit) {
        viewModelScope.launch { onCreated(albums.createAlbum(screen, name)) }
    }

    fun deleteAlbum(albumId: Long) {
        viewModelScope.launch { albums.deleteAlbum(albumId) }
    }

    fun reorder(orderedAlbumIds: List<Long>) {
        viewModelScope.launch {
            try {
                albums.reorderAlbums(screen, orderedAlbumIds)
            } catch (e: IllegalArgumentException) {
                // 그사이 앨범이 추가·삭제되어 순서 목록이 맞지 않으면 적용하지 않는다.
            }
        }
    }

    /** 시작에 성공했다(plan-1.1.0.md §5). 배경이 적용되지 않았으면 적용 화면을 연다. */
    private val _started = Channel<Unit>(Channel.BUFFERED)
    val started: Flow<Unit> = _started.receiveAsFlow()

    fun startAlbum(albumId: Long) {
        viewModelScope.launch { if (playback.startAlbum(albumId)) _started.send(Unit) }
    }

    fun nextImage() {
        viewModelScope.launch { playback.next(screen) }
    }
}
