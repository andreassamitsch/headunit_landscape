package com.metrolist.music.radio
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
class WebRadioNowPlayingPolicyTest {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun ambiguousMetadataClearsPriorTrackAndDuplicateDoesNotSearch() = runTest {
        val states = mutableListOf<WebRadioTrack>()
        val queries = mutableListOf<String>()
        val resolver = WebRadioNowPlayingResolver(this, search = { queries += it; emptyList() }, publish = { states += it })
        val station = RadioStation("one", "Test Radio", "http://example.test/stream")
        assertTrue(resolver.accept(station, "ABBA - Dancing Queen"))
        runCurrent()
        assertTrue(states.last().clear)
        assertFalse(resolver.accept(station, "abba – dancing queen"))
        runCurrent()
        assertEquals(1, queries.size)
        assertTrue(resolver.accept(station, "Test Radio"))
        runCurrent()
        assertFalse(states.last().clear)
        assertNull(states.last().cover)
        assertNull(states.last().song)
        assertEquals(1, queries.size)
        resolver.clear()
        assertEquals(WebRadioTrack(), states.last())
    }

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
