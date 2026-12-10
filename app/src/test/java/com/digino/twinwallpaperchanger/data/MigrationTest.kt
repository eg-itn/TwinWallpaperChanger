package com.digino.twinwallpaperchanger.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.digino.twinwallpaperchanger.data.db.AppDatabase
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * DB 마이그레이션(plan-1.1.0.md §4.4). export한 버전 1 스키마(app/schemas)로 DB를 만들고 데이터를 넣은 뒤,
 * 앱과 같은 방식(Room + [AppDatabase.MIGRATION_1_2])으로 연다. Room은 마이그레이션 결과가 버전 2 엔티티와
 * 다르면 열 때 예외를 던진다.
 *
 * room-testing의 MigrationTestHelper는 스키마를 APK assets에서 읽는데, Robolectric 단위 테스트에는
 * 테스트 소스 세트의 assets가 들어가지 않아서 쓰지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val dbFile = context.getDatabasePath(DB_NAME)

    @After
    fun deleteDb() {
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun `1에서 2로 올리면 앨범 순서가 화면 종류별 만든 순서가 되고 다른 데이터는 그대로다`() {
        createVersion1 { db ->
            db.execSQL(
                "INSERT INTO images (id, mediaId, displayName, relativePath, mimeType, sizeBytes, width, height, " +
                    "orientation, dateTaken, importedAt, missing) VALUES (1, 100, 'a.jpg', 'Pictures/', 'image/jpeg', 1, 10, 20, 0, NULL, 5, 0)",
            )
            // 외부 3개(5와 6은 createdAt이 같다), 내부 2개. id 순서와 만든 순서가 어긋나게 넣는다.
            db.execSQL("INSERT INTO albums (id, screen, name, createdAt, currentImageId) VALUES (7, 'OUTER', 'o-last', 300, NULL)")
            db.execSQL("INSERT INTO albums (id, screen, name, createdAt, currentImageId) VALUES (6, 'OUTER', 'o-tie2', 100, 1)")
            db.execSQL("INSERT INTO albums (id, screen, name, createdAt, currentImageId) VALUES (5, 'OUTER', 'o-tie1', 100, NULL)")
            db.execSQL("INSERT INTO albums (id, screen, name, createdAt, currentImageId) VALUES (9, 'INNER', 'i-first', 50, NULL)")
            db.execSQL("INSERT INTO albums (id, screen, name, createdAt, currentImageId) VALUES (8, 'INNER', 'i-second', 60, NULL)")
            db.execSQL("INSERT INTO album_images (albumId, imageId, position, addedAt) VALUES (6, 1, 0, 5)")
            db.execSQL(
                "INSERT INTO image_crops (imageId, screen, cropLeft, cropTop, cropRight, cropBottom, updatedAt) " +
                    "VALUES (1, 'OUTER', 0.1, 0.2, 0.3, 0.4, 5)",
            )
            db.execSQL("INSERT INTO screen_states (screen, activeAlbumId, elapsedMs, pendingSwitch) VALUES ('OUTER', 6, 1234, 1)")
        }

        val room = Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        try {
            val db = room.openHelper.writableDatabase // 여기서 마이그레이션과 스키마 검증
            assertEquals(2, db.version)
            db.query("SELECT screen, id, position FROM albums ORDER BY screen, position").use { c ->
                val rows = buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getLong(1), c.getInt(2))) }
                assertEquals(
                    listOf(
                        Triple("INNER", 9L, 0), Triple("INNER", 8L, 1),
                        Triple("OUTER", 5L, 0), Triple("OUTER", 6L, 1), Triple("OUTER", 7L, 2),
                    ),
                    rows,
                )
            }
            db.query("SELECT name, createdAt, currentImageId FROM albums WHERE id = 6").use { c ->
                c.moveToFirst()
                assertEquals("o-tie2", c.getString(0))
                assertEquals(100L, c.getLong(1))
                assertEquals(1L, c.getLong(2))
            }
            db.query("SELECT COUNT(*) FROM album_images WHERE albumId = 6 AND imageId = 1 AND position = 0").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
            db.query("SELECT cropLeft, cropBottom FROM image_crops WHERE imageId = 1 AND screen = 'OUTER'").use { c ->
                c.moveToFirst()
                assertEquals(0.1f, c.getFloat(0), 1e-6f)
                assertEquals(0.4f, c.getFloat(1), 1e-6f)
            }
            db.query("SELECT activeAlbumId, elapsedMs, pendingSwitch FROM screen_states WHERE screen = 'OUTER'").use { c ->
                c.moveToFirst()
                assertEquals(6L, c.getLong(0))
                assertEquals(1234L, c.getLong(1))
                assertEquals(1, c.getInt(2))
            }
        } finally {
            room.close()
        }
    }

    /** export한 버전 1 스키마 그대로 테이블·인덱스·Room 메타데이터를 만든다. */
    private fun createVersion1(fill: (SQLiteDatabase) -> Unit) {
        val schema = JSONObject(File(SCHEMA_DIR, "1.json").readText()).getJSONObject("database")
        dbFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            fill(db)
            db.version = 1
        }
    }

    private companion object {
        const val DB_NAME = "migration-test.db"
        /** 단위 테스트의 작업 폴더는 app 모듈이다. */
        val SCHEMA_DIR = File("schemas/com.digino.twinwallpaperchanger.data.db.AppDatabase")
    }
}
