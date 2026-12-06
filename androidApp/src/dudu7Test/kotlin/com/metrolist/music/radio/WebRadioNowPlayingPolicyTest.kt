package com.metrolist.music.radio
import org.junit.Assert.*
import org.junit.Test
class WebRadioNowPlayingPolicyTest {
    @Test fun identitiesIncludeStationAndNormalizeDuplicates() {
        assertEquals(radioTrackKey("a", "Artist - Track"), radioTrackKey("a", "ARTIST – TRACK"))
        assertNotEquals(radioTrackKey("a", "Artist - Track"), radioTrackKey("b", "Artist - Track"))
    }
    @Test fun coverMatchRequiresTitleAndArtist() {
        assertTrue(radioStrongMatch("ABBA", "Dancing Queen", "ABBA", "Dancing Queen"))
        assertFalse(radioStrongMatch("ABBA", "Dancing Queen", "Queen", "Dancing Queen"))
        assertFalse(radioStrongMatch("ABBA", "Dancing Queen", "ABBA", "Waterloo"))
    }
}
