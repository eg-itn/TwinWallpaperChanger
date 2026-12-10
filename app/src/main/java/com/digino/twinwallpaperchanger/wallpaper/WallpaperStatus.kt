package com.digino.twinwallpaperchanger.wallpaper

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import com.digino.twinwallpaperchanger.data.prefs.AppSettings
import com.digino.twinwallpaperchanger.domain.ApplyAction
import com.digino.twinwallpaperchanger.domain.ApplyRules
import com.digino.twinwallpaperchanger.domain.ScreenClassifier
import com.digino.twinwallpaperchanger.domain.model.Screen

/** 앱 쪽에서 쓰는 배경 적용 상태 확인과 적용 화면 열기(plan.md §6.1). */
object WallpaperStatus {

    /** 지금 켜진 화면. */
    fun currentScreen(context: Context): Screen? {
        val mode = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.mode ?: return null
        return ScreenClassifier.classify(mode.physicalWidth, mode.physicalHeight)
    }

    /** 지금 켜진 화면의 홈 배경이 우리 배경인가. 다른 앱의 배경이면 null 정보가 오므로 false. */
    fun isAppliedOnCurrentScreen(context: Context): Boolean {
        val manager = WallpaperManager.getInstance(context)
        val info = if (Build.VERSION.SDK_INT >= 34) manager.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM) else manager.wallpaperInfo
        return info?.packageName == context.packageName
    }

    /**
     * [target] 화면 종류의 앨범을 시작하거나 배경으로 설정한 뒤 할 일(plan-1.1.0.md §5).
     * 배너와 같은 기준: 지금 켜진 화면은 시스템 값, 반대쪽 화면은 엔진이 기록해 둔 값.
     */
    fun applyActionAfterPlay(context: Context, target: Screen, settings: AppSettings): ApplyAction {
        val current = currentScreen(context)
        val appliedOnCurrent = current != null && isAppliedOnCurrentScreen(context)
        return ApplyRules.afterPlay(target, current, appliedOnCurrent, settings.applied(target))
    }

    /** 시스템 적용 화면을 연다. 지금 켜진 화면에만 적용된다. */
    fun openApplyScreen(context: Context) {
        val component = ComponentName(context, AutoWallpaperService::class.java)
        try {
            context.startActivity(
                Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                    .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component),
            )
        } catch (e: ActivityNotFoundException) {
            context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        }
    }
}
