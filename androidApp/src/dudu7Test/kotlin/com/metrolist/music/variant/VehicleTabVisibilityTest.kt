package com.metrolist.music.variant
import org.junit.Assert.*
import org.junit.Test
class VehicleTabVisibilityTest {
    @Test fun requiredTabsCannotBeHidden() {
        assertEquals(setOf("HOME"), VehicleTabOrderStore.optionalHiddenTabs(setOf("HOME", "QUEUE", "VEHICLE_SETTINGS", "unknown")))
    }
    @Test fun visibleMovePreservesHiddenSlots() {
        val order = listOf("HOME", "QUEUE", "LIBRARY", "WEBRADIO", "VEHICLE_SETTINGS")
        val hidden = setOf("LIBRARY")
        assertEquals(listOf("VEHICLE_SETTINGS", "HOME", "LIBRARY", "QUEUE", "WEBRADIO"),
            VehicleTabOrderStore.moveVisible(order, hidden, 3, 0))
        assertEquals(listOf("HOME", "QUEUE", "WEBRADIO", "VEHICLE_SETTINGS"), VehicleTabOrderStore.visibleOrder(order, hidden))
    }
}
