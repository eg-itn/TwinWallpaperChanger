package com.digino.twinwallpaperchanger.data

import app.cash.turbine.test
import com.digino.twinwallpaperchanger.data.db.ImageCropEntity
import com.digino.twinwallpaperchanger.data.repo.AddImagesResult
import com.digino.twinwallpaperchanger.data.repo.AlbumRepository
import com.digino.twinwallpaperchanger.data.repo.PlaybackController
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.domain.model.SortCriterion
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlbumRepositoryTest : DbTestBase() {
    private lateinit var albums: AlbumRepository
    private lateinit var playback: PlaybackController

    @Before
    fun setUpRepos() {
        albums = AlbumRepository(db, clock)
        playback = PlaybackController(db)
    }

    @Test
    fun `이미지 추가는 끝에 붙이고 중복은 건너뛰며 빈 앨범이면 첫 이미지를 현재로 둔다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "  home  ")
        val (a, b, c) = listOf(insertImage(1), insertImage(2), insertImage(3))

        assertEquals(AddImagesResult(added = 2, skippedDuplicates = 0), albums.addImages(album, listOf(a, b)))
        assertEquals(AddImagesResult(added = 1, skippedDuplicates = 1), albums.addImages(album, listOf(b, c)))

        assertEquals(listOf(a, b, c), albums.orderedImageIds(album))
        val entity = db.albumDao().get(album)!!
        assertEquals("home", entity.name)
        assertEquals(a, entity.currentImageId)
    }

    @Test
    fun `현재 이미지를 빼면 다음 이미지가 현재가 되고 순서는 빈칸 없이 다시 매긴다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "home")
        val (a, b, c) = listOf(insertImage(1), insertImage(2), insertImage(3))
        albums.addImages(album, listOf(a, b, c))
        playback.setImage(album, b)

        albums.removeImage(album, b)

        assertEquals(c, db.albumDao().get(album)!!.currentImageId)
        assertEquals(listOf(a, c), albums.orderedImageIds(album))
        assertEquals(1, db.albumImageDao().maxPosition(album))
    }

    @Test
    fun `표시 중인 이미지를 빼면 그 화면의 타이머를 초기화한다`() = runTest {
        val album = albums.createAlbum(Screen.INNER, "inner")
        val (a, b) = listOf(insertImage(1), insertImage(2))
        albums.addImages(album, listOf(a, b))
        playback.startAlbum(album)
        db.screenStateDao().saveTimer(Screen.INNER, elapsedMs = 5_000, pendingSwitch = true)

        albums.removeImage(album, a)

        val state = db.screenStateDao().get(Screen.INNER)!!
        assertEquals(0L, state.elapsedMs)
        assertFalse(state.pendingSwitch)
    }

    @Test
    fun `다른 앨범에서 쓰지 않는 이미지는 지우고 크롭도 함께 지운다`() = runTest {
        val first = albums.createAlbum(Screen.OUTER, "first")
        val second = albums.createAlbum(Screen.OUTER, "second")
        val (shared, only) = listOf(insertImage(1), insertImage(2))
        albums.addImages(first, listOf(shared, only))
        albums.addImages(second, listOf(shared))
        db.cropDao().upsert(ImageCropEntity(only, Screen.OUTER, 0f, 0f, 1f, 1f, 0))

        albums.removeImage(first, only)
        albums.removeImage(first, shared)

        assertNull(db.imageDao().get(only))
        assertNull(db.cropDao().get(only, Screen.OUTER))
        assertNotNull(db.imageDao().get(shared))
    }

    @Test
    fun `활성 앨범을 지우면 그 화면은 빈 상태가 된다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "home")
        albums.addImages(album, listOf(insertImage(1)))
        playback.startAlbum(album)

        albums.deleteAlbum(album)

        assertNull(db.screenStateDao().get(Screen.OUTER)!!.activeAlbumId)
        assertNull(db.albumDao().get(album))
    }

    @Test
    fun `정렬은 순서를 다시 쓰고 이전 순서로 실행 취소할 수 있다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "home")
        val b = insertImage(1, name = "b.jpg")
        val c = insertImage(2, name = "c.jpg")
        val a = insertImage(3, name = "a.jpg")
        albums.addImages(album, listOf(b, c, a))

        val previous = albums.sort(album, SortCriterion.NAME, ascending = true)

        assertEquals(listOf(a, b, c), albums.orderedImageIds(album))
        albums.reorder(album, previous)
        assertEquals(listOf(b, c, a), albums.orderedImageIds(album))
    }

    @Test
    fun `앨범 목록 요약에 장수와 표시 중 여부가 나온다`() = runTest {
        val active = albums.createAlbum(Screen.OUTER, "active")
        val idle = albums.createAlbum(Screen.OUTER, "idle")
        albums.createAlbum(Screen.INNER, "inner")
        albums.addImages(active, listOf(insertImage(1), insertImage(2)))
        playback.startAlbum(active)

        albums.observeAlbums(Screen.OUTER).test {
            val summaries = awaitItem()
            assertEquals(listOf(active, idle), summaries.map { it.id })
            assertEquals(2, summaries[0].imageCount)
            assertTrue(summaries[0].isActive)
            assertEquals(0, summaries[1].imageCount)
            assertFalse(summaries[1].isActive)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
