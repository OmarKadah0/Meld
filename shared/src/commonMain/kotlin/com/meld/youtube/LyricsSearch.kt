package com.meld.youtube

import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.model.SearchResultPage
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Omar Music: finds songs from a line of their lyrics. Songs whose saved lyrics contain the words come first, then
 * YouTube Music's own song search, which also looks at lyrics, then youtube.com, where lyric videos carry the words
 * in their titles and descriptions. Each source is asked once and a failing one is skipped.
 */
internal suspend fun searchByLyrics(
    words: String,
    database: MusicDatabase?,
    musicSongs: suspend (String) -> List<SongItem>,
    webVideos: suspend (String) -> List<SongItem>,
): SearchResultPage =
    coroutineScope {
        val online = async { runCatching { musicSongs(words) }.getOrDefault(emptyList()).take(ONLINE_LIMIT) }
        val web = async { runCatching { webVideos(words) }.getOrDefault(emptyList()).take(ONLINE_LIMIT) }
        val saved =
            runCatching {
                val dao = database?.dao() ?: return@runCatching emptyList()
                dao
                    .lyricsIdsContaining(words.trim())
                    .take(SAVED_LIMIT)
                    .mapNotNull { id -> dao.getSongById(id)?.toSongItem() }
            }.getOrDefault(emptyList())
        SearchResultPage((saved + online.await() + web.await()).distinctBy { it.id })
    }

private const val SAVED_LIMIT = 30
private const val ONLINE_LIMIT = 15
