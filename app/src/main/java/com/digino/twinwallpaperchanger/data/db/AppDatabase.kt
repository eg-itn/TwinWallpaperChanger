package com.digino.twinwallpaperchanger.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AlbumEntity::class,
        ImageEntity::class,
        AlbumImageEntity::class,
        ImageCropEntity::class,
        ScreenStateEntity::class,
    ],
    version = 2,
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
            Room.databaseBuilder(context, AppDatabase::class.java, "auto-wallpaper.db")
                .addMigrations(MIGRATION_1_2)
                .build()

        /** 앨범 순서(plan-1.1.0.md §4.2). 지금 보이는 순서(만든 순서)를 처음 순서로 쓴다. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE albums ADD COLUMN position INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    UPDATE albums SET position = (
                        SELECT COUNT(*) FROM albums a2
                        WHERE a2.screen = albums.screen
                          AND (a2.createdAt < albums.createdAt OR (a2.createdAt = albums.createdAt AND a2.id < albums.id))
                    )
                    """.trimIndent(),
                )
            }
        }
    }
}
