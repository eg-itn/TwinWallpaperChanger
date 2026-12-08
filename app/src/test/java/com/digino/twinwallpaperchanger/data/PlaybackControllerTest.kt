package com.digino.twinwallpaperchanger.data

import com.digino.twinwallpaperchanger.data.repo.AlbumRepository
import com.digino.twinwallpaperchanger.data.repo.PlaybackController
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.domain.model.SortCriterion
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlaybackControllerTest : DbTestBase() {
    private lateinit var albums: AlbumRepository
    private lateinit var playback: PlaybackController

    @Before
    fun setUpRepos() {
        albums = AlbumRepository(db, clock)
        playback = PlaybackController(db)
    }

    private suspend fun current(albumId: Long) = db.albumDao().get(albumId)!!.currentImageId

    @Test
    fun `활성 앨범이 없으면 넘기지 않는다`() = runTest {
        assertNull(playback.next(Screen.OUTER))
    }

    @Test
    fun `다음과 이전은 순환하고 타이머를 초기화한다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "home")
        val (a, b, c) = listOf(insertImage(1), insertImage(2), insertImage(3))
        albums.addImages(album, listOf(a, b, c))
        playback.startAlbum(album)

        db.screenStateDao().saveTimer(Screen.OUTER, elapsedMs = 30_000, pendingSwitch = true)
        assertEquals(b, playback.next(Screen.OUTER))
        val state = db.screenStateDao().get(Screen.OUTER)!!
        assertEquals(0L, state.elapsedMs)
        assertFalse(state.pendingSwitch)

        assertEquals(c, playback.next(Screen.OUTER))
        assertEquals(a, playback.next(Screen.OUTER))
        assertEquals(c, playback.previous(Screen.OUTER))
    }

    @Test
    fun `깨진 이미지는 건너뛴다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "home")
        val a = insertImage(1)
        val broken = insertImage(2, missing = true)
        val c = insertImage(3)
        albums.addImages(album, listOf(a, broken, c))
        playback.startAlbum(album)

        assertEquals(c, playback.next(Screen.OUTER))
    }

    @Test
    fun `빈 앨범은 시작하지 않는다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "empty")
        assertFalse(playback.startAlbum(album))
        assertNull(db.screenStateDao().get(Screen.OUTER)?.activeAlbumId)
    }

    @Test
    fun `앨범을 바꿨다 돌아오면 이어서 재생한다`() = runTest {
        val first = albums.createAlbum(Screen.INNER, "first")
        val second = albums.createAlbum(Screen.INNER, "second")
        val (a, b) = listOf(insertImage(1), insertImage(2))
        albums.addImages(first, listOf(a, b))
        albums.addImages(second, listOf(insertImage(3)))

        playback.startAlbum(first)
        playback.next(Screen.INNER)
        playback.startAlbum(second)
        assertTrue(playback.startAlbum(first))

        assertEquals(first, db.screenStateDao().get(Screen.INNER)!!.activeAlbumId)
        assertEquals(b, current(first))
    }

    @Test
    fun `배경으로 설정하면 앨범을 활성화하고 그 이미지부터 진행한다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "home")
        val (a, b, c) = listOf(insertImage(1), insertImage(2), insertImage(3))
        albums.addImages(album, listOf(a, b, c))

        assertTrue(playback.setImage(album, b))
        assertEquals(album, db.screenStateDao().get(Screen.OUTER)!!.activeAlbumId)
        assertEquals(c, playback.next(Screen.OUTER))
    }

    @Test
    fun `다른 앨범의 이미지로는 설정하지 않는다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "home")
        albums.addImages(album, listOf(insertImage(1)))
        assertFalse(playback.setImage(album, insertImage(2)))
    }

    @Test
    fun `정렬해도 표시 중인 이미지는 그대로다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "home")
        val b = insertImage(1, name = "b.jpg")
        val a = insertImage(2, name = "a.jpg")
        albums.addImages(album, listOf(b, a))
        playback.startAlbum(album)
        assertEquals(b, current(album))

        albums.sort(album, SortCriterion.NAME, ascending = true)

        assertEquals(b, current(album))
        assertEquals(a, playback.next(Screen.OUTER)) // 정렬 후 순서(a, b)에서 b 다음은 a
    }
}
