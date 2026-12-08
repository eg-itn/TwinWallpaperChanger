package com.digino.twinwallpaperchanger.domain

import com.digino.twinwallpaperchanger.domain.model.CropRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropMathTest {
    private val eps = 1e-4f
    private val outerAspect = 1080f / 2520f // 외부 화면(세로로 긴 화면)

    private fun assertRect(expected: CropRect, actual: CropRect) {
        assertEquals(expected.left, actual.left, eps)
        assertEquals(expected.top, actual.top, eps)
        assertEquals(expected.right, actual.right, eps)
        assertEquals(expected.bottom, actual.bottom, eps)
    }

    @Test
    fun `가로로 긴 이미지의 기본 크롭은 높이를 꽉 채우고 가운데`() {
        val rect = CropMath.defaultCrop(4000, 3000, outerAspect)
        assertEquals(0f, rect.top, eps)
        assertEquals(1f, rect.bottom, eps)
        assertEquals(0.5f, rect.centerX, eps)
        assertEquals(outerAspect, CropMath.aspectOf(rect, 4000, 3000), eps)
    }

    @Test
    fun `세로로 긴 이미지의 기본 크롭은 폭을 꽉 채우고 가운데`() {
        val rect = CropMath.defaultCrop(1000, 5000, outerAspect)
        assertEquals(0f, rect.left, eps)
        assertEquals(1f, rect.right, eps)
        assertEquals(0.5f, rect.centerY, eps)
        assertEquals(outerAspect, CropMath.aspectOf(rect, 1000, 5000), eps)
    }

    @Test
    fun `화면과 비율이 같은 이미지는 전체`() {
        assertRect(CropRect(0f, 0f, 1f, 1f), CropMath.defaultCrop(1080, 2520, outerAspect))
    }

    @Test
    fun `clamp는 밖으로 나간 크롭을 비율을 유지한 채 안으로 옮긴다`() {
        val rect = CropMath.clamp(CropRect(-0.2f, 0.9f, 0.3f, 1.4f))
        assertRect(CropRect(0f, 0.5f, 0.5f, 1f), rect)
    }

    @Test
    fun `clamp는 이미지보다 큰 크롭을 중심 기준으로 줄인다`() {
        val rect = CropMath.clamp(CropRect(-0.5f, 0.25f, 1.5f, 0.75f))
        assertEquals(1f, rect.width, eps)
        assertEquals(0.25f, rect.height, eps) // 폭 2 → 1로 줄면서 높이도 같은 비율로 준다
        assertEquals(0.5f, rect.centerY, eps)
    }

    @Test
    fun `adaptToAspect는 중심과 면적을 유지하고 새 비율이 된다`() {
        val portrait = CropMath.defaultCrop(3000, 3000, 0.9f)
        val small = CropMath.zoom(portrait, 2f, 0.5f, 0.5f, 3000, 3000, 0.9f)
        val landscape = CropMath.adaptToAspect(small, 3000, 3000, 1f / 0.9f)
        assertEquals(1f / 0.9f, CropMath.aspectOf(landscape, 3000, 3000), 1e-3f)
        assertEquals(small.centerX, landscape.centerX, eps)
        assertEquals(small.centerY, landscape.centerY, eps)
        assertEquals(small.width * small.height, landscape.width * landscape.height, 1e-3f)
    }

    @Test
    fun `pan은 이미지 경계에서 멈춘다`() {
        val start = CropMath.defaultCrop(4000, 3000, outerAspect)
        val moved = CropMath.pan(start, 10f, 0f)
        assertEquals(1f, moved.right, eps)
        assertEquals(start.width, moved.width, eps)
    }

    @Test
    fun `zoom은 초점을 고정하고 최대 배율을 넘지 않는다`() {
        val start = CropMath.defaultCrop(4000, 3000, outerAspect)
        val zoomed = CropMath.zoom(start, 2f, 0.5f, 0.5f, 4000, 3000, outerAspect)
        assertEquals(start.width / 2f, zoomed.width, eps)
        assertEquals(0.5f, zoomed.centerX, eps)

        val maxed = CropMath.zoom(start, 100f, 0.5f, 0.5f, 4000, 3000, outerAspect)
        assertEquals(start.width / CropMath.MAX_ZOOM, maxed.width, eps)
    }

    @Test
    fun `zoom으로 축소해도 이미지보다 커지지 않는다`() {
        val start = CropMath.defaultCrop(4000, 3000, outerAspect)
        val out = CropMath.zoom(start, 0.1f, 0.5f, 0.5f, 4000, 3000, outerAspect)
        assertTrue(out.width <= 1f + eps && out.height <= 1f + eps)
        assertEquals(outerAspect, CropMath.aspectOf(out, 4000, 3000), 1e-3f)
    }

    @Test
    fun `viewTransform과 크롭은 서로 맞는다`() {
        val rect = CropRect(0.25f, 0.1f, 0.75f, 0.6f)
        val t = CropMath.viewTransform(rect, 2000, 1000, boxWidth = 500f)
        // 크롭 왼쪽 위 모서리(이미지 픽셀 500, 100)가 박스 원점에 온다
        assertEquals(0f, 500 * t.scale + t.offsetX, eps)
        assertEquals(0f, 100 * t.scale + t.offsetY, eps)
        // 크롭 폭(1000px)이 박스 폭(500)이 된다
        assertEquals(500f, 1000 * t.scale, eps)
    }

    @Test
    fun `toRawRect는 회전 전 원본 좌표로 바꾼다`() {
        // 회전 반영 후 300×400(원본은 400×300을 90도 돌린 것). 위쪽 왼편 1/4 영역.
        val rect = CropRect(0f, 0f, 0.5f, 0.5f)
        assertEquals(CropMath.PixelRect(0, 0, 150, 200), CropMath.toRawRect(rect, 300, 400, 0))
        // 90도: 화면의 왼쪽 위는 원본의 왼쪽 아래
        assertEquals(CropMath.PixelRect(0, 150, 200, 300), CropMath.toRawRect(rect, 300, 400, 90))
        // 180도: 원본의 오른쪽 아래
        assertEquals(CropMath.PixelRect(150, 200, 300, 400), CropMath.toRawRect(rect, 300, 400, 180))
        // 270도: 원본의 오른쪽 위
        assertEquals(CropMath.PixelRect(200, 0, 400, 150), CropMath.toRawRect(rect, 300, 400, 270))
    }

    @Test
    fun `sampleSize는 영역이 목표 크기 이상으로 남는 가장 큰 2의 거듭제곱`() {
        assertEquals(1, CropMath.sampleSize(1080, 2520, 1080, 2520))
        assertEquals(2, CropMath.sampleSize(2160, 5040, 1080, 2520))
        assertEquals(2, CropMath.sampleSize(4000, 6000, 1080, 2520)) // 4배면 1500 < 2520
        assertEquals(1, CropMath.sampleSize(500, 800, 1080, 2520)) // 작은 이미지는 그대로
    }

    @Test
    fun `resolve는 저장된 크롭이 없으면 기본값, 비율이 다르면 맞춘다`() {
        assertRect(CropMath.defaultCrop(4000, 3000, outerAspect), CropMath.resolve(null, 4000, 3000, outerAspect))
        val stored = CropMath.zoom(CropMath.defaultCrop(3000, 3000, 0.9f), 2f, 0.5f, 0.5f, 3000, 3000, 0.9f)
        assertRect(stored, CropMath.resolve(stored, 3000, 3000, 0.9f))
        val landscape = CropMath.resolve(stored, 3000, 3000, 1f / 0.9f)
        assertEquals(1f / 0.9f, CropMath.aspectOf(landscape, 3000, 3000), 1e-3f)
    }

    @Test
    fun `isSame은 오차 안의 크롭을 같다고 본다`() {
        val a = CropRect(0.1f, 0.2f, 0.3f, 0.4f)
        assertTrue(CropMath.isSame(a, a.copy(left = 0.1005f)))
        assertTrue(!CropMath.isSame(a, a.copy(left = 0.12f)))
    }
}
