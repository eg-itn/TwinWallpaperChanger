package com.digino.twinwallpaperchanger.data

import com.digino.twinwallpaperchanger.data.media.ImageImporter
import com.digino.twinwallpaperchanger.data.media.MediaMetadata
import com.digino.twinwallpaperchanger.data.media.MediaSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private class FakeMediaSource : MediaSource {
    val entries = HashMap<Long, MediaMetadata>()
    val exifDates = HashMap<Long, Long>()
    val bounds = HashMap<Long, Pair<Int, Int>>()

    override suspend fun query(mediaIds: Collection<Long>) = mediaIds.mapNotNull { entries[it] }.associateBy { it.mediaId }
    override suspend fun readExifDateTaken(mediaId: Long) = exifDates[mediaId]
    override suspend fun decodeBounds(mediaId: Long) = bounds[mediaId]

    fun add(id: Long, name: String = "IMG_$id.jpg", width: Int = 1080, height: Int = 2520, orientation: Int = 0, dateTaken: Long? = 5_000) {
        entries[id] = MediaMetadata(id, name, "DCIM/Screenshots/", "image/jpeg", 1234, width, height, orientation, dateTaken)
    }
}

@RunWith(RobolectricTestRunner::class)
class ImageImporterTest : DbTestBase() {
    private lateinit var source: FakeMediaSource
    private lateinit var importer: ImageImporter

    @Before
    fun setUpImporter() {
        source = FakeMediaSource()
        importer = ImageImporter(db, source, clock)
    }

    private fun pickerUri(id: Long) = "content://media/picker/0/com.android.providers.media.photopicker/media/$id"

    @Test
    fun `Picker URI의 번호로 MediaStore를 조회해 원본 이름과 폴더를 저장한다`() = runTest {
        source.add(15861, name = "Screenshot_20261207_212001.jpg")

        val result = importer.import(listOf(pickerUri(15861)))

        val image = db.imageDao().get(result.imageIds.single())!!
        assertEquals(15861L, image.mediaId)
        assertEquals("Screenshot_20261207_212001.jpg", image.displayName)
        assertEquals("DCIM/Screenshots/", image.relativePath)
        assertEquals(1080, image.width)
        assertEquals(2520, image.height)
        assertTrue(result.failedUris.isEmpty())
    }

    @Test
    fun `90도 회전 이미지는 가로세로를 바꿔 저장한다`() = runTest {
        source.add(1, width = 4000, height = 3000, orientation = 90)
        val image = db.imageDao().get(importer.import(listOf(pickerUri(1))).imageIds.single())!!
        assertEquals(3000, image.width)
        assertEquals(4000, image.height)
        assertEquals(90, image.orientation)
    }

    @Test
    fun `같은 사진은 같은 행을 재사용하고 메타데이터만 갱신한다`() = runTest {
        source.add(7, name = "old.jpg")
        val first = importer.import(listOf(pickerUri(7), pickerUri(7))).imageIds
        assertEquals(1, first.size)

        source.add(7, name = "renamed.jpg")
        val second = importer.import(listOf(pickerUri(7))).imageIds

        assertEquals(first, second)
        assertEquals("renamed.jpg", db.imageDao().get(second.single())!!.displayName)
    }

    @Test
    fun `숫자가 아닌 URI와 MediaStore에 없는 사진은 실패로 돌려준다`() = runTest {
        source.add(1)
        val result = importer.import(listOf("content://weird/abc", pickerUri(1), pickerUri(999)))
        assertEquals(1, result.imageIds.size)
        assertEquals(listOf("content://weird/abc", pickerUri(999)), result.failedUris)
    }

    @Test
    fun `MediaStore에 크기나 촬영일이 없으면 헤더와 EXIF에서 읽는다`() = runTest {
        source.add(3, width = 0, height = 0, dateTaken = null)
        source.bounds[3] = 800 to 600
        source.exifDates[3] = 42L

        val image = db.imageDao().get(importer.import(listOf(pickerUri(3))).imageIds.single())!!

        assertEquals(800, image.width)
        assertEquals(600, image.height)
        assertEquals(42L, image.dateTaken)
    }

    @Test
    fun `새로 고칠 때 사라진 사진은 깨짐으로, 다시 나타나면 되돌린다`() = runTest {
        source.add(5)
        val id = importer.import(listOf(pickerUri(5))).imageIds.single()

        source.entries.remove(5)
        importer.refresh(listOf(db.imageDao().get(id)!!))
        assertTrue(db.imageDao().get(id)!!.missing)

        source.add(5, name = "back.jpg")
        importer.refresh(listOf(db.imageDao().get(id)!!))
        val image = db.imageDao().get(id)!!
        assertFalse(image.missing)
        assertEquals("back.jpg", image.displayName)
    }

    @Test
    fun `mediaIdOf는 Picker URI 끝의 번호를 꺼낸다`() {
        assertEquals(15861L, ImageImporter.mediaIdOf(pickerUri(15861)))
        assertEquals(12L, ImageImporter.mediaIdOf("content://media/picker_get_content/0/x/media/12?foo=1"))
        assertNull(ImageImporter.mediaIdOf("content://media/picker/0/x/media/abc"))
    }
}
