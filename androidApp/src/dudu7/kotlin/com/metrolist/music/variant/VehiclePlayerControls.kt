package com.metrolist.music.variant

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.metrolist.android.R
import com.metrolist.music.ui.player.VehicleRadioPlayerMetrics

@Suppress("UNUSED_PARAMETER")
@Composable
fun ColumnScope.VehiclePlayerControls(
    title: String,
    artists: String,
    isPlaying: Boolean,
    isEnded: Boolean,
    isGuest: Boolean,
    isMuted: Boolean,
    isWebRadio: Boolean,
    canSkipPrevious: Boolean,
    canSkipNext: Boolean,
    sliderValue: Long,
    duration: Long,
    canSeek: Boolean,
    isFavorite: Boolean,
    likeEnabled: Boolean,
    showRecognition: Boolean,
    recognitionInProgress: Boolean,
    shuffleModeEnabled: Boolean,
    repeatMode: Int,
    textColor: Color,
    playButtonContainerColor: Color,
    playButtonContentColor: Color,
    sideButtonContentColor: Color,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onSliderValueChange: (Long) -> Unit,
    onSliderValueChangeFinished: () -> Unit,
    onStartRadio: () -> Unit,
    onToggleLike: () -> Unit,
    onRecognize: () -> Unit,
    onTitleClick: () -> Unit,
    onArtistClick: () -> Unit,
    fallbackContent: @Composable ColumnScope.() -> Unit,
) {
    val safeDuration = duration.takeIf { it > 0 } ?: 0L
    val safeSliderValue = sliderValue.coerceIn(0L, safeDuration.coerceAtLeast(0L))
    val activeControlColor = MaterialTheme.colorScheme.primary
    val inactiveControlColor = sideButtonContentColor.copy(alpha = 0.58f)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = textColor,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onTitleClick),
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = artists,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = textColor.copy(alpha = 0.78f),
            modifier = Modifier.fillMaxWidth().clickable(onClick = onArtistClick),
        )

        Spacer(Modifier.height(5.dp))

        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            VehicleAction(
                icon = R.drawable.dudu7_shuffle,
                description =
                    if (shuffleModeEnabled) {
                        "Zufallswiedergabe aktiviert"
                    } else {
                        "Zufallswiedergabe deaktiviert"
                    },
                color = if (shuffleModeEnabled) activeControlColor else inactiveControlColor,
                onClick = onToggleShuffle,
                buttonSize = VehicleRadioPlayerMetrics.SecondaryActionButtonSize,
                iconSize = VehicleRadioPlayerMetrics.SecondaryActionIconSize,
                enabled = !isGuest,
            )

            IconButton(
                onClick = onPrevious,
                enabled = canSkipPrevious,
                modifier = Modifier.size(VehicleRadioPlayerMetrics.PreviousNextButtonSize),
                colors = IconButtonDefaults.iconButtonColors(contentColor = sideButtonContentColor),
            ) {
                Icon(
                    painter = painterResource(R.drawable.dudu7_skip_previous),
                    contentDescription = "Vorheriger Titel",
                    modifier = Modifier.size(VehicleRadioPlayerMetrics.PreviousNextIconSize),
                )
            }

            FilledIconButton(
                onClick = onPlayPause,
                shape = CircleShape,
                colors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = playButtonContainerColor,
                        contentColor = playButtonContentColor,
                    ),
                modifier = Modifier.size(VehicleRadioPlayerMetrics.PlayButtonSize),
            ) {
                Icon(
                    painter =
                        painterResource(
                            when {
                                isGuest && isMuted -> R.drawable.dudu7_volume_off
                                isGuest -> R.drawable.dudu7_volume_up
                                isEnded -> R.drawable.dudu7_replay
                                isPlaying -> R.drawable.dudu7_pause
                                else -> R.drawable.dudu7_play
                            },
                        ),
                    contentDescription = "Wiedergabe",
                    modifier = Modifier.size(VehicleRadioPlayerMetrics.PlayIconSize),
                )
            }

            IconButton(
                onClick = onNext,
                enabled = canSkipNext,
                modifier = Modifier.size(VehicleRadioPlayerMetrics.PreviousNextButtonSize),
                colors = IconButtonDefaults.iconButtonColors(contentColor = sideButtonContentColor),
            ) {
                Icon(
                    painter = painterResource(R.drawable.dudu7_skip_next),
                    contentDescription = "Nächster Titel",
                    modifier = Modifier.size(VehicleRadioPlayerMetrics.PreviousNextIconSize),
                )
            }

            VehicleAction(
                icon =
                    when (repeatMode) {
                        Player.REPEAT_MODE_ONE -> R.drawable.dudu7_repeat_one
                        else -> R.drawable.dudu7_repeat
                    },
                description =
                    when (repeatMode) {
                        Player.REPEAT_MODE_ONE -> "Aktuellen Titel wiederholen"
                        Player.REPEAT_MODE_ALL -> "Warteschlange wiederholen"
                        else -> "Wiederholen deaktiviert"
                    },
                color = if (repeatMode == Player.REPEAT_MODE_OFF) inactiveControlColor else activeControlColor,
                onClick = onToggleRepeat,
                buttonSize = VehicleRadioPlayerMetrics.SecondaryActionButtonSize,
                iconSize = VehicleRadioPlayerMetrics.SecondaryActionIconSize,
                enabled = !isGuest,
            )
        }

        Spacer(Modifier.height(1.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            VehicleAction(
                icon = R.drawable.dudu7_radio,
                description = if (isWebRadio) "WebRadio läuft" else "Radio starten",
                color = if (isWebRadio) activeControlColor else textColor,
                onClick = onStartRadio,
                buttonSize = VehicleRadioPlayerMetrics.SecondaryActionButtonSize,
                iconSize = VehicleRadioPlayerMetrics.SecondaryActionIconSize,
                enabled = !isWebRadio,
            )

            if (isWebRadio) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                ) {
                    Text(
                        text = "●  LIVE",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = activeControlColor,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.weight(1f).padding(horizontal = 2.dp),
                ) {
                    Slider(
                        value = safeSliderValue.toFloat(),
                        valueRange = 0f..safeDuration.coerceAtLeast(1L).toFloat(),
                        onValueChange = { onSliderValueChange(it.toLong()) },
                        onValueChangeFinished = onSliderValueChangeFinished,
                        enabled = canSeek && safeDuration > 0,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    ) {
                        Text(
                            text = makeTimeString(safeSliderValue),
                            style = MaterialTheme.typography.labelMedium,
                            color = textColor,
                        )
                        Text(
                            text = if (safeDuration > 0) makeTimeString(safeDuration) else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = textColor,
                        )
                    }
                }
            }

            if (showRecognition) {
                VehicleAction(
                    icon = if (recognitionInProgress) R.drawable.dudu7_graphic_eq else R.drawable.dudu7_manage_search,
                    description = if (recognitionInProgress) "Musik wird erkannt" else "Musik erkennen",
                    color = if (recognitionInProgress) activeControlColor else textColor,
                    onClick = onRecognize,
                    buttonSize = VehicleRadioPlayerMetrics.SecondaryActionButtonSize,
                    iconSize = VehicleRadioPlayerMetrics.SecondaryActionLargeIconSize,
                    enabled = !recognitionInProgress,
                )
            } else {
                VehicleAction(
                    icon = if (isFavorite) R.drawable.dudu7_favorite else R.drawable.dudu7_favorite_border,
                    description = if (likeEnabled) "Song gefällt mir" else "Kein eindeutiger YouTube-Music-Treffer",
                    color = if (isFavorite) activeControlColor else textColor.copy(alpha = if (likeEnabled) 1f else 0.35f),
                    onClick = onToggleLike,
                    buttonSize = VehicleRadioPlayerMetrics.SecondaryActionButtonSize,
                    iconSize = VehicleRadioPlayerMetrics.SecondaryActionLargeIconSize,
                    enabled = likeEnabled,
                )
            }
        }
    }
}

@Composable
private fun VehicleAction(
    @DrawableRes icon: Int,
    description: String,
    color: Color,
    onClick: () -> Unit,
    buttonSize: Dp,
    iconSize: Dp,
    enabled: Boolean = true,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(buttonSize),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = description,
            tint = color,
            modifier = Modifier.size(iconSize),
        )
    }
}

private fun makeTimeString(value: Long): String {
    val seconds = value.coerceAtLeast(0L) / 1000L
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)
}
