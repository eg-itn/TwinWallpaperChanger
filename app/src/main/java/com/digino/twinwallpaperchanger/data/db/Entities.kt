package com.digino.twinwallpaperchanger.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.digino.twinwallpaperchanger.domain.model.Screen

/** plan.md §4.1 */
@Entity(
    tableName = "albums",
    indices = [Index("screen"), Index("currentImageId")],
    foreignKeys = [
        ForeignKey(
            entity = ImageEntity::class,
            parentColumns = ["id"],
            childColumns = ["currentImageId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
)
data class AlbumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val screen: Screen,
    val name: String,
    val createdAt: Long,
    /** 이 앨범에서 현재(또는 마지막으로) 표시한 이미지. 앨범을 바꿨다 돌아오면 여기서 이어서 재생한다. */
    val currentImageId: Long? = null,
    /** 앨범 탭에서의 순서. 화면 종류 안에서 0부터 빈칸 없이(plan-1.1.0.md §4.2). */
    @ColumnInfo(defaultValue = "0")
    val position: Int = 0,
)

@Entity(
    tableName = "images",
    indices = [Index(value = ["mediaId"], unique = true)],
)
data class ImageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** MediaStore `_ID`. 동일 이미지 판별에 쓰고, URI는 이 값으로 만든다(plan.md §1.3). */
    val mediaId: Long,
    val displayName: String,
    val relativePath: String?,
    val mimeType: String,
    val sizeBytes: Long?,
    /** 회전 반영 후 크기. */
    val width: Int,
    val height: Int,
    /** 0 / 90 / 180 / 270. */
    val orientation: Int,
    val dateTaken: Long?,
    val importedAt: Long,
    /** 원본을 찾거나 열 수 없음. 다시 열리면 false. */
    val missing: Boolean = false,
)

@Entity(
    tableName = "album_images",
    primaryKeys = ["albumId", "imageId"],
    indices = [Index(value = ["albumId", "position"]), Index("imageId")],
    foreignKeys = [
        ForeignKey(
            entity = AlbumEntity::class,
            parentColumns = ["id"],
            childColumns = ["albumId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ImageEntity::class,
            parentColumns = ["id"],
            childColumns = ["imageId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class AlbumImageEntity(
    val albumId: Long,
    val imageId: Long,
    /** 앨범 내 순서(재생 순서). 0부터 빈칸 없이. */
    val position: Int,
    val addedAt: Long,
)

@Entity(
    tableName = "image_crops",
    primaryKeys = ["imageId", "screen"],
    foreignKeys = [
        ForeignKey(
            entity = ImageEntity::class,
            parentColumns = ["id"],
            childColumns = ["imageId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ImageCropEntity(
    val imageId: Long,
    val screen: Screen,
    val cropLeft: Float,
    val cropTop: Float,
    val cropRight: Float,
    val cropBottom: Float,
    /** 썸네일 캐시 키. */
    val updatedAt: Long,
)

@Entity(
    tableName = "screen_states",
    indices = [Index("activeAlbumId")],
    foreignKeys = [
        ForeignKey(
            entity = AlbumEntity::class,
            parentColumns = ["id"],
            childColumns = ["activeAlbumId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
)
data class ScreenStateEntity(
    @PrimaryKey val screen: Screen,
    val activeAlbumId: Long? = null,
    /** 현재 이미지로 바뀐 뒤 타이머가 실제로 돈 시간(plan.md §1.5). */
    val elapsedMs: Long = 0,
    /** 주기에 도달했지만 배경이 가려져 있어 대기 중. */
    val pendingSwitch: Boolean = false,
)
