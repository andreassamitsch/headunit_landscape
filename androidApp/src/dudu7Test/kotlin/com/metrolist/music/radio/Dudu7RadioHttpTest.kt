package com.metrolist.music.radio
import androidx.media3.common.PlaybackException
import org.junit.Assert.*
import org.junit.Test
class Dudu7RadioHttpTest {
    @Test fun legacyHeadersAndHlsUrl() {
        assertEquals("MetrolistHU/13.7.4", Dudu7RadioHttp.USER_AGENT)
        assertEquals("no-cache", Dudu7RadioHttp.headers["Cache-Control"])
        assertTrue(Dudu7RadioHttp.isHls("https://60efd7a2b4d02.streamlock.net/a_steiermark/ngrp:livestream_all/playlist.m3u8"))
        assertTrue(Dudu7RadioHttp.isHls("https://example.test/stream.M3U8?token=test"))
        assertFalse(Dudu7RadioHttp.isHls("http://example.test/live.mp3"))
    }
    @Test fun retryOnlyLiveNetworkErrors() {
        assertTrue(Dudu7RadioHttp.recoverableLiveError(PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW))
        assertFalse(Dudu7RadioHttp.recoverableLiveError(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
    }
}
