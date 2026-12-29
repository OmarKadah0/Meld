package com.meld.download

import com.metrolist.shared.settings.Settings

/** Omar Music: how many songs are downloaded at the same time. */
object ParallelDownloads {
    val CHOICES = listOf(1, 2, 3, 5, 10, 15, 20)

    // Each connection blocks a thread of a pool of 64 that playback and the database share.
    private const val MAX_CONNECTIONS = 24
    private const val MAX_CONNECTIONS_PER_SONG = 4

    val limit: Int
        get() = Settings.shared.meldParallelDownloads.coerceIn(CHOICES.first(), CHOICES.last())

    /** Into how many parts one song is split; fewer when many songs share the connection. */
    val connectionsPerSong: Int
        get() = (MAX_CONNECTIONS / limit).coerceIn(1, MAX_CONNECTIONS_PER_SONG)
}
