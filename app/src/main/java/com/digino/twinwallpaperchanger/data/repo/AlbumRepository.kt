package com.digino.twinwallpaperchanger.data.repo

import androidx.room.withTransaction
import com.digino.twinwallpaperchanger.data.Clock
import com.digino.twinwallpaperchanger.data.db.AlbumEntity
import com.digino.twinwallpaperchanger.data.db.AlbumImageEntity
import com.digino.twinwallpaperchanger.data.db.AlbumImageItem
import com.digino.twinwallpaperchanger.data.db.AlbumSummary
import com.digino.twinwallpaperchanger.data.db.AppDatabase
import com.digino.twinwallpaperchanger.data.db.ImageEntity
import com.digino.twinwallpaperchanger.domain.AlbumSorter
import com.digino.twinwallpaperchanger.domain.PlaybackRules
import com.digino.twinwallpaperchanger.domain.PlaylistItem
import com.digino.twinwallpaperchanger.domain.SortKey
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.domain.model.SortCriterion
import kotlinx.coroutines.flow.Flow

data class AddImagesResult(val added: Int, val skippedDuplicates: Int)

/** 앨범과 앨범 내 이미지 관리(plan.md §6.2, §6.3). 모든 변경은 트랜잭션 하나로 처리한다. */
class AlbumRepository(
    private val db: AppDatabase,
    private val clock: Clock,
) {
    private val albumDao = db.albumDao()
    private val albumImageDao = db.albumImageDao()
    private val imageDao = db.imageDao()
    private val screenStateDao = db.screenStateDao()

    fun observeAlbums(screen: Screen): Flow<List<AlbumSummary>> = albumDao.observeSummaries(screen)

    fun observeAlbum(albumId: Long): Flow<AlbumEntity?> = albumDao.observe(albumId)

    fun observeItems(albumId: Long): Flow<List<AlbumImageItem>> = albumImageDao.observeItems(albumId)

    /** 메타데이터 새로 고침용(plan.md §1.3). */
    suspend fun imagesInAlbum(albumId: Long): List<ImageEntity> = imageDao.inAlbum(albumId)

    suspend fun createAlbum(screen: Screen, name: String): Long =
        albumDao.insert(AlbumEntity(screen = screen, name = name.trim(), createdAt = clock.now()))

    suspend fun renameAlbum(albumId: Long, name: String) = albumDao.rename(albumId, name.trim())

    /** 활성 앨범이면 그 화면은 빈 상태가 된다(FK SET NULL). */
    suspend fun deleteAlbum(albumId: Long) = db.withTransaction {
        albumDao.delete(albumId)
        imageDao.deleteOrphans()
    }

    /** 앨범 끝에 추가한다. 이미 있는 이미지는 건너뛴다. 빈 앨범이었으면 첫 이미지를 현재 이미지로 둔다. */
    suspend fun addImages(albumId: Long, imageIds: List<Long>): AddImagesResult = db.withTransaction {
        val album = albumDao.get(albumId) ?: return@withTransaction AddImagesResult(0, 0)
        val requested = imageIds.distinct()
        val existing = albumImageDao.orderedImageIds(albumId).toSet()
        val newIds = requested.filter { it !in existing }
        var position = albumImageDao.maxPosition(albumId) + 1
        val now = clock.now()
        albumImageDao.insert(newIds.map { AlbumImageEntity(albumId, it, position++, now) })
        if (album.currentImageId == null) {
            val first = PlaybackRules.firstPlayable(playlist(albumId))
            albumDao.setCurrentImage(albumId, first)
        }
        AddImagesResult(added = newIds.size, skippedDuplicates = requested.size - newIds.size)
    }

    /**
     * 앨범에서 이미지를 뺀다. 현재 이미지였으면 다음 이미지로 옮기고(plan.md §5.1),
     * 그 앨범이 화면에 표시 중이었으면 타이머를 초기화한다.
     */
    suspend fun removeImage(albumId: Long, imageId: Long) = db.withTransaction {
        val album = albumDao.get(albumId) ?: return@withTransaction
        val before = playlist(albumId)
        if (albumImageDao.delete(albumId, imageId) == 0) return@withTransaction
        val newCurrent = PlaybackRules.afterRemoval(before, imageId, album.currentImageId)
        albumDao.setCurrentImage(albumId, newCurrent)
        compactPositions(albumId)
        if (newCurrent != album.currentImageId && screenStateDao.get(album.screen)?.activeAlbumId == albumId) {
            screenStateDao.resetTimer(album.screen)
        }
        imageDao.deleteOrphans()
    }

    /** 드래그 & 드롭 결과를 저장한다. [orderedImageIds]는 앨범의 이미지 전체여야 한다. */
    suspend fun reorder(albumId: Long, orderedImageIds: List<Long>) = db.withTransaction {
        val current = albumImageDao.orderedImageIds(albumId)
        require(current.size == orderedImageIds.size && current.toSet() == orderedImageIds.toSet()) {
            "reorder는 앨범의 이미지 전체를 받아야 한다"
        }
        orderedImageIds.forEachIndexed { index, id -> albumImageDao.setPosition(albumId, id, index) }
    }

    /** 정렬 결과로 순서를 다시 쓰고, 실행 취소용으로 이전 순서를 돌려준다(plan.md §6.3). */
    suspend fun sort(albumId: Long, criterion: SortCriterion, ascending: Boolean): List<Long> = db.withTransaction {
        val previous = albumImageDao.orderedImageIds(albumId)
        val keys = albumImageDao.sortKeys(albumId).map { SortKey(it.imageId, it.displayName, it.dateTaken, it.addedAt) }
        AlbumSorter.sort(keys, criterion, ascending)
            .forEachIndexed { index, id -> albumImageDao.setPosition(albumId, id, index) }
        previous
    }

    suspend fun orderedImageIds(albumId: Long): List<Long> = albumImageDao.orderedImageIds(albumId)

    private suspend fun playlist(albumId: Long): List<PlaylistItem> =
        albumImageDao.playlist(albumId).map { PlaylistItem(it.imageId, it.missing) }

    private suspend fun compactPositions(albumId: Long) {
        albumImageDao.orderedImageIds(albumId)
            .forEachIndexed { index, id -> albumImageDao.setPosition(albumId, id, index) }
    }
}
