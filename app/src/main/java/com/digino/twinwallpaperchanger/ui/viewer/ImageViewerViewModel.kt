package com.digino.twinwallpaperchanger.ui.viewer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.digino.twinwallpaperchanger.data.db.AlbumEntity
import com.digino.twinwallpaperchanger.data.db.AlbumImageItem
import com.digino.twinwallpaperchanger.data.db.AlbumSummary
import com.digino.twinwallpaperchanger.data.prefs.AppSettings
import com.digino.twinwallpaperchanger.data.repo.AlbumRepository
import com.digino.twinwallpaperchanger.data.repo.CopyImagesResult
import com.digino.twinwallpaperchanger.data.repo.PlaybackController
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.ui.activeOnlyWhereApplied
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ImageViewerViewModel(
    private val albumId: Long,
    private val albums: AlbumRepository,
    private val playback: PlaybackController,
    settings: Flow<AppSettings>,
) : ViewModel() {

    val album: StateFlow<AlbumEntity?> = albums.observeAlbum(albumId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 불러오기 전에는 null. */
    val items: StateFlow<List<AlbumImageItem>?> = albums.observeItems(albumId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _wallpaperSet = Channel<Unit>(Channel.BUFFERED)
    val wallpaperSet: Flow<Unit> = _wallpaperSet.receiveAsFlow()

    /** 다른 앨범으로 보낸 결과(앨범 이름, 결과). plan-1.1.0.md §3. */
    private val _sent = Channel<Pair<String, CopyImagesResult>>(Channel.BUFFERED)
    val sent: Flow<Pair<String, CopyImagesResult>> = _sent.receiveAsFlow()

    /** 보낼 수 있는 앨범: 외부·내부 전체에서 이 앨범을 뺀 것. */
    val targetAlbums: StateFlow<List<AlbumSummary>> = albums.observeAllAlbums()
        .activeOnlyWhereApplied(settings)
        .map { list -> list.filter { it.id != albumId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** "배경으로 설정": 이 이미지부터 앨범 순서대로 진행한다(plan.md §6.4). */
    fun setAsWallpaper(imageId: Long) {
        viewModelScope.launch {
            if (playback.setImage(albumId, imageId)) _wallpaperSet.send(Unit)
        }
    }

    fun send(imageId: Long, target: AlbumSummary) {
        viewModelScope.launch {
            _sent.send(target.name to albums.copyImages(albumId, target.id, listOf(imageId)))
        }
    }

    fun sendToNewAlbum(imageId: Long, screen: Screen, name: String) {
        viewModelScope.launch {
            val (_, result) = albums.createAlbumAndCopy(screen, name, albumId, listOf(imageId))
            _sent.send(name.trim() to result)
        }
    }

    fun remove(imageId: Long) {
        viewModelScope.launch { albums.removeImage(albumId, imageId) }
    }
}
