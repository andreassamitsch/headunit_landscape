package com.metrolist.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class Dudu7RadioViewTypeTest {
    @Test
    fun togglesBetweenLegacyListAndGridModes() {
        assertEquals(Dudu7RadioViewType.GRID, Dudu7RadioViewType.LIST.toggle())
        assertEquals(Dudu7RadioViewType.LIST, Dudu7RadioViewType.GRID.toggle())
        Dudu7RadioViewType.entries.forEach { mode ->
            assertEquals(mode, mode.toggle().toggle())
            assertEquals(mode, Dudu7RadioViewType.valueOf(mode.name))
        }
    }
}
