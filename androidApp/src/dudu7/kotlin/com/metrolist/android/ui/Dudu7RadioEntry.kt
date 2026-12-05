package com.metrolist.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.metrolist.android.utils.isDudu7FytDevice
import com.metrolist.music.variant.rememberVehicleVoiceSearch
import com.metrolist.music.variant.VehicleTabOrderStore
import com.metrolist.music.radio.fyt.FmNowPlayingResolver
import com.metrolist.music.radio.fyt.ReliableFmStationLogoResolver
import com.metrolist.music.radio.fyt.FmPresetOrderStore
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.metrolist.android.playback.Dudu7RadioRegistry
import com.metrolist.android.playback.Dudu7WebRadioState
import com.metrolist.android.playback.PlayerConnection
import com.metrolist.android.playback.isPreviewWebRadioUrl
import com.metrolist.android.utils.isAndroidTv
import com.metrolist.music.radio.RadioBrowserClient
import com.metrolist.music.radio.RadioStation
import com.metrolist.music.radio.RadioStationStore
import kotlinx.coroutines.launch

/** Explicit opt-in preview entry; no hardware radio is initialized by showing the dialog. */
@Composable
internal fun Dudu7RadioEntry(playerConnection: PlayerConnection, onNavigate: (String) -> Unit, onSearch: (String) -> Unit) {
    val context = LocalContext.current
    if (context.isAndroidTv()) return
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = {
        playerConnection.ensureConnected()
        open = true
    }) { Text("Player") }
    if (!open) return

    val scope = rememberCoroutineScope()
    val host by Dudu7RadioRegistry.host.collectAsState()
    val current = host
    val radio = if (current != null) current.state.collectAsState().value else Dudu7WebRadioState()
    val fmSelected = current?.fmSelected?.collectAsState()?.value == true
    val fm = current?.fmState?.collectAsState()?.value
    val store = remember(context) { RadioStationStore.get(context) }
    val favourites by store.stations.collectAsState()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    val panePrefs = remember(context) { context.getSharedPreferences("dudu7_vehicle_pane", android.content.Context.MODE_PRIVATE) }
    var selectedTab by rememberSaveable {
        mutableStateOf(when (panePrefs.getString("last_main_tab_route", null)) {
            "vehicle_physical_radio" -> "PHYSICAL_RADIO"
            "vehicle_webradio" -> "WEBRADIO"
            else -> "QUEUE"
        })
    }
    val tabOrder = remember(context) {
        VehicleTabOrderStore.read(context, VehicleTabOrderStore.defaultOrder)
    }
    val voiceSearch = rememberVehicleVoiceSearch(
        onSearch = { text -> open = false; onSearch(text) },
        fallback = { open = false; onNavigate("SEARCH") },
    )
    val showRadio = selectedTab == "WEBRADIO" || selectedTab == "PHYSICAL_RADIO"
    LaunchedEffect(selectedTab) {
        val route = when (selectedTab) {
            "PHYSICAL_RADIO" -> "vehicle_physical_radio"
            "WEBRADIO" -> "vehicle_webradio"
            else -> "vehicle_queue"
        }
        panePrefs.edit().putString("last_main_tab_route", route).apply()
    }
    var searchError by remember { mutableStateOf<String?>(null) }
    val requestLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        com.metrolist.music.radio.fyt.FytPhysicalRadio.onLocationPermissionChanged()
    }

    Dialog(
        onDismissRequest = { open = false },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize().padding(12.dp), shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    tabOrder.filter { it != "PHYSICAL_RADIO" || context.isDudu7FytDevice() }.forEach { tab ->
                        val label = when (tab) {
                            "HOME" -> "Home"
                            "QUEUE" -> "Warteschlange"
                            "LIBRARY" -> "Bibliothek"
                            "WEBRADIO" -> "WebRadio"
                            "PHYSICAL_RADIO" -> "FM"
                            "SEARCH" -> "Suche"
                            "HISTORY" -> "Hörverlauf"
                            else -> tab
                        }
                        TextButton(onClick = {
                            when (tab) {
                                "QUEUE" -> { current?.activateMusic(playerConnection::play); selectedTab = tab }
                                "WEBRADIO" -> { selectedTab = tab; current?.activateWebRadio(favourites) }
                                "PHYSICAL_RADIO" -> { selectedTab = tab; current?.startFm() }
                                else -> { open = false; onNavigate(tab) }
                            }
                        }) { Text(label, color = if (selectedTab == tab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) }
                    }
                    TextButton(onClick = voiceSearch) { Text("Sprache") }
                    TextButton(onClick = { open = false }) { Text("Schließen") }
                }
                HorizontalDivider()
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val landscape = maxWidth > maxHeight
                    val musicPane: @Composable (Modifier) -> Unit = { modifier ->
                        Dudu7MusicPane(playerConnection, radio, fmSelected, fm, current, modifier)
                    }
                    val rightPane: @Composable (Modifier) -> Unit = { modifier ->
                        if (!showRadio) {
                            Dudu7MusicQueue(playerConnection, modifier)
                        } else LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (current == null) Text("Wiedergabedienst wird verbunden …")
                if (selectedTab == "PHYSICAL_RADIO" && current?.fmAvailable == true) {
                    TextButton(onClick = { current.startFm() }, enabled = !fmSelected) { Text("FM") }
                }
                if (fmSelected && fm != null) {
                    Text(fm.displayStation + " · " + fm.frequency + " MHz")
                    Text(fm.rt)
                    fm.error?.let { Text(it) }
                    Text("Empfang: " + fm.rssi + if (fm.stereo == true) " · Stereo" else "")
                    Row {
                        TextButton(onClick = {
                            com.metrolist.music.radio.fyt.FytPhysicalRadio.setGeoEnabled(!fm.geoEnabled)
                            if (!fm.geoEnabled && !fm.geoPermissionGranted) requestLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        }) { Text("RTR-Standort " + if (fm.geoEnabled) "an" else "aus") }
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.refreshRtrData() }) { Text("RTR aktualisieren") }
                    }
                    Row {
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.seek(false) }, enabled = fm.isActive && !fm.isBusy) { Text("Suchlauf −") }
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.seek(true) }, enabled = fm.isActive && !fm.isBusy) { Text("Suchlauf +") }
                    }
                    Row {
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.setAfEnabled(!fm.afEnabled) }) { Text("AF " + if (fm.afEnabled) "an" else "aus") }
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.setTaEnabled(!fm.taEnabled) }) { Text("TA " + if (fm.taEnabled) "an" else "aus") }
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.setRegEnabled(!fm.regEnabled) }) { Text("REG " + if (fm.regEnabled) "an" else "aus") }
                    }
                    Row {
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.saveCurrentPreset() }, enabled = fm.isActive && !fm.isBusy) { Text("Favorit speichern") }
                        TextButton(onClick = {
                            if (fm.isScanning) com.metrolist.music.radio.fyt.FytPhysicalRadio.stopAutoScan()
                            else com.metrolist.music.radio.fyt.FytPhysicalRadio.startAutoScan()
                        }, enabled = fm.isActive && (!fm.isBusy || fm.isScanning)) { Text(if (fm.isScanning) "Scan stoppen" else "Senderscan") }
                    }
                    if (fm.scanResults.isNotEmpty()) {
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.saveScanResults(fm.scanResults) }) { Text("Gefundene Sender speichern (" + fm.scanResults.size + ")") }
                    }
                    Row {
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.step(false) }) { Text("− 0,1") }
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.step(true) }) { Text("+ 0,1") }
                    }
                    FmPresetOrderStore.ordered(context, fm.presets).forEach { preset ->
                        Row(Modifier.fillMaxWidth()) {
                            TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.tunePreset(preset) }, modifier = Modifier.weight(1f)) { Text(preset.name + " · " + preset.frequency) }
                            TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.removePreset(preset) }) { Text("−") }
                        }
                    }
                }
                radio.stationName?.let { Text(it + if (radio.loading) " · Laden …" else if (radio.playing) " · Live" else " · Pause") }
                radio.error?.let { Text(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { current?.adjacent(false) }, enabled = fmSelected || radio.stationId != null) { Text("Zurück") }
                    TextButton(onClick = { current?.toggle() }, enabled = fmSelected || radio.stationId != null) { Text(if (if (fmSelected) fm?.isMuted == false else radio.playing) "Pause" else "Play") }
                    TextButton(onClick = { current?.adjacent(true) }, enabled = fmSelected || radio.stationId != null) { Text("Weiter") }
                    TextButton(onClick = { current?.stop() }, enabled = current != null) { Text("Stop") }
                }
                if (selectedTab == "WEBRADIO") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Sender suchen") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = query.isNotBlank() && !searching,
                    onClick = {
                        val search = query.trim()
                        scope.launch {
                            searching = true
                            searchError = null
                            try {
                                RadioBrowserClient.search(search).fold(
                                    onSuccess = { results = it },
                                    onFailure = { searchError = "Sendersuche fehlgeschlagen." },
                                )
                            } finally {
                                searching = false
                            }
                        }
                    },
                ) { Text(if (searching) "Suche …" else "Suchen") }
                searchError?.let { Text(it) }
                }
                    }
                }
                if (selectedTab == "WEBRADIO") {
                item { Text("Favoriten") }
                items(favourites, key = { "fav:" + it.uuid }) { station ->
                    RadioPreviewStationRow(station, current != null, true,
                        onPlay = { current?.play(station, favourites) },
                        onSave = { store.remove(station.uuid) })
                }
                if (results.isNotEmpty()) {
                    item { Text("Suchergebnisse") }
                    items(results, key = { "result:" + it.uuid }) { station ->
                        val saved = favourites.any { it.uuid == station.uuid }
                        RadioPreviewStationRow(station, current != null, saved,
                            onPlay = { current?.play(station, favourites) },
                            onSave = { if (saved) store.remove(station.uuid) else store.addOrUpdate(station) })
                    }
                }
                        }
                        }
                    }
                    if (landscape) {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            musicPane(Modifier.weight(1f).fillMaxHeight())
                            rightPane(Modifier.weight(1f).fillMaxHeight())
                        }
                    } else {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            musicPane(Modifier.weight(0.45f).fillMaxWidth())
                            rightPane(Modifier.weight(0.55f).fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioPreviewStationRow(station: RadioStation, connected: Boolean, saved: Boolean, onPlay: () -> Unit, onSave: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(
            onClick = onPlay,
            enabled = connected && isPreviewWebRadioUrl(station.streamUrl),
            modifier = Modifier.weight(1f),
        ) { Text(station.name, maxLines = 2) }
        TextButton(onClick = onSave) { Text(if (saved) "−" else "+") }
    }
}

@Composable
private fun Dudu7MusicPane(
    connection: PlayerConnection,
    radio: Dudu7WebRadioState,
    fmSelected: Boolean,
    fm: com.metrolist.music.radio.fyt.FytPhysicalRadio.State?,
    host: com.metrolist.android.playback.Dudu7WebRadioHost?,
    modifier: Modifier,
) {
    val song by connection.currentSong.collectAsState()
    val musicPlaying by connection.isPlaying.collectAsState()
    val position by connection.currentPosition.collectAsState()
    val duration by connection.duration.collectAsState()
    val radioActive = fmSelected || radio.stationId != null
    val playing = if (fmSelected) fm?.isActive == true && !fm.isMuted else if (radioActive) radio.playing else musicPlaying
    val title = if (fmSelected) fm?.displayStation ?: "FM" else if (radioActive) radio.stationName ?: "WebRadio" else song?.title ?: "Keine Wiedergabe"
    val subtitle = if (fmSelected) fm?.rt.orEmpty() else if (radioActive) radio.track ?: "WebRadio · Live" else song?.artists?.joinToString(", ") { it.name }.orEmpty()
    val fmNowPlaying by FmNowPlayingResolver.state.collectAsState()
    val context = LocalContext.current
    var fmArtwork by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(fmSelected, fm?.displayStation, fm?.frequency, fm?.pi, fm?.ecc) {
        fmArtwork = null
        if (fmSelected && fm != null) {
            fmArtwork = ReliableFmStationLogoResolver.resolve(
                context, fm.displayStation, fm.frequency, fm.pi, fm.ecc,
                allFrequencies = listOf(fm.frequency) + fm.alternativeFrequencies,
            )
        }
    }
    val artwork = when {
        fmSelected -> fmNowPlaying.coverUrl?.takeIf { fmNowPlaying.stationName.equals(fm?.displayStation, ignoreCase = true) } ?: fmArtwork
        radioActive -> radio.artwork?.takeIf { it.isNotBlank() }
        else -> song?.thumbnail
    }
    val shuffle by connection.shuffleModeEnabled.collectAsState()
    val repeat by connection.repeatMode.collectAsState()
    Column(modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (artwork != null) {
            AsyncImage(model = artwork, contentDescription = null, modifier = Modifier.weight(1f).fillMaxWidth(), contentScale = ContentScale.Fit)
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
        if (!radioActive && duration > 0) {
            var drag by remember { mutableStateOf<Float?>(null) }
            Slider(
                value = drag ?: (position.toFloat() / duration).coerceIn(0f, 1f),
                onValueChange = { drag = it },
                onValueChangeFinished = {
                    drag?.let { connection.seekTo((duration * it).toLong()) }
                    drag = null
                },
            )
        }
        if (!radioActive) Row {
            TextButton(onClick = connection::toggleShuffle) { Text(if (shuffle) "Shuffle an" else "Shuffle aus") }
            TextButton(onClick = connection::cycleRepeatMode) { Text(when (repeat) { 1 -> "Titel wiederholen"; 2 -> "Alle wiederholen"; else -> "Repeat aus" }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { if (radioActive) host?.adjacent(false) else connection.skipToPrevious() }) { Text("Zurück") }
            Button(onClick = { if (radioActive) host?.toggle() else connection.togglePlayPause() }) { Text(if (playing) "Pause" else "Play") }
            TextButton(onClick = { if (radioActive) host?.adjacent(true) else connection.skipToNext() }) { Text("Weiter") }
        }
    }
}

@Composable
private fun Dudu7MusicQueue(connection: PlayerConnection, modifier: Modifier) {
    val queue by connection.queueSongs.collectAsState()
    val index by connection.currentMediaItemIndex.collectAsState()
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { Text("Warteschlange", style = MaterialTheme.typography.titleMedium) }
        items(queue.size) { i ->
            val song = queue[i]
            TextButton(onClick = { connection.skipToQueueItem(i) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth()) {
                    Text((if (i == index) "▶ " else "") + song.title, maxLines = 2)
                    Text(song.artists.joinToString(", ") { it.name }, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
        }
    }
}
