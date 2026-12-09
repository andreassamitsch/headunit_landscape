package com.metrolist.shared.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape

/** Optional host-provided backdrop. Null keeps upstream appearance on every other platform. */
interface PopupBackdropProvider {
    @Composable
    fun backdrop(shape: Shape): Modifier
}

val LocalPopupBackdropProvider = staticCompositionLocalOf<PopupBackdropProvider?> { null }
