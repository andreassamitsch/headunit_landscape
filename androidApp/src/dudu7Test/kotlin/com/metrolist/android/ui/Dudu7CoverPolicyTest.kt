package com.metrolist.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class Dudu7CoverPolicyTest {
    @Test fun coverVideoActionIsAvailableOnlyForEligibleMusic() {
        fun allowed(radio: Boolean = false, guest: Boolean = false, enabled: Boolean = true,
                    song: Boolean = true, available: Boolean = true, active: Boolean = false,
                    resolving: Boolean = false) =
            dudu7CanToggleVideo(radio, guest, enabled, song, available, active, resolving)
        assertTrue(allowed())
        assertTrue(allowed(available = false, active = true))
        assertFalse(allowed(radio = true))
        assertFalse(allowed(guest = true))
        assertFalse(allowed(enabled = false))
        assertFalse(allowed(song = false))
        assertFalse(allowed(available = false))
        assertFalse(allowed(resolving = true))
    }

    @Test fun legacyPaneIsEvenlySplit() {
        assertEquals(0.5f, DUDU7_PLAYER_FRACTION, 0f)
    }

    @Test fun leftAndRightDoubleTapSeekTwentySeconds() {
        assertEquals(-20_000L, dudu7CoverSeekDelta(0f, 400))
        assertEquals(-20_000L, dudu7CoverSeekDelta(199f, 400))
        assertEquals(20_000L, dudu7CoverSeekDelta(200f, 400))
        assertEquals(20_000L, dudu7CoverSeekDelta(399f, 400))
    }
}
