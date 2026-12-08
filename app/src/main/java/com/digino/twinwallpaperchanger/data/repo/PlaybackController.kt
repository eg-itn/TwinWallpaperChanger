package com.digino.twinwallpaperchanger.data.repo

import androidx.room.withTransaction
import com.digino.twinwallpaperchanger.data.db.AppDatabase
import com.digino.twinwallpaperchanger.data.db.ScreenStateEntity
import com.digino.twinwallpaperchanger.domain.PlaybackRules
import com.digino.twinwallpaperchanger.domain.PlaylistItem
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 화면별 재생 제어(plan.md §5.1). UI와 배경 엔진이 함께 쓰므로 호출을 [Mutex]로 직렬화하고,
 * 각 동작은 트랜잭션 하나로 처리한다. 이미지가 바뀌면 그 화면의 타이머를 초기화한다.
 */
class PlaybackController(private val db: AppDatabase) {
    private val mutex = Mutex()
    private val albumDao = db.albumDao()
    private val albumImageDao = db.albumImageDao()
    private val screenStateDao = db.screenStateDao()

    /** @return 새 현재 이미지 ID. 활성 앨범이 없거나 재생할 이미지가 없으면 null. */
    suspend fun next(screen: Screen): Long? = step(screen, direction = 1)

    suspend fun previous(screen: Screen): Long? = step(screen, direction = -1)

    /** 앨범 카드의 "시작". 이어서 재생하고, 현재 이미지가 없으면 첫 이미지부터. 빈 앨범이면 아무것도 하지 않는다. */
    suspend fun startAlbum(albumId: Long): Boolean = mutex.withLock {
        db.withTransaction {
            val album = albumDao.get(albumId) ?: return@withTransaction false
            val items = playlist(albumId)
            if (items.isEmpty()) return@withTransaction false
            if (items.none { it.imageId == album.currentImageId }) {
                albumDao.setCurrentImage(albumId, PlaybackRules.firstPlayable(items))
            }
            ensureState(album.screen)
            screenStateDao.setActiveAlbum(album.screen, albumId)
            screenStateDao.resetTimer(album.screen)
            true
        }
    }

    /** "배경으로 설정". 앨범을 활성화하고 이 이미지부터 앨범 순서대로 진행한다. */
    suspend fun setImage(albumId: Long, imageId: Long): Boolean = mutex.withLock {
        db.withTransaction {
            val album = albumDao.get(albumId) ?: return@withTransaction false
            if (playlist(albumId).none { it.imageId == imageId }) return@withTransaction false
            albumDao.setCurrentImage(albumId, imageId)
            ensureState(album.screen)
            screenStateDao.setActiveAlbum(album.screen, albumId)
            screenStateDao.resetTimer(album.screen)
            true
        }
    }

    private suspend fun step(screen: Screen, direction: Int): Long? = mutex.withLock {
        db.withTransaction {
            val albumId = ensureState(screen).activeAlbumId ?: return@withTransaction null
            val album = albumDao.get(albumId) ?: return@withTransaction null
            val target = PlaybackRules.step(playlist(albumId), album.currentImageId, direction)
            albumDao.setCurrentImage(albumId, target)
            screenStateDao.resetTimer(screen)
            target
        }
    }

    private suspend fun ensureState(screen: Screen): ScreenStateEntity {
        screenStateDao.insertIfAbsent(ScreenStateEntity(screen))
        return checkNotNull(screenStateDao.get(screen))
    }

    private suspend fun playlist(albumId: Long): List<PlaylistItem> =
        albumImageDao.playlist(albumId).map { PlaylistItem(it.imageId, it.missing) }
}
