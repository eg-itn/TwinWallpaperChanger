package com.digino.twinwallpaperchanger.ui.albumdetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.digino.twinwallpaperchanger.data.db.AlbumEntity
import com.digino.twinwallpaperchanger.data.db.AlbumImageItem
import com.digino.twinwallpaperchanger.data.db.AlbumSummary
import com.digino.twinwallpaperchanger.data.media.ImageImporter
import com.digino.twinwallpaperchanger.data.prefs.AppSettings
import com.digino.twinwallpaperchanger.data.repo.AlbumRepository
import com.digino.twinwallpaperchanger.data.repo.CopyImagesResult
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.domain.model.SortCriterion
import com.digino.twinwallpaperchanger.ui.activeOnlyWhereApplied
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface AlbumDetailEvent {
    data class Imported(val added: Int, val skipped: Int, val failed: Int) : AlbumDetailEvent

    /** 실행 취소용 이전 순서. */
    data class Sorted(val previousOrder: List<Long>) : AlbumDetailEvent

    /** 다른 앨범으로 보냈다(plan-1.1.0.md §3). */
    data class Sent(val albumName: String, val result: CopyImagesResult) : AlbumDetailEvent

    /** 선택한 사진을 앨범에서 뺐다(plan-seldel.md). */
    data class Deleted(val count: Int) : AlbumDetailEvent
}

class AlbumDetailViewModel(
    private val albumId: Long,
    private val albums: AlbumRepository,
    private val importer: ImageImporter,
    settings: Flow<AppSettings>,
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

    /** 선택 모드에서 고른 이미지. null이면 선택 모드가 아니다(plan-1.1.0.md §3.2). */
    private val _selection = MutableStateFlow<Set<Long>?>(null)
    val selection: StateFlow<Set<Long>?> = _selection.asStateFlow()

    /** 보낼 수 있는 앨범: 외부·내부 전체에서 이 앨범을 뺀 것. */
    val targetAlbums: StateFlow<List<AlbumSummary>> = albums.observeAllAlbums()
        .activeOnlyWhereApplied(settings)
        .map { list -> list.filter { it.id != albumId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        // 지워진 이미지는 선택에서도 뺀다.
        viewModelScope.launch {
            albums.observeItems(albumId).collect { list ->
                val ids = list.mapTo(HashSet()) { it.imageId }
                _selection.update { selected -> selected?.filterTo(HashSet()) { it in ids } }
            }
        }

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

    fun startSelection() {
        _selection.value = emptySet()
    }

    fun endSelection() {
        _selection.value = null
    }

    fun toggleSelection(imageId: Long) {
        _selection.update { selected -> selected?.let { if (imageId in it) it - imageId else it + imageId } }
    }

    /** 모두 선택돼 있으면 모두 해제하고, 아니면 모두 선택한다. */
    fun toggleSelectAll() {
        val all = items.value?.mapTo(HashSet()) { it.imageId } ?: return
        _selection.update { selected -> if (selected == all) emptySet() else all }
    }

    fun sendSelected(target: AlbumSummary) {
        val ids = _selection.value?.takeIf { it.isNotEmpty() } ?: return
        endSelection()
        viewModelScope.launch {
            val result = albums.copyImages(albumId, target.id, ids)
            _events.send(AlbumDetailEvent.Sent(target.name, result))
        }
    }

    /** 선택한 사진을 앨범에서 한꺼번에 뺀다(plan-seldel.md §1). 원본은 지우지 않는다. */
    fun deleteSelected() {
        val ids = _selection.value?.takeIf { it.isNotEmpty() } ?: return
        endSelection()
        viewModelScope.launch {
            val removed = albums.removeImages(albumId, ids)
            if (removed > 0) _events.send(AlbumDetailEvent.Deleted(removed))
        }
    }

    fun sendSelectedToNewAlbum(screen: Screen, name: String) {
        val ids = _selection.value?.takeIf { it.isNotEmpty() } ?: return
        endSelection()
        viewModelScope.launch {
            val (_, result) = albums.createAlbumAndCopy(screen, name, albumId, ids)
            _events.send(AlbumDetailEvent.Sent(name.trim(), result))
        }
    }
}
