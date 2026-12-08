package com.digino.twinwallpaperchanger.ui.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.digino.twinwallpaperchanger.data.db.AlbumImageItem
import com.digino.twinwallpaperchanger.data.repo.AlbumRepository
import com.digino.twinwallpaperchanger.data.repo.CropRepository
import com.digino.twinwallpaperchanger.domain.model.CropRect
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface CropEditorState {
    data object Loading : CropEditorState
    data object NotFound : CropEditorState
    data class Ready(val item: AlbumImageItem, val screen: Screen) : CropEditorState
}

class CropEditorViewModel(
    private val albumId: Long,
    private val imageId: Long,
    private val albums: AlbumRepository,
    private val crops: CropRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<CropEditorState>(CropEditorState.Loading)
    val state: StateFlow<CropEditorState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val album = albums.observeAlbum(albumId).first()
            val item = albums.observeItems(albumId).first().firstOrNull { it.imageId == imageId }
            _state.value = if (album == null || item == null || item.missing || item.width <= 0 || item.height <= 0) {
                CropEditorState.NotFound
            } else {
                CropEditorState.Ready(item, album.screen)
            }
        }
    }

    /** 저장 후 [onSaved]를 부른다. 이 이미지가 배경에 표시 중이면 엔진이 바로 다시 그린다(plan.md §6.5). */
    fun save(rect: CropRect, screenAspect: Float, onSaved: () -> Unit) {
        val ready = _state.value as? CropEditorState.Ready ?: return
        viewModelScope.launch {
            crops.save(imageId, ready.screen, rect, ready.item.width, ready.item.height, screenAspect)
            onSaved()
        }
    }
}
