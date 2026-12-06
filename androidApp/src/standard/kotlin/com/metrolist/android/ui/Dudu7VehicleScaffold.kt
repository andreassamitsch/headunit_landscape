package com.metrolist.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.metrolist.android.playback.PlayerConnection
import com.metrolist.shared.viewmodels.PlayerViewModel

@Composable
internal fun rememberDudu7VehicleMode(isTv: Boolean): MutableState<Boolean> = remember { mutableStateOf(false) }

@Composable
internal fun Dudu7VehicleModeButton(mode: MutableState<Boolean>) = Unit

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
) = content()
