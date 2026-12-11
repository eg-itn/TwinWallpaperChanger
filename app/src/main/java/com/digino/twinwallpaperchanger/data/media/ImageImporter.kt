package com.digino.twinwallpaperchanger.data.media

import androidx.room.withTransaction
import com.digino.twinwallpaperchanger.data.Clock
import com.digino.twinwallpaperchanger.data.db.AppDatabase
import com.digino.twinwallpaperchanger.data.db.ImageEntity

data class ImportResult(
    /** 고른 순서대로의 이미지 ID(중복 제거). 앨범에 추가할 때 쓴다. */
    val imageIds: List<Long>,
    /** 가져오지 못한 Picker URI. */
    val failedUris: List<String>,
)

/**
 * Photo Picker로 고른 사진을 이미지 행으로 만든다(plan.md §1.3).
 * Picker URI 끝의 번호가 MediaStore `_ID`와 같다는 것을 이용한다(Phase 0에서 확인).
 * 같은 MediaStore ID는 기존 행을 재사용하고 메타데이터만 갱신한다.
 */
class ImageImporter(
    private val db: AppDatabase,
    private val source: MediaSource,
    private val clock: Clock,
) {
    private val imageDao = db.imageDao()
    private val cropDao = db.cropDao()

    suspend fun import(pickerUris: List<String>): ImportResult {
        val failed = mutableListOf<String>()
        val mediaIds = LinkedHashSet<Long>()
        for (uri in pickerUris) {
            val mediaId = mediaIdOf(uri)
            if (mediaId == null) failed += uri else mediaIds += mediaId
        }
        val metadata = source.query(mediaIds)
        val resolved = mediaIds.mapNotNull { id ->
            val meta = metadata[id]
            if (meta == null) {
                failed += pickerUris.first { mediaIdOf(it) == id }
                null
            } else {
                completed(meta)
            }
        }
        val imageIds = db.withTransaction { resolved.map { upsert(it) } }
        return ImportResult(imageIds, failed)
    }

    /**
     * 앨범 상세를 열 때 이름 변경과 삭제를 반영한다(plan.md §1.3).
     * MediaStore에 없으면 깨짐(missing)으로 표시하고, 다시 나타나면 되돌린다.
     */
    suspend fun refresh(images: List<ImageEntity>) {
        if (images.isEmpty()) return
        val metadata = source.query(images.map { it.mediaId })
        db.withTransaction {
            for (image in images) {
                val meta = metadata[image.mediaId]
                if (meta == null) {
                    if (!image.missing) imageDao.setMissing(image.id, true)
                } else {
                    update(image, withMetadata(image, meta))
                }
            }
        }
    }

    private suspend fun completed(meta: MediaMetadata): MediaMetadata {
        var result = meta
        if (result.rawWidth <= 0 || result.rawHeight <= 0) {
            source.decodeBounds(meta.mediaId)?.let { (w, h) -> result = result.copy(rawWidth = w, rawHeight = h) }
        }
        if (result.dateTaken == null) {
            result = result.copy(dateTaken = source.readExifDateTaken(meta.mediaId))
        }
        return result
    }

    private suspend fun upsert(meta: MediaMetadata): Long {
        val existing = imageDao.findByMediaId(meta.mediaId)
        return if (existing != null) {
            update(existing, withMetadata(existing, meta))
            existing.id
        } else {
            imageDao.insert(withMetadata(newImage(meta), meta))
        }
    }

    /**
     * 기존 행을 갱신한다. 크기(회전 반영 후)가 바뀌었으면 원본이 편집됐거나 MediaStore ID가 다른 사진에 다시 쓰인 것이므로
     * 기억한 크롭이 맞지 않는다. 크롭을 지워 기본값으로 돌린다(plan-memory-crop.md §2).
     */
    private suspend fun update(existing: ImageEntity, updated: ImageEntity) {
        if (updated == existing) return
        val known = existing.width > 0 && existing.height > 0
        if (known && (updated.width != existing.width || updated.height != existing.height)) cropDao.deleteAll(existing.id)
        imageDao.update(updated)
    }

    private fun newImage(meta: MediaMetadata) = ImageEntity(
        mediaId = meta.mediaId,
        displayName = meta.displayName,
        relativePath = meta.relativePath,
        mimeType = meta.mimeType,
        sizeBytes = meta.sizeBytes,
        width = 0,
        height = 0,
        orientation = 0,
        dateTaken = meta.dateTaken,
        importedAt = clock.now(),
    )

    private fun withMetadata(image: ImageEntity, meta: MediaMetadata): ImageEntity {
        val rotated = meta.orientation == 90 || meta.orientation == 270
        // MediaStore에 크기가 없으면(0) 알고 있던 크기를 그대로 둔다. 새로 고침은 원본을 열어 크기를 읽지 않는다.
        val width = if (rotated) meta.rawHeight else meta.rawWidth
        val height = if (rotated) meta.rawWidth else meta.rawHeight
        val sizeKnown = width > 0 && height > 0
        return image.copy(
            displayName = meta.displayName,
            relativePath = meta.relativePath,
            mimeType = meta.mimeType,
            sizeBytes = meta.sizeBytes,
            width = if (sizeKnown) width else image.width,
            height = if (sizeKnown) height else image.height,
            orientation = meta.orientation,
            dateTaken = meta.dateTaken ?: image.dateTaken,
            missing = false,
        )
    }

    companion object {
        /** `content://media/picker/0/.../media/15861` → 15861. 숫자가 아니면 null. */
        fun mediaIdOf(pickerUri: String): Long? =
            pickerUri.substringBefore('?').trimEnd('/').substringAfterLast('/').toLongOrNull()
    }
}
