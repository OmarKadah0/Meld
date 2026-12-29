package com.meld.spotify.match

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
