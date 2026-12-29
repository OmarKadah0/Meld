package com.meld.youtube

import com.meld.spotify.match.crossScriptSimilarity
import com.meld.spotify.match.normalizeText
import com.meld.spotify.match.parseTitle
import com.meld.spotify.match.similarity
import com.metrolist.shared.api.YouTubeRepository
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SearchResultPage
import com.metrolist.shared.model.SearchSummary
import com.metrolist.shared.model.SearchSummaryPage
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.isVideoSong
import com.metrolist.shared.network.createHttpClient
import com.metrolist.shared.utils.Logger
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Duration.Companion.seconds

/*
 * Arabic typed in Latin letters ("Franco": "7abibi ya 3om", "bent el geran"). YouTube Music guesses some of it and
 * answers the rest with songs that only come close: "حبيبي يا عمري" for "7abibi ya 3om". Unless one of the first results
 * is the query letter for letter, it is searched for once more as Google's keyboard would write it in Arabic ("حبيبي يا عم", "بنت الجيران").
 */

private const val TRANSLITERATION_URL = "https://inputtools.google.com/request"
private const val LATIN_TO_ARABIC = "ar-t-i0-und"
private val TIMEOUT = 5.seconds
private const val SOUNDS_ALIKE = 0.6

// Just under what two scripts score when their consonants are the same.
private const val SOUNDS_THE_SAME = 0.89
private const val FIRST_RESULTS = 5

// 2, 3, 5 and 7 stand for ء, ع, خ and ح, and no other language writes them inside a word.
private val ARABIC_DIGIT = Regex("[a-z][2357]|[2357][a-z]")

// The article is a word of its own to who types it and a prefix in Arabic.
private val ARTICLE = Regex("""\b(el|al|il)[\s-]+(?=\w)""")

private val http by lazy { createHttpClient() }

private fun isArabicLetter(char: Char): Boolean = char in '\u0600'..'\u06FF'

private fun YTItem.names(): List<String> {
    val artists =
        when (this) {
            is SongItem -> artists
            is AlbumItem -> artists
            else -> emptyList()
        }.joinToString(" ") { it.name }
    val bare = parseTitle(title).primary
    return listOf(normalizeText(title), bare, normalizeText("$bare $artists"), normalizeText("$artists $bare")).distinct()
}

/** 0..1, how much [query] sounds like the name of [item], with or without its artists. */
internal fun likeness(
    query: String,
    item: YTItem,
): Double {
    val wanted = normalizeText(query)
    return item.names().maxOf { maxOf(similarity(wanted, it), crossScriptSimilarity(wanted, it) ?: 0.0) }
}

private fun List<YTItem>.likeness(query: String): Double = take(FIRST_RESULTS).maxOfOrNull { likeness(query, it) } ?: 0.0

private fun hasArabicDigit(query: String): Boolean = ARABIC_DIGIT.containsMatchIn(query.lowercase())

/** Whether [query] may be Arabic: by its digits, or because Arabic songs are what it brought up. */
internal fun mayBeFranco(
    query: String,
    results: List<YTItem>,
): Boolean {
    val text = normalizeText(query)
    if (text.none { it in 'a'..'z' } || text.any { it.isLetter() && it !in 'a'..'z' }) return false
    return hasArabicDigit(text) || results.any { item -> item.names().any { it.any(::isArabicLetter) } }
}

internal fun joinArticles(query: String): String = ARTICLE.replace(query.lowercase(), "$1")

private suspend fun toArabic(query: String): String? =
    try {
        withTimeoutOrNull(TIMEOUT) {
            val response =
                http.get(TRANSLITERATION_URL) {
                    parameter("text", joinArticles(query))
                    parameter("itc", LATIN_TO_ARABIC)
                    parameter("num", 1)
                    parameter("ie", "utf-8")
                    parameter("oe", "utf-8")
                }
            if (response.status.isSuccess()) parseTransliteration(response.bodyAsText()) else null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Logger.w("MeldSearch", "The query could not be written in Arabic", e)
        null
    }

/** `["SUCCESS",[["nour el3ein",["نور العين"],…]]]`; null for anything else. */
internal fun parseTransliteration(body: String): String? =
    runCatching {
        Json
            .parseToJsonElement(body)
            .jsonArray[1]
            .jsonArray
            .joinToString(" ") { word ->
                val spellings = word.jsonArray[1].jsonArray
                spellings[0].jsonPrimitive.content
            }
    }.getOrNull()?.takeIf { it.any(::isArabicLetter) }

/** [search] with the query in Arabic letters, or null when these [results] need no help or it brought nothing better. */
private suspend fun <T> inArabic(
    query: String,
    results: List<YTItem>,
    search: suspend (String) -> T,
    itemsOf: (T) -> List<YTItem>,
): T? {
    val likeness = results.likeness(query)
    if (likeness >= SOUNDS_THE_SAME || !mayBeFranco(query, results)) return null
    val arabic = toArabic(query) ?: return null
    return search(arabic).takeIf { page ->
        val items = itemsOf(page)
        val found = maxOf(items.likeness(query), if (hasArabicDigit(query)) items.likeness(arabic) else 0.0)
        (found >= SOUNDS_ALIKE && found > likeness) || (results.isEmpty() && items.isNotEmpty())
    }
}

internal suspend fun SearchResultPage.orFranco(
    repository: YouTubeRepository,
    query: String,
    filter: SearchFilter,
): SearchResultPage {
    // Lyrics are looked up in other places too, and those know no such spelling.
    if (onlineSearchFailed || filter == SearchFilter.LYRICS) return this
    val arabic = inArabic(query, items, { repository.searchFiltered(it, filter) }, { it.items }) ?: return this
    return arabic.copy(items = (arabic.items + items).distinctBy { it.id })
}

private fun SearchSummaryPage.allItems(): List<YTItem> = summaries.flatMap { it.items }

internal suspend fun SearchSummaryPage.orFranco(
    repository: YouTubeRepository,
    query: String,
): SearchSummaryPage {
    if (onlineSearchFailed) return this
    val arabic =
        inArabic(query, allItems(), { repository.getSearchSummary(it) }, SearchSummaryPage::allItems) ?: return this
    return SearchSummaryPage(mergeSummaries(arabic.summaries, summaries))
}

/** [first] with what only [second] has added to its sections. The top result of [second] goes to the section it belongs in. */
private fun mergeSummaries(
    first: List<SearchSummary>,
    second: List<SearchSummary>,
): List<SearchSummary> {
    val sections = LinkedHashMap<String, SearchSummary>()
    first.forEach { sections[it.title] = it }

    fun add(
        title: String,
        items: List<YTItem>,
    ) {
        val section = sections[title] ?: SearchSummary(title, emptyList())
        sections[title] = section.copy(items = (section.items + items).distinctBy { it.id })
    }
    for (summary in second) {
        if (summary.isTopResult) {
            summary.items.forEach { item ->
                when (item) {
                    is SongItem -> add(if (item.isVideoSong) "Videos" else "Songs", listOf(item))
                    is AlbumItem -> add("Albums", listOf(item))
                    is ArtistItem -> add("Artists", listOf(item))
                    else -> Unit
                }
            }
        } else {
            add(summary.title, summary.items)
        }
    }
    return sections.values.toList()
}
