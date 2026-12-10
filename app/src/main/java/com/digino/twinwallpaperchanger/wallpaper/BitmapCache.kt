package com.digino.twinwallpaperchanger.wallpaper

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import com.digino.twinwallpaperchanger.data.media.MediaStoreSource
import com.digino.twinwallpaperchanger.domain.CropMath
import com.digino.twinwallpaperchanger.domain.model.CropRect
import com.digino.twinwallpaperchanger.domain.model.DisplaySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/** 디코드 결과. 원본이 없을 때와 권한이 없을 때를 구분한다(권한 문제로 깨짐 표시를 하지 않기 위해). */
sealed interface DecodeResult {
    data class Success(val bitmap: Bitmap) : DecodeResult
    data object Missing : DecodeResult
    data object NoPermission : DecodeResult
}

/**
 * 배경용 비트맵 디코드와 캐시(plan.md §5.5). 엔진은 접거나 펼 때마다 새로 만들어지므로 서비스 수준에 둔다.
 * 크롭 영역만 화면 크기 이상으로 디코드한다(BitmapRegionDecoder, 지원하지 않는 포맷은 ImageDecoder).
 */
class BitmapCache(private val resolver: ContentResolver) {

    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    fun peek(spec: DisplaySpec, width: Int, height: Int): Bitmap? = cache.get(key(spec, width, height))

    /** [width]×[height] 표면에 그릴 비트맵. 크롭을 적용했고 회전도 반영했다. */
    suspend fun load(spec: DisplaySpec, width: Int, height: Int): DecodeResult {
        require(width > 0 && height > 0)
        val key = key(spec, width, height)
        cache.get(key)?.let { return DecodeResult.Success(it) }
        val start = SystemClock.elapsedRealtime()
        val result = withContext(Dispatchers.Default) { decode(spec, width, height) }
        val elapsed = SystemClock.elapsedRealtime() - start
        if (result is DecodeResult.Success) {
            cache.put(key, result.bitmap)
            // 성능 측정(plan.md §9 Phase 6): 디코드 시간과 결과 크기, 캐시 사용량
            Log.i(
                TAG,
                "decode media=${spec.mediaId} image=${spec.width}x${spec.height} surface=${width}x$height " +
                    "-> ${result.bitmap.width}x${result.bitmap.height} ${result.bitmap.allocationByteCount / 1024}KB " +
                    "in ${elapsed}ms, cache=${cache.size() / 1024}KB/${MAX_CACHE_BYTES / 1024}KB",
            )
        } else {
            Log.w(TAG, "decode failed media=${spec.mediaId}: $result in ${elapsed}ms")
        }
        return result
    }

    private fun decode(spec: DisplaySpec, width: Int, height: Int): DecodeResult {
        val crop = CropMath.resolve(spec.crop, spec.width, spec.height, width.toFloat() / height)
        val uri = MediaStoreSource.uriOf(spec.mediaId)
        return try {
            val bitmap = decodeRegion(spec, crop, width, height, uri) ?: decodeWithImageDecoder(spec, crop, width, height, uri)
            if (bitmap == null) DecodeResult.Missing else DecodeResult.Success(bitmap)
        } catch (e: SecurityException) {
            DecodeResult.NoPermission
        } catch (e: FileNotFoundException) {
            DecodeResult.Missing
        } catch (e: IOException) {
            DecodeResult.Missing
        } catch (e: IllegalArgumentException) {
            DecodeResult.Missing
        }
    }

    /** 원본 좌표의 크롭 영역만 디코드하고 회전을 적용한다. 지원하지 않는 포맷이면 null. */
    private fun decodeRegion(
        spec: DisplaySpec,
        crop: CropRect,
        width: Int,
        height: Int,
        uri: Uri,
    ): Bitmap? {
        val raw = CropMath.toRawRect(crop, spec.width, spec.height, spec.orientation)
        if (raw.width <= 0 || raw.height <= 0) return null
        val sideways = spec.orientation == 90 || spec.orientation == 270
        val targetRawWidth = if (sideways) height else width
        val targetRawHeight = if (sideways) width else height
        val descriptor = resolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException(uri.toString())
        val region = descriptor.use { fd ->
            val decoder = try {
                BitmapRegionDecoder.newInstance(fd)
            } catch (e: IOException) {
                return null // 지원하지 않는 포맷
            }
            try {
                val options = BitmapFactory.Options().apply {
                    inSampleSize = CropMath.sampleSize(raw.width, raw.height, targetRawWidth, targetRawHeight)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                decoder.decodeRegion(Rect(raw.left, raw.top, raw.right, raw.bottom), options)
            } finally {
                decoder.recycle()
            }
        } ?: return null
        return fitToSurface(region, spec.orientation, width, height)
    }

    /**
     * 회전을 적용하고, 표면보다 크면 표면을 꽉 채우는 크기로 줄인다(한 번의 변환으로).
     * 2의 거듭제곱 샘플링만으로는 표면의 최대 4배 가까이 커질 수 있어서 메모리를 줄이려고 한다(Phase 6 측정).
     */
    private fun fitToSurface(source: Bitmap, orientation: Int, width: Int, height: Int): Bitmap {
        val sideways = orientation == 90 || orientation == 270
        val rotatedWidth = if (sideways) source.height else source.width
        val rotatedHeight = if (sideways) source.width else source.height
        val scale = minOf(1f, maxOf(width.toFloat() / rotatedWidth, height.toFloat() / rotatedHeight))
        if (orientation == 0 && scale >= 1f) return source
        val matrix = Matrix().apply {
            if (orientation != 0) postRotate(orientation.toFloat())
            if (scale < 1f) postScale(scale, scale)
        }
        val result = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (result !== source) source.recycle()
        return result
    }

    /** ImageDecoder는 회전을 알아서 반영하므로 회전 반영 후 좌표로 자른다. */
    private fun decodeWithImageDecoder(
        spec: DisplaySpec,
        crop: CropRect,
        width: Int,
        height: Int,
        uri: Uri,
    ): Bitmap? {
        val source = ImageDecoder.createSource(resolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val fullWidth = info.size.width
            val fullHeight = info.size.height
            // 크롭 영역이 표면 크기 이상이 되도록 전체를 줄여서 디코드한다(확대는 하지 않는다).
            val cropWidthPx = crop.width * fullWidth
            val cropHeightPx = crop.height * fullHeight
            val scale = minOf(1f, max(width / cropWidthPx, height / cropHeightPx))
            val scaledWidth = (fullWidth * scale).roundToInt().coerceAtLeast(1)
            val scaledHeight = (fullHeight * scale).roundToInt().coerceAtLeast(1)
            decoder.setTargetSize(scaledWidth, scaledHeight)
            decoder.crop = Rect(
                (crop.left * scaledWidth).roundToInt(),
                (crop.top * scaledHeight).roundToInt(),
                (crop.right * scaledWidth).roundToInt().coerceAtMost(scaledWidth),
                (crop.bottom * scaledHeight).roundToInt().coerceAtMost(scaledHeight),
            )
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }.let { fitToSurface(it, 0, width, height) }
    }

    private fun key(spec: DisplaySpec, width: Int, height: Int) =
        "${spec.mediaId}:${spec.orientation}:${spec.crop}:${width}x$height"

    private companion object {
        const val TAG = "AutoWallpaper"

        /**
         * 화면 크기로 줄인 비트맵 기준: 외부 약 11MB, 내부 약 23MB. 두 화면의 현재 + 다음 한 장씩(약 67MB)이 들어간다.
         * 1.1.0부터 쓰지 않는 쪽 화면의 타이머도 돌아서 그쪽 다음 이미지까지 미리 디코드한다(plan-1.1.0.md §7 R5).
         */
        const val MAX_CACHE_BYTES = 96 * 1024 * 1024
    }
}
