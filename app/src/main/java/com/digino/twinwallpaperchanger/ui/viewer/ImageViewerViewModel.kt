package com.digino.twinwallpaperchanger.ui.viewer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.digino.twinwallpaperchanger.data.db.AlbumEntity
import com.digino.twinwallpaperchanger.data.db.AlbumImageItem
import com.digino.twinwallpaperchanger.data.repo.AlbumRepository
import com.digino.twinwallpaperchanger.data.repo.PlaybackController
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ImageViewerViewModel(
    private val albumId: Long,
    private val albums: AlbumRepository,
    private val playback: PlaybackController,
) : ViewModel() {

    val album: StateFlow<AlbumEntity?> = albums.observeAlbum(albumId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 불러오기 전에는 null. */
    val items: StateFlow<List<AlbumImageItem>?> = albums.observeItems(albumId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _wallpaperSet = Channel<Unit>(Channel.BUFFERED)
    val wallpaperSet: Flow<Unit> = _wallpaperSet.receiveAsFlow()

    /** "배경으로 설정": 이 이미지부터 앨범 순서대로 진행한다(plan.md §6.4). */
    fun setAsWallpaper(imageId: Long) {
        viewModelScope.launch {
            if (playback.setImage(albumId, imageId)) _wallpaperSet.send(Unit)
        }
    }

    fun remove(imageId: Long) {
        viewModelScope.launch { albums.removeImage(albumId, imageId) }
    }
}
