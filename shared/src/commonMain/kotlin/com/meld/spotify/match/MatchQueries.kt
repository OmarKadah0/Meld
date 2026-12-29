package com.meld.spotify.match

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.artworkExplicitness
import com.metrolist.shared.playlistimport.PlaylistImportManager
import com.metrolist.shared.recognition.RecognitionResult

/** A line of an imported playlist. */
fun PlaylistImportManager.CsvTrack.toMatchQuery(): MatchQuery =
    MatchQuery(
        title = title,
        artists = listOf(artist).filter(String::isNotBlank),
        album = album.takeIf(String::isNotBlank),
        durationMs = durationSeconds?.times(1000),
    )

/** A song heard and recognised, whose length nobody knows. */
fun RecognitionResult.toMatchQuery(): MatchQuery =
    MatchQuery(
        title = title,
        artists = listOf(artist).filter(String::isNotBlank),
        album = album,
    )

/** Another copy of a YouTube song, by the names YouTube gave it and not those the user did. */
fun SongItem.toMatchQuery(): MatchQuery =
    MatchQuery(
        title = canonicalTitle ?: title,
        artists = (canonicalArtists ?: artists).map { it.name }.filter(String::isNotBlank),
        album = album?.name?.takeIf(String::isNotBlank),
        durationMs = duration?.takeIf { it > 0 }?.times(1000),
        explicit = artworkExplicitness,
    )
