package com.digino.twinwallpaperchanger.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import com.digino.twinwallpaperchanger.data.media.MediaStoreSource
import com.digino.twinwallpaperchanger.domain.CropMath
import com.digino.twinwallpaperchanger.domain.model.CropRect
import kotlin.math.roundToInt

/**
 * 표시 범위(크롭)를 적용한 이미지(plan.md §6.3, §6.4). 화면 비율 [screenAspect]로 크롭한 뒤 영역에 꽉 채운다.
 * 크롭이 확대된 만큼 크게 디코드해서 확대해도 흐려지지 않게 한다.
 */
@Composable
fun CroppedImage(
    mediaId: Long,
    imageWidth: Int,
    imageHeight: Int,
    crop: CropRect?,
    screenAspect: Float,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
) {
    val context = LocalContext.current
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val boxWidth = with(density) { maxWidth.toPx() }
        val boxHeight = with(density) { maxHeight.toPx() }
        val request = remember(mediaId, crop, screenAspect, boxWidth, boxHeight, imageWidth, imageHeight) {
            val fraction = if (imageWidth > 0 && imageHeight > 0) {
                CropMath.resolve(crop, imageWidth, imageHeight, screenAspect)
            } else {
                null
            }
            val decodeWidth = (boxWidth / (fraction?.width ?: 1f)).roundToInt().coerceIn(1, MAX_DECODE)
            val decodeHeight = (boxHeight / (fraction?.height ?: 1f)).roundToInt().coerceIn(1, MAX_DECODE)
            ImageRequest.Builder(context)
                .data(MediaStoreSource.uriOf(mediaId))
                .size(Size(decodeWidth, decodeHeight))
                .transformations(CropTransformation(crop, screenAspect))
                .build()
        }
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            alpha = alpha,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 디코드된(회전 반영 후) 비트맵에서 크롭 영역만 잘라낸다. 정규화 좌표라 디코드 크기와 무관하다. */
class CropTransformation(private val crop: CropRect?, private val screenAspect: Float) : Transformation() {
    override val cacheKey: String = "crop:$crop:$screenAspect"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val rect = CropMath.resolve(crop, input.width, input.height, screenAspect)
        val left = (rect.left * input.width).roundToInt().coerceIn(0, input.width - 1)
        val top = (rect.top * input.height).roundToInt().coerceIn(0, input.height - 1)
        val width = (rect.width * input.width).roundToInt().coerceIn(1, input.width - left)
        val height = (rect.height * input.height).roundToInt().coerceIn(1, input.height - top)
        return Bitmap.createBitmap(input, left, top, width, height)
    }
}

private const val MAX_DECODE = 4096
