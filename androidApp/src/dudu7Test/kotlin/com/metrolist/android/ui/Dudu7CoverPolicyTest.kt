package com.metrolist.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class Dudu7CoverPolicyTest {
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
