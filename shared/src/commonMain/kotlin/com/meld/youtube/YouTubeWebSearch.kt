package com.meld.youtube

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.shared.api.FEED_RESPONSE_LIMIT
import com.metrolist.shared.api.bodyLimited
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SearchResultPage
import com.metrolist.shared.model.SongItem
import io.ktor.http.isSuccess
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/** YouTube's own search filter for videos only, as youtube.com sends it. */
internal const val YOUTUBE_VIDEOS_PARAMS = "EgIQAQ%3D%3D"

private const val UGC_VIDEO_TYPE = "MUSIC_VIDEO_TYPE_UGC"

/**
 * Searches regular YouTube (youtube.com, not YouTube Music) for videos and returns them as songs the player
 * can queue. Only the first page is read: the web client takes its continuation in the request body, which
 * the shared InnerTube search does not send. Ads and Shorts come as other renderers and are left out.
 */
internal suspend fun searchYouTubeWeb(
    innerTube: InnerTube,
    query: String,
): SearchResultPage {
    val response =
        innerTube.search(
            YouTubeClient.WEB,
            query = query,
            params = YOUTUBE_VIDEOS_PARAMS,
            // Searching youtube.com must not land in the account's YouTube Music search history.
            setLogin = false,
        )
    check(response.status.isSuccess()) { "YouTube search failed with HTTP ${response.status.value}" }
    return SearchResultPage(parseYouTubeWebSearch(response.bodyLimited<JsonObject>(FEED_RESPONSE_LIMIT)))
}

/** The videos of a youtube.com search response, in the order YouTube ranked them. */
internal fun parseYouTubeWebSearch(root: JsonElement): List<SongItem> {
    val songs = LinkedHashMap<String, SongItem>()

    fun walk(element: JsonElement) {
        when (element) {
            is JsonObject -> {
                (element["videoRenderer"] as? JsonObject)?.toSong()?.let { songs.putIfAbsent(it.id, it) }
                element.values.forEach(::walk)
            }

            is JsonArray -> element.forEach(::walk)
            else -> Unit
        }
    }
    walk(root)
    return songs.values.toList()
}

private fun JsonObject.toSong(): SongItem? {
    val id = string("videoId") ?: return null
    val title = text("title") ?: return null
    // Live streams and premieres have no length; the player treats songs as finite.
    val seconds = string("lengthText", "simpleText")?.let(::parseClock) ?: return null
    val channel = text("ownerText") ?: text("longBylineText") ?: text("shortBylineText")
    return SongItem(
        id = id,
        title = title,
        thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        // A channel is not a YouTube Music artist page, so no id: opening it would land on an empty page.
        artists = listOfNotNull(channel?.let { ArtistTiny(id = null, name = it) }),
        album = null,
        duration = seconds,
        musicVideoType = UGC_VIDEO_TYPE,
    )
}

/** "3:49" or "1:02:03" to seconds. */
internal fun parseClock(text: String): Long? {
    val parts = text.trim().split(':')
    if (parts.isEmpty() || parts.size > 3) return null
    var seconds = 0L
    for (part in parts) seconds = seconds * 60 + (part.toLongOrNull() ?: return null)
    return seconds.takeIf { it > 0 }
}

private fun JsonObject.string(vararg path: String): String? {
    var node: JsonElement = this
    for (key in path) node = (node as? JsonObject)?.get(key) ?: return null
    return (node as? JsonPrimitive)?.takeIf { it.isString }?.content
}

/** A YouTube text field, written either as `simpleText` or as `runs`. */
private fun JsonObject.text(key: String): String? {
    val field = this[key] as? JsonObject ?: return null
    (field["simpleText"] as? JsonPrimitive)?.content?.let { return it.trim().ifEmpty { null } }
    val runs = field["runs"] as? JsonArray ?: return null
    return runs
        .mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.content }
        .joinToString("")
        .trim()
        .ifEmpty { null }
}
