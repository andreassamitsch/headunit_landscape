@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.metrolist.music.playback

import androidx.media3.common.MediaItem
import com.metrolist.music.radio.isRadioMediaId

internal enum class Dudu7PlaybackSource {
    YT_MUSIC,
    WEBRADIO,
    FM,
}

internal data class Dudu7QueueSnapshot(
    val title: String?,
    val items: List<MediaItem>,
    val currentIndex: Int,
    val currentPositionMs: Long,
    val playWhenReady: Boolean,
    val repeatMode: Int,
    val shuffleModeEnabled: Boolean,
) {
    init {
        require(items.isNotEmpty())
    }

    val safeIndex: Int
        get() = currentIndex.coerceIn(0, items.lastIndex)

    val currentMediaId: String?
        get() = items.getOrNull(safeIndex)?.mediaId

    fun belongsTo(source: Dudu7PlaybackSource): Boolean {
        val allRadio = items.all { isRadioMediaId(it.mediaId) }
        val containsRadio = items.any { isRadioMediaId(it.mediaId) }
        return when (source) {
            Dudu7PlaybackSource.YT_MUSIC -> !containsRadio
            Dudu7PlaybackSource.WEBRADIO -> allRadio
            Dudu7PlaybackSource.FM -> false
        }
    }

    fun queueUiState(): Dudu7QueueUiState =
        Dudu7QueueUiState(
            title = title,
            mediaIds = items.map { it.mediaId },
            currentIndex = safeIndex,
        )
}

internal data class Dudu7QueueUiState(
    val title: String?,
    val mediaIds: List<String>,
    val currentIndex: Int,
)

internal class Dudu7SourcePlaybackMemory {
    private val snapshots = mutableMapOf<Dudu7PlaybackSource, Dudu7QueueSnapshot>()

    var activeSource: Dudu7PlaybackSource? = null
    private var pendingUserYtSelection = false

    fun save(
        source: Dudu7PlaybackSource,
        snapshot: Dudu7QueueSnapshot,
    ): Boolean {
        if (!snapshot.belongsTo(source)) return false
        snapshots[source] = snapshot
        return true
    }

    fun snapshot(source: Dudu7PlaybackSource): Dudu7QueueSnapshot? = snapshots[source]

    fun markUserYtSelection(requiresRestoreBypass: Boolean) {
        pendingUserYtSelection = requiresRestoreBypass
        activeSource = Dudu7PlaybackSource.YT_MUSIC
    }

    fun consumeUserYtSelection(): Boolean {
        val pending = pendingUserYtSelection
        pendingUserYtSelection = false
        return pending
    }
}
