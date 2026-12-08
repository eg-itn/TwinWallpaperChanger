package com.digino.twinwallpaperchanger.data.repo

import com.digino.twinwallpaperchanger.data.Clock
import com.digino.twinwallpaperchanger.data.db.AppDatabase
import com.digino.twinwallpaperchanger.data.db.ImageCropEntity
import com.digino.twinwallpaperchanger.domain.CropMath
import com.digino.twinwallpaperchanger.domain.model.CropRect
import com.digino.twinwallpaperchanger.domain.model.Screen

/**
 * 표시 범위 저장(plan.md §1.4, §6.5). 키는 (이미지, 화면 종류)라서 같은 화면 종류의 앨범끼리 공유된다.
 * 저장할 값이 기본 크롭과 같으면 행을 지운다(행 없음 = 중앙 기본값).
 */
class CropRepository(db: AppDatabase, private val clock: Clock) {
    private val cropDao = db.cropDao()

    suspend fun get(imageId: Long, screen: Screen): CropRect? =
        cropDao.get(imageId, screen)?.let { CropRect(it.cropLeft, it.cropTop, it.cropRight, it.cropBottom) }

    suspend fun save(imageId: Long, screen: Screen, rect: CropRect, imageWidth: Int, imageHeight: Int, screenAspect: Float) {
        val default = CropMath.defaultCrop(imageWidth, imageHeight, screenAspect)
        if (CropMath.isSame(rect, default)) {
            cropDao.delete(imageId, screen)
        } else {
            cropDao.upsert(
                ImageCropEntity(imageId, screen, rect.left, rect.top, rect.right, rect.bottom, updatedAt = clock.now()),
            )
        }
    }
}
