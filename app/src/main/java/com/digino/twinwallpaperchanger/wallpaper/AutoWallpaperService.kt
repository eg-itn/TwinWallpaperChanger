package com.digino.twinwallpaperchanger.wallpaper

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.ViewConfiguration
import com.digino.twinwallpaperchanger.appContainer
import com.digino.twinwallpaperchanger.domain.ScreenClassifier
import com.digino.twinwallpaperchanger.domain.TapSequenceDetector
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/**
 * 라이브 배경화면(plan.md §1.1). 외부/내부 화면에 각각 적용되며, 접거나 펼 때마다 엔진이 새로 만들어진다(§1.2).
 * 상태와 캐시는 [WallpaperController]가 갖고, 엔진은 자기 화면의 현재 이미지를 그리기만 한다.
 */
class AutoWallpaperService : WallpaperService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var controller: WallpaperController
    private lateinit var powerManager: PowerManager

    // 화면 켜짐/꺼짐을 타이머에 알리고(§1.5, plan-1.1.0.md §1), 잠금 해제 트리거를 처리한다(§5.2).
    // 모두 보호된 시스템 브로드캐스트다. USER_PRESENT는 SystemUI가 보내므로 RECEIVER_EXPORTED가 필요하다(Phase 0).
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            controller.setInteractive(powerManager.isInteractive)
            if (intent.action == Intent.ACTION_USER_PRESENT) controller.onUserPresent()
        }
    }

    override fun onCreate() {
        super.onCreate()
        powerManager = getSystemService(PowerManager::class.java)
        controller = WallpaperController(this, appContainer, serviceScope)
        controller.onConfigurationChanged()
        controller.setInteractive(powerManager.isInteractive)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenReceiver, filter, Context.RECEIVER_EXPORTED)
    }

    override fun onDestroy() {
        unregisterReceiver(screenReceiver)
        serviceScope.cancel()
        super.onDestroy()
    }

    // 접기/펼치기와 회전 때마다 온다. 앱이 앞에 있어도 온다(Phase 0에서 확인).
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller.onConfigurationChanged()
    }

    override fun onCreateEngine(): Engine = AutoEngine()

    private companion object {
        // ViewConfiguration 기본값(dp). 서비스는 UI 컨텍스트가 아니라 직접 환산한다.
        const val TOUCH_SLOP_DP = 8f
        const val DOUBLE_TAP_SLOP_DP = 100f
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private inner class AutoEngine : Engine() {
        private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val renderer = WallpaperRenderer { surfaceHolder }
        private val screen = MutableStateFlow(controller.currentScreen() ?: Screen.OUTER)
        private val size = MutableStateFlow(0 to 0)

        /** 스펙 파이프라인이 마지막으로 그린(현재 이미지의) 비트맵. 미리 그린 다음 이미지를 되돌릴 때 쓴다. */
        private var currentBitmap: Bitmap? = null

        // 홈 화면 더블/트리플탭(§5.3)
        private val handler = Handler(Looper.getMainLooper())
        private val detector = TapSequenceDetector(
            config = TapSequenceDetector.Config(
                touchSlop = TOUCH_SLOP_DP * resources.displayMetrics.density,
                doubleTapSlop = DOUBLE_TAP_SLOP_DP * resources.displayMetrics.density,
                doubleTapTimeoutMs = ViewConfiguration.getDoubleTapTimeout().toLong(),
                longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong(),
            ),
            scheduler = { delayMs, action ->
                val runnable = Runnable { action() }
                handler.postDelayed(runnable, delayMs)
                ({ handler.removeCallbacks(runnable) })
            },
            onSequence = { count -> controller.onGesture(screen.value, count) },
        )

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            if (!isPreview) setTouchEventsEnabled(true)
            controller.register(this, screen.value, isPreview)
            engineScope.launch {
                screen.flatMapLatest { target ->
                    combine(controller.specFlow(target), size.filter { (w, h) -> w > 0 && h > 0 }) { spec, (w, h) ->
                        Triple(target, spec, w to h)
                    }
                }.collectLatest { (target, spec, dimensions) ->
                    val bitmap = spec?.let { controller.bitmapFor(target, it, dimensions.first, dimensions.second) }
                    currentBitmap = bitmap
                    renderer.show(bitmap, animate = true)
                    if (bitmap != null) notifyColorsChanged()
                }
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            renderer.setSize(width, height)
            // 앱이 앞에 있을 때 만들어진 엔진은 0×0이다. 실제 크기가 오면 그 비율로 화면을 다시 확인한다.
            val classified = ScreenClassifier.classify(width, height)
            if (classified != null) {
                screen.value = classified
                controller.onSurfaceSize(this, classified, width, height)
            }
            size.value = width to height
            renderer.draw()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            renderer.draw()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            renderer.visible = visible
            if (visible) {
                // 곧 넘어갈 예정(전환 대기, 홈 화면 표시 시 넘기기)이면 미리 디코드한 다음 이미지를 첫 프레임부터 그린다.
                val (width, height) = size.value
                val next = if (!isPreview && width > 0) controller.upcomingPreview(screen.value, width, height) else null
                if (next != null) renderer.show(next, animate = false) else renderer.draw()
            } else {
                detector.reset()
            }
            // 결국 넘기지 않았으면 현재 이미지로 되돌린다.
            controller.onVisibility(this, visible) { renderer.show(currentBitmap, animate = false) }
        }

        override fun onTouchEvent(event: MotionEvent) {
            if (isPreview || !renderer.visible) return
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    detector.maxTapCount = controller.maxTapCount()
                    detector.requireCommandTap = controller.requireCommandTap()
                    detector.onDown(event.x, event.y, event.eventTime, event.pointerCount)
                }
                MotionEvent.ACTION_MOVE -> detector.onMove(event.x, event.y)
                MotionEvent.ACTION_POINTER_DOWN -> detector.onPointerDown()
                MotionEvent.ACTION_UP -> detector.onUp(event.x, event.y, event.eventTime)
                MotionEvent.ACTION_CANCEL -> detector.onCancel()
            }
        }

        // 런처가 빈 영역을 탭했다고 알려 준다. 아이콘·위젯 위 탭을 걸러내는 데 쓴다(§5.3).
        override fun onCommand(
            action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean,
        ): Bundle? {
            if (action == WallpaperManager.COMMAND_TAP) {
                controller.onCommandTap()
                if (!isPreview && renderer.visible) detector.onCommandTap(x.toFloat(), y.toFloat(), SystemClock.uptimeMillis())
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        override fun onComputeColors(): WallpaperColors? = renderer.bitmap?.let { WallpaperColors.fromBitmap(it) }

        override fun onDestroy() {
            detector.reset()
            engineScope.cancel()
            controller.unregister(this)
            renderer.release()
            super.onDestroy()
        }
    }
}
