package com.digino.twinwallpaperchanger.data.media

/** MediaStore에서 읽은 이미지 정보. 크기는 회전 반영 전 원본 그대로다. */
data class MediaMetadata(
    val mediaId: Long,
    val displayName: String,
    val relativePath: String?,
    val mimeType: String,
    val sizeBytes: Long?,
    val rawWidth: Int,
    val rawHeight: Int,
    val orientation: Int,
    val dateTaken: Long?,
)

/** MediaStore 접근을 감싼다. 가져오기 로직을 기기 없이 테스트하기 위한 경계다. */
interface MediaSource {
    /** 없는(지워진) ID는 결과에서 빠진다. */
    suspend fun query(mediaIds: Collection<Long>): Map<Long, MediaMetadata>

    /** MediaStore에 촬영일이 없을 때 EXIF `DateTimeOriginal`을 읽는다. */
    suspend fun readExifDateTaken(mediaId: Long): Long?

    /** MediaStore에 크기가 없을 때 이미지 헤더에서 읽는다(회전 반영 전). */
    suspend fun decodeBounds(mediaId: Long): Pair<Int, Int>?
}
