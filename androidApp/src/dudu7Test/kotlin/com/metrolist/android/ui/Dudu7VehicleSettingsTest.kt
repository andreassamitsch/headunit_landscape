package com.metrolist.android.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.edit
import com.metrolist.shared.settings.Settings
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class Dudu7VehicleSettingsTest {
    @Test
    fun importsLegacyVisualValuesWithoutOpeningLiveDatastoreOrOverwritingNewChoices() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        Settings.replaceSharedForTest(Settings(MapSettings()))
        val legacy = File(context.filesDir, "datastore/settings.preferences_pb")
        legacy.parentFile?.mkdirs()
        val job = SupervisorJob()
        try {
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO), produceFile = { legacy })
            store.edit {
                it[booleanPreferencesKey("dudu7AlwaysStartPlayer")] = true
                it[booleanPreferencesKey("dudu7StartWithLyrics")] = true
                it[booleanPreferencesKey("dudu7FrostedIce")] = true
                it[floatPreferencesKey("dudu7PlayerPaneWeight")] = 0.56f
                it[intPreferencesKey("dudu7FrostedGlassStrength")] = 72
                it[intPreferencesKey("dudu7FrostedBlurStrength")] = 18
                it[stringPreferencesKey("fmRadioViewType")] = "GRID"
                it[booleanPreferencesKey("queueEditLock")] = false
            }
            job.cancelAndJoin()
            val originalBytes = legacy.readBytes()
            val p = Dudu7VehicleSettings.migrate(context)
            assertTrue(p.frosted)
            assertTrue(p.startLyrics)
            assertEquals(0.56f, p.paneWeight, 0.001f)
            assertEquals(72, p.glass)
            assertEquals(18, p.blur)
            assertEquals("GRID", context.getSharedPreferences("dudu7_vehicle_ui", 0).getString("fmRadioViewType", null))
            assertFalse(Settings.shared.isQueueLocked)
            Dudu7VehicleSettings.write(context, p.copy(glass = 40))
            assertEquals(40, Dudu7VehicleSettings.migrate(context).glass)
            assertArrayEquals(originalBytes, legacy.readBytes())
        } finally {
            job.cancelAndJoin()
            context.deleteSharedPreferences("dudu7_vehicle_ui")
            legacy.delete()
            Settings.replaceSharedForTest(null)
        }
    }
}
