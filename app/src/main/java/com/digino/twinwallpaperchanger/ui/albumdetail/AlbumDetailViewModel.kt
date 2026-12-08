package com.digino.twinwallpaperchanger.ui.albumdetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.digino.twinwallpaperchanger.data.db.AlbumEntity
import com.digino.twinwallpaperchanger.data.db.AlbumImageItem
import com.digino.twinwallpaperchanger.data.media.ImageImporter
import com.digino.twinwallpaperchanger.data.repo.AlbumRepository
import com.digino.twinwallpaperchanger.domain.model.SortCriterion
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AlbumDetailEvent {
    data class Imported(val added: Int, val skipped: Int, val failed: Int) : AlbumDetailEvent

    /** 실행 취소용 이전 순서. */
    data class Sorted(val previousOrder: List<Long>) : AlbumDetailEvent
}

class AlbumDetailViewModel(
    private val albumId: Long,
    private val albums: AlbumRepository,
    private val importer: ImageImporter,
    canReadMedia: () -> Boolean,
) : ViewModel() {

    val album: StateFlow<AlbumEntity?> = albums.observeAlbum(albumId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 불러오기 전에는 null. */
    val items: StateFlow<List<AlbumImageItem>?> = albums.observeItems(albumId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _events = Channel<AlbumDetailEvent>(Channel.BUFFERED)
    val events: Flow<AlbumDetailEvent> = _events.receiveAsFlow()

    init {
        // 앨범을 열 때 이름 변경과 삭제를 반영한다(plan.md §1.3).
        // 권한이 없으면 전부 깨짐으로 보이므로 그때는 건너뛴다.
        if (canReadMedia()) {
            viewModelScope.launch { importer.refresh(albums.imagesInAlbum(albumId)) }
        }
    }

    fun rename(name: String) {
        viewModelScope.launch { albums.renameAlbum(albumId, name) }
    }

    fun importPicked(pickerUris: List<String>) {
        if (pickerUris.isEmpty()) return
        viewModelScope.launch {
            _importing.value = true
            try {
                val result = importer.import(pickerUris)
                val added = albums.addImages(albumId, result.imageIds)
                _events.send(AlbumDetailEvent.Imported(added.added, added.skippedDuplicates, result.failedUris.size))
            } finally {
                _importing.value = false
            }
        }
    }

    fun sort(criterion: SortCriterion, ascending: Boolean) {
        viewModelScope.launch {
            val previous = albums.sort(albumId, criterion, ascending)
            _events.send(AlbumDetailEvent.Sorted(previous))
        }
    }

    fun undoSort(previousOrder: List<Long>) = reorder(previousOrder)

    fun reorder(orderedImageIds: List<Long>) {
        viewModelScope.launch {
            try {
                albums.reorder(albumId, orderedImageIds)
            } catch (e: IllegalArgumentException) {
                // 그사이 이미지가 추가·삭제되어 순서 목록이 맞지 않으면 적용하지 않는다.
            }
        }
    }

    fun remove(imageId: Long) {
        viewModelScope.launch { albums.removeImage(albumId, imageId) }
    }
}
