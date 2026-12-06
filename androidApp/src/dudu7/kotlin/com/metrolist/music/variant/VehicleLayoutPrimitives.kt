package com.metrolist.music.variant

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import com.metrolist.android.R
import kotlin.math.roundToInt

@Composable
internal fun FrostTextureOverlay(
    strength: Int,
    modifier: Modifier = Modifier,
) {
    val normalized = strength.coerceIn(0, 100) / 100f
    if (normalized <= 0f) return
    Image(
        painter = painterResource(R.drawable.dudu7_frost_texture),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier =
            modifier.graphicsLayer {
                alpha = normalized * 0.46f
                compositingStrategy = CompositingStrategy.Offscreen
            },
    )
}


@Composable
internal fun VehicleAdaptivePaneLayout(
    isPortrait: Boolean,
    playerFraction: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(
        content = content,
        modifier = modifier,
    ) { measurables, constraints ->
        require(measurables.size == 2) {
            "VehicleAdaptivePaneLayout expects exactly player and tab panes"
        }
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val fraction = playerFraction.coerceIn(0.35f, 0.65f)

        if (isPortrait) {
            val playerHeight = (height * fraction).roundToInt().coerceIn(0, height)
            val contentHeight = height - playerHeight
            val playerPlaceable = measurables[0].measure(Constraints.fixed(width, playerHeight))
            val contentPlaceable = measurables[1].measure(Constraints.fixed(width, contentHeight))
            layout(width, height) {
                playerPlaceable.placeRelative(0, 0)
                contentPlaceable.placeRelative(0, playerHeight)
            }
        } else {
            val playerWidth = (width * fraction).roundToInt().coerceIn(0, width)
            val contentWidth = width - playerWidth
            val playerPlaceable = measurables[0].measure(Constraints.fixed(playerWidth, height))
            val contentPlaceable = measurables[1].measure(Constraints.fixed(contentWidth, height))
            layout(width, height) {
                playerPlaceable.placeRelative(0, 0)
                contentPlaceable.placeRelative(playerWidth, 0)
            }
        }
    }
}

