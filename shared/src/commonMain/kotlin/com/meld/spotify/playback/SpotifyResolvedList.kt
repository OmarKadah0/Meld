package com.meld.spotify.playback

import com.meld.spotify.SpotifyTrack
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.updateAndGet
import kotlin.time.Duration.Companion.seconds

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

/** Stored matches are read this many at a time, and as many new songs at most are handed over together. */
private const val BATCH = 10

/** Batches looked up while an earlier one is not done, so that one slow track does not hold up the list. */
private const val BATCHES_AHEAD = 3

/** What YouTube did not answer for is asked once more after this long, when it did answer for other tracks. */
private val SECOND_TRY_DELAY = 5.seconds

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
    val results = HashMap<String, SpotifyResolution>()
    val given = HashSet<String>()
    val done = MutableStateFlow(0)
    onProgress(0, wanted.size)

    suspend fun lookUp(
        some: List<SpotifyTrack>,
        onEach: (SpotifyResolution) -> Unit,
    ) = coroutineScope {
        some
            .chunked(BATCH)
            .asFlow()
            // One track is one the user asked for by itself, and does not stand in line behind a list.
            .map { batch -> batch to async { resolveAll(batch, urgent = wanted.size == 1, onEach = onEach) } }
            .buffer(BATCHES_AHEAD - 1)
            .collect { (batch, work) ->
                val resolved = work.await()
                batch.zip(resolved) { track, resolution -> results[track.id] = resolution }
                val fresh = resolved.mapNotNull { (it as? SpotifyResolution.Matched)?.song }.filter { given.add(it.id) }
                if (fresh.isNotEmpty()) onFound(fresh)
            }
    }
    lookUp(wanted) { onProgress(done.updateAndGet { it + 1 }, wanted.size) }
    val failed = wanted.filter { results[it.id] is SpotifyResolution.Failed }
    if (failed.isNotEmpty() && failed.size < wanted.size) {
        delay(SECOND_TRY_DELAY)
        lookUp(failed) {}
    }
    val outcomes = wanted.map { results.getValue(it.id) }
    return SpotifyResolvedList(
        songs = outcomes.mapNotNull { (it as? SpotifyResolution.Matched)?.song }.distinctBy { it.id },
        notFound = outcomes.count { it is SpotifyResolution.NoMatch },
        unreachable = outcomes.count { it is SpotifyResolution.Failed },
    )
}
