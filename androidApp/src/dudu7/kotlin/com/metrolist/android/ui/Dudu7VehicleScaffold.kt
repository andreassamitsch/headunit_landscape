package com.metrolist.android.ui

import android.content.Context

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import com.metrolist.shared.ui.player.LocalVehicleQueueGlassAlpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.metrolist.android.R
import com.metrolist.android.listentogether.AndroidListenTogetherManager
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import com.metrolist.android.ui.player.MusicVideoSurface
import com.metrolist.shared.ui.components.LocalCompactVehiclePlaylist
import com.metrolist.shared.ui.components.SleepTimerDialog
import com.metrolist.shared.ui.components.LocalPopupBackdropProvider
import com.metrolist.shared.ui.components.PopupBackdropProvider
import com.metrolist.android.playback.Dudu7RadioRegistry
import com.metrolist.android.playback.Dudu7WebRadioHost
import com.metrolist.android.playback.Dudu7WebRadioState
import com.metrolist.android.playback.PlayerConnection
import com.metrolist.android.ui.theme.PlayerColorExtractor
import com.metrolist.android.utils.isDudu7FytDevice
import com.metrolist.android.utils.isAndroidTv
import com.metrolist.music.radio.RadioStationStore
import com.metrolist.music.radio.fyt.FmNowPlayingResolver
import com.metrolist.music.radio.fyt.FytPhysicalRadio
import com.metrolist.music.radio.fyt.ReliableFmStationLogoResolver
import com.metrolist.music.variant.*
import com.metrolist.music.ui.screens.radio.WebRadioScreen
import com.metrolist.music.ui.screens.radio.PhysicalRadioScreen
import com.metrolist.shared.model.isLive
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.lyrics.LyricsView
import com.metrolist.shared.ui.player.QueueScreen
import com.metrolist.shared.ui.player.rememberQueueSession
import com.metrolist.shared.viewmodels.PlayerViewModel
import kotlinx.coroutines.CancellationException
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import timber.log.Timber

private data class VehicleTab(val id: String, val label: String, val icon: Int)
private val vehicleTabs = listOf(
    VehicleTab("HOME", "Home", R.drawable.dudu7_home_outlined),
    VehicleTab("QUEUE", "Warteschlange", R.drawable.dudu7_queue_music),
    VehicleTab("LIBRARY", "Bibliothek", R.drawable.dudu7_library_music_outlined),
    VehicleTab("WEBRADIO", "WebRadio", R.drawable.dudu7_radio),
    VehicleTab("PHYSICAL_RADIO", "FM", R.drawable.dudu7_radio),
    VehicleTab("SEARCH", "Suche", R.drawable.dudu7_search),
    VehicleTab("HISTORY", "Hörverlauf", R.drawable.dudu7_history),
    VehicleTab("VEHICLE_SETTINGS", "Einstellungen", R.drawable.dudu7_settings),
)
private val paneTabs = setOf("QUEUE", "WEBRADIO", "PHYSICAL_RADIO", "VEHICLE_SETTINGS")
private val tabRoutes = mapOf("HOME" to "home", "QUEUE" to "vehicle_queue", "LIBRARY" to "library",
    "WEBRADIO" to "vehicle_webradio", "PHYSICAL_RADIO" to "vehicle_physical_radio", "SEARCH" to "search", "HISTORY" to "history", "VEHICLE_SETTINGS" to "vehicle_settings")

@Composable
internal fun rememberDudu7VehicleMode(isTv: Boolean): MutableState<Boolean> {
    val context = LocalContext.current
    val mode = rememberSaveable(isTv) { mutableStateOf(!isTv && Dudu7VehicleSettings.read(context).alwaysStart) }
    LaunchedEffect(isTv) {
        if (!isTv) {
            try { mode.value = Dudu7VehicleSettings.migrate(context).alwaysStart }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Timber.w(e, "Could not import Dudu7 visual preferences") }
        }
    }
    return mode
}

@Composable
internal fun Dudu7VehicleModeButton(mode: MutableState<Boolean>) {
    if (!LocalContext.current.isAndroidTv() && !mode.value) {
        TextButton(onClick = { mode.value = true }) { Text("Player") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Dudu7VehicleScaffold(
    mode: MutableState<Boolean>,
    connection: PlayerConnection,
    viewModel: PlayerViewModel,
    routeKey: Any?,
    routeTab: String,
    onNavigate: (String) -> Unit,
    onSearch: (String) -> Unit,
    onAlbum: (String) -> Unit,
    onArtist: (String) -> Unit,
    onListenTogether: () -> Unit,
    onLyricsVisible: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    if (!mode.value) { content(); return }
    val context = LocalContext.current
    var prefs by remember { mutableStateOf(Dudu7VehicleSettings.read(context)) }
    LaunchedEffect(context) {
        try { prefs = Dudu7VehicleSettings.migrate(context) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { Timber.w(e, "Vehicle preference migration failed") }
    }
    val changePrefs: (Dudu7VehiclePreferences) -> Unit = {
        prefs = it
        Dudu7VehicleSettings.write(context, it)
    }
    val fy = remember(context) { context.isDudu7FytDevice() }
    val available = remember(fy) { vehicleTabs.filter { it.id != "PHYSICAL_RADIO" || fy } }
    val panePrefs = remember(context) { context.getSharedPreferences("dudu7_vehicle_pane", Context.MODE_PRIVATE) }
    var selected by rememberSaveable {
        mutableStateOf(tabRoutes.entries.firstOrNull { it.value == panePrefs.getString("last_main_tab_route", null) }?.key
            ?.takeIf { id -> available.any { it.id == id } && id !in prefs.hiddenTabs } ?: "QUEUE")
    }
    var fullOrder by remember(available) {
        mutableStateOf(VehicleTabOrderStore.read(context, vehicleTabs.map { it.id }))
    }
    val availableIds = available.map { it.id }.toSet()
    val hiddenForDisplay = prefs.hiddenTabs + (vehicleTabs.map { it.id }.toSet() - availableIds)
    val ordered = VehicleTabOrderStore.visibleOrder(fullOrder, hiddenForDisplay).mapNotNull { id -> available.find { it.id == id } }
    val tabState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(tabState) { from, to ->
        fullOrder = VehicleTabOrderStore.moveVisible(fullOrder, hiddenForDisplay, from.index, to.index)
        VehicleTabOrderStore.persist(context, fullOrder)
    }
    LaunchedEffect(prefs.hiddenTabs, available) {
        if (selected in prefs.hiddenTabs || selected !in availableIds) {
            selected = "QUEUE"
            panePrefs.edit().putString("last_main_tab_route", "vehicle_queue").apply()
        }
    }
    val haptic = LocalHapticFeedback.current
    val host by Dudu7RadioRegistry.host.collectAsState()
    val radioHost = host
    val radio = radioHost?.state?.collectAsState()?.value ?: Dudu7WebRadioState()
    val fm = radioHost?.fmState?.collectAsState()?.value
    val fmSelected = radioHost?.fmSelected?.collectAsState()?.value == true
    val favourites by remember(context) { RadioStationStore.get(context) }.stations.collectAsState()
    val ui by viewModel.uiState.collectAsState()
    val song by connection.currentSong.collectAsState()
    val position by connection.currentPosition.collectAsState()
    val duration by connection.duration.collectAsState()
    val playing by connection.isPlaying.collectAsState()
    val fmTrack by FmNowPlayingResolver.state.collectAsState()
    var fmArtwork by remember { mutableStateOf<String?>(null) }
    val fmRevision by ReliableFmStationLogoResolver.revisions.collectAsState()
    LaunchedEffect(fmSelected, fm?.displayStation, fm?.frequency, fm?.pi, fm?.ecc, fmRevision) {
        fmArtwork = null
        if (fmSelected && fm != null) {
            fmArtwork = ReliableFmStationLogoResolver.resolve(context, fm.displayStation, fm.frequency, fm.pi, fm.ecc,
                allFrequencies = listOf(fm.frequency) + fm.alternativeFrequencies)
        }
    }
    val isRadio = fmSelected || radio.stationId != null
    val artwork = when {
        fmSelected -> fmTrack.coverUrl?.takeIf { fmTrack.stationName.equals(fm?.displayStation, ignoreCase = true) } ?: fmArtwork
        isRadio -> radio.artwork?.takeIf { it.isNotBlank() }
        else -> song?.thumbnail
    }
    val colors = MaterialTheme.colorScheme
    val fallback = colors.surface
    // Key both values to the current artwork: cancelled loads cannot leave
    // another song's accent behind. Reuse the original KMP palette extractor.
    var dominant by remember(artwork, fallback) { mutableStateOf(fallback) }
    var artworkAccent by remember(artwork, fallback) { mutableStateOf<Color?>(null) }
    LaunchedEffect(artwork, fallback) {
        if (!artwork.isNullOrBlank()) {
            try {
                val extracted = PlayerColorExtractor.extractColors(context, coil3.SingletonImageLoader.get(context), artwork, fallback)
                dominant = extracted?.dominant ?: fallback
                artworkAccent = extracted?.takeIf { it.dominant != fallback }?.gradient?.firstOrNull()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Timber.w(e, "Could not extract Dudu7 artwork color") }
        }
    }
    val textColor = Color.White
    val palette = remember(artworkAccent, colors.primary) {
        vehicleAccentPalette(artworkAccent ?: colors.primary)
    }
    val playerColors = remember(palette) {
        darkColorScheme(
            primary = palette.accent, onPrimary = palette.onAccent,
            primaryContainer = palette.selected, onPrimaryContainer = palette.onSelected,
            secondary = Color(0xFFD8D8D8), onSecondary = Color.Black,
            secondaryContainer = palette.inactiveTrack, onSecondaryContainer = Color.White,
            tertiary = palette.accent, onTertiary = palette.onAccent,
            onSurface = Color.White, onSurfaceVariant = Color(0xFFE0E0E0),
        )
    }
    val dynamicPaneBase = remember(colors, palette) {
        colors.copy(
            primary = palette.selected, onPrimary = palette.onSelected,
            primaryContainer = palette.selected, onPrimaryContainer = palette.onSelected,
            tertiary = palette.selected, onTertiary = palette.onSelected,
        )
    }
    val glassAlpha = prefs.glass.coerceIn(0, 100) / 100f
    // Legacy 13.7.83 applies the glass setting to every Material surface
    // role. Dialogs use surfaceContainerHigh and menus/cards may use
    // surfaceContainer or surfaceContainerHighest. Leaving those roles
    // opaque broke glass in independently rendered windows and subviews.
    // Keep the text/selection palette intact and scope this to Dudu7 only.
    fun glassSurface(color: Color): Color =
        androidx.compose.ui.graphics.lerp(color, dominant, 0.12f).copy(alpha = glassAlpha)
    val paneColors = if (prefs.frosted) playerColors.copy(
        background = glassSurface(playerColors.background),
        surface = glassSurface(playerColors.surface),
        surfaceDim = glassSurface(playerColors.surfaceDim),
        surfaceBright = glassSurface(playerColors.surfaceBright),
        surfaceVariant = glassSurface(playerColors.surfaceVariant),
        surfaceContainerLowest = glassSurface(playerColors.surfaceContainerLowest),
        surfaceContainerLow = glassSurface(playerColors.surfaceContainerLow),
        surfaceContainer = glassSurface(playerColors.surfaceContainer),
        surfaceContainerHigh = glassSurface(playerColors.surfaceContainerHigh),
        surfaceContainerHighest = glassSurface(playerColors.surfaceContainerHighest),
        surfaceTint = Color.Transparent,
    ) else dynamicPaneBase
    val videoVisible by connection.isVideoViewerVisible.collectAsState()
    val videoResource by connection.videoPlaybackResource.collectAsState()
    val videoActive = ui.isVideoModeActive && videoVisible
    val showVideo = !isRadio && videoActive && videoResource?.hasVideo == true
    val videoAvailable = dudu7CanToggleVideo(
        isRadio = isRadio, isGuest = AndroidListenTogetherManager.isGuestPlaybackLocked,
        enabled = Settings.shared.musicVideoPlaybackEnabled, hasSong = song != null,
        available = ui.isVideoAvailable, active = ui.isVideoModeActive, resolving = ui.isVideoModeResolving,
    )
    val canCoverSeek by rememberUpdatedState(!isRadio && duration > 0 && song?.isLive != true &&
        videoResource?.isLive != true && !AndroidListenTogetherManager.isGuestPlaybackLocked)
    val toggleVideo by rememberUpdatedState<(() -> Unit)?>(if (videoAvailable) {
        { connection.setVideoMode(!videoActive) }
    } else null)
    var updateRequest by rememberSaveable { mutableStateOf(0) }
    var sleepTimerOpen by rememberSaveable { mutableStateOf(false) }
    val sleepTimer by connection.sleepTimerState.collectAsState()
    var backdropSize by remember { mutableStateOf(IntSize.Zero) }
    var backdropOrigin by remember { mutableStateOf(Offset.Zero) }
    var paneOrigin by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current.density
    val blurred = rememberVehicleBackdrop(artwork, backdropSize, density, prefs.backgroundBlur, if (prefs.frosted) prefs.blur else 0)
    var showLyrics by rememberSaveable { mutableStateOf(prefs.startLyrics) }
    LaunchedEffect(prefs.startLyrics) { showLyrics = prefs.startLyrics }
    LaunchedEffect(showLyrics, ui.currentSong?.id, isRadio) {
        onLyricsVisible(showLyrics && !isRadio)
        if (showLyrics && !isRadio) ui.currentSong?.let { viewModel.loadLyrics(it) }
    }
    DisposableEffect(Unit) { onDispose { onLyricsVisible(false) } }
    val view = LocalView.current
    DisposableEffect(view, prefs.keepScreenOn) {
        val before = view.keepScreenOn
        if (prefs.keepScreenOn) view.keepScreenOn = true
        onDispose { view.keepScreenOn = before }
    }
    LaunchedEffect(Unit) { connection.ensureConnected() }
    val guest by AndroidListenTogetherManager.isGuestPlaybackLockedFlow.collectAsState()
    val volume by connection.volume.collectAsState()
    val playbackState by connection.playbackState.collectAsState()
    val likedIds by SongLikeState.likedSongIds.collectAsState()
    LaunchedEffect(connection) {
        connection.vehicleSongSelectionEvents.collect {
            selected = "QUEUE"
            panePrefs.edit().putString("last_main_tab_route", "vehicle_queue").apply()
        }
    }
    var lastRoute by remember { mutableStateOf(routeKey) }
    LaunchedEffect(routeKey) {
        if (lastRoute != routeKey) {
            lastRoute = routeKey
            if (selected in paneTabs || routeTab != "DETAIL") selected = if (routeTab == "DETAIL") "HOME" else routeTab
        }
    }
    val choose: (String) -> Unit = { tab ->
        selected = tab
        tabRoutes[tab]?.let { panePrefs.edit().putString("last_main_tab_route", it).apply() }
        when (tab) {
            "QUEUE" -> if (isRadio) radioHost?.activateMusic(connection::play)
            "WEBRADIO" -> radioHost?.activateWebRadio(favourites)
            "PHYSICAL_RADIO" -> radioHost?.startFm()
            "VEHICLE_SETTINGS" -> Unit
            else -> onNavigate(tab)
        }
    }
    val voice = rememberVehicleVoiceSearch(
        onSearch = { query -> selected = "SEARCH"; onSearch(query) },
        fallback = { choose("SEARCH") },
    )
    BackHandler(enabled = selected in paneTabs && (selected != "QUEUE" || "HOME" !in prefs.hiddenTabs)) {
        if ("HOME" !in prefs.hiddenTabs) choose("HOME") else { selected = "QUEUE"; panePrefs.edit().putString("last_main_tab_route", "vehicle_queue").apply() }
    }
    LaunchedEffect(selected, radioHost) {
        if (selected == "PHYSICAL_RADIO" && radioHost != null && !fmSelected) radioHost.startFm()
    }
    val popupGlass = if (prefs.frosted) VehiclePopupGlass(
        host = context.vehicleHostWindow(),
        blurDp = prefs.blur,
        tint = paneColors.surfaceContainerHigh,
    ) else null
    val sharedBackdrop = remember(popupGlass) {
        popupGlass?.takeIf { it.blurDp > 0 }?.let { glass ->
            object : PopupBackdropProvider {
                @Composable
                override fun backdrop(shape: androidx.compose.ui.graphics.Shape): Modifier =
                    popupBackdrop(glass, shape)
            }
        }
    }
    CompositionLocalProvider(
        LocalVehiclePopupGlass provides popupGlass,
        LocalPopupBackdropProvider provides sharedBackdrop,
    ) {
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().onGloballyPositioned {
        backdropSize = it.size
        backdropOrigin = it.positionInRoot()
    }) {
        MaterialTheme(colorScheme = paneColors) {
            Dudu7UpdateEntry(showButton = false, requestOpen = updateRequest)
            if (sleepTimerOpen) SleepTimerDialog(
                state = sleepTimer, onDismiss = { sleepTimerOpen = false },
                onStart = connection::startSleepTimer, onStopAfterCurrentSong = connection::stopAfterCurrentSong,
                onCancelTimer = connection::cancelSleepTimer,
            )
        }
        val portrait = maxHeight > maxWidth
        VehicleBackdropCanvas(
            bitmap = blurred?.background, rootSize = backdropSize, origin = Offset.Zero,
            base = dominant, scrim = prefs.backgroundScrim, modifier = Modifier.fillMaxSize(),
        )
        VehicleAdaptivePaneLayout(portrait, DUDU7_PLAYER_FRACTION, Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 8.dp)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (fmSelected) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        PhysicalRadioPlayerPane(
                            radio = FytPhysicalRadio,
                            onStart = { radioHost?.startFm() },
                            onStop = { radioHost?.stop() },
                            onSearch = { query -> selected = "SEARCH"; onSearch(query) },
                            onArtist = { id -> selected = "LIBRARY"; onArtist(id) },
                            titleColor = textColor,
                            secondaryTextColor = textColor.copy(alpha = 0.76f),
                            playButtonContainerColor = palette.accent,
                            playButtonContentColor = palette.onAccent,
                            sideButtonContentColor = textColor,
                            actionColor = palette.accent,
                        )
                    }
                } else if (song == null && !isRadio) {
                    // Legacy 13.7.83 keeps the empty state in the bottom controls slot.
                    // No transport, scrubber or lyrics until there is actual media.
                    Spacer(Modifier.weight(1f))
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    ) {
                        Text("Noch keine Wiedergabe", color = textColor, style = MaterialTheme.typography.headlineSmall)
                        Button(onClick = { selected = "LIBRARY"; onNavigate("LIKED") }) { Text("Songs, die ich mag") }
                        OutlinedButton(onClick = { choose("SEARCH") }) { Text("Musik suchen", color = textColor) }
                        OutlinedButton(onClick = { choose("LIBRARY") }) { Text("Mediathek öffnen", color = textColor) }
                    }
                } else {
                Box(Modifier.weight(1f).fillMaxWidth().padding(2.dp).clip(RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    if (showLyrics && !isRadio) {
                        LyricsView(
                            noLyricsText = "Keine Liedtexte verfügbar", autoScrollText = "Automatisch scrollen", lyricsProvidedBy = { "Liedtexte von " + it },
                            lyrics = ui.lyrics, songwriters = ui.lyricsSongwriters, agents = ui.lyricsAgents,
                            provider = ui.lyricsProvider, lyricsMeta = ui.lyricsMeta, currentPositionFlow = viewModel.currentPosition,
                            timingOffsetMs = ui.lyricsOffsetMs, isPlaying = playing, isLoading = ui.isLyricsLoading,
                            onSeek = { ms, source -> connection.seekTo(ms, source) }, textColor = textColor,
                            songId = ui.currentSong?.id, modifier = Modifier.fillMaxSize(),
                        )
                        IconButton(
                            onClick = { showLyrics = false },
                            modifier = Modifier.align(Alignment.TopStart).background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(24.dp)),
                        ) { Icon(painterResource(R.drawable.dudu7_lyrics), "Zurück zum Cover", tint = Color.White) }
                    } else {
                        if (showVideo) {
                            MusicVideoSurface(
                                player = connection.videoPlayer, artworkUrl = artwork,
                                modifier = Modifier.fillMaxSize(), cornerRadius = 12.dp,
                                fillContainer = true, cropVideoToFill = false, showControls = false,
                            )
                        } else if (artwork != null) {
                            AsyncImage(model = artwork, contentDescription = null,
                                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        } else {
                            Icon(painterResource(R.drawable.dudu7_music_note), contentDescription = null, tint = textColor.copy(alpha = 0.8f), modifier = Modifier.size(72.dp))
                        }
                        if (!isRadio && song != null) {
                            Box(Modifier.matchParentSize()
                                .semantics {
                                    contentDescription = if (showVideo) "Musikvideo" else "Albumcover"
                                    onClick(label = "Liedtext anzeigen") { showLyrics = true; true }
                                    if (videoAvailable) onLongClick(label = if (videoActive) "Zum Cover wechseln" else "Musikvideo anzeigen") {
                                        toggleVideo?.let { it(); true } ?: false
                                    }
                                }
                                .pointerInput(song?.id) {
                                    detectTapGestures(
                                        onTap = { showLyrics = true },
                                        onLongPress = { toggleVideo?.invoke() },
                                        onDoubleTap = { offset ->
                                            if (canCoverSeek) viewModel.seekBy(dudu7CoverSeekDelta(offset.x, size.width))
                                        },
                                    )
                                }
                                .pointerInput(song?.id) {
                                    var distance = 0f
                                    detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
                                        if (!guest && distance > 72.dp.toPx()) connection.skipToPrevious()
                                        if (!guest && distance < -72.dp.toPx()) connection.skipToNext()
                                    }) { change, amount -> change.consume(); distance += amount }
                                })
                        }
                    }
                    if (isRadio && !radio.trackCover.isNullOrBlank() && !radio.stationLogo.isNullOrBlank()) {
                        AsyncImage(model = radio.stationLogo, contentDescription = radio.stationName,
                            contentScale = ContentScale.Fit, modifier = Modifier.align(Alignment.TopStart).padding(6.dp).size(48.dp)
                                .clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.65f)))
                    }
                }
                var seek by remember(song?.id) { mutableStateOf<Long?>(null) }
                MaterialTheme(colorScheme = playerColors) {
                VehiclePlayerControls(
                    title = if (fmSelected) fm?.displayStation ?: "FM" else if (isRadio) radio.track ?: radio.stationName ?: "WebRadio" else song?.title ?: "Keine Wiedergabe",
                    artists = if (fmSelected) fm?.rt.orEmpty() else if (isRadio) radio.artist ?: radio.stationName ?: "WebRadio · Live" else song?.artists?.joinToString(", ") { it.name }.orEmpty(),
                    isPlaying = if (fmSelected) fm?.isActive == true && !fm.isMuted else if (isRadio) radio.playing else playing,
                    isEnded = !isRadio && playbackState == PlayerConnection.PlaybackState.ENDED, isGuest = guest, isMuted = if (guest) volume <= 0f else fm?.isMuted == true, isWebRadio = isRadio,
                    canSkipPrevious = !guest && (isRadio || song != null), canSkipNext = !guest && (isRadio || ui.canSkipNext),
                    sliderValue = seek ?: position, duration = duration, canSeek = !guest && !isRadio && duration > 0 && song?.isLive != true,
                    isFavorite = if (isRadio) radio.resolvedSong?.id?.let { it in likedIds } == true else ui.isLiked, likeEnabled = if (isRadio) radio.resolvedSong != null else song != null,
                    showRecognition = isRadio && radio.resolvedSong == null,
                    recognitionInProgress = radio.recognizing, shuffleModeEnabled = !isRadio && ui.isShuffleOn, repeatMode = if (isRadio) 0 else ui.repeatMode,
                    textColor = textColor, playButtonContainerColor = palette.accent,
                    playButtonContentColor = palette.onAccent, sideButtonContentColor = textColor,
                    onPrevious = { if (isRadio) radioHost?.adjacent(false) else connection.skipToPrevious() },
                    onPlayPause = { when {
                        guest -> connection.toggleVehicleGuestMute()
                        isRadio -> radioHost?.toggle()
                        playbackState == PlayerConnection.PlaybackState.ENDED -> { connection.seekTo(0L); connection.play() }
                        else -> connection.togglePlayPause()
                    } },
                    onNext = { if (isRadio) radioHost?.adjacent(true) else connection.skipToNext() },
                    onToggleShuffle = { if (!isRadio) connection.toggleShuffle() }, onToggleRepeat = { if (!isRadio) connection.cycleRepeatMode() },
                    onSliderValueChange = { seek = it }, onSliderValueChangeFinished = { seek?.let(connection::seekTo); seek = null },
                    onStartRadio = { if (!isRadio && !guest) song?.let(viewModel::startRadio) }, onToggleLike = {
                        if (isRadio) radio.resolvedSong?.let { SongLikeState.toggleLike(it) } else viewModel.toggleLike()
                    },
                    onRecognize = { radioHost?.recognizeCurrentTrack() },
                    onTitleClick = {
                        val query = if (isRadio) {
                            if (radio.hasTrackMetadata) listOfNotNull(radio.artist, radio.track).joinToString(" ") else ""
                        } else song?.let { it.artists.joinToString(" ") { a -> a.name } + " " + it.title }.orEmpty()
                        if (query.isNotBlank()) { selected = "SEARCH"; onSearch(query.trim()) }
                    },
                    onArtistClick = {
                        val artist = if (isRadio) radio.resolvedSong?.artists?.firstOrNull() else song?.artists?.firstOrNull()
                        val id = artist?.id
                        val name = artist?.name ?: if (isRadio) radio.artist else null
                        if (!isRadio || radio.hasTrackMetadata) {
                            if (!id.isNullOrBlank()) { selected = "LIBRARY"; onArtist(id) }
                            else if (!name.isNullOrBlank()) { selected = "SEARCH"; onSearch(name) }
                        }
                    },
                    fallbackContent = {},
                )
                }
                }
            }
            val shape = RoundedCornerShape(if (prefs.frosted) 24.dp else 12.dp)
            Surface(shape = shape, color = if (prefs.frosted) Color.Transparent else colors.surfaceContainer, contentColor = paneColors.onSurface,
                tonalElevation = 0.dp,
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp).clip(shape)) {
                Box(Modifier.fillMaxSize().onGloballyPositioned { paneOrigin = it.positionInRoot() }) {
                    if (prefs.frosted) {
                        VehicleBackdropCanvas(
                            bitmap = blurred?.glass, rootSize = backdropSize, origin = paneOrigin - backdropOrigin,
                            base = dominant, scrim = prefs.backgroundScrim, modifier = Modifier.fillMaxSize(),
                        )
                        Box(Modifier.fillMaxSize().background(playerColors.surface.copy(alpha = glassAlpha)))
                    }
                    if (prefs.frosted && prefs.texture) FrostTextureOverlay(prefs.textureStrength, Modifier.fillMaxSize())
                    MaterialTheme(colorScheme = paneColors) {
                        CompositionLocalProvider(LocalVehicleQueueGlassAlpha provides (if (prefs.frosted) 0.22f + 0.48f * glassAlpha else null)) {
                        Column(Modifier.fillMaxSize()) {
                            val tabColor = paneColors.onSurface
                            LazyRow(state = tabState, modifier = Modifier.fillMaxWidth().height(64.dp)
                                .background(if (prefs.frosted) tabColor.copy(alpha = 0.13f) else colors.surfaceContainerHigh).padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                itemsIndexed(ordered, key = { _, tab -> tab.id }) { _, tab ->
                                    ReorderableItem(reorder, key = tab.id) { dragging ->
                                        Box(Modifier.height(64.dp).longPressDraggableHandle(onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) })) {
                                            val itemColor = tabColor.copy(alpha = if (selected == tab.id) 1f else 0.76f)
                                            Tab(selected = selected == tab.id, onClick = { if (!dragging) choose(tab.id) },
                                                selectedContentColor = itemColor, unselectedContentColor = itemColor,
                                                icon = { if (tab.id == "SEARCH" && selected == "SEARCH") {
                                                    Icon(painterResource(R.drawable.dudu7_mic), "Sprachsuche", tint = itemColor, modifier = Modifier.clickable(onClick = voice))
                                                } else Icon(painterResource(tab.icon), tab.label, tint = itemColor) },
                                                text = { Text(tab.label, maxLines = 1, color = itemColor) })
                                            if (selected == tab.id) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).width(30.dp).height(3.dp).clip(RoundedCornerShape(50)).background(paneColors.primary))
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = tabColor.copy(alpha = 0.1f))
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                when (selected) {
                                    "QUEUE" -> {
                                        val queueSession = rememberQueueSession(viewModel)
                                        LaunchedEffect(prefs.swipeRemove) { Settings.shared.swipeToRemoveFromQueue = prefs.swipeRemove }
                                        QueueScreen(onClose = { choose("HOME") }, viewModel = viewModel, session = queueSession,
                                            onNavigateToAlbum = { selected = "LIBRARY"; onAlbum(it) },
                                            onNavigateToArtist = { selected = "LIBRARY"; onArtist(it) },
                                            onNavigateToListenTogether = { selected = "HOME"; onListenTogether() },
                                            modifier = Modifier.fillMaxSize(), handleDismissalBack = false,
                                            embeddedVehiclePanel = true, centerCurrentInVehicle = prefs.autoCenter,
                                            onShowSleepTimer = { sleepTimerOpen = true })
                                    }
                                    "WEBRADIO" -> WebRadioScreen()
                                    "PHYSICAL_RADIO" -> PhysicalRadioScreen()
                                    "VEHICLE_SETTINGS" -> Dudu7VehicleSettingsPane(prefs, changePrefs, available, onStandard = { mode.value = false }, onAllSettings = { selected = "HOME"; onNavigate("SETTINGS") }, onUpdates = { updateRequest++ }, onVoice = voice, onSleepTimer = { sleepTimerOpen = true })
                                    else -> CompositionLocalProvider(LocalCompactVehiclePlaylist provides true) { content() }
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun Dudu7VehicleSettingsPane(p: Dudu7VehiclePreferences, change: (Dudu7VehiclePreferences) -> Unit, available: List<VehicleTab>, onStandard: () -> Unit, onAllSettings: () -> Unit, onUpdates: () -> Unit, onVoice: () -> Unit, onSleepTimer: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp)) {
        Text("Dudu7-Oberfläche", style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = onUpdates) { Text("Updates prüfen") }
        TextButton(onClick = onVoice) { Text("Sprachsuche") }
        TextButton(onClick = onSleepTimer) { Text("Sleep-Timer") }
        @Composable fun Toggle(label: String, checked: Boolean, set: (Boolean) -> Unit) {
            ListItem(headlineContent = { Text(label) }, trailingContent = { Switch(checked = checked, onCheckedChange = set) })
        }
        @Composable fun Scale(label: String, value: Int, max: Int, set: (Int) -> Unit) {
            Text(label + ": " + value, Modifier.padding(horizontal = 12.dp))
            Slider(value = value.toFloat(), onValueChange = { set(it.toInt()) }, valueRange = 0f..max.toFloat())
        }
        Text("Sichtbare Tabs", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        available.forEach { tab ->
            val required = tab.id in VehicleTabOrderStore.requiredTabs
            ListItem(
                headlineContent = { Text(tab.label) },
                leadingContent = { Icon(painterResource(tab.icon), null) },
                supportingContent = if (required) ({ Text("Immer verfügbar") }) else null,
                trailingContent = {
                    Switch(checked = required || tab.id !in p.hiddenTabs, enabled = !required,
                        onCheckedChange = { visible ->
                            change(p.copy(hiddenTabs = if (visible) p.hiddenTabs - tab.id else p.hiddenTabs + tab.id))
                        })
                },
            )
        }
        HorizontalDivider()
        Toggle("Immer mit Player und Warteschlange starten", p.alwaysStart) { change(p.copy(alwaysStart = it)) }
        Toggle("Mit Songtext statt Cover starten", p.startLyrics) { change(p.copy(startLyrics = it)) }
        Text("Player / rechter Bereich: 50 : 50")
        Toggle("Frosted Glass", p.frosted) { change(p.copy(frosted = it)) }
        Scale("Glasstärke", p.glass, 100) { change(p.copy(glass = it)) }
        Scale("Glasunschärfe", p.blur, 24) { change(p.copy(blur = it)) }
        Toggle("Frost-Textur", p.texture) { change(p.copy(texture = it)) }
        Scale("Texturstärke", p.textureStrength, 100) { change(p.copy(textureStrength = it)) }
        Scale("Hintergrundunschärfe", p.backgroundBlur, 160) { change(p.copy(backgroundBlur = it)) }
        Scale("Hintergrundabdunklung", p.backgroundScrim, 100) { change(p.copy(backgroundScrim = it)) }
        Toggle("Bildschirm eingeschaltet lassen", p.keepScreenOn) { change(p.copy(keepScreenOn = it)) }
        var resumeBluetooth by remember { mutableStateOf(Settings.shared.resumeOnBluetoothConnect) }
        Toggle("Nach Bluetooth-Verbindung fortsetzen", resumeBluetooth) { resumeBluetooth = it; Settings.shared.resumeOnBluetoothConnect = it }
        Toggle("Titel per Wischgeste entfernen", p.swipeRemove) { change(p.copy(swipeRemove = it)) }
        Toggle("Aktuellen Titel automatisch zentrieren", p.autoCenter) { change(p.copy(autoCenter = it)) }
        var locked by remember { mutableStateOf(Settings.shared.isQueueLocked) }
        Toggle("Warteschlange sperren", locked) { locked = it; Settings.shared.isQueueLocked = it }
        TextButton(onClick = onAllSettings) { Text("Alle MetroList-Einstellungen") }
        TextButton(onClick = onStandard) { Text("Standardansicht öffnen") }
    }
}
