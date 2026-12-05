package com.metrolist.music.playback

import android.content.Context

/** A service-scoped binding; only an explicitly selected and owned FM session may start the tuner. */
internal object Dudu7FmSessionBoundary {
    data class Binding(val install: (Context) -> Unit, val canPowerOn: () -> Boolean)
    @Volatile private var binding: Binding? = null
    val isReady: Boolean get() = binding != null
    fun canPowerOn(): Boolean = binding?.canPowerOn?.invoke() == true
    @Synchronized
    fun bind(value: Binding) {
        check(binding == null) { "FM session already bound" }
        binding = value
    }
    @Synchronized
    fun unbind(value: Binding) {
        if (binding === value) binding = null
    }
    fun install(context: Context) {
        checkNotNull(binding) { "KMP FM session is not bound" }.install(context.applicationContext)
    }
}
