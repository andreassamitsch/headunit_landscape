package com.metrolist.android.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Dudu7TvModeTest {
    @Test
    fun genuineTvUsesTvFocus() {
        assertTrue(shouldEnableDudu7TvMode(true, true, false, false))
    }

    @Test
    fun fyTHeadunitNeverUsesTvFocus() {
        assertFalse(shouldEnableDudu7TvMode(true, true, false, true))
    }

    @Test
    fun automotiveNeverUsesTvFocus() {
        assertFalse(shouldEnableDudu7TvMode(true, true, true, false))
    }

    @Test
    fun leanbackAloneIsNotTv() {
        assertFalse(shouldEnableDudu7TvMode(false, true, false, false))
        assertFalse(shouldEnableDudu7TvMode(true, false, false, false))
    }
}
