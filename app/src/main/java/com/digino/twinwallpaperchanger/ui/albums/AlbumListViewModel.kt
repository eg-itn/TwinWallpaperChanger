package com.digino.twinwallpaperchanger.ui.albums

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.digino.twinwallpaperchanger.data.db.AlbumSummary
import com.digino.twinwallpaperchanger.data.repo.AlbumRepository
import com.digino.twinwallpaperchanger.data.repo.PlaybackController
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AlbumListViewModel(
    private val screen: Screen,
    private val albums: AlbumRepository,
    private val playback: PlaybackController,
) : ViewModel() {

    /** 불러오기 전에는 null. */
    val albumList: StateFlow<List<AlbumSummary>?> = albums.observeAlbums(screen)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun createAlbum(name: String, onCreated: (Long) -> Unit) {
        viewModelScope.launch { onCreated(albums.createAlbum(screen, name)) }
    }

    fun deleteAlbum(albumId: Long) {
        viewModelScope.launch { albums.deleteAlbum(albumId) }
    }

    fun startAlbum(albumId: Long) {
        viewModelScope.launch { playback.startAlbum(albumId) }
    }

    fun nextImage() {
        viewModelScope.launch { playback.next(screen) }
    }
}
