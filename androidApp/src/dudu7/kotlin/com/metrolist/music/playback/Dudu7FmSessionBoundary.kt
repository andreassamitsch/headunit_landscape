package com.metrolist.music.playback

import android.content.Context

/** Physical FM stays disabled until the KMP MediaSession integration explicitly installs a binding. */
internal object Dudu7FmSessionBoundary {
    @Volatile
    private var binding: ((Context) -> Unit)? = null

    val isReady: Boolean get() = binding != null

    fun bind(value: (Context) -> Unit) {
        check(binding == null) { "FM session already bound" }
        binding = value
    }

    fun install(context: Context) {
        checkNotNull(binding) { "KMP FM session is not bound" }(context.applicationContext)
    }
}
