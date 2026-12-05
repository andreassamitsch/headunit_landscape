package com.metrolist.android.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Dudu7WebRadioPolicyTest {
    @Test
    fun acceptsHttpsStreams() {
        assertTrue(isPreviewWebRadioUrl("https://example.test/live.m3u8"))
        assertTrue(isPreviewWebRadioUrl("https://example.test/live.mp3"))
    }

    @Test
    fun doesNotWeakenUpstreamCleartextPolicyOrAcceptNonNetworkUris() {
        assertFalse(isPreviewWebRadioUrl("http://example.test/live"))
        assertFalse(isPreviewWebRadioUrl("file:///data/example"))
        assertFalse(isPreviewWebRadioUrl("content://example/live"))
        assertFalse(isPreviewWebRadioUrl("https://"))
        assertFalse(isPreviewWebRadioUrl("https://user:password@example.test/live"))
    }
}
