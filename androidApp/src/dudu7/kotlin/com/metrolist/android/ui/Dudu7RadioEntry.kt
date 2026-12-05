package com.metrolist.android.ui

import androidx.compose.foundation.layout.Arrangement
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
internal fun Dudu7RadioEntry(playerConnection: PlayerConnection) {
    val context = LocalContext.current
    if (context.isAndroidTv()) return
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = {
        playerConnection.ensureConnected()
        open = true
    }) { Text("Radio") }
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
    var searchError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("WebRadio – KMP Preview") },
        text = {
            LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (current == null) Text("Wiedergabedienst wird verbunden …")
                if (current?.fmAvailable == true) {
                    TextButton(onClick = { current.startFm() }, enabled = !fmSelected) { Text("FM – Gerätetest") }
                }
                if (fmSelected && fm != null) {
                    Text(fm.displayStation + " · " + fm.frequency + " MHz")
                    Text(fm.rt)
                    fm.error?.let { Text(it) }
                    Row {
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.step(false) }) { Text("− 0,1") }
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.step(true) }) { Text("+ 0,1") }
                    }
                    fm.presets.take(8).forEach { preset ->
                        TextButton(onClick = { com.metrolist.music.radio.fyt.FytPhysicalRadio.tunePreset(preset) }) { Text(preset.name) }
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
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Schließen") } },
    )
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
