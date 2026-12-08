package com.metrolist.android.ui

/** Legacy vehicle layout is always evenly split. */
internal const val DUDU7_PLAYER_FRACTION = 0.5f
internal const val DUDU7_COVER_SEEK_MS = 20_000L

internal fun dudu7CoverSeekDelta(x: Float, width: Int): Long =
    if (x < width / 2f) -DUDU7_COVER_SEEK_MS else DUDU7_COVER_SEEK_MS

/** A long press toggles the viewer only for a currently eligible music item. */
internal fun dudu7CanToggleVideo(
    isRadio: Boolean,
    isGuest: Boolean,
    enabled: Boolean,
    hasSong: Boolean,
    available: Boolean,
    active: Boolean,
    resolving: Boolean,
): Boolean = !isRadio && !isGuest && enabled && hasSong && (available || active) && !resolving
