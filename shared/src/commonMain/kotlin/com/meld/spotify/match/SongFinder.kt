package com.meld.spotify.match

import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.state.GlobalYouTubeRepository
import kotlinx.coroutines.CancellationException

/**
 * The YouTube song for [query]: the first match along the search plan, else the closest of everything the plan
 * found. Null when YouTube has nothing like it. Throws what [search] throws.
 * With [preferCertain] a doubtful match, such as a cover, waits for a certain one further along the plan.
 */
suspend fun findSong(
    query: MatchQuery,
    includeIsrc: Boolean = false,
    preferCertain: Boolean = false,
    search: suspend (SearchStep) -> List<SongItem> = ::searchYouTube,
): Pair<SongItem, ScoredCandidate>? {
    val found = LinkedHashMap<String, SongItem>()
    val topHits = mutableSetOf<String>()
    var failure: Exception? = null
    var doubtful: Pair<SongItem, ScoredCandidate>? = null
    for (step in buildSearchPlan(query, includeIsrc)) {
        val songs =
            try {
                search(step).filterNot { it.isUnavailable }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // youtube.com is another site, and may refuse while YouTube Music answers. What that had is still good.
                if (doubtful == null && step.scope != SearchScope.YOUTUBE) throw e
                failure = e
                emptyList()
            }
        TrackMatcher.best(query, songs.map { it.toMatchCandidate() })?.let { best ->
            val match = songs.first { it.id == best.candidate.id } to best
            if (!preferCertain || best.score.confidence == MatchConfidence.HIGH) return match
            if (doubtful == null) doubtful = match
        }
        songs.firstOrNull()?.let { topHits += it.id }
        songs.forEach { found.getOrPut(it.id) { it } }
    }
    doubtful?.let { return it }
    val closest = TrackMatcher.closest(query, found.values.map { it.toMatchCandidate() }, topHits)
    if (closest == null) failure?.let { throw it }
    return closest?.let { found.getValue(it.candidate.id) to it }
}

/** One [step] of the plan, asked of YouTube without recording it in the search history. */
suspend fun searchYouTube(step: SearchStep): List<SongItem> {
    val filter =
        when (step.scope) {
            SearchScope.SONGS -> SearchFilter.SONG
            SearchScope.VIDEOS -> SearchFilter.VIDEO
            SearchScope.YOUTUBE -> SearchFilter.YOUTUBE
        }
    return GlobalYouTubeRepository.instance
        .searchFiltered(step.text, filter, allowOfflineFallback = false)
        .items
        .filterIsInstance<SongItem>()
}
