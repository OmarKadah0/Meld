package com.meld.android.download

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.KIND_DOWNLOAD
import com.metrolist.shared.db.updateHistorySong
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.unknown_artist
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.getString

/**
 * Omar Music: gives an artist to every download that shows "Unknown artist", from the best source it has:
 *
 * 1. the title itself, when it reads "Artist - Title" as most YouTube uploads do (the title keeps the part after the
 *    dash, cut before a second-language repeat such as " _ عمرو دياب - …");
 * 2. the artist written in the file's own tags;
 * 3. YouTube's details for the video, whose byline names the artist or at least the channel.
 *
 * Downloads whose artist is already known are left alone. Returns how many songs got an artist.
 */
internal suspend fun fillMissingArtists(
    context: Context,
    database: MusicDatabase,
): Int {
    val unknown = getString(Res.string.unknown_artist)
    val dao = database.dao()
    val missing =
        dao.cachedAudioByLastAccessed(KIND_DOWNLOAD).mapNotNull { record ->
            val song = dao.getSongById(record.songId) ?: return@mapNotNull null
            val named = song.orderedArtists.any { it.name.isNotBlank() && it.name != unknown }
            if (named) null else Triple(song, record.filePath, song.song.title)
        }
    if (missing.isEmpty()) return 0

    // Each file's tags are read once; only songs the title cannot answer need them.
    val tags = missing.filter { splitTitle(it.third) == null }.associate { (song, path) -> song.id to tagArtist(context, path) }
    val needOnline =
        missing
            .map { it.first.id }
            .filter { id -> id in tags && tags[id] == null && !id.startsWith(FILE_SONG_ID_PREFIX) }
    val online =
        if (needOnline.isEmpty() || !PlaybackNetworkStateStore.current.connected) {
            emptyMap()
        } else {
            try {
                GlobalYouTubeRepository.instance.getSongsMetadata(needOnline).associateBy { it.id }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                emptyMap()
            }
        }

    var filled = 0
    for ((song, _, title) in missing) {
        val split = splitTitle(title)
        val (newTitle, artist) =
            when {
                split != null -> split
                else -> {
                    val fromTags = tags[song.id]
                    val fromYouTube =
                        online[song.id]
                            ?.artists
                            ?.map { it.name }
                            ?.filter { it.isNotBlank() && it != unknown }
                            ?.joinToString(", ")
                            ?.takeIf(String::isNotBlank)
                    title to (fromTags ?: fromYouTube ?: continue)
                }
            }
        database.updateHistorySong(song.id, newTitle, artist, song.song.albumName)
        filled++
    }
    return filled
}

/** "Artist - Title" into title and artist, or null when the title does not read that way. */
private fun splitTitle(title: String): Pair<String, String>? {
    val parts = title.split(" - ", " – ", " — ", limit = 2)
    if (parts.size != 2) return null
    val artist = parts[0].trim()
    // A long first part is a title with a dash in it, not an artist.
    if (artist.isEmpty() || artist.length > MAX_ARTIST_CHARS || artist.all(Char::isDigit)) return null
    val song =
        parts[1]
            .split(" _ ", " | ", " ｜ ")
            .first()
            .trim()
            .ifEmpty { return null }
    return song to artist
}

/** The artist in the audio file's own tags, if it has one. */
private fun tagArtist(
    context: Context,
    path: String,
): String? =
    try {
        // Not `use`: the retriever is closeable only from Android 10.
        val retriever = MediaMetadataRetriever()
        try {
            if (path.startsWith("content:") || path.startsWith("file:")) {
                retriever.setDataSource(context, Uri.parse(path))
            } else {
                retriever.setDataSource(path)
            }
            (
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            )?.trim()?.takeIf { it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true) }
        } finally {
            retriever.release()
        }
    } catch (_: Exception) {
        null
    }

private const val FILE_SONG_ID_PREFIX = "local_file_"
private const val MAX_ARTIST_CHARS = 40
