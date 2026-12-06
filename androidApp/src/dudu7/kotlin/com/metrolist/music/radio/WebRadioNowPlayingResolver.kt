package com.metrolist.music.radio

import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.recognition.RecognitionResult
import com.metrolist.shared.state.GlobalYouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import timber.log.Timber

internal data class WebRadioTrack(
    val title: String = "",
    val artist: String? = null,
    val song: SongItem? = null,
    val cover: String? = null,
    val clear: Boolean = false,
)

internal fun radioTrackKey(station: String, raw: String): String {
    val (artist, title) = parseRadioStreamTitle(raw)
    return "$station|${normalizeRadioTrackText(artist.orEmpty())}|${normalizeRadioTrackText(title)}"
}

internal fun radioStrongMatch(expectedArtist: String, expectedTitle: String, actualArtist: String, actualTitle: String): Boolean {
    fun coverage(expected: String, actual: String): Double {
        val e = normalizeRadioTrackText(expected)
        val a = normalizeRadioTrackText(actual)
        if (e.isBlank() || a.isBlank()) return 0.0
        if (a.contains(e) || e.contains(a)) return 1.0
        val tokens = e.split(' ').filter { it.length > 1 }.toSet()
        return if (tokens.isEmpty()) 0.0 else tokens.intersect(a.split(' ').toSet()).size.toDouble() / tokens.size
    }
    return coverage(expectedArtist, actualArtist) >= 0.70 && coverage(expectedTitle, actualTitle) >= 0.80
}

/** Owned by the radio host; all calls are on the player's application thread. */
internal class WebRadioNowPlayingResolver(
    private val scope: CoroutineScope,
    private val search: suspend (String) -> List<SongItem> = { query ->
        GlobalYouTubeRepository.instance.searchFiltered(query, SearchFilter.SONG, recordSearchHistory = false)
            .items.filterIsInstance<SongItem>()
    },
    private val publish: (WebRadioTrack) -> Unit,
) {
    private var generation = 0L
    private var key: String? = null
    private var lookup: Job? = null
    private val cache = object : LinkedHashMap<String, SongItem>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SongItem>?): Boolean = size > 128
    }

    fun clear() {
        generation++
        lookup?.cancel()
        lookup = null
        key = null
        publish(WebRadioTrack())
    }

    /** Returns true only for a new raw metadata identity. */
    fun accept(station: RadioStation, raw: String): Boolean {
        val next = radioTrackKey(station.uuid, raw)
        if (next == key) return false
        key = next
        val (artist, title) = parseRadioStreamTitle(raw)
        val clear = isClearRadioTrackMetadata(artist, title, station.name)
        resolve(WebRadioTrack(title = title, artist = artist, clear = clear))
        return true
    }

    fun recognize(result: RecognitionResult) {
        if (result.title.isBlank() || result.artist.isBlank()) return
        resolve(WebRadioTrack(result.title, result.artist, cover = result.coverArtHqUrl ?: result.coverArtUrl, clear = true))
    }

    private fun resolve(track: WebRadioTrack) {
        val token = ++generation
        lookup?.cancel()
        publish(track)
        val artist = track.artist ?: return
        if (!track.clear) return
        val cacheKey = "${normalizeRadioTrackText(artist)}|${normalizeRadioTrackText(track.title)}"
        fun apply(song: SongItem?) {
            if (generation != token || song == null) return
            publish(track.copy(song = song, title = song.title, artist = song.artists.joinToString(", ") { it.name },
                cover = track.cover ?: song.thumbnail))
        }
        cache[cacheKey]?.let { apply(it); return }
        lookup = scope.launch {
            val song = try {
                search("$artist - ${track.title}").firstOrNull {
                        radioStrongMatch(artist, track.title, it.artists.joinToString(" ") { a -> a.name }, it.title)
                    }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Timber.w(e, "WebRadio metadata lookup failed"); null }
            if (song != null) cache[cacheKey] = song
            apply(song)
        }
    }
}
