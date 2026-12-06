package com.metrolist.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class VehicleAccentPaletteTest {
    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance()
        val y = b.luminance()
        return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }

    @Test fun coloredArtworkChangesAccentAndSelectionRatherThanFallingBackToWhite() {
        val red = vehicleAccentPalette(Color(0xFF8A1428))
        val blue = vehicleAccentPalette(Color(0xFF123C91))
        assertNotEquals(red.accent, blue.accent)
        assertNotEquals(red.selected, blue.selected)
        assertTrue(red.accent.red > red.accent.blue)
        assertTrue(blue.accent.blue > blue.accent.red)
        assertTrue(red.selected.red > red.selected.blue)
        assertTrue(blue.selected.blue > blue.selected.red)
    }

    @Test fun textRemainsLegibleOnDarkLightAndColoredArtwork() {
        for (color in listOf(Color.Black, Color.White, Color.Red, Color.Green, Color.Blue,
            Color(0xFF151521), Color(0xFFEFBD15), Color(0xFF8356C2))) {
            val p = vehicleAccentPalette(color)
            assertTrue(contrast(p.accent, p.onAccent) >= 4.5f)
            assertTrue(contrast(p.selected, p.onSelected) >= 4.5f)
            assertTrue(contrast(p.accent, Color(0xFF202020)) >= 3f)
            assertTrue(contrast(p.inactiveTrack, Color.White) >= 4.5f)
        }
    }
}
