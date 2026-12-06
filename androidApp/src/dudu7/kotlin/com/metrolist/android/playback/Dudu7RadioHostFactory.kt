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
import androidx.media3.common.Metadata
import androidx.media3.extractor.metadata.icy.IcyInfo
import com.metrolist.music.radio.WebRadioNowPlayingResolver
import com.metrolist.music.recognition.Dudu7StreamRecognition
import com.metrolist.shared.model.SongItem
import androidx.media3.exoplayer.ExoPlayer
import com.metrolist.music.radio.Dudu7RadioHttp
import kotlinx.coroutines.delay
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
    val artist: String? = null,
    val stationLogo: String? = null,
    val hasTrackMetadata: Boolean = false,
    val trackCover: String? = null,
    val resolvedSong: SongItem? = null,
    val recognizing: Boolean = false,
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

    private var recognitionJob: Job? = null
    private var liveRecovery: Job? = null
    private var liveRecoveryAttempts = 0
    private var trackEpoch = 0L
    private val trackResolver = WebRadioNowPlayingResolver(dependencies.scope) { track ->
        val old = _state.value
        _state.value = old.copy(track = track.title.takeIf { it.isNotBlank() }, artist = track.artist,
            artwork = track.cover ?: old.stationLogo, trackCover = track.cover,
            hasTrackMetadata = track.clear, resolvedSong = track.song)
    }

    private fun clearTrack() {
        trackEpoch++
        recognitionJob?.cancel()
        recognitionJob = null
        trackResolver.clear()
        _state.value = _state.value.copy(recognizing = false)
    }

    private fun acceptTitle(raw: String) {
        val station = lastWebStation ?: return
        if (!_active.value || fmOwned) return
        if (trackResolver.accept(station, raw)) {
            trackEpoch++
            recognitionJob?.cancel()
            recognitionJob = null
            _state.value = _state.value.copy(recognizing = false)
        }
    }

    fun recognizeCurrentTrack() {
        val player = radioPlayer ?: return
        val station = lastWebStation ?: return
        val uri = player.currentMediaItem?.localConfiguration?.uri?.toString() ?: return
        if (!_active.value || fmOwned || recognitionJob?.isActive == true || !isPreviewWebRadioUrl(uri)) return
        val epoch = ++trackEpoch
        recognitionJob = dependencies.scope.launch {
            _state.value = _state.value.copy(recognizing = true, error = null)
            try {
                val result = Dudu7StreamRecognition.recognize(dependencies.context, uri)
                if (epoch == trackEpoch && _active.value && !fmOwned && lastWebStation?.uuid == station.uuid) trackResolver.recognize(result)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                Timber.w(e, "WebRadio fingerprint failed")
                if (epoch == trackEpoch && _active.value && !fmOwned && lastWebStation?.uuid == station.uuid) {
                    android.widget.Toast.makeText(dependencies.context, "Musik konnte nicht erkannt werden", android.widget.Toast.LENGTH_SHORT).show()
                }
            } finally {
                if (epoch == trackEpoch) _state.value = _state.value.copy(recognizing = false)
            }
        }
    }

    private fun cancelLiveRecovery() {
        liveRecovery?.cancel()
        liveRecovery = null
        liveRecoveryAttempts = 0
    }

    private fun synchronizeStation(player: Player) {
        val station = orderedStations.getOrNull(player.currentMediaItemIndex) ?: return
        if (station.uuid != _state.value.stationId) {
            cancelLiveRecovery()
            clearTrack()
            lastWebStation = station
            sourcePrefs.edit().putString("last_webradio_media_id", station.mediaId).apply()
            _state.value = Dudu7WebRadioState(station.uuid, station.name, artwork = station.favicon, stationLogo = station.favicon)
        }
    }

    private val listener = object : Player.Listener {
        override fun onMetadata(metadata: Metadata) {
            if (!_active.value || fmOwned) return
            radioPlayer?.let(::synchronizeStation)
            for (i in 0 until metadata.length()) {
                (metadata.get(i) as? IcyInfo)?.title?.let(::acceptTitle)
            }
        }
        override fun onEvents(player: Player, events: Player.Events) {
            if (!_active.value || fmOwned || player !== radioPlayer) return
            synchronizeStation(player)
            val station = orderedStations.getOrNull(player.currentMediaItemIndex)
            _state.value = _state.value.copy(
                playing = player.isPlaying,
                loading = player.playbackState == Player.STATE_BUFFERING,
            )
            if (events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) {
                val title = player.mediaMetadata.title?.toString().orEmpty()
                val artist = player.mediaMetadata.artist?.toString()?.takeUnless { it == "WebRadio" || it == station?.name }
                if (title.isNotBlank() && title != station?.name) {
                    acceptTitle(if (!artist.isNullOrBlank() && !title.startsWith(artist, ignoreCase = true)) "$artist - $title" else title)
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!_active.value || fmOwned) return
            val player = radioPlayer ?: return
            val station = lastWebStation
            Timber.w(error, "WebRadio playback error %s (%s)", error.errorCodeName, station?.name)
            val hls = player.currentMediaItem?.localConfiguration?.mimeType == androidx.media3.common.MimeTypes.APPLICATION_M3U8
            if (hls && station != null && player.playWhenReady && liveRecoveryAttempts < 2 &&
                Dudu7RadioHttp.recoverableLiveError(error.errorCode)) {
                if (liveRecovery?.isActive == true) return
                val attempt = ++liveRecoveryAttempts
                _state.value = _state.value.copy(playing = false, loading = true, error = null)
                liveRecovery = dependencies.scope.launch {
                    delay(1_000L * attempt)
                    if (_active.value && !fmOwned && player === radioPlayer && player.playWhenReady &&
                        station.uuid == lastWebStation?.uuid) {
                        liveRecovery = null
                        player.seekToDefaultPosition()
                        player.prepare()
                        player.play()
                    }
                }
            } else {
                _state.value = _state.value.copy(playing = false, loading = false, error = error.errorCodeName)
            }
        }
    }

    fun activateWebRadio(favourites: List<RadioStation>) {
        val eligible = favourites.filter { isPreviewWebRadioUrl(it.streamUrl) }
        val lastId = sourcePrefs.getString("last_webradio_media_id", null)
        val station = eligible.firstOrNull { it.uuid == lastWebStation?.uuid }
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
                                Dudu7RadioHttp.factory(),
                            ),
                    )
                    .build()
                    .also {
                        it.setAudioAttributes(
                            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                            true,
                        )
                        it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
                        it.setHandleAudioBecomingNoisy(true)
                        it.addListener(listener)
                        radioPlayer = it
                    }
                cancelLiveRecovery()
                clearTrack()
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
                _state.value = Dudu7WebRadioState(station.uuid, station.name, loading = true, artwork = station.favicon, stationLogo = station.favicon)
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
        cancelLiveRecovery()
        radioPlayer?.pause()
        radioPlayer?.stop()
        if (_active.value && !fmOwned) {
            dependencies.session.setPlayer(dependencies.musicPlayer)
            _active.value = false
            dependencies.onSourceChanged(false)
        }
        radioPlayer?.clearMediaItems()
        orderedStations = emptyList()
        clearTrack()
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
        if (player.playWhenReady && player.playbackState != Player.STATE_IDLE) {
            cancelLiveRecovery()
            player.pause()
        } else {
            cancelLiveRecovery()
            if (player.playbackState == Player.STATE_IDLE) { player.seekToDefaultPosition(); player.prepare() }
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
        cancelLiveRecovery()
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
