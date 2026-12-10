package com.digino.twinwallpaperchanger.data.db

import androidx.room.Dao
import androidx.room.Query
import com.digino.twinwallpaperchanger.domain.model.CropRect
import com.digino.twinwallpaperchanger.domain.model.DisplaySpec
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.flow.Flow

data class DisplaySpecRow(
    val imageId: Long,
    val mediaId: Long,
    val width: Int,
    val height: Int,
    val orientation: Int,
    val missing: Boolean,
    val cropLeft: Float?,
    val cropTop: Float?,
    val cropRight: Float?,
    val cropBottom: Float?,
) {
    fun toSpec(): DisplaySpec {
        val crop = if (cropLeft != null && cropTop != null && cropRight != null && cropBottom != null) {
            CropRect(cropLeft, cropTop, cropRight, cropBottom)
        } else {
            null
        }
        return DisplaySpec(imageId, mediaId, width, height, orientation, crop, missing)
    }
}

data class ActiveAlbumRow(val albumId: Long, val currentImageId: Long?)

/** 배경 엔진이 쓰는 조회(plan.md §5.5, §1.5). */
@Dao
interface WallpaperDao {
    /** 화면의 활성 앨범에서 지금 표시할 이미지. 없으면 null(검은 화면). */
    @Query(
        """
        SELECT i.id AS imageId, i.mediaId, i.width, i.height, i.orientation, i.missing,
               c.cropLeft, c.cropTop, c.cropRight, c.cropBottom
        FROM screen_states s
        JOIN albums a ON a.id = s.activeAlbumId
        JOIN images i ON i.id = a.currentImageId
        LEFT JOIN image_crops c ON c.imageId = i.id AND c.screen = s.screen
        WHERE s.screen = :screen
        """,
    )
    fun observeCurrent(screen: Screen): Flow<DisplaySpecRow?>

    @Query(
        """
        SELECT i.id AS imageId, i.mediaId, i.width, i.height, i.orientation, i.missing,
               c.cropLeft, c.cropTop, c.cropRight, c.cropBottom
        FROM images i
        LEFT JOIN image_crops c ON c.imageId = i.id AND c.screen = :screen
        WHERE i.id = :imageId
        """,
    )
    suspend fun spec(imageId: Long, screen: Screen): DisplaySpecRow?

    /** 크롭 테이블이 바뀔 때마다 내보낸다. 값은 쓰지 않는다(미리 디코드한 다음 이미지를 새 크롭으로 다시 만들 때 쓴다). */
    @Query("SELECT COUNT(*) FROM image_crops")
    fun observeCropChanges(): Flow<Int>

    @Query(
        """
        SELECT a.id AS albumId, a.currentImageId
        FROM screen_states s JOIN albums a ON a.id = s.activeAlbumId
        WHERE s.screen = :screen
        """,
    )
    suspend fun activeAlbum(screen: Screen): ActiveAlbumRow?

    /**
     * 타이머 저장. 마지막으로 읽거나 쓴 값([expectedElapsedMs], [expectedPending])일 때만 바꾼다.
     * 그사이 재생 제어가 타이머를 초기화했으면 덮어쓰지 않는다(0행 갱신).
     */
    @Query(
        """
        UPDATE screen_states SET elapsedMs = :elapsedMs, pendingSwitch = :pendingSwitch
        WHERE screen = :screen AND elapsedMs = :expectedElapsedMs AND pendingSwitch = :expectedPending
        """,
    )
    suspend fun saveTimerIfUnchanged(
        screen: Screen,
        expectedElapsedMs: Long,
        expectedPending: Boolean,
        elapsedMs: Long,
        pendingSwitch: Boolean,
    ): Int
}
