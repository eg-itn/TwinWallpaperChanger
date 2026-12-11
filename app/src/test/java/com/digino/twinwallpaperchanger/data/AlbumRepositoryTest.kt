package com.digino.twinwallpaperchanger.data

import app.cash.turbine.test
import com.digino.twinwallpaperchanger.data.db.ImageCropEntity
import com.digino.twinwallpaperchanger.data.repo.AddImagesResult
import com.digino.twinwallpaperchanger.data.repo.AlbumRepository
import com.digino.twinwallpaperchanger.data.repo.CopyImagesResult
import com.digino.twinwallpaperchanger.data.repo.PlaybackController
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.domain.model.SortCriterion
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
    fun `다른 앨범에서 쓰지 않고 크롭도 없는 이미지는 지운다`() = runTest {
        val first = albums.createAlbum(Screen.OUTER, "first")
        val second = albums.createAlbum(Screen.OUTER, "second")
        val (shared, only) = listOf(insertImage(1), insertImage(2))
        albums.addImages(first, listOf(shared, only))
        albums.addImages(second, listOf(shared))

        albums.removeImage(first, only)
        albums.removeImage(first, shared)

        assertNull(db.imageDao().get(only))
        assertNotNull(db.imageDao().get(shared))
    }

    // --- 크롭 기억(plan-memory-crop.md) ---

    @Test
    fun `크롭이 있는 이미지는 모든 앨범에서 빼도 이미지와 크롭을 남긴다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "home")
        val (outerCropped, innerCropped) = listOf(insertImage(1), insertImage(2))
        albums.addImages(album, listOf(outerCropped, innerCropped))
        val outerCrop = ImageCropEntity(outerCropped, Screen.OUTER, 0.1f, 0.2f, 0.6f, 0.9f, 0)
        db.cropDao().upsert(outerCrop)
        db.cropDao().upsert(ImageCropEntity(innerCropped, Screen.INNER, 0f, 0f, 0.5f, 0.5f, 0))

        albums.removeImages(album, listOf(outerCropped, innerCropped))

        assertNotNull(db.imageDao().get(outerCropped))
        assertNotNull(db.imageDao().get(innerCropped))
        assertEquals(outerCrop, db.cropDao().get(outerCropped, Screen.OUTER))
        assertNotNull(db.cropDao().get(innerCropped, Screen.INNER))
    }

    @Test
    fun `앨범을 지워도 크롭이 있는 이미지는 남고 크롭이 없는 이미지는 지운다`() = runTest {
        val album = albums.createAlbum(Screen.INNER, "inner")
        val (cropped, plain) = listOf(insertImage(1), insertImage(2))
        albums.addImages(album, listOf(cropped, plain))
        db.cropDao().upsert(ImageCropEntity(cropped, Screen.INNER, 0f, 0f, 0.5f, 0.5f, 0))

        albums.deleteAlbum(album)

        assertNotNull(db.imageDao().get(cropped))
        assertNotNull(db.cropDao().get(cropped, Screen.INNER))
        assertNull(db.imageDao().get(plain))
    }

    // --- 여러 장 빼기(plan-seldel.md) ---

    @Test
    fun `여러 장을 빼면 순서를 빈칸 없이 다시 매기고 뺀 개수를 돌려준다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "home")
        val other = albums.createAlbum(Screen.OUTER, "other")
        val (a, b, c, d, e) = listOf(insertImage(1), insertImage(2), insertImage(3), insertImage(4), insertImage(5))
        albums.addImages(album, listOf(a, b, c, d))
        albums.addImages(other, listOf(e))

        val removed = albums.removeImages(album, listOf(b, d, e, b)) // e는 이 앨범에 없다. 중복은 한 번만

        assertEquals(2, removed)
        assertEquals(listOf(a, c), albums.orderedImageIds(album))
        assertEquals(1, db.albumImageDao().maxPosition(album))
        assertEquals(listOf(e), albums.orderedImageIds(other))
    }

    @Test
    fun `표시 중인 앨범에서 현재 이미지를 포함해 빼면 다음 이미지로 옮기고 타이머를 초기화한다`() = runTest {
        val album = albums.createAlbum(Screen.INNER, "inner")
        val (a, b, c, d) = listOf(insertImage(1), insertImage(2), insertImage(3), insertImage(4))
        albums.addImages(album, listOf(a, b, c, d))
        playback.setImage(album, b)
        db.screenStateDao().saveTimer(Screen.INNER, elapsedMs = 5_000, pendingSwitch = true)

        albums.removeImages(album, listOf(b, c))

        assertEquals(d, db.albumDao().get(album)!!.currentImageId)
        val state = db.screenStateDao().get(Screen.INNER)!!
        assertEquals(0L, state.elapsedMs)
        assertFalse(state.pendingSwitch)
    }

    @Test
    fun `현재 이미지를 빼지 않으면 타이머를 그대로 둔다`() = runTest {
        val album = albums.createAlbum(Screen.INNER, "inner")
        val (a, b, c) = listOf(insertImage(1), insertImage(2), insertImage(3))
        albums.addImages(album, listOf(a, b, c))
        playback.setImage(album, a)
        db.screenStateDao().saveTimer(Screen.INNER, elapsedMs = 5_000, pendingSwitch = true)

        albums.removeImages(album, listOf(b, c))

        assertEquals(a, db.albumDao().get(album)!!.currentImageId)
        val state = db.screenStateDao().get(Screen.INNER)!!
        assertEquals(5_000L, state.elapsedMs)
        assertTrue(state.pendingSwitch)
    }

    @Test
    fun `모두 빼면 현재 이미지가 없고 다른 앨범에서 쓰지 않는 이미지는 지운다`() = runTest {
        val album = albums.createAlbum(Screen.OUTER, "home")
        val other = albums.createAlbum(Screen.OUTER, "other")
        val (shared, only) = listOf(insertImage(1), insertImage(2))
        albums.addImages(album, listOf(shared, only))
        albums.addImages(other, listOf(shared))
        playback.startAlbum(album)
        db.cropDao().upsert(ImageCropEntity(shared, Screen.OUTER, 0f, 0f, 1f, 1f, 0))

        assertEquals(2, albums.removeImages(album, listOf(shared, only)))

        assertNull(db.albumDao().get(album)!!.currentImageId)
        assertEquals(emptyList<Long>(), albums.orderedImageIds(album))
        assertNull(db.imageDao().get(only))
        assertNotNull(db.imageDao().get(shared))
        assertNotNull(db.cropDao().get(shared, Screen.OUTER))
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

    // --- 앨범 순서(plan-1.1.0.md §4) ---

    private suspend fun outerOrder() = albums.observeAlbums(Screen.OUTER).first().map { it.id }

    private suspend fun innerOrder() = albums.observeAlbums(Screen.INNER).first().map { it.id }

    @Test
    fun `새 앨범은 그 화면 종류의 끝에 붙는다`() = runTest {
        val a = albums.createAlbum(Screen.OUTER, "a")
        val inner = albums.createAlbum(Screen.INNER, "inner")
        val b = albums.createAlbum(Screen.OUTER, "b")
        albums.reorderAlbums(Screen.OUTER, listOf(b, a))
        val c = albums.createAlbum(Screen.OUTER, "c")

        assertEquals(listOf(b, a, c), outerOrder())
        assertEquals(listOf(0, 1, 2), listOf(b, a, c).map { db.albumDao().get(it)!!.position })
        assertEquals(0, db.albumDao().get(inner)!!.position)
    }

    @Test
    fun `앨범 순서 바꾸기는 그 화면 종류 안에서만 적용된다`() = runTest {
        val a = albums.createAlbum(Screen.OUTER, "a")
        val b = albums.createAlbum(Screen.OUTER, "b")
        val c = albums.createAlbum(Screen.OUTER, "c")
        val x = albums.createAlbum(Screen.INNER, "x")
        val y = albums.createAlbum(Screen.INNER, "y")

        albums.reorderAlbums(Screen.OUTER, listOf(c, a, b))

        assertEquals(listOf(c, a, b), outerOrder())
        assertEquals(listOf(x, y), innerOrder())
    }

    @Test
    fun `앨범 순서 바꾸기는 그 화면 종류의 앨범 전체가 아니면 거부한다`() = runTest {
        val a = albums.createAlbum(Screen.OUTER, "a")
        val b = albums.createAlbum(Screen.OUTER, "b")
        val inner = albums.createAlbum(Screen.INNER, "inner")

        for (wrong in listOf(listOf(b), listOf(b, a, a), listOf(b, inner))) {
            try {
                albums.reorderAlbums(Screen.OUTER, wrong)
                fail("거부해야 한다: $wrong")
            } catch (e: IllegalArgumentException) {
                // 예상
            }
        }
        assertEquals(listOf(a, b), outerOrder())
    }

    @Test
    fun `앨범을 지우면 남은 앨범의 순서를 유지하고 빈칸 없이 다시 매긴다`() = runTest {
        val a = albums.createAlbum(Screen.OUTER, "a")
        val b = albums.createAlbum(Screen.OUTER, "b")
        val c = albums.createAlbum(Screen.OUTER, "c")
        albums.reorderAlbums(Screen.OUTER, listOf(c, b, a))

        albums.deleteAlbum(b)

        assertEquals(listOf(c, a), outerOrder())
        assertEquals(listOf(0, 1), listOf(c, a).map { db.albumDao().get(it)!!.position })
    }

    // --- 다른 앨범으로 보내기(plan-1.1.0.md §3) ---

    @Test
    fun `보내기는 원래 앨범 순서대로 끝에 붙이고 중복과 깨진 이미지는 건너뛰며 원래 앨범은 그대로다`() = runTest {
        val source = albums.createAlbum(Screen.OUTER, "src")
        val target = albums.createAlbum(Screen.OUTER, "dst")
        val (a, b, c, d) = listOf(insertImage(1), insertImage(2), insertImage(3), insertImage(4, missing = true))
        albums.addImages(source, listOf(a, b, c, d))
        albums.addImages(target, listOf(b))
        playback.setImage(source, c)

        val result = albums.copyImages(source, target, listOf(d, c, b, a)) // 선택 순서는 무시

        assertEquals(CopyImagesResult(added = 2, skippedDuplicates = 1, skippedMissing = 1), result)
        assertEquals(listOf(b, a, c), albums.orderedImageIds(target))
        assertEquals(listOf(a, b, c, d), albums.orderedImageIds(source))
        assertEquals(c, db.albumDao().get(source)!!.currentImageId)
    }

    @Test
    fun `빈 앨범으로 보내면 첫 이미지가 현재 이미지가 되고 활성 앨범이면 현재 이미지와 타이머가 그대로다`() = runTest {
        val source = albums.createAlbum(Screen.OUTER, "src")
        val empty = albums.createAlbum(Screen.INNER, "empty")
        val active = albums.createAlbum(Screen.INNER, "active")
        val (a, b, c) = listOf(insertImage(1), insertImage(2), insertImage(3))
        albums.addImages(source, listOf(a, b))
        albums.addImages(active, listOf(c))
        playback.startAlbum(active)
        db.screenStateDao().saveTimer(Screen.INNER, 30_000, false)

        albums.copyImages(source, empty, listOf(b, a))
        albums.copyImages(source, active, listOf(a))

        assertEquals(a, db.albumDao().get(empty)!!.currentImageId)
        assertEquals(c, db.albumDao().get(active)!!.currentImageId)
        assertEquals(listOf(c, a), albums.orderedImageIds(active))
        assertEquals(30_000L, db.screenStateDao().get(Screen.INNER)!!.elapsedMs)
    }

    @Test
    fun `다른 화면 종류로 보내도 크롭은 옮기지 않는다`() = runTest {
        val source = albums.createAlbum(Screen.OUTER, "src")
        val target = albums.createAlbum(Screen.INNER, "dst")
        val a = insertImage(1)
        albums.addImages(source, listOf(a))
        db.cropDao().upsert(ImageCropEntity(a, Screen.OUTER, 0.1f, 0.1f, 0.5f, 0.9f, 0))

        albums.copyImages(source, target, listOf(a))

        assertNotNull(db.cropDao().get(a, Screen.OUTER))
        assertNull(db.cropDao().get(a, Screen.INNER))
    }

    @Test
    fun `같은 앨범이나 없는 앨범으로는 보내지 않고 새 앨범을 만들어 보낼 수 있다`() = runTest {
        val source = albums.createAlbum(Screen.OUTER, "src")
        val (a, b) = listOf(insertImage(1), insertImage(2))
        albums.addImages(source, listOf(a, b))

        assertEquals(CopyImagesResult(0, 0, 0), albums.copyImages(source, source, listOf(a)))
        assertEquals(CopyImagesResult(0, 0, 0), albums.copyImages(source, 999, listOf(a)))

        val (created, result) = albums.createAlbumAndCopy(Screen.INNER, " new ", source, listOf(b, a))
        assertEquals(CopyImagesResult(2, 0, 0), result)
        val entity = db.albumDao().get(created)!!
        assertEquals("new", entity.name)
        assertEquals(Screen.INNER, entity.screen)
        assertEquals(listOf(a, b), albums.orderedImageIds(created))
    }
}
