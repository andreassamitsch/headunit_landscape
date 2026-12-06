package com.metrolist.android.onboarding

import android.database.sqlite.SQLiteDatabase
import com.metrolist.android.BuildConfig
import java.io.File
import com.metrolist.shared.db.DATABASE_VERSION
import com.metrolist.shared.settings.Settings
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class Dudu7V38MigrationTest {
    @Test
    fun releasedV38LibraryMigratesWithoutLosingLikedSongsOrPlaylistOrder() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        Settings.replaceSharedForTest(Settings(MapSettings()))
        val original = context.getDatabasePath("song.db")
        try {
            original.parentFile?.mkdirs()
            SQLiteDatabase.openOrCreateDatabase(original, null).use { db ->
                requireNotNull(javaClass.getResourceAsStream("/db/dudu7-v38.sql")).bufferedReader().useLines { lines ->
                    lines.filter { it.isNotBlank() && !it.startsWith("--") }.forEach(db::execSQL)
                }
                db.execSQL("INSERT INTO song (id,title,duration,liked,totalPlayTime,isLocal) VALUES ('song1','Track A',240,1,30000,0)")
                db.execSQL("INSERT INTO song (id,title,duration,liked,totalPlayTime,isLocal) VALUES ('song2','Track B',180,0,0,0)")
                db.execSQL("INSERT INTO playlist (id,name,isEditable) VALUES ('playlist','My favourites',1)")
                db.execSQL("INSERT INTO playlist_song_map (playlistId,songId,position) VALUES ('playlist','song2',0),('playlist','song1',1)")
            }
            val migration = LegacyInstallMigration(context)
            assertTrue(migration.hasLegacyInstallation())
            migration.migrate().getOrThrow()
            assertFalse(migration.hasLegacyInstallation())
            if (BuildConfig.IS_DUDU7_CANDIDATE) {
                val recovery = requireNotNull(LegacyInstallMigration.latestRecoveryCopy(context))
                SQLiteDatabase.openDatabase(recovery.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                    assertEquals(38, db.version)
                }
            }
            SQLiteDatabase.openDatabase(original.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                assertEquals(DATABASE_VERSION, db.version)
                db.rawQuery("SELECT title,liked FROM song WHERE id='song1'", null).use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("Track A", c.getString(0))
                    assertEquals(1, c.getInt(1))
                }
                db.rawQuery("SELECT songId FROM playlist_song_map WHERE playlistId='playlist' ORDER BY position", null).use { c ->
                    val ids = buildList { while (c.moveToNext()) add(c.getString(0)) }
                    assertEquals(listOf("song2","song1"), ids)
                }
            }
        } finally {
            context.deleteDatabase("song.db")
            File(context.filesDir, "legacy-library-recovery").deleteRecursively()
            Settings.replaceSharedForTest(null)
        }
    }
}
