package com.digino.twinwallpaperchanger.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.digino.twinwallpaperchanger.domain.model.CropRect
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.flow.Flow

/** 앨범 목록 카드용 요약(plan.md §6.2). */
data class AlbumSummary(
    val id: Long,
    val screen: Screen,
    val name: String,
    val createdAt: Long,
    val currentImageId: Long?,
    val imageCount: Int,
    val isActive: Boolean,
    /** 카드 배경. 현재 이미지, 없으면 첫 이미지. */
    val coverMediaId: Long?,
    val coverWidth: Int?,
    val coverHeight: Int?,
    val coverCropLeft: Float?,
    val coverCropTop: Float?,
    val coverCropRight: Float?,
    val coverCropBottom: Float?,
) {
    /** 이 앨범 화면 종류의 표시 범위(plan.md §1.4). 없으면 기본 크롭. */
    val coverCrop: CropRect? get() = cropOf(coverCropLeft, coverCropTop, coverCropRight, coverCropBottom)
}

/** 앨범 상세 그리드와 이미지 뷰어의 한 칸(plan.md §6.3, §6.4). 크롭은 앨범 화면 종류 기준이다. */
data class AlbumImageItem(
    val imageId: Long,
    val mediaId: Long,
    val displayName: String,
    val relativePath: String?,
    /** 회전 반영 후 크기. */
    val width: Int,
    val height: Int,
    val sizeBytes: Long?,
    val missing: Boolean,
    val cropLeft: Float?,
    val cropTop: Float?,
    val cropRight: Float?,
    val cropBottom: Float?,
) {
    val crop: CropRect? get() = cropOf(cropLeft, cropTop, cropRight, cropBottom)
}

private fun cropOf(left: Float?, top: Float?, right: Float?, bottom: Float?): CropRect? =
    if (left != null && top != null && right != null && bottom != null) CropRect(left, top, right, bottom) else null

data class PlaylistRow(val imageId: Long, val missing: Boolean)

data class SortKeyRow(val imageId: Long, val displayName: String, val dateTaken: Long?, val addedAt: Long)

@Dao
interface AlbumDao {
    @Insert
    suspend fun insert(album: AlbumEntity): Long

    @Query("SELECT * FROM albums WHERE id = :albumId")
    suspend fun get(albumId: Long): AlbumEntity?

    @Query("UPDATE albums SET name = :name WHERE id = :albumId")
    suspend fun rename(albumId: Long, name: String)

    @Query("DELETE FROM albums WHERE id = :albumId")
    suspend fun delete(albumId: Long)

    @Query("UPDATE albums SET currentImageId = :imageId WHERE id = :albumId")
    suspend fun setCurrentImage(albumId: Long, imageId: Long?)

    @Query("SELECT COALESCE(MAX(position), -1) FROM albums WHERE screen = :screen")
    suspend fun maxPosition(screen: Screen): Int

    @Query("SELECT id FROM albums WHERE screen = :screen ORDER BY position, id")
    suspend fun orderedIds(screen: Screen): List<Long>

    @Query("UPDATE albums SET position = :position WHERE id = :albumId")
    suspend fun setPosition(albumId: Long, position: Int)

    @Query(
        """
        SELECT a.id, a.screen, a.name, a.createdAt, a.currentImageId,
               (SELECT COUNT(*) FROM album_images ai WHERE ai.albumId = a.id) AS imageCount,
               EXISTS(SELECT 1 FROM screen_states s WHERE s.screen = a.screen AND s.activeAlbumId = a.id) AS isActive,
               i.mediaId AS coverMediaId, i.width AS coverWidth, i.height AS coverHeight,
               c.cropLeft AS coverCropLeft, c.cropTop AS coverCropTop,
               c.cropRight AS coverCropRight, c.cropBottom AS coverCropBottom
        FROM albums a
        LEFT JOIN images i ON i.id = COALESCE(
            a.currentImageId,
            (SELECT ai.imageId FROM album_images ai WHERE ai.albumId = a.id ORDER BY ai.position LIMIT 1)
        )
        LEFT JOIN image_crops c ON c.imageId = i.id AND c.screen = a.screen
        WHERE a.screen = :screen
        ORDER BY a.position, a.id
        """,
    )
    fun observeSummaries(screen: Screen): Flow<List<AlbumSummary>>

    @Query("SELECT * FROM albums WHERE id = :albumId")
    fun observe(albumId: Long): Flow<AlbumEntity?>
}

@Dao
interface AlbumImageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(rows: List<AlbumImageEntity>)

    @Query("SELECT COALESCE(MAX(position), -1) FROM album_images WHERE albumId = :albumId")
    suspend fun maxPosition(albumId: Long): Int

    @Query("SELECT imageId FROM album_images WHERE albumId = :albumId ORDER BY position")
    suspend fun orderedImageIds(albumId: Long): List<Long>

    @Query(
        """
        SELECT ai.imageId AS imageId, i.missing AS missing
        FROM album_images ai JOIN images i ON i.id = ai.imageId
        WHERE ai.albumId = :albumId
        ORDER BY ai.position
        """,
    )
    suspend fun playlist(albumId: Long): List<PlaylistRow>

    @Query(
        """
        SELECT ai.imageId AS imageId, i.mediaId, i.displayName, i.relativePath, i.width, i.height, i.sizeBytes, i.missing,
               c.cropLeft, c.cropTop, c.cropRight, c.cropBottom
        FROM album_images ai
        JOIN albums a ON a.id = ai.albumId
        JOIN images i ON i.id = ai.imageId
        LEFT JOIN image_crops c ON c.imageId = i.id AND c.screen = a.screen
        WHERE ai.albumId = :albumId
        ORDER BY ai.position
        """,
    )
    fun observeItems(albumId: Long): Flow<List<AlbumImageItem>>

    @Query(
        """
        SELECT ai.imageId AS imageId, i.displayName AS displayName, i.dateTaken AS dateTaken, ai.addedAt AS addedAt
        FROM album_images ai JOIN images i ON i.id = ai.imageId
        WHERE ai.albumId = :albumId
        ORDER BY ai.position
        """,
    )
    suspend fun sortKeys(albumId: Long): List<SortKeyRow>

    @Query("UPDATE album_images SET position = :position WHERE albumId = :albumId AND imageId = :imageId")
    suspend fun setPosition(albumId: Long, imageId: Long, position: Int)

    @Query("DELETE FROM album_images WHERE albumId = :albumId AND imageId = :imageId")
    suspend fun delete(albumId: Long, imageId: Long): Int

    @Query("DELETE FROM album_images WHERE albumId = :albumId AND imageId IN (:imageIds)")
    suspend fun deleteMany(albumId: Long, imageIds: List<Long>): Int
}

@Dao
interface ImageDao {
    @Insert
    suspend fun insert(image: ImageEntity): Long

    @Update
    suspend fun update(image: ImageEntity)

    @Query("SELECT * FROM images WHERE id = :imageId")
    suspend fun get(imageId: Long): ImageEntity?

    @Query("SELECT * FROM images WHERE id IN (:imageIds)")
    suspend fun getAll(imageIds: List<Long>): List<ImageEntity>

    @Query("SELECT * FROM images WHERE mediaId = :mediaId")
    suspend fun findByMediaId(mediaId: Long): ImageEntity?

    @Query("SELECT i.* FROM images i JOIN album_images ai ON ai.imageId = i.id WHERE ai.albumId = :albumId")
    suspend fun inAlbum(albumId: Long): List<ImageEntity>

    @Query("UPDATE images SET missing = :missing WHERE id = :imageId")
    suspend fun setMissing(imageId: Long, missing: Boolean)

    /**
     * 어느 앨범에서도 쓰지 않고 크롭도 없는 이미지를 지운다(plan.md §4.1 고아 이미지 정리).
     * 크롭이 있는 이미지는 남겨서, 같은 사진을 다시 추가하면 그 크롭을 이어서 쓴다(plan-memory-crop.md).
     */
    @Query(
        """
        DELETE FROM images
        WHERE id NOT IN (SELECT DISTINCT imageId FROM album_images)
          AND id NOT IN (SELECT DISTINCT imageId FROM image_crops)
        """,
    )
    suspend fun deleteOrphans(): Int
}

@Dao
interface CropDao {
    @Query("SELECT * FROM image_crops WHERE imageId = :imageId AND screen = :screen")
    suspend fun get(imageId: Long, screen: Screen): ImageCropEntity?

    @Upsert
    suspend fun upsert(crop: ImageCropEntity)

    @Query("DELETE FROM image_crops WHERE imageId = :imageId AND screen = :screen")
    suspend fun delete(imageId: Long, screen: Screen)

    /** 이미지의 외부·내부 크롭을 모두 지운다. */
    @Query("DELETE FROM image_crops WHERE imageId = :imageId")
    suspend fun deleteAll(imageId: Long)
}

@Dao
interface ScreenStateDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(state: ScreenStateEntity)

    @Query("SELECT * FROM screen_states WHERE screen = :screen")
    suspend fun get(screen: Screen): ScreenStateEntity?

    @Query("SELECT * FROM screen_states WHERE screen = :screen")
    fun observe(screen: Screen): Flow<ScreenStateEntity?>

    @Query("UPDATE screen_states SET activeAlbumId = :albumId WHERE screen = :screen")
    suspend fun setActiveAlbum(screen: Screen, albumId: Long?)

    @Query("UPDATE screen_states SET elapsedMs = 0, pendingSwitch = 0 WHERE screen = :screen")
    suspend fun resetTimer(screen: Screen)

    @Query("UPDATE screen_states SET elapsedMs = :elapsedMs, pendingSwitch = :pendingSwitch WHERE screen = :screen")
    suspend fun saveTimer(screen: Screen, elapsedMs: Long, pendingSwitch: Boolean)
}
