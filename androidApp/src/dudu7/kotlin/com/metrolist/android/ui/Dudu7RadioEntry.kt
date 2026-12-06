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

/** Existing FM/WebRadio controls, now hosted in the permanent right pane. */
@Composable
internal fun Dudu7RadioPane(selectedTab: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val host by Dudu7RadioRegistry.host.collectAsState()
    val current = host
    val radio = if (current != null) current.state.collectAsState().value else Dudu7WebRadioState()
    val fmSelected = current?.fmSelected?.collectAsState()?.value == true
    val fm = current?.fmState?.collectAsState()?.value
    val store = remember(context) { RadioStationStore.get(context) }
    val favourites by store.stations.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    val requestLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        com.metrolist.music.radio.fyt.FytPhysicalRadio.onLocationPermissionChanged()
    }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

