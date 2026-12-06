@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package com.metrolist.music.radio

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Separate no-cache radio transport, compatible with the legacy 13.7.83 request profile. */
internal object Dudu7RadioHttp {
    const val USER_AGENT = "MetrolistHU/13.7.4"
    val headers = mapOf("Cache-Control" to "no-cache")
    private val client by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
    fun factory() = OkHttpDataSource.Factory(client).setUserAgent(USER_AGENT).setDefaultRequestProperties(headers)
    fun isHls(url: String): Boolean = url.substringBefore('#').substringBefore('?').endsWith(".m3u8", ignoreCase = true)
    fun recoverableLiveError(code: Int): Boolean = code in setOf(
        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    )
}
