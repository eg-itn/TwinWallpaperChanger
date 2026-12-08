package com.digino.twinwallpaperchanger

import android.app.Application
import android.content.Context
import com.digino.twinwallpaperchanger.data.Clock
import com.digino.twinwallpaperchanger.data.db.AppDatabase
import com.digino.twinwallpaperchanger.data.media.ImageImporter
import com.digino.twinwallpaperchanger.data.media.MediaPermission
import com.digino.twinwallpaperchanger.data.media.MediaStoreSource
import com.digino.twinwallpaperchanger.data.prefs.SettingsRepository
import com.digino.twinwallpaperchanger.data.prefs.settingsDataStore
import com.digino.twinwallpaperchanger.data.repo.AlbumRepository
import com.digino.twinwallpaperchanger.data.repo.CropRepository
import com.digino.twinwallpaperchanger.data.repo.PlaybackController

/** 수동 DI(plan.md §2). UI와 배경 서비스가 같은 프로세스에서 이 인스턴스들을 함께 쓴다. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val clock = Clock.SYSTEM

    val database: AppDatabase = AppDatabase.create(appContext)
    val settings = SettingsRepository(appContext.settingsDataStore)
    val albums = AlbumRepository(database, clock)
    val playback = PlaybackController(database)
    val crops = CropRepository(database, clock)
    val importer = ImageImporter(database, MediaStoreSource(appContext.contentResolver), clock)
    val mediaPermission = MediaPermission(appContext)
}

class AutoWallpaperApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as AutoWallpaperApp).container
