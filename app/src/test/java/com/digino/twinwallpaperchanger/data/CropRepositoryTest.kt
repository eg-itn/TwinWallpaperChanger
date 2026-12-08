package com.digino.twinwallpaperchanger.data

import com.digino.twinwallpaperchanger.data.repo.AlbumRepository
import com.digino.twinwallpaperchanger.data.repo.CropRepository
import com.digino.twinwallpaperchanger.domain.CropMath
import com.digino.twinwallpaperchanger.domain.model.CropRect
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CropRepositoryTest : DbTestBase() {
    private lateinit var albums: AlbumRepository
    private lateinit var crops: CropRepository
    private val outerAspect = 1080f / 2520f
    private val innerAspect = 2256f / 2504f

    @Before
    fun setUpRepos() {
        albums = AlbumRepository(db, clock)
        crops = CropRepository(db, clock)
    }

    @Test
    fun `기본 크롭과 같으면 저장하지 않고 행을 지운다`() = runTest {
        val image = insertImage(1) // 100×200
        val zoomed = CropMath.zoom(CropMath.defaultCrop(100, 200, outerAspect), 2f, 0.5f, 0.5f, 100, 200, outerAspect)
        crops.save(image, Screen.OUTER, zoomed, 100, 200, outerAspect)
        assertEquals(zoomed, crops.get(image, Screen.OUTER))

        crops.save(image, Screen.OUTER, CropMath.defaultCrop(100, 200, outerAspect), 100, 200, outerAspect)
        assertNull(crops.get(image, Screen.OUTER))
    }

    @Test
    fun `같은 화면 종류의 앨범끼리는 공유하고 다른 화면 종류와는 따로다`() = runTest {
        val image = insertImage(1)
        val outerA = albums.createAlbum(Screen.OUTER, "a")
        val outerB = albums.createAlbum(Screen.OUTER, "b")
        val inner = albums.createAlbum(Screen.INNER, "inner")
        listOf(outerA, outerB, inner).forEach { albums.addImages(it, listOf(image)) }

        val rect = CropRect(0.1f, 0.2f, 0.4f, 0.55f)
        crops.save(image, Screen.OUTER, rect, 100, 200, outerAspect)

        assertEquals(rect, albums.observeItems(outerA).first().single().crop)
        assertEquals(rect, albums.observeItems(outerB).first().single().crop)
        assertNull(albums.observeItems(inner).first().single().crop)

        val innerRect = CropMath.zoom(CropMath.defaultCrop(100, 200, innerAspect), 1.5f, 0.5f, 0.5f, 100, 200, innerAspect)
        crops.save(image, Screen.INNER, innerRect, 100, 200, innerAspect)
        assertEquals(innerRect, albums.observeItems(inner).first().single().crop)
        assertEquals(rect, albums.observeItems(outerA).first().single().crop)
    }

    @Test
    fun `앨범 카드 표지에도 그 화면 종류의 크롭이 붙는다`() = runTest {
        val image = insertImage(1)
        val album = albums.createAlbum(Screen.OUTER, "a")
        albums.addImages(album, listOf(image))
        val rect = CropRect(0.1f, 0.2f, 0.4f, 0.55f)
        crops.save(image, Screen.OUTER, rect, 100, 200, outerAspect)

        val summary = albums.observeAlbums(Screen.OUTER).first().single()
        assertEquals(1L, summary.coverMediaId)
        assertEquals(rect, summary.coverCrop)
        assertEquals(100, summary.coverWidth)
    }
}
