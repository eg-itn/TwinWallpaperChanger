package com.digino.twinwallpaperchanger.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.digino.twinwallpaperchanger.data.db.AppDatabase
import com.digino.twinwallpaperchanger.data.db.ImageEntity
import org.junit.After
import org.junit.Before

/** 메모리 DB를 쓰는 테스트의 공통 준비. */
abstract class DbTestBase {
    protected lateinit var db: AppDatabase
    protected var now = 1_000L
    protected val clock = Clock { now++ }

    @Before
    fun openDb() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun closeDb() {
        db.close()
    }

    protected suspend fun insertImage(
        mediaId: Long,
        name: String = "img$mediaId.jpg",
        dateTaken: Long? = null,
        missing: Boolean = false,
    ): Long = db.imageDao().insert(
        ImageEntity(
            mediaId = mediaId,
            displayName = name,
            relativePath = "Pictures/",
            mimeType = "image/jpeg",
            sizeBytes = 1,
            width = 100,
            height = 200,
            orientation = 0,
            dateTaken = dateTaken,
            importedAt = 0,
            missing = missing,
        ),
    )
}
