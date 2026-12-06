package com.metrolist.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

internal data class VehicleAccentPalette(
    val accent: Color,
    val onAccent: Color,
    val selected: Color,
    val onSelected: Color,
    val inactiveTrack: Color,
)

private fun mix(from: Color, to: Color, fraction: Float): Color =
    Color(
        red = from.red + (to.red - from.red) * fraction,
        green = from.green + (to.green - from.green) * fraction,
        blue = from.blue + (to.blue - from.blue) * fraction,
        alpha = 1f,
    )

/** Preserve the cover hue; adjust only the tone instead of replacing dark colors with white. */
internal fun vehicleAccentPalette(seed: Color): VehicleAccentPalette {
    val source = seed.copy(alpha = 1f)
    fun atLeastLuminance(color: Color, minimum: Float): Color {
        if (color.luminance() >= minimum) return color
        var low = 0f
        var high = 1f
        repeat(18) {
            val mid = (low + high) / 2f
            if (mix(color, Color.White, mid).luminance() < minimum) low = mid else high = mid
        }
        return mix(color, Color.White, high)
    }
    fun contrastingInk(color: Color): Color {
        val l = color.luminance()
        return if ((l + 0.05f) / 0.05f >= 1.05f / (l + 0.05f)) Color.Black else Color.White
    }
    // Bright controls on the dark player; richer color on the opaque active row.
    val accent = atLeastLuminance(source, 0.46f)
    val selected = atLeastLuminance(source, 0.22f)
    val inactive = mix(source, Color.Black, 0.73f)
    return VehicleAccentPalette(accent, contrastingInk(accent), selected, contrastingInk(selected), inactive)
}
