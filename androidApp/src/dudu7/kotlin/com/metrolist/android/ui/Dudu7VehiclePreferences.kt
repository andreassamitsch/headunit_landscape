package com.metrolist.android.ui

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import com.metrolist.music.variant.VehicleTabOrderStore

internal data class Dudu7VehiclePreferences(
    val alwaysStart: Boolean = true,
    val startLyrics: Boolean = false,
    val paneWeight: Float = 0.5f,
    val frosted: Boolean = false,
    val glass: Int = 55,
    val blur: Int = 12,
    val texture: Boolean = false,
    val textureStrength: Int = 35,
    val backgroundBlur: Int = 120,
    val backgroundScrim: Int = 35,
    val autoCenter: Boolean = true,
    val swipeRemove: Boolean = true,
    val keepScreenOn: Boolean = true,
    val hiddenTabs: Set<String> = emptySet(),
)

internal object Dudu7VehicleSettings {
    private const val NAME = "dudu7_vehicle_ui"
    private val migrationLock = Mutex()
    fun read(context: Context): Dudu7VehiclePreferences {
        val p = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        return Dudu7VehiclePreferences(
            p.getBoolean("dudu7AlwaysStartPlayer", true),
            p.getBoolean("dudu7StartWithLyrics", false),
            p.getFloat("dudu7PlayerPaneWeight", 0.5f).coerceIn(0.35f, 0.65f),
            p.getBoolean("dudu7FrostedIce", false),
            p.getInt("dudu7FrostedGlassStrength", 55).coerceIn(0, 100),
            p.getInt("dudu7FrostedBlurStrength", 12).coerceIn(0, 24),
            p.getBoolean("dudu7FrostTextureEnabled", false),
            p.getInt("dudu7FrostTextureStrength", 35).coerceIn(0, 100),
            p.getInt("dudu7BackgroundBlurStrength", 120).coerceIn(0, 160),
            p.getInt("dudu7BackgroundBottomScrimStrength", 35).coerceIn(0, 100),
            p.getBoolean("dudu7AutoCenterQueue", true),
            p.getBoolean("dudu7SwipeToRemoveQueue", true),
            p.getBoolean("keepScreenOn", true),
            VehicleTabOrderStore.optionalHiddenTabs(p.getStringSet("hiddenVehicleTabs", emptySet()).orEmpty()),
        )
    }

    fun write(context: Context, v: Dudu7VehiclePreferences) {
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("dudu7AlwaysStartPlayer", v.alwaysStart)
            .putBoolean("dudu7StartWithLyrics", v.startLyrics)
            .putFloat("dudu7PlayerPaneWeight", v.paneWeight)
            .putBoolean("dudu7FrostedIce", v.frosted)
            .putInt("dudu7FrostedGlassStrength", v.glass)
            .putInt("dudu7FrostedBlurStrength", v.blur)
            .putBoolean("dudu7FrostTextureEnabled", v.texture)
            .putInt("dudu7FrostTextureStrength", v.textureStrength)
            .putInt("dudu7BackgroundBlurStrength", v.backgroundBlur)
            .putInt("dudu7BackgroundBottomScrimStrength", v.backgroundScrim)
            .putBoolean("dudu7AutoCenterQueue", v.autoCenter)
            .putBoolean("dudu7SwipeToRemoveQueue", v.swipeRemove)
            .putBoolean("keepScreenOn", v.keepScreenOn)
            .putStringSet("hiddenVehicleTabs", VehicleTabOrderStore.optionalHiddenTabs(v.hiddenTabs))
            .apply()
    }

    suspend fun migrate(context: Context): Dudu7VehiclePreferences = migrationLock.withLock { withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean("legacyImported", false)) return@withContext read(context)
        val original = File(context.filesDir, "datastore/settings.preferences_pb")
        if (original.isFile) {
            // Read only a private snapshot; do not open a second DataStore on the live KMP file.
            val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "dudu7-ui-").toFile()
            val copy = File(dir, "snapshot.preferences_pb")
            val job = SupervisorJob()
            try {
                original.copyTo(copy)
                val data = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO), produceFile = { copy }).data.first()
                val keys = setOf("dudu7AlwaysStartPlayer", "dudu7StartWithLyrics", "dudu7PlayerPaneWeight", "dudu7FrostedIce",
                    "dudu7FrostedGlassStrength", "dudu7FrostedBlurStrength", "dudu7FrostTextureEnabled", "dudu7FrostTextureStrength",
                    "dudu7BackgroundBlurStrength", "dudu7BackgroundBottomScrimStrength", "dudu7AutoCenterQueue",
                    "dudu7SwipeToRemoveQueue", "keepScreenOn", "webRadioViewType", "fmRadioViewType", "queueEditLock", "resumeOnBluetoothConnect")
                val edit = prefs.edit()
                data.asMap().forEach { (key, value) ->
                    if (key.name in keys && !prefs.contains(key.name)) when (value) {
                        is Boolean -> edit.putBoolean(key.name, value)
                        is Int -> edit.putInt(key.name, value)
                        is Float -> edit.putFloat(key.name, value)
                        is String -> edit.putString(key.name, value)
                    }
                }
                check(edit.commit())
                Settings.shared.isQueueLocked = prefs.getBoolean("queueEditLock", false)
                Settings.shared.resumeOnBluetoothConnect = prefs.getBoolean("resumeOnBluetoothConnect", true)
            } finally {
                job.cancelAndJoin()
                dir.deleteRecursively()
            }
        }
        check(prefs.edit().putBoolean("legacyImported", true).commit())
        read(context)
    } }
}

internal enum class Dudu7RadioViewType {
    LIST,
    GRID;

    fun toggle(): Dudu7RadioViewType =
        when (this) {
            LIST -> GRID
            GRID -> LIST
        }
}

@Composable
internal fun rememberDudu7RadioViewType(key: String, default: Dudu7RadioViewType): MutableState<Dudu7RadioViewType> {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("dudu7_vehicle_ui", Context.MODE_PRIVATE) }
    val state = remember(key) { mutableStateOf(runCatching { Dudu7RadioViewType.valueOf(prefs.getString(key, default.name).orEmpty().uppercase()) }.getOrDefault(default)) }
    LaunchedEffect(state.value) { prefs.edit().putString(key, state.value.name).apply() }
    return state
}

internal fun <T> MutableList<T>.moveDudu7Item(from: Int, to: Int) {
    if (from in indices && to in indices && from != to) add(to, removeAt(from))
}
