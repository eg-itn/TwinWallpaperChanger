package com.digino.twinwallpaperchanger.data.media

import android.content.ContentResolver
import android.content.ContentUris
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** `READ_MEDIA_IMAGES` 권한으로 MediaStore를 직접 읽는다(plan.md §1.3). */
class MediaStoreSource(private val resolver: ContentResolver) : MediaSource {

    override suspend fun query(mediaIds: Collection<Long>): Map<Long, MediaMetadata> = withContext(Dispatchers.IO) {
        if (mediaIds.isEmpty()) return@withContext emptyMap()
        val result = HashMap<Long, MediaMetadata>()
        // SQLite 바인딩 변수 개수 제한을 피하려고 나눠서 조회한다.
        mediaIds.distinct().chunked(QUERY_CHUNK).forEach { chunk ->
            val selection = "${MediaStore.Images.Media._ID} IN (${chunk.joinToString(",") { "?" }})"
            val args = chunk.map { it.toString() }.toTypedArray()
            resolver.query(COLLECTION, PROJECTION, selection, args, null)?.use { cursor ->
                val id = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val name = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val path = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
                val mime = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val size = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val width = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val height = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                val orientation = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.ORIENTATION)
                val taken = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(id)
                    result[mediaId] = MediaMetadata(
                        mediaId = mediaId,
                        displayName = cursor.getString(name) ?: mediaId.toString(),
                        relativePath = cursor.getString(path),
                        mimeType = cursor.getString(mime) ?: "image/*",
                        sizeBytes = if (cursor.isNull(size)) null else cursor.getLong(size),
                        rawWidth = cursor.getInt(width),
                        rawHeight = cursor.getInt(height),
                        orientation = cursor.getInt(orientation),
                        dateTaken = if (cursor.isNull(taken)) null else cursor.getLong(taken).takeIf { it > 0 },
                    )
                }
            }
        }
        result
    }

    override suspend fun readExifDateTaken(mediaId: Long): Long? = withContext(Dispatchers.IO) {
        try {
            resolver.openInputStream(uriOf(mediaId))?.use { ExifInterface(it).dateTimeOriginal }
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        }
    }

    override suspend fun decodeBounds(mediaId: Long): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        try {
            resolver.openInputStream(uriOf(mediaId))?.use { stream ->
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(stream, null, options)
                if (options.outWidth > 0 && options.outHeight > 0) options.outWidth to options.outHeight else null
            }
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        }
    }

    companion object {
        private const val QUERY_CHUNK = 500
        private val COLLECTION: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        private val PROJECTION = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.ORIENTATION,
            MediaStore.Images.Media.DATE_TAKEN,
        )

        /** 앱이 이미지를 읽을 때 쓰는 URI. */
        fun uriOf(mediaId: Long): Uri = ContentUris.withAppendedId(COLLECTION, mediaId)
    }
}
