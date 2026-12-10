package com.digino.twinwallpaperchanger.wallpaper

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import android.view.Display
import com.digino.twinwallpaperchanger.AppContainer
import com.digino.twinwallpaperchanger.data.prefs.AppSettings
import com.digino.twinwallpaperchanger.domain.PlaybackRules
import com.digino.twinwallpaperchanger.domain.PlaylistItem
import com.digino.twinwallpaperchanger.domain.ScreenClassifier
import com.digino.twinwallpaperchanger.domain.TriggerGate
import com.digino.twinwallpaperchanger.domain.model.DisplaySpec
import com.digino.twinwallpaperchanger.domain.model.GestureAction
import com.digino.twinwallpaperchanger.domain.model.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.EnumMap

/**
 * 배경 서비스 수준의 조정자(plan.md §3). 엔진은 접거나 펼 때마다 새로 만들어지므로(§1.2)
 * 화면별 표시 상태, 비트맵 캐시, 주기 타이머, visibility 판정, 트리거를 여기서 관리한다. 메인 스레드에서만 쓴다.
 */
class WallpaperController(
    private val context: Context,
    private val container: AppContainer,
    private val scope: CoroutineScope,
) {
    private val db = container.database
    private val wallpaperDao = db.wallpaperDao()
    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private val keyguardManager = context.getSystemService(KeyguardManager::class.java)
    private val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private val bitmaps = BitmapCache(context.contentResolver)
    private val gate = TriggerGate()

    /** 엔진 하나의 상태. 키는 엔진 객체. */
    private class EngineState(var screen: Screen, val preview: Boolean) {
        var stableVisible = false
        var debounce: Job? = null
    }

    private val engines = HashMap<Any, EngineState>()
    private val surfaceSizes = EnumMap<Screen, Pair<Int, Int>>(Screen::class.java)
    private val nextSpecs = EnumMap<Screen, DisplaySpec>(Screen::class.java)
    private val predecodeJobs = EnumMap<Screen, Job>(Screen::class.java)
    private val appliedMarked = HashSet<Screen>()
    private val skipping = HashSet<Long>()

    /** 기본 홈 앱 패키지. `COMMAND_TAP`을 보내는지가 런처마다 달라서 기억한다(§5.3). */
    private var homePackage: String? = null

    val settings: StateFlow<AppSettings> = container.settings.settings
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    private val specs: Map<Screen, StateFlow<DisplaySpec?>> = Screen.entries.associateWith { screen ->
        wallpaperDao.observeCurrent(screen)
            .map { it?.toSpec() }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, null)
    }

    val runner = ScheduleRunner(
        scope = scope,
        store = RoomTimerStore(db),
        intervals = container.settings.settings
            .map { mapOf(Screen.OUTER to it.outerInterval, Screen.INNER to it.innerInterval) }
            .distinctUntilChanged(),
        pauseWhileScreenOff = container.settings.settings.map { it.pauseWhileScreenOff }.distinctUntilChanged(),
        now = SystemClock::elapsedRealtime,
        switchImage = { screen ->
            Log.i(TAG, "switch screen=$screen (timer)")
            container.playback.next(screen)
        },
        onPendingMarked = ::onPendingMarked,
        isWallpaperVisible = ::isScreenVisible,
    )

    /** 마지막으로 판별한 지금 쓰는 쪽 화면과 기기 화면 켜짐 여부. 화면이 꺼진 것으로 바뀌는 순간을 알아내는 데 쓴다. */
    private var activeScreen: Screen? = null
    private var interactive: Boolean? = null

    init {
        refreshHomePackage()
        for ((screen, flow) in specs) {
            scope.launch {
                flow.collect { spec -> runner.setHasContent(screen, spec != null && !spec.missing) }
            }
            // 현재 이미지가 바뀌면(원인과 관계없이) 타이머를 0부터 다시 시작하고, 자동 트리거 중복 방지 기준을 갱신한다.
            scope.launch {
                flow.map { it?.imageId }.distinctUntilChanged().drop(1).collect {
                    nextSpecs.remove(screen)
                    gate.markSwitched(screen, SystemClock.elapsedRealtime())
                    runner.onImageChanged(screen)
                }
            }
        }
        // 크롭을 고치면 미리 디코드해 둔 다음 이미지가 옛 크롭으로 남는다. 보이는 순간 그것을 그리면 크롭이 반영되지 않은 것처럼 보이고,
        // 앨범에 이미지가 한 장뿐이면(다음 = 현재) 넘겨도 이미지가 그대로라 옛 크롭이 계속 남는다. 새 크롭으로 다시 미리 디코드한다.
        scope.launch {
            wallpaperDao.observeCropChanges().drop(1).collect {
                val screens = nextSpecs.keys + predecodeJobs.filterValues { it.isActive }.keys
                for (screen in screens) {
                    predecodeJobs.remove(screen)?.cancel()
                    nextSpecs.remove(screen)
                    predecodeNext(screen)
                }
            }
        }
    }

    fun specFlow(screen: Screen): StateFlow<DisplaySpec?> = specs.getValue(screen)

    /** 지금 켜진 화면. 기본 디스플레이(id 0)가 지금 켜진 패널이다(Phase 0에서 확인). */
    fun currentScreen(): Screen? {
        val mode = displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.mode ?: return null
        return ScreenClassifier.classify(mode.physicalWidth, mode.physicalHeight)
    }

    fun onConfigurationChanged() {
        val previous = activeScreen
        val screen = currentScreen()
        activeScreen = screen
        runner.setActiveScreen(screen)
        // 접거나 펴서 쓰지 않게 된 쪽 화면은 꺼진 화면이 된다(plan-1.1.0.md §1.3).
        if (previous != null && previous != screen) onScreenTurnedOff(previous)
        refreshHomePackage()
    }

    fun setInteractive(value: Boolean) {
        val previous = interactive
        interactive = value
        runner.setInteractive(value)
        // 기기 화면이 꺼지면 지금 쓰던 쪽 화면도 꺼진 화면이 된다(plan-1.1.0.md §1.3).
        if (previous != false && !value) activeScreen?.let(::onScreenTurnedOff)
    }

    /**
     * 화면이 꺼진 것으로 바뀌었다. 그 화면의 타이머가 계속 돌면(타이머 정지 끔) 꺼진 동안 주기가 될 수 있으므로,
     * 다시 보일 때 첫 프레임부터 그리도록 다음 이미지를 미리 디코드한다. 캐시에 있으면 디코드하지 않는다.
     */
    private fun onScreenTurnedOff(screen: Screen) {
        if (runner.isRunning(screen)) predecodeNext(screen)
    }

    private fun onPendingMarked(screen: Screen) {
        Log.i(
            TAG,
            "pending screen=$screen elapsed=${runner.elapsed(screen)} " +
                "deviceOn=${interactive == true} active=$activeScreen visible=${isScreenVisible(screen)}",
        )
        predecodeNext(screen)
    }

    fun register(engine: Any, screen: Screen, preview: Boolean) {
        engines[engine] = EngineState(screen, preview)
    }

    fun unregister(engine: Any) {
        engines.remove(engine)?.debounce?.cancel()
    }

    /** 실제 표면 크기로 확인한 화면. 미리보기가 아닌 엔진이 만들어졌으면 그 화면에 우리 배경이 적용된 것이다(§6.1). */
    fun onSurfaceSize(engine: Any, screen: Screen, width: Int, height: Int) {
        val state = engines[engine] ?: return
        state.screen = screen
        if (state.preview) return
        surfaceSizes[screen] = width to height
        if (appliedMarked.add(screen)) {
            scope.launch { container.settings.setApplied(screen, true) }
        }
    }

    /**
     * visibility는 200ms 유지될 때만 반영한다(§5.2). 엔진은 생성 직후 true→false를 몇 ms 안에 받기 때문이다.
     * 가려지는 것은 바로 반영한다(가려진 상태에서 주기가 되면 전환 대기로 둬야 하므로).
     *
     * 보이게 되면: 전환 대기 중이면 넘기고, 아니면 "홈 화면 표시 이벤트"(잠금이 풀려 있을 때)로 처리한다.
     * 넘기지 않았으면 [onNoSwitch]를 부른다. 엔진이 미리 그려 둔 다음 이미지를 현재 이미지로 되돌릴 때 쓴다.
     */
    fun onVisibility(engine: Any, visible: Boolean, onNoSwitch: () -> Unit) {
        val state = engines[engine] ?: return
        state.debounce?.cancel()
        if (!visible) {
            state.stableVisible = false
            // 홈 화면 표시 시 넘기기가 켜져 있으면, 다시 보일 때 첫 프레임부터 그리도록 미리 디코드한다.
            if (!state.preview && settings.value.advanceOnHomeVisible) predecodeNext(state.screen)
            return
        }
        // 절전으로 늦어진 주기 도달을 디바운스 전에 전환 대기로 반영한다(plan-1.1.0.md §1.3).
        if (!state.preview) runner.refresh()
        state.debounce = scope.launch {
            delay(VISIBILITY_DEBOUNCE_MS)
            state.stableVisible = true
            if (state.preview) return@launch
            val screen = state.screen
            val now = SystemClock.elapsedRealtime()
            var switched = false
            if (runner.isPending(screen)) {
                // 전환 대기 적용(§1.5). 잠금 여부와 관계없다.
                if (gate.tryAuto(screen, now)) {
                    runner.onScreenVisible(screen)
                    switched = true
                }
            } else {
                runner.onScreenVisible(screen)
                if (isHomeShown() && settings.value.advanceOnHomeVisible && gate.tryAuto(screen, now)) {
                    scope.launch { container.playback.next(screen) }
                    switched = true
                }
            }
            if (!switched) onNoSwitch()
        }
    }

    /**
     * 잠금 해제(`ACTION_USER_PRESENT`). "잠금 해제 시 넘기기", 그리고 배경이 이미 보이고 있으면
     * "홈 화면 표시 시 넘기기"에 해당한다(§5.2). 둘 다 켜져 있어도 한 장만 넘긴다.
     */
    fun onUserPresent() {
        val screen = currentScreen() ?: return
        val current = settings.value
        val wantSwitch = current.advanceOnUnlock || (current.advanceOnHomeVisible && isScreenVisible(screen))
        if (wantSwitch && gate.tryAuto(screen, SystemClock.elapsedRealtime())) {
            scope.launch { container.playback.next(screen) }
        }
    }

    fun isScreenVisible(screen: Screen): Boolean =
        engines.values.any { !it.preview && it.screen == screen && it.stableVisible }

    /**
     * 보이게 되는 순간 곧 넘어갈 예정이면 미리 디코드해 둔 다음 이미지. 첫 프레임부터 그린다(§1.5, §5.2).
     * 전환 대기 중이거나, 홈 화면 표시 시 넘기기가 켜져 있고 잠금이 풀려 있을 때다.
     */
    fun upcomingPreview(screen: Screen, width: Int, height: Int): Bitmap? {
        // 꺼진 동안 주기가 지났으면 여기서 전환 대기가 된다(plan-1.1.0.md §1.3).
        runner.refresh()
        val now = SystemClock.elapsedRealtime()
        val expectSwitch = runner.isPending(screen) ||
            (settings.value.advanceOnHomeVisible && isHomeShown() && gate.allowsAuto(screen, now))
        if (!expectSwitch) return null
        val spec = nextSpecs[screen] ?: return null
        return bitmaps.peek(spec, width, height)
    }

    // --- 제스처 (§5.3) ---

    fun maxTapCount(): Int = settings.value.maxAssignedTapCount

    /** 지금 홈 앱이 `COMMAND_TAP`을 보낸 적이 있으면 빈 영역 탭만 인정한다. */
    fun requireCommandTap(): Boolean {
        val home = homePackage ?: return false
        return settings.value.commandTapLauncher == home
    }

    /** 런처가 `COMMAND_TAP`을 보냈다. 이 홈 앱은 빈 영역 탭을 알려 준다고 기록한다. */
    fun onCommandTap() {
        val home = homePackage ?: return
        if (settings.value.commandTapLauncher != home) {
            scope.launch { container.settings.setCommandTapLauncher(home) }
        }
    }

    fun onGesture(screen: Screen, tapCount: Int) {
        if (keyguardManager.isKeyguardLocked) return
        val action = settings.value.gestureAction(tapCount)
        if (action == GestureAction.NONE) return
        vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
        scope.launch {
            when (action) {
                GestureAction.NEXT_IMAGE -> container.playback.next(screen)
                GestureAction.PREVIOUS_IMAGE -> container.playback.previous(screen)
                GestureAction.NONE -> Unit
            }
        }
    }

    // --- 그리기 ---

    /**
     * 그릴 비트맵. 원본을 열 수 없으면 깨짐으로 표시하고 다음 이미지로 건너뛴다(§5.5).
     * 권한이 없어서 못 읽는 경우는 깨짐으로 표시하지 않고 검은 화면으로 둔다.
     */
    suspend fun bitmapFor(screen: Screen, spec: DisplaySpec, width: Int, height: Int): Bitmap? {
        if (spec.missing) {
            skipBroken(screen, spec)
            return null
        }
        return when (val result = bitmaps.load(spec, width, height)) {
            is DecodeResult.Success -> result.bitmap
            DecodeResult.Missing -> {
                skipBroken(screen, spec)
                null
            }
            DecodeResult.NoPermission -> null
        }
    }

    private fun isHomeShown(): Boolean = !keyguardManager.isKeyguardLocked

    private fun refreshHomePackage() {
        homePackage = context.packageManager
            .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
    }

    private fun skipBroken(screen: Screen, spec: DisplaySpec) {
        if (!skipping.add(spec.imageId)) return
        scope.launch {
            try {
                if (!spec.missing) db.imageDao().setMissing(spec.imageId, true)
                container.playback.next(screen)
            } finally {
                skipping.remove(spec.imageId)
            }
        }
    }

    /** 같은 화면의 미리 디코드가 진행 중이면 새로 시작하지 않는다(같은 이미지를 두 번 디코드하지 않도록). */
    private fun predecodeNext(screen: Screen) {
        if (predecodeJobs[screen]?.isActive == true) return
        predecodeJobs[screen] = scope.launch {
            val active = wallpaperDao.activeAlbum(screen) ?: return@launch
            val playlist = db.albumImageDao().playlist(active.albumId).map { PlaylistItem(it.imageId, it.missing) }
            val nextId = PlaybackRules.step(playlist, active.currentImageId, 1) ?: return@launch
            val spec = wallpaperDao.spec(nextId, screen)?.toSpec() ?: return@launch
            nextSpecs[screen] = spec
            val (width, height) = surfaceSizes[screen] ?: return@launch
            bitmaps.load(spec, width, height)
        }
    }

    private companion object {
        const val VISIBILITY_DEBOUNCE_MS = 200L
        const val TAG = "AutoWallpaper"
    }
}
