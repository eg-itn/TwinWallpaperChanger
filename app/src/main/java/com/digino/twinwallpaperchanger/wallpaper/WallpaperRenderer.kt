package com.digino.twinwallpaperchanger.wallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.Choreographer
import android.view.SurfaceHolder
import kotlin.math.max

/**
 * 엔진 하나의 그리기 담당(plan.md §5.5). 메인 스레드에서만 쓴다.
 * 비트맵을 표면에 꽉 차게(가운데 맞춤) 그리고, 이미지가 바뀔 때 300ms 크로스페이드한다.
 */
class WallpaperRenderer(private val holder: () -> SurfaceHolder) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val choreographer = Choreographer.getInstance()
    private var current: Bitmap? = null
    private var previous: Bitmap? = null
    private var fadeStart = 0L
    private var width = 0
    private var height = 0

    var visible = false
        set(value) {
            field = value
            if (!value) finishFade()
        }

    val bitmap: Bitmap? get() = current

    fun setSize(width: Int, height: Int) {
        this.width = width
        this.height = height
    }

    /** [bitmap]이 null이면 검은 화면. 보이는 중이고 이전 이미지가 있으면 크로스페이드한다. */
    fun show(bitmap: Bitmap?, animate: Boolean) {
        if (bitmap === current) {
            draw()
            return
        }
        if (animate && visible && current != null && bitmap != null) {
            previous = current
            current = bitmap
            fadeStart = SystemClock.uptimeMillis()
            choreographer.removeFrameCallback(frameCallback)
            choreographer.postFrameCallback(frameCallback)
        } else {
            previous = null
            current = bitmap
            draw()
        }
    }

    fun draw() {
        val progress = if (previous == null) 1f else ((SystemClock.uptimeMillis() - fadeStart) / FADE_MS.toFloat()).coerceIn(0f, 1f)
        drawFrame(progress)
    }

    fun release() {
        choreographer.removeFrameCallback(frameCallback)
        previous = null
        current = null
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            draw()
            if (previous != null && SystemClock.uptimeMillis() - fadeStart < FADE_MS) {
                choreographer.postFrameCallback(this)
            } else {
                finishFade()
            }
        }
    }

    private fun finishFade() {
        choreographer.removeFrameCallback(frameCallback)
        if (previous != null) {
            previous = null
            draw()
        }
    }

    private fun drawFrame(progress: Float) {
        if (width <= 0 || height <= 0) return
        val surfaceHolder = holder()
        val canvas = try {
            surfaceHolder.lockHardwareCanvas()
        } catch (e: IllegalStateException) {
            null
        } ?: return
        try {
            canvas.drawColor(Color.BLACK)
            previous?.let { drawFill(canvas, it, 255) }
            current?.let { drawFill(canvas, it, if (previous == null) 255 else (progress * 255).toInt()) }
        } finally {
            surfaceHolder.unlockCanvasAndPost(canvas)
        }
    }

    /** 표면을 꽉 채우도록 가운데 맞춰 그린다(비율이 조금 달라도 빈틈이 없게). */
    private fun drawFill(canvas: Canvas, bitmap: Bitmap, alpha: Int) {
        val scale = max(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val drawWidth = bitmap.width * scale
        val drawHeight = bitmap.height * scale
        val left = (width - drawWidth) / 2f
        val top = (height - drawHeight) / 2f
        paint.alpha = alpha
        canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawWidth, top + drawHeight), paint)
    }

    private companion object {
        const val FADE_MS = 300L
    }
}
