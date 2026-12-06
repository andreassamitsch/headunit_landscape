@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.metrolist.android.playback

import android.content.Intent
import com.metrolist.android.utils.isDudu7FytDevice
import com.metrolist.music.playback.Dudu7FmSessionBoundary
import com.metrolist.music.playback.Dudu7FmSessionPlayer
import com.metrolist.music.playback.Dudu7SyuRadioIpc
import com.metrolist.music.playback.PhysicalFmMediaKeyBridge
import com.metrolist.music.radio.fyt.FytPhysicalRadio
import android.os.Build
import android.view.KeyEvent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.metrolist.music.playback.Dudu7FmMediaButtonRouting
import com.metrolist.music.radio.RadioStation
import com.metrolist.music.radio.orderWebRadioFavourites
import com.metrolist.music.radio.webRadioFavouriteStartIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.net.URI

internal data class Dudu7WebRadioState(
    val stationId: String? = null,
    val stationName: String? = null,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val artwork: String? = null,
    val track: String? = null,
)

internal object Dudu7RadioRegistry {
    private val _host = MutableStateFlow<Dudu7WebRadioHost?>(null)
    val host = _host.asStateFlow()

    fun install(value: Dudu7WebRadioHost) {
        _host.value = value
    }

    fun remove(value: Dudu7WebRadioHost) {
        if (_host.value === value) _host.value = null
    }
}

internal fun isPreviewWebRadioUrl(value: String): Boolean =
    runCatching {
        val uri = URI(value.trim())
        (uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)) &&
            !uri.host.isNullOrBlank() && uri.userInfo == null
    }.getOrDefault(false)

internal fun createDudu7RadioHost(dependencies: Dudu7RadioHostDependencies): Dudu7RadioHost =
    Dudu7WebRadioHost(dependencies).also(Dudu7RadioRegistry::install)

/** Radio uses a separate Media3 timeline. The original KMP music queue is never replaced with radio IDs. */
internal class Dudu7WebRadioHost(private val dependencies: Dudu7RadioHostDependencies) : Dudu7RadioHost {
    private val _active = MutableStateFlow(false)
    override val active = _active.asStateFlow()
    private val _state = MutableStateFlow(Dudu7WebRadioState())
    val state = _state.asStateFlow()
    private var radioPlayer: ExoPlayer? = null
    private var fmPlayer: Dudu7FmSessionPlayer? = null
    @Volatile private var fmOwned = false
    private var fmShutdown: Job? = null
    private var fmObserver: Job? = null
    private var fmCommand: Job? = null
    val fmState = FytPhysicalRadio.state
    val fmSelected = MutableStateFlow(false)
    val fmAvailable: Boolean = dependencies.context.isDudu7FytDevice()
    private val fmBinding = Dudu7FmSessionBoundary.Binding(
        install = { context ->
            Dudu7FmMediaButtonRouting.install(context)
            Dudu7SyuRadioIpc.install(context)
        },
        canPowerOn = { fmOwned && !released },
    )
    private var pending: Job? = null
    private var suppressMusicCallback = false
    private var released = false
    private var orderedStations: List<RadioStation> = emptyList()
    private var lastWebStation: RadioStation? = null
    private var resumeMusicAfterRadio = false
    private val sourcePrefs = dependencies.context.getSharedPreferences("dudu7_source_playback", android.content.Context.MODE_PRIVATE)

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (!_active.value || fmOwned || player !== radioPlayer) return
            val station = orderedStations.getOrNull(player.currentMediaItemIndex)
            if (station != null && station != lastWebStation) {
                lastWebStation = station
                sourcePrefs.edit().putString("last_webradio_media_id", station.mediaId).apply()
            }
            _state.value = _state.value.copy(
                stationId = station?.uuid,
                stationName = station?.name,
                playing = player.isPlaying,
                loading = player.playbackState == Player.STATE_BUFFERING,
                artwork = player.mediaMetadata.artworkUri?.toString() ?: station?.favicon,
                track = player.mediaMetadata.title?.toString()?.takeIf { it != station?.name },
            )
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!_active.value || fmOwned) return
            _state.value = _state.value.copy(playing = false, loading = false, error = error.errorCodeName)
        }
    }

    fun activateWebRadio(favourites: List<RadioStation>) {
        val eligible = favourites.filter { isPreviewWebRadioUrl(it.streamUrl) }
        val lastId = sourcePrefs.getString("last_webradio_media_id", null)
        val station = lastWebStation?.takeIf { isPreviewWebRadioUrl(it.streamUrl) }
            ?: eligible.firstOrNull { it.mediaId == lastId }
            ?: eligible.firstOrNull()
        if (station != null) play(station, favourites) else stop()
    }

    fun activateMusic(resume: () -> Unit) {
        val shouldResume = resumeMusicAfterRadio
        resumeMusicAfterRadio = false
        stop()
        if (shouldResume) resume()
    }

    private fun rememberMusicState() {
        if (!_active.value && !fmOwned) resumeMusicAfterRadio = dependencies.musicPlayer.playWhenReady
    }

    fun play(station: RadioStation, favourites: List<RadioStation>) {
        if (released) return
        if (!isPreviewWebRadioUrl(station.streamUrl)) {
            _state.value = _state.value.copy(error = "Ungültige Radiostream-Adresse. HTTP und HTTPS werden unterstützt.")
            return
        }
        pending?.cancel()
        _state.value = _state.value.copy(loading = true, error = null)
        pending = dependencies.scope.launch {
            try {
                dependencies.awaitMusicRestore()
                if (released || !dependencies.canUseLocalRadio()) {
                    _state.value = _state.value.copy(loading = false, error = "Lokale Wiedergabe ist gerade nicht verfügbar.")
                    return@launch
                }
                rememberMusicState()
                stopFm()
                fmShutdown?.join()
                if (released || !dependencies.canUseLocalRadio()) return@launch
                val stations = orderWebRadioFavourites(station, favourites).filter { isPreviewWebRadioUrl(it.streamUrl) }
                val start = webRadioFavouriteStartIndex(station, stations)
                suppressMusicCallback = true
                try {
                    dependencies.pauseMusic()
                } finally {
                    suppressMusicCallback = false
                }
                val player = radioPlayer ?: ExoPlayer.Builder(dependencies.context)
                    .setMediaSourceFactory(
                        DefaultMediaSourceFactory(dependencies.context)
                            .setDataSourceFactory(
                                DefaultHttpDataSource.Factory()
                                    .setAllowCrossProtocolRedirects(true),
                            ),
                    )
                    .build()
                    .also {
                        it.setAudioAttributes(
                            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                            true,
                        )
                        it.setHandleAudioBecomingNoisy(true)
                        it.addListener(listener)
                        radioPlayer = it
                    }
                orderedStations = stations
                lastWebStation = station
                sourcePrefs.edit().putString("last_webradio_media_id", station.mediaId).apply()
                player.pause()
                player.stop()
                player.setMediaItems(stations.map(RadioStation::toMediaItem), start, C.TIME_UNSET)
                player.repeatMode = Player.REPEAT_MODE_ALL
                player.shuffleModeEnabled = false
                if (!_active.value) {
                    dependencies.session.setPlayer(player)
                    _active.value = true
                    dependencies.onSourceChanged(true)
                }
                _state.value = Dudu7WebRadioState(station.uuid, station.name, loading = true, artwork = station.favicon)
                player.prepare()
                player.play()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Timber.w(error, "Dudu7 preview WebRadio could not start")
                stopRadio(cancelPending = false)
                _state.value = Dudu7WebRadioState(error = "Radiowiedergabe konnte nicht gestartet werden.")
            }
        }
    }

    fun runFmCommand(command: () -> Unit) {
        if (!fmAvailable || released) return
        if (fmOwned && fmState.value.isActive) {
            command()
            return
        }
        fmCommand?.cancel()
        startFm()
        fmCommand = dependencies.scope.launch {
            val ready = withTimeoutOrNull(8_000L) { fmState.first { it.isActive && !it.isBusy } }
            if (ready != null && fmOwned && !released) command()
        }
    }

    fun startFm() {
        if (!fmAvailable || released || fmOwned) return
        pending?.cancel()
        pending = dependencies.scope.launch {
            try {
                dependencies.awaitMusicRestore()
                fmShutdown?.join()
                if (released || !dependencies.canUseLocalRadio()) return@launch
                rememberMusicState()
                stopWeb()
                _state.value = Dudu7WebRadioState()
                suppressMusicCallback = true
                try { dependencies.pauseMusic() } finally { suppressMusicCallback = false }
                dependencies.setRadioOutputBlocked(true)
                fmOwned = true
                if (fmPlayer == null) {
                    Dudu7FmSessionBoundary.bind(fmBinding)
                    try {
                        fmPlayer = Dudu7FmSessionPlayer(dependencies.context)
                    } catch (error: Throwable) {
                        Dudu7FmSessionBoundary.unbind(fmBinding)
                        throw error
                    }
                }
                Dudu7FmMediaButtonRouting.install(dependencies.context)
                Dudu7SyuRadioIpc.install(dependencies.context)
                dependencies.session.setPlayer(checkNotNull(fmPlayer))
                _active.value = true
                fmSelected.value = true
                dependencies.onSourceChanged(true)
                fmObserver?.cancel()
                fmObserver = dependencies.scope.launch {
                    var wasActive = false
                    fmState.collect { state ->
                        if (state.isActive) wasActive = true
                        if (fmOwned && !state.isActive && !state.isBusy && (wasActive || state.error != null)) {
                            _state.value = Dudu7WebRadioState(error = state.error)
                            stopFm()
                        }
                    }
                }
                FytPhysicalRadio.powerOn()
                // Restore the last selected FM favourite/frequency through the original backend.
            } catch (error: CancellationException) {
                stopFm()
                throw error
            } catch (error: Exception) {
                Timber.w(error, "FYT activation failed")
                stopFm()
                _state.value = Dudu7WebRadioState(error = "FM konnte nicht aktiviert werden.")
            }
        }
    }

    private fun stopWeb() {
        radioPlayer?.pause()
        radioPlayer?.stop()
        if (_active.value && !fmOwned) {
            dependencies.session.setPlayer(dependencies.musicPlayer)
            _active.value = false
            dependencies.onSourceChanged(false)
        }
        radioPlayer?.clearMediaItems()
        orderedStations = emptyList()
    }

    private fun stopFm() {
        fmCommand?.cancel()
        fmCommand = null
        if (!fmOwned) return
        fmOwned = false
        fmSelected.value = false
        fmObserver?.cancel()
        fmObserver = null
        // Disallow any new tuner command immediately. Keep KMP output silent until shutdown finishes.
        val shutdown = FytPhysicalRadio.powerOff()
        fmShutdown = shutdown
        if (_active.value) {
            dependencies.session.setPlayer(dependencies.musicPlayer)
            _active.value = false
            dependencies.onSourceChanged(false)
        }
        dependencies.scope.launch {
            shutdown.join()
            if (!fmOwned && fmShutdown === shutdown) dependencies.setRadioOutputBlocked(false)
        }
    }

    fun toggle() {
        if (fmOwned) {
            if (fmState.value.isActive) FytPhysicalRadio.toggleMute()
            return
        }
        val player = radioPlayer ?: return
        if (!_active.value) return
        if (player.playWhenReady) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }

    fun adjacent(next: Boolean) {
        if (fmOwned) {
            PhysicalFmMediaKeyBridge.handleDirection(next)
            return
        }
        val player = radioPlayer ?: return
        if (!_active.value) return
        if (orderedStations.isEmpty()) return
        val target = (player.currentMediaItemIndex + (if (next) 1 else -1)).mod(orderedStations.size)
        _state.value = _state.value.copy(error = null)
        player.seekToDefaultPosition(target)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    fun stop() = stopRadio(cancelPending = true)

    private fun stopRadio(cancelPending: Boolean) {
        if (cancelPending) {
            pending?.cancel()
            pending = null
        }
        stopFm()
        stopWeb()
        _state.value = Dudu7WebRadioState()
    }

    override fun onMusicCommand() {
        if (!released && !suppressMusicCallback && (_active.value || pending?.isActive == true)) stop()
    }

    override fun handleMediaButton(intent: Intent): Boolean {
        if (!_active.value) return false
        val event = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
        } ?: return false
        val direction = Dudu7FmMediaButtonRouting.directionFor(event.action, event.keyCode, event.repeatCount)
            ?: return false
        if (fmOwned) return PhysicalFmMediaKeyBridge.handleDirection(direction)
        adjacent(direction)
        return true
    }

    override fun release() {
        if (released) return
        released = true
        stop()
        radioPlayer?.removeListener(listener)
        radioPlayer?.release()
        radioPlayer = null
        fmPlayer?.release()
        fmPlayer = null
        val shutdown = fmShutdown
        if (shutdown != null) {
            shutdown.invokeOnCompletion {
                Dudu7SyuRadioIpc.release()
                Dudu7FmMediaButtonRouting.uninstall()
                Dudu7FmSessionBoundary.unbind(fmBinding)
            }
        } else {
            Dudu7FmSessionBoundary.unbind(fmBinding)
        }
        Dudu7RadioRegistry.remove(this)
    }
}
