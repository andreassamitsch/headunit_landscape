package com.metrolist.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.metrolist.android.BuildConfig
import com.metrolist.music.update.Dudu7UpdateManager
import com.metrolist.music.update.Dudu7UpdatePhase

@Composable
internal fun Dudu7UpdateEntry(showButton: Boolean = true, requestOpen: Int = 0) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val manager = remember(context.applicationContext) { Dudu7UpdateManager(context) }
    DisposableEffect(manager) {
        if (BuildConfig.IS_DUDU7_CANDIDATE) manager.checkForUpdates()
        onDispose { manager.close() }
    }
    val state by manager.state.collectAsState()
    LaunchedEffect(state.phase) {
        if (BuildConfig.IS_DUDU7_CANDIDATE && state.phase == Dudu7UpdatePhase.AVAILABLE) open = true
    }
    LaunchedEffect(requestOpen) {
        if (requestOpen > 0) {
            open = true
            if (state.phase in setOf(Dudu7UpdatePhase.IDLE, Dudu7UpdatePhase.CURRENT, Dudu7UpdatePhase.ERROR)) manager.checkForUpdates()
        }
    }
    if (showButton) TextButton(onClick = {
        open = true
        if (state.phase == Dudu7UpdatePhase.IDLE) manager.checkForUpdates()
    }) { Text("Updates") }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("MetroList dudu7 – Updates") },
        text = {
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Installiert: " + BuildConfig.VERSION_NAME)
                Text(state.message)
                state.candidate?.let { Text("Updatekanal: " + it.manifest.versionName) }
                if (state.phase == Dudu7UpdatePhase.DOWNLOADING) Text((state.progress * 100).toInt().toString() + " %")
                if (!BuildConfig.IS_DUDU7_CANDIDATE) Text("Separate Preview – keine Installation aus dem produktiven Updatekanal.")
                if (state.phase == Dudu7UpdatePhase.AVAILABLE) TextButton(onClick = manager::downloadAndVerify) { Text("Herunterladen und prüfen") }
                if (state.phase == Dudu7UpdatePhase.READY || state.phase == Dudu7UpdatePhase.PERMISSION_REQUIRED) TextButton(onClick = manager::installVerifiedUpdate) { Text("Installieren") }
                if (state.phase in setOf(Dudu7UpdatePhase.ERROR, Dudu7UpdatePhase.CURRENT, Dudu7UpdatePhase.IDLE)) TextButton(onClick = manager::checkForUpdates) { Text("Erneut prüfen") }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Schließen") } },
    )
}
