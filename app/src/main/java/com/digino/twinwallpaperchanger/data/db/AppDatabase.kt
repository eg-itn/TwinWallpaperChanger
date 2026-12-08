package com.digino.twinwallpaperchanger.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AlbumEntity::class,
        ImageEntity::class,
        AlbumImageEntity::class,
        ImageCropEntity::class,
        ScreenStateEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun albumDao(): AlbumDao
    abstract fun albumImageDao(): AlbumImageDao
    abstract fun imageDao(): ImageDao
    abstract fun cropDao(): CropDao
    abstract fun screenStateDao(): ScreenStateDao
    abstract fun wallpaperDao(): WallpaperDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "auto-wallpaper.db").build()
    }
}
