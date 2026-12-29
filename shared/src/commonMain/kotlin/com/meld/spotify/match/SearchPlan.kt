package com.meld.spotify.match

/** [YOUTUBE] is youtube.com, where uploads are that YouTube Music does not list. */
enum class SearchScope { SONGS, VIDEOS, YOUTUBE }

data class SearchStep(
    val text: String,
    val scope: SearchScope,
    val isIsrc: Boolean = false,
)

private val ISRC = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
private val DASH_OR_SPACES = Regex("""\s+-\s+|\s+""")

/**
 * YouTube searches to try, in order, stopping at the first one that yields an accepted match. Song results come
 * first because they are the label-delivered audio, then videos. The steps after those are for the few tracks still
 * missing: the song's name without what follows a dash or a bar, its name alone for an artist YouTube Music lists
 * under another name, and youtube.com.
 * Whether YouTube Music resolves an ISRC typed as search text is unverified, so that step can be
 * left out with [includeIsrc].
 */
fun buildSearchPlan(
    query: MatchQuery,
    includeIsrc: Boolean = true,
): List<SearchStep> {
    val artist = query.artists.firstOrNull().orEmpty()
    val title = parseTitle(query.title)
    val exact = "$artist ${query.title}".replace(DASH_OR_SPACES, " ").trim()
    val isrc =
        query.isrc
            ?.uppercase()
            ?.filter(Char::isLetterOrDigit)
            ?.takeIf { includeIsrc && ISRC.matches(it) }
    return listOfNotNull(
        SearchStep(exact, SearchScope.SONGS),
        isrc?.let { SearchStep(it, SearchScope.SONGS, isIsrc = true) },
        SearchStep("$artist ${title.primary}".trim(), SearchScope.SONGS),
        SearchStep(exact, SearchScope.VIDEOS),
        SearchStep("$artist ${title.parts.firstOrNull().orEmpty()}".trim(), SearchScope.SONGS),
        SearchStep(title.primary, SearchScope.SONGS),
        SearchStep(exact, SearchScope.YOUTUBE),
    ).filter { it.text.isNotEmpty() }
        .distinctBy { normalizeText(it.text) to it.scope }
}
