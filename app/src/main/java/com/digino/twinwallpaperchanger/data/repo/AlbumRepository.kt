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
import kotlinx.coroutines.flow.combine

data class AddImagesResult(val added: Int, val skippedDuplicates: Int)

/** 다른 앨범으로 보낸 결과(plan-1.1.0.md §3). */
data class CopyImagesResult(val added: Int, val skippedDuplicates: Int, val skippedMissing: Int)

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

    /** 외부·내부 앨범 전체(외부 먼저). 보낼 앨범 시트에 쓴다. */
    fun observeAllAlbums(): Flow<List<AlbumSummary>> =
        combine(albumDao.observeSummaries(Screen.OUTER), albumDao.observeSummaries(Screen.INNER)) { outer, inner -> outer + inner }

    fun observeAlbum(albumId: Long): Flow<AlbumEntity?> = albumDao.observe(albumId)

    fun observeItems(albumId: Long): Flow<List<AlbumImageItem>> = albumImageDao.observeItems(albumId)

    /** 메타데이터 새로 고침용(plan.md §1.3). */
    suspend fun imagesInAlbum(albumId: Long): List<ImageEntity> = imageDao.inAlbum(albumId)

    /** 그 화면 종류의 끝에 붙인다(plan-1.1.0.md §4.1). */
    suspend fun createAlbum(screen: Screen, name: String): Long = db.withTransaction {
        val position = albumDao.maxPosition(screen) + 1
        albumDao.insert(AlbumEntity(screen = screen, name = name.trim(), createdAt = clock.now(), position = position))
    }

    suspend fun renameAlbum(albumId: Long, name: String) = albumDao.rename(albumId, name.trim())

    /** 활성 앨범이면 그 화면은 빈 상태가 된다(FK SET NULL). */
    suspend fun deleteAlbum(albumId: Long) = db.withTransaction {
        val album = albumDao.get(albumId) ?: return@withTransaction
        albumDao.delete(albumId)
        imageDao.deleteOrphans()
        // 남은 앨범의 순서는 그대로 두고 빈칸만 없앤다.
        albumDao.orderedIds(album.screen).forEachIndexed { index, id -> albumDao.setPosition(id, index) }
    }

    /** 앨범 탭의 순서를 바꾼다(plan-1.1.0.md §4). 그 화면 종류의 앨범 전체를 받아야 한다. */
    suspend fun reorderAlbums(screen: Screen, orderedAlbumIds: List<Long>) = db.withTransaction {
        val current = albumDao.orderedIds(screen)
        require(current.size == orderedAlbumIds.size && current.toSet() == orderedAlbumIds.toSet()) {
            "reorderAlbums는 그 화면 종류의 앨범 전체를 받아야 한다"
        }
        orderedAlbumIds.forEachIndexed { index, id -> albumDao.setPosition(id, index) }
    }

    /** 앨범 끝에 추가한다. 이미 있는 이미지는 건너뛴다. 빈 앨범이었으면 첫 이미지를 현재 이미지로 둔다. */
    suspend fun addImages(albumId: Long, imageIds: List<Long>): AddImagesResult = db.withTransaction {
        val album = albumDao.get(albumId) ?: return@withTransaction AddImagesResult(0, 0)
        val requested = imageIds.distinct()
        val added = appendToAlbum(album, requested)
        AddImagesResult(added = added, skippedDuplicates = requested.size - added)
    }

    /**
     * 다른 앨범으로 복사한다(plan-1.1.0.md §3). 원래 앨범은 바뀌지 않는다.
     * 원래 앨범의 순서대로 대상 앨범 끝에 붙이고, 이미 있는 이미지와 깨진 이미지는 건너뛴다.
     * 크롭은 (이미지, 화면 종류)로 저장되므로 따로 옮기지 않는다. 다른 화면 종류로 보내면 그쪽 크롭(없으면 기본값)을 쓴다.
     */
    suspend fun copyImages(sourceAlbumId: Long, targetAlbumId: Long, imageIds: Collection<Long>): CopyImagesResult =
        db.withTransaction {
            val none = CopyImagesResult(0, 0, 0)
            if (sourceAlbumId == targetAlbumId) return@withTransaction none
            albumDao.get(sourceAlbumId) ?: return@withTransaction none
            val target = albumDao.get(targetAlbumId) ?: return@withTransaction none
            val requested = imageIds.toSet()
            val (missing, playable) = albumImageDao.playlist(sourceAlbumId)
                .filter { it.imageId in requested }
                .partition { it.missing }
            val added = appendToAlbum(target, playable.map { it.imageId })
            CopyImagesResult(added = added, skippedDuplicates = playable.size - added, skippedMissing = missing.size)
        }

    /** 새 앨범을 만들고(앨범 목록 끝) 바로 복사한다. 새 앨범 ID와 결과를 돌려준다. */
    suspend fun createAlbumAndCopy(
        screen: Screen,
        name: String,
        sourceAlbumId: Long,
        imageIds: Collection<Long>,
    ): Pair<Long, CopyImagesResult> = db.withTransaction {
        val albumId = createAlbum(screen, name)
        albumId to copyImages(sourceAlbumId, albumId, imageIds)
    }

    /**
     * 앨범에서 이미지를 뺀다. 현재 이미지였으면 다음 이미지로 옮기고(plan.md §5.1),
     * 그 앨범이 화면에 표시 중이었으면 타이머를 초기화한다.
     */
    suspend fun removeImage(albumId: Long, imageId: Long) {
        removeImages(albumId, listOf(imageId))
    }

    /** 여러 장을 한꺼번에 뺀다(plan-seldel.md §2). 규칙은 [removeImage]와 같다. 실제로 뺀 개수를 돌려준다. */
    suspend fun removeImages(albumId: Long, imageIds: Collection<Long>): Int = db.withTransaction {
        val album = albumDao.get(albumId) ?: return@withTransaction 0
        val ids = imageIds.distinct()
        if (ids.isEmpty()) return@withTransaction 0
        val before = playlist(albumId)
        val removed = albumImageDao.deleteMany(albumId, ids)
        if (removed == 0) return@withTransaction 0
        val newCurrent = PlaybackRules.afterRemoval(before, ids.toSet(), album.currentImageId)
        albumDao.setCurrentImage(albumId, newCurrent)
        compactPositions(albumId)
        if (newCurrent != album.currentImageId && screenStateDao.get(album.screen)?.activeAlbumId == albumId) {
            screenStateDao.resetTimer(album.screen)
        }
        imageDao.deleteOrphans()
        removed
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

    /** 앨범 끝에 붙인다. 이미 있는 이미지는 건너뛴다. 빈 앨범이었으면 첫 이미지를 현재 이미지로 둔다. 붙인 개수를 돌려준다. */
    private suspend fun appendToAlbum(album: AlbumEntity, imageIds: List<Long>): Int {
        val existing = albumImageDao.orderedImageIds(album.id).toSet()
        val newIds = imageIds.distinct().filter { it !in existing }
        var position = albumImageDao.maxPosition(album.id) + 1
        val now = clock.now()
        albumImageDao.insert(newIds.map { AlbumImageEntity(album.id, it, position++, now) })
        if (album.currentImageId == null) {
            albumDao.setCurrentImage(album.id, PlaybackRules.firstPlayable(playlist(album.id)))
        }
        return newIds.size
    }

    private suspend fun playlist(albumId: Long): List<PlaylistItem> =
        albumImageDao.playlist(albumId).map { PlaylistItem(it.imageId, it.missing) }

    private suspend fun compactPositions(albumId: Long) {
        albumImageDao.orderedImageIds(albumId)
            .forEachIndexed { index, id -> albumImageDao.setPosition(albumId, id, index) }
    }
}
