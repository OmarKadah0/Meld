package com.meld.youtube

import com.metrolist.shared.api.YouTubeItemParser
import com.metrolist.shared.api.YouTubeSearchParser.withoutCardTypeLabel
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val ROW = "musicResponsiveListItemRenderer"
private const val COLUMN = "musicResponsiveListItemFlexColumnRenderer"

private fun JsonObject.pageType(): String? =
    get("navigationEndpoint")
        ?.jsonObject
        ?.get("browseEndpoint")
        ?.jsonObject
        ?.get("browseEndpointContextSupportedConfigs")
        ?.jsonObject
        ?.get("browseEndpointContextMusicConfig")
        ?.jsonObject
        ?.get("pageType")
        ?.jsonPrimitive
        ?.contentOrNull

/** A person's profile, which a search lists among its songs. */
internal fun isProfileRow(content: JsonObject): Boolean = content[ROW]?.jsonObject?.pageType() == "MUSIC_PAGE_TYPE_USER_CHANNEL"

/**
 * One row of an unfiltered search. Such a row says what it is before anything else, in the
 * language of the content ("أغنية • عمرو دياب"). The parser knows those words in English alone and takes any other for
 * the artist, so they are cut off first.
 */
internal fun parseSearchRow(content: JsonObject): YTItem? {
    val row = content[ROW]?.jsonObject ?: return YouTubeItemParser.parseItem(content["musicTwoRowItemRenderer"]?.jsonObject ?: content)
    val pageType = row.pageType()
    // A playlist's or an artist's line is shown as it is.
    val isCredited = pageType == null || "ALBUM" in pageType
    return YouTubeItemParser.parseItem(if (isCredited) row.withoutTypeLabel() else row)
}

private fun JsonObject.withoutTypeLabel(): JsonObject {
    val columns = get("flexColumns")?.jsonArray ?: return this
    val column =
        columns
            .getOrNull(1)
            ?.jsonObject
            ?.get(COLUMN)
            ?.jsonObject ?: return this
    val text = column["text"]?.jsonObject ?: return this
    val label =
        text["runs"]
            ?.jsonArray
            ?.firstOrNull()
            ?.jsonObject
            ?.get("text")
            ?.jsonPrimitive
            ?.contentOrNull ?: return this
    // The parser reads these itself, and tells a single from an album by them.
    if (label.lowercase() in YouTubeItemParser.typeLabels) return this
    val stripped = JsonObject(mapOf(COLUMN to JsonObject(column + ("text" to text.withoutCardTypeLabel()))))
    return JsonObject(this + ("flexColumns" to JsonArray(columns.mapIndexed { index, it -> if (index == 1) stripped else it })))
}

/**
 * This song as listed under [artist], the top result: such a row leaves out whose it is, and what follows its type is how
 * often it was played ("187 مليون عملية تشغيل"), which only English lets the parser tell from a name.
 */
internal fun SongItem.under(artist: ArtistItem): SongItem =
    if (artists.any { it.id != null }) {
        this
    } else {
        copy(
            artists = listOf(ArtistTiny(artist.id, artist.title, artist.thumbnail)),
            playCountText = playCountText ?: artists.firstOrNull()?.name,
        )
    }
