package com.meld.youtube

import com.metrolist.shared.api.YouTubeRepository
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SearchResultPage
import com.metrolist.shared.model.SearchSummary
import com.metrolist.shared.model.SearchSummaryPage
import com.metrolist.shared.utils.Logger
import kotlinx.coroutines.CancellationException

/**
 * Where a search looks next when it found nothing: a song YouTube Music lists only as a video, then an upload that is
 * only on youtube.com. The other filters ask for something no video can stand in for.
 */
private val WIDER =
    mapOf(
        SearchFilter.SONG to listOf(SearchFilter.VIDEO, SearchFilter.YOUTUBE),
        SearchFilter.VIDEO to listOf(SearchFilter.YOUTUBE),
    )

private suspend fun YouTubeRepository.firstFound(
    query: String,
    filters: List<SearchFilter>,
): SearchResultPage? =
    try {
        filters.firstNotNullOfOrNull { filter ->
            searchFiltered(query, filter, allowOfflineFallback = false).takeIf { it.items.isNotEmpty() }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Logger.w("MeldSearch", "The wider search failed", e)
        null
    }

/** This page, or what a wider search has when this one came back empty. The page stays the last one: it has no more. */
internal suspend fun SearchResultPage.orWider(
    repository: YouTubeRepository,
    query: String,
    filter: SearchFilter,
): SearchResultPage {
    if (items.isNotEmpty() || continuation != null || onlineSearchFailed) return this
    return repository.firstFound(query, WIDER[filter] ?: return this)?.copy(continuation = null) ?: this
}

internal suspend fun SearchSummaryPage.orWider(
    repository: YouTubeRepository,
    query: String,
): SearchSummaryPage {
    if (summaries.any { it.items.isNotEmpty() } || onlineSearchFailed) return this
    val found = repository.firstFound(query, listOf(SearchFilter.YOUTUBE)) ?: return this
    return SearchSummaryPage(listOf(SearchSummary("Videos", found.items)))
}
