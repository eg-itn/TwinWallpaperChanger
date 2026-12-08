package com.digino.twinwallpaperchanger.domain

import com.digino.twinwallpaperchanger.domain.model.CropRect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 표시 범위 계산(plan.md §5.4). 모든 사각형은 이미지 좌표계(회전 반영 후)에서 0~1로 정규화한다.
 * "화면 비율"은 가로/세로(width / height)다.
 */
object CropMath {
    /** 기본 크롭 대비 최대 확대 배율(plan.md §6.5). */
    const val MAX_ZOOM = 8f

    /** 중앙에서 화면을 꽉 채우는 최대 사각형. 저장된 크롭이 없을 때와 리셋할 때 쓴다. */
    fun defaultCrop(imageWidth: Int, imageHeight: Int, screenAspect: Float): CropRect {
        require(imageWidth > 0 && imageHeight > 0 && screenAspect > 0f)
        val imageAspect = imageWidth.toFloat() / imageHeight
        return if (imageAspect > screenAspect) {
            val width = screenAspect / imageAspect
            CropRect((1f - width) / 2f, 0f, (1f + width) / 2f, 1f)
        } else {
            val height = imageAspect / screenAspect
            CropRect(0f, (1f - height) / 2f, 1f, (1f + height) / 2f)
        }
    }

    /** 비율을 유지한 채 이미지 안으로 옮기고, 그래도 넘치면 중심 기준으로 줄인다. */
    fun clamp(rect: CropRect): CropRect {
        require(rect.width > 0f && rect.height > 0f)
        val shrink = min(1f, min(1f / rect.width, 1f / rect.height))
        val width = rect.width * shrink
        val height = rect.height * shrink
        val left = (rect.centerX - width / 2f).coerceIn(0f, max(0f, 1f - width))
        val top = (rect.centerY - height / 2f).coerceIn(0f, max(0f, 1f - height))
        return CropRect(left, top, left + width, top + height)
    }

    /** 픽셀 기준 비율(가로/세로). */
    fun aspectOf(rect: CropRect, imageWidth: Int, imageHeight: Int): Float =
        (rect.width * imageWidth) / (rect.height * imageHeight)

    /**
     * 저장된 크롭의 비율이 실제 화면과 다를 때(내부 화면 가로 회전 등) 쓴다.
     * 중심과 면적(픽셀)을 유지한 채 새 비율로 바꾼 뒤 [clamp]한다.
     */
    fun adaptToAspect(rect: CropRect, imageWidth: Int, imageHeight: Int, newAspect: Float): CropRect {
        require(newAspect > 0f)
        val area = rect.width * imageWidth * rect.height * imageHeight
        val heightPx = sqrt(area / newAspect)
        val widthPx = newAspect * heightPx
        val width = widthPx / imageWidth
        val height = heightPx / imageHeight
        return clamp(
            CropRect(
                rect.centerX - width / 2f, rect.centerY - height / 2f,
                rect.centerX + width / 2f, rect.centerY + height / 2f,
            ),
        )
    }

    /** 이미지를 끌어서 옮긴다. [dx], [dy]는 정규화 좌표 단위로 크롭이 움직일 양이다. */
    fun pan(rect: CropRect, dx: Float, dy: Float): CropRect =
        clamp(CropRect(rect.left + dx, rect.top + dy, rect.right + dx, rect.bottom + dy))

    /**
     * 확대/축소. [factor] > 1이면 확대(크롭이 작아짐). 초점([focusX], [focusY], 정규화 좌표)은 제자리에 둔다.
     * 기본 크롭의 1/[MAX_ZOOM]보다 작아지지 않고, 이미지보다 커지지 않는다.
     */
    fun zoom(
        rect: CropRect,
        factor: Float,
        focusX: Float,
        focusY: Float,
        imageWidth: Int,
        imageHeight: Int,
        screenAspect: Float,
    ): CropRect {
        require(factor > 0f)
        val minWidth = defaultCrop(imageWidth, imageHeight, screenAspect).width / MAX_ZOOM
        val scale = max(1f / factor, minWidth / rect.width)
        val left = focusX - (focusX - rect.left) * scale
        val top = focusY - (focusY - rect.top) * scale
        return clamp(CropRect(left, top, left + rect.width * scale, top + rect.height * scale))
    }

    /** 크롭을 화면에 그릴 때의 변환. 이미지 픽셀 → 크롭 박스 기준 뷰 픽셀. */
    data class ViewTransform(val scale: Float, val offsetX: Float, val offsetY: Float)

    fun viewTransform(rect: CropRect, imageWidth: Int, imageHeight: Int, boxWidth: Float): ViewTransform {
        val scale = boxWidth / (rect.width * imageWidth)
        return ViewTransform(scale, -rect.left * imageWidth * scale, -rect.top * imageHeight * scale)
    }

    /**
     * 실제로 그릴 크롭(plan.md §1.4, §5.4). 저장된 크롭이 없으면 기본 크롭,
     * 저장된 크롭의 비율이 표면과 다르면(가로 회전 등) [adaptToAspect]로 맞춘다.
     */
    fun resolve(stored: CropRect?, imageWidth: Int, imageHeight: Int, surfaceAspect: Float): CropRect {
        if (stored == null) return defaultCrop(imageWidth, imageHeight, surfaceAspect)
        val storedAspect = aspectOf(stored, imageWidth, imageHeight)
        return if (abs(storedAspect - surfaceAspect) / surfaceAspect <= ASPECT_TOLERANCE) {
            clamp(stored)
        } else {
            adaptToAspect(stored, imageWidth, imageHeight, surfaceAspect)
        }
    }

    /** 원본(회전 전) 픽셀 좌표의 사각형. */
    data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    /**
     * 회전 반영 후 좌표의 정규화 크롭을 원본 파일의 픽셀 좌표로 바꾼다(plan.md §5.5).
     * [orientation]은 화면에 바르게 보이려면 시계 방향으로 돌려야 하는 각도(EXIF/MediaStore 기준)다.
     * [orientedWidth], [orientedHeight]는 회전 반영 후 크기다.
     */
    fun toRawRect(rect: CropRect, orientedWidth: Int, orientedHeight: Int, orientation: Int): PixelRect {
        val l = rect.left * orientedWidth
        val t = rect.top * orientedHeight
        val r = rect.right * orientedWidth
        val b = rect.bottom * orientedHeight
        // 회전 전 원본 크기
        val rawWidth = if (orientation == 90 || orientation == 270) orientedHeight else orientedWidth
        val rawHeight = if (orientation == 90 || orientation == 270) orientedWidth else orientedHeight
        val (left, top, right, bottom) = when (orientation) {
            90 -> listOf(t, rawHeight - r, b, rawHeight - l)
            180 -> listOf(rawWidth - r, rawHeight - b, rawWidth - l, rawHeight - t)
            270 -> listOf(rawWidth - b, l, rawWidth - t, r)
            else -> listOf(l, t, r, b)
        }
        return PixelRect(
            left.roundToInt().coerceIn(0, rawWidth),
            top.roundToInt().coerceIn(0, rawHeight),
            right.roundToInt().coerceIn(0, rawWidth),
            bottom.roundToInt().coerceIn(0, rawHeight),
        )
    }

    /** 영역을 [targetWidth]×[targetHeight] 이상으로 유지하는 가장 큰 2의 거듭제곱 샘플링 배율. */
    fun sampleSize(regionWidth: Int, regionHeight: Int, targetWidth: Int, targetHeight: Int): Int {
        var sample = 1
        while (regionWidth / (sample * 2) >= targetWidth && regionHeight / (sample * 2) >= targetHeight) sample *= 2
        return sample
    }

    private const val ASPECT_TOLERANCE = 0.01f

    /** 저장할 때 기본값과 같으면 크롭 행을 지운다(plan.md §6.5). */
    fun isSame(a: CropRect, b: CropRect, epsilon: Float = 1e-3f): Boolean =
        abs(a.left - b.left) <= epsilon && abs(a.top - b.top) <= epsilon &&
            abs(a.right - b.right) <= epsilon && abs(a.bottom - b.bottom) <= epsilon
}
