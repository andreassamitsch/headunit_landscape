package com.metrolist.android.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Dudu7WebRadioPolicyTest {
    @Test
    fun acceptsHttpAndHttpsStreams() {
        assertTrue(isPreviewWebRadioUrl("https://example.test/live.m3u8"))
        assertTrue(isPreviewWebRadioUrl("https://example.test/live.mp3"))
        assertTrue(isPreviewWebRadioUrl("http://example.test:8000/live.mp3"))
        assertTrue(isPreviewWebRadioUrl("http://example.test/live.m3u8"))
        assertTrue(isPreviewWebRadioUrl("HTTP://example.test/live"))
    }

    @Test
    fun rejectsNonNetworkAndCredentialBearingUris() {
        assertFalse(isPreviewWebRadioUrl("http://"))
        assertFalse(isPreviewWebRadioUrl("http://user:password@example.test/live"))
        assertFalse(isPreviewWebRadioUrl("ftp://example.test/live"))
        assertFalse(isPreviewWebRadioUrl("file:///data/example"))
        assertFalse(isPreviewWebRadioUrl("content://example/live"))
        assertFalse(isPreviewWebRadioUrl("https://"))
        assertFalse(isPreviewWebRadioUrl("https://user:password@example.test/live"))
    }
}
