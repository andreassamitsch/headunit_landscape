package com.metrolist.music.variant

import android.content.Context

/** Persists the user-defined Dudu7 right-pane tab order. */
object VehicleTabOrderStore {
    private const val PREFS = "dudu7_vehicle_tabs"
    private const val KEY_ORDER = "order"

    val defaultOrder: List<String> =
        listOf(
            "HOME",
            "QUEUE",
            "LIBRARY",
            "WEBRADIO",
            "PHYSICAL_RADIO",
            "SEARCH",
            "HISTORY",
            "VEHICLE_SETTINGS",
        )

    val requiredTabs = setOf("QUEUE", "VEHICLE_SETTINGS")

    fun optionalHiddenTabs(hidden: Set<String>): Set<String> =
        hidden.intersect(defaultOrder.toSet()) - requiredTabs

    fun visibleOrder(order: List<String>, hidden: Set<String>): List<String> =
        order.filterNot { it in optionalHiddenTabs(hidden) }

    fun moveVisible(order: List<String>, hidden: Set<String>, from: Int, to: Int): List<String> {
        val visible = visibleOrder(order, hidden).toMutableList()
        if (from !in visible.indices || to !in visible.indices || from == to) return order
        visible.add(to, visible.removeAt(from))
        val iterator = visible.iterator()
        val excluded = optionalHiddenTabs(hidden)
        return order.map { if (it in excluded) it else iterator.next() }
    }

    fun read(
        context: Context,
        available: Collection<String>,
    ): List<String> {
        val availableSet = available.toSet()
        val stored =
            context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_ORDER, null)
                .orEmpty()
                .split(',')
                .map(String::trim)
                .filter { it in availableSet }
                .distinct()
        return (stored + defaultOrder + available)
            .filter { it in availableSet }
            .distinct()
    }

    fun persist(
        context: Context,
        order: List<String>,
    ) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ORDER, order.distinct().joinToString(","))
            .apply()
    }

    fun reset(context: Context) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ORDER)
            .apply()
    }
}
