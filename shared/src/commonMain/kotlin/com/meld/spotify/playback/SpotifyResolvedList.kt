package com.meld.spotify.playback

import com.meld.spotify.SpotifyTrack
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * What a list of tracks came to on YouTube: [songs] are the ones that would play for them, in the list's
 * order and each once, also where the match is not a confident one. [notFound] tracks have no song there;
 * for [unreachable] ones YouTube could not be asked.
 */
data class SpotifyResolvedList(
    val songs: List<SongItem>,
    val notFound: Int,
    val unreachable: Int,
)

/** As many tracks as are looked up at a time, and between two checks that the work is still wanted. */
private const val BATCH = 10

/**
 * Looks up the song of every track of a list, as playing them would: a track already matched costs nothing,
 * the others a search each. A track that is in the list twice counts once. [onProgress] is told how many of
 * the tracks have been looked up so far, and [onFound] is given the new songs while the rest is still looked up.
 */
suspend fun SpotifyTrackResolver.resolveList(
    tracks: List<SpotifyTrack>,
    onFound: suspend (List<SongItem>) -> Unit = {},
    onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
): SpotifyResolvedList {
    val wanted = tracks.distinctBy { it.id }
    val songs = LinkedHashMap<String, SongItem>()
    var notFound = 0
    var unreachable = 0
    var done = 0
    onProgress(0, wanted.size)
    for (batch in wanted.chunked(BATCH)) {
        currentCoroutineContext().ensureActive()
        val known = songs.size
        val results = resolveAll(batch) { onProgress(++done, wanted.size) }
        results.forEach { resolution ->
            when (resolution) {
                is SpotifyResolution.Matched -> songs.getOrPut(resolution.song.id) { resolution.song }
                SpotifyResolution.NoMatch -> notFound++
                is SpotifyResolution.Failed -> unreachable++
            }
        }
        if (songs.size > known) onFound(songs.values.drop(known))
    }
    return SpotifyResolvedList(songs.values.toList(), notFound, unreachable)
}
