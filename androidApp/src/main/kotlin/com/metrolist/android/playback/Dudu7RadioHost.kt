package com.metrolist.android.playback

import android.content.Context
import android.content.Intent
import androidx.media3.common.Player
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal interface Dudu7RadioHost {
    val active: StateFlow<Boolean>
    fun onMusicCommand()
    fun handleMediaButton(intent: Intent): Boolean
    fun release()
}

internal object NoDudu7RadioHost : Dudu7RadioHost {
    override val active: StateFlow<Boolean> = MutableStateFlow(false)
    override fun onMusicCommand() = Unit
    override fun handleMediaButton(intent: Intent) = false
    override fun release() = Unit
}

internal data class Dudu7RadioHostDependencies(
    val context: Context,
    val scope: CoroutineScope,
    val session: MediaLibrarySession,
    val musicPlayer: Player,
    val awaitMusicRestore: suspend () -> Unit,
    val canUseLocalRadio: () -> Boolean,
    val pauseMusic: () -> Unit,
    val setRadioOutputBlocked: (Boolean) -> Unit,
    val onSourceChanged: (Boolean) -> Unit,
)
