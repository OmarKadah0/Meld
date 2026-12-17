package com.meld.android.download

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import com.meld.spotify.match.MatchQuery
import com.meld.spotify.match.TrackMatcher
import com.meld.spotify.match.toMatchCandidate
import com.metrolist.android.playback.AudioCacheManager
import com.metrolist.android.playback.downloadFileBaseName
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.CachedAudioEntity
import com.metrolist.shared.db.entities.KIND_DOWNLOAD
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.db.updateHistorySong
import com.metrolist.shared.db.upsertHistorySong
import com.metrolist.shared.db.withDatabaseTransaction
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.unknown_artist
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.security.MessageDigest
import kotlin.math.abs
import org.jetbrains.compose.resources.getString

/**
 * What a relink did with the audio files of the folder. Every file ends up in Downloads except those
 * [waiting] for a connection, which the next relink (at the next app start, or by hand) tries again.
 */
data class FolderRelinkResult(
    val files: Int,
    /** Files that already were downloads. */
    val alreadyLinked: Int,
    /** Matched to a song of the library by their download file name. */
    val fromLibrary: Int,
    /** Matched to a YouTube Music song, found by the artist and title in the file name. */
    val foundOnline: Int,
    /** No YouTube Music song: kept as a song of the file itself, named from the file name. */
    val asFiles: Int,
    /** Not looked up because YouTube Music could not be reached or refused more searches for now. */
    val waiting: Int,
) {
    val relinked: Int get() = fromLibrary + foundOnline + asFiles
}

private val AUDIO_EXTENSIONS = setOf("opus", "ogg", "webm", "m4a", "mp3", "aac", "flac", "audio")

// The documents provider names a second file of the same name "Name (1).opus".
private val DUPLICATE_SUFFIX = Regex("""\s\(\d+\)$""")

/** Spacing between YouTube Music searches, so a folder of a thousand files is not refused half way. */
private const val LOOKUP_SPACING_MS = 350L

/** After this many failed searches in a row the service is taken to be refusing; the rest wait. */
private const val MAX_FAILED_LOOKUPS_IN_A_ROW = 3

/** Song ids for files with no YouTube Music song. The start keeps the player from asking YouTube for them. */
private const val FILE_SONG_PREFIX = "local_file_"

/** A file named by its title alone matches a song this close in title and in length. */
private const val TITLE_ONLY_MIN_SIMILARITY = 0.65
private const val TITLE_ONLY_MAX_DELTA_MS = 10_000L

private val relinkLock = Mutex()

private sealed interface Lookup {
    data class Found(
        val song: SongItem,
    ) : Lookup

    data object NotFound : Lookup

    data object Failed : Lookup
}

/**
 * Omar Music: makes every song file of the custom download folder a download, as after restoring a backup made
 * by another install (the official Meld app included) or when another app writes into the folder. Files are
 * named "Artist - Title" by the rule this app and Meld write them with. Each file goes to the library song
 * whose download name it carries; else to the YouTube Music song the matcher finds for its artist and title;
 * else it becomes a song of its own, played from the file. Returns null when the custom folder is not set or
 * not readable. Runs one at a time.
 */
internal suspend fun relinkFolderDownloads(
    context: Context,
    database: MusicDatabase,
    // The button also looks up again the files that became songs of their own, which the start-up pass leaves.
    retryFileSongs: Boolean = false,
): FolderRelinkResult? =
    relinkLock.withLock {
        val settings = Settings.shared
        if (settings.downloadLocation != AudioCacheManager.LOCATION_CUSTOM || settings.customDownloadPath.isBlank()) {
            return@withLock null
        }
        val tree = settings.customDownloadPath.toUri()
        val readable = context.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission }
        if (!readable) return@withLock null
        val files = audioDocuments(context, tree) ?: return@withLock null

        val dao = database.dao()
        val linkedFiles = dao.cachedAudioByLastAccessed(KIND_DOWNLOAD).associate { it.filePath to it.songId }
        val songsByName = HashMap<String, SongItem>()
        dao.allSongs().first().forEach { song ->
            val item = song.toSongItem()
            songsByName.putIfAbsent(downloadFileBaseName(item).lowercase(), item)
        }

        var alreadyLinked = 0
        var fromLibrary = 0
        var foundOnline = 0
        var asFiles = 0
        var waiting = 0
        var failedInARow = 0

        suspend fun link(
            file: AudioDocument,
            song: SongItem,
        ) {
            val now = System.currentTimeMillis()
            database.withDatabaseTransaction {
                dao.upsertHistorySong(song)
                dao.upsert(
                    CachedAudioEntity(
                        songId = song.id,
                        title = song.title,
                        artist = song.artists.joinToString(", ") { it.name },
                        album = song.album?.name,
                        thumbnailUrl = song.thumbnail,
                        filePath = file.uri.toString(),
                        mimeType = file.mimeType,
                        fileSize = file.size,
                        cachedAt = now,
                        lastAccessedAt = now,
                        cacheLocation = "DOWNLOAD_${AudioCacheManager.LOCATION_CUSTOM}",
                        kind = KIND_DOWNLOAD,
                    ),
                )
                dao.updateDownloadedInfo(song.id, true, Clock.System.now().toLocalDateTime(TimeZone.UTC))
            }
        }

        // A song already downloaded from another file is not taken over: this file then stands on its own.
        suspend fun freeFor(
            song: SongItem,
            file: AudioDocument,
        ): Boolean {
            val record = dao.cachedAudio(song.id) ?: return true
            return record.kind != KIND_DOWNLOAD || record.filePath == file.uri.toString()
        }

        for (file in files) {
            val linkedSongId = linkedFiles[file.uri.toString()]
            if (linkedSongId != null && !(retryFileSongs && linkedSongId.startsWith(FILE_SONG_PREFIX))) {
                alreadyLinked++
                continue
            }
            val baseName = file.name.substringBeforeLast('.').replace(DUPLICATE_SUFFIX, "").trim()
            if (linkedSongId != null) {
                // A song of its own from an earlier relink: worth moving to the real song when one is found now.
                val lookup =
                    if (failedInARow >= MAX_FAILED_LOOKUPS_IN_A_ROW || !PlaybackNetworkStateStore.current.connected) {
                        Lookup.Failed
                    } else {
                        delay(LOOKUP_SPACING_MS)
                        findOnYouTubeMusic(baseName, fileDurationMs(context, file.uri))
                    }
                when {
                    lookup is Lookup.Found && freeFor(lookup.song, file) -> {
                        failedInARow = 0
                        database.withDatabaseTransaction {
                            dao.deleteCachedAudio(linkedSongId)
                            dao.updateDownloadedInfo(linkedSongId, false, null)
                        }
                        link(file, lookup.song)
                        foundOnline++
                    }

                    lookup is Lookup.Failed -> {
                        failedInARow++
                        alreadyLinked++
                    }

                    else -> {
                        failedInARow = 0
                        alreadyLinked++
                    }
                }
                continue
            }

            val known = songsByName[baseName.lowercase()]
            if (known != null && freeFor(known, file)) {
                link(file, known)
                fromLibrary++
                continue
            }

            val lookup =
                if (failedInARow >= MAX_FAILED_LOOKUPS_IN_A_ROW || !PlaybackNetworkStateStore.current.connected) {
                    Lookup.Failed
                } else {
                    delay(LOOKUP_SPACING_MS)
                    findOnYouTubeMusic(baseName, fileDurationMs(context, file.uri))
                }
            when (lookup) {
                is Lookup.Found -> {
                    failedInARow = 0
                    if (freeFor(lookup.song, file)) {
                        link(file, lookup.song)
                        foundOnline++
                    } else {
                        link(file, fileSong(baseName))
                        asFiles++
                    }
                }

                Lookup.NotFound -> {
                    failedInARow = 0
                    link(file, fileSong(baseName))
                    asFiles++
                }

                // Kept for a later relink: once the search works again it may well find the song.
                Lookup.Failed -> {
                    failedInARow++
                    waiting++
                }
            }
        }
        giveDownloadsTheirArtists(database)
        fillMissingArtists(context, database)
        FolderRelinkResult(files.size, alreadyLinked, fromLibrary, foundOnline, asFiles, waiting)
    }

/**
 * A downloaded song whose library entry lost its artists shows as "Unknown artist". Its download record still
 * names the artist (the same name its file carries), so the song gets it back from there.
 */
private suspend fun giveDownloadsTheirArtists(database: MusicDatabase) {
    // A record made for a song without artists says "Unknown artist" instead, which is no name to give back.
    val unknown = getString(Res.string.unknown_artist)
    for (record in database.dao().cachedAudioByLastAccessed(KIND_DOWNLOAD)) {
        val artist = record.artist.trim().takeIf { it.isNotEmpty() && it != unknown } ?: continue
        val song = database.dao().getSongById(record.songId) ?: continue
        if (song.orderedArtists.any { it.name.isNotBlank() }) continue
        database.updateHistorySong(song.id, song.song.title, artist, song.song.albumName)
    }
}

/**
 * The song a download named "Artist - Title" was made from. A name with no artist (Meld names a song without
 * artists by its title alone, as for many YouTube uploads) says too little on its own, so such a song is
 * also looked for among regular YouTube videos and is only taken when its length agrees with the file's.
 */
private suspend fun findOnYouTubeMusic(
    baseName: String,
    durationMs: Long?,
): Lookup {
    val (artist, title) = splitBaseName(baseName)
    if (title.isBlank()) return Lookup.NotFound
    val query = MatchQuery(title = title, artists = listOfNotNull(artist.takeIf(String::isNotBlank)), durationMs = durationMs)
    val filters = if (artist.isBlank()) listOf(SearchFilter.SONG, SearchFilter.YOUTUBE) else listOf(SearchFilter.SONG)
    var searched = false
    for (filter in filters) {
        val songs =
            try {
                GlobalYouTubeRepository.instance
                    .searchFiltered(listOf(artist, title).filter(String::isNotBlank).joinToString(" "), filter)
                    .items
                    .filterIsInstance<SongItem>()
                    .also { searched = true }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                continue
            }
        // The file name is the exact download name of one of the results when the song is the same one.
        if (artist.isNotBlank()) {
            songs.firstOrNull { downloadFileBaseName(it).equals(baseName, ignoreCase = true) }?.let { return Lookup.Found(it) }
        }
        if (artist.isNotBlank()) {
            val best = TrackMatcher.best(query, songs.map { it.toMatchCandidate() }) ?: continue
            songs.firstOrNull { it.id == best.candidate.id }?.let { return Lookup.Found(it) }
            continue
        }
        // With no artist the matcher never rates a match as verified, and an upload's video penalty can sink
        // it, so the title alone decides here, held to the file's length: the same song lasts the same time.
        if (durationMs == null) continue
        val byId = songs.associateBy { it.id }
        TrackMatcher
            .rank(query, songs.map { it.toMatchCandidate() })
            .firstOrNull { scored ->
                val seconds = byId[scored.candidate.id]?.duration ?: return@firstOrNull false
                scored.score.title >= TITLE_ONLY_MIN_SIMILARITY && abs(seconds * 1000 - durationMs) <= TITLE_ONLY_MAX_DELTA_MS
            }?.let { scored -> byId[scored.candidate.id]?.let { return Lookup.Found(it) } }
    }
    return if (searched) Lookup.NotFound else Lookup.Failed
}

/** The length of the audio file, when the platform can read it. */
private fun fileDurationMs(
    context: Context,
    uri: Uri,
): Long? =
    try {
        // Not `use`: the retriever is closeable only from Android 10.
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
        } finally {
            retriever.release()
        }
    } catch (_: Exception) {
        null
    }

/** "Artist - Title" into its artist and title; a name without the separator is all title. */
private fun splitBaseName(baseName: String): Pair<String, String> {
    val separator = baseName.indexOf(" - ")
    return if (separator > 0) {
        baseName.substring(0, separator).trim() to baseName.substring(separator + 3).trim()
    } else {
        "" to baseName.trim()
    }
}

/**
 * A song that is just this file: named from the file name, marked local so nothing is asked of YouTube for
 * it, with an id that stays the same for the same name, so relinking the file again finds the same song.
 */
private fun fileSong(baseName: String): SongItem {
    val (artist, title) = splitBaseName(baseName)
    val digest = MessageDigest.getInstance("SHA-1").digest(baseName.lowercase().toByteArray())
    return SongItem(
        id = FILE_SONG_PREFIX + digest.joinToString("") { "%02x".format(it) }.take(20),
        title = title.ifBlank { baseName },
        thumbnail = null,
        artists = listOfNotNull(artist.takeIf(String::isNotBlank)?.let { ArtistTiny(id = null, name = it) }),
        album = null,
        isLocal = true,
    )
}

private class AudioDocument(
    val uri: Uri,
    val name: String,
    val mimeType: String?,
    val size: Long,
)

/** The audio files at the top of [tree], where downloads are written. Null when the folder cannot be listed. */
private fun audioDocuments(
    context: Context,
    tree: Uri,
): List<AudioDocument>? {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    val columns =
        arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
    return context.contentResolver.query(children, columns, null, null, null)?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                val mimeType = cursor.getString(2)
                val isAudio = mimeType?.startsWith("audio/") == true || name.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS
                if (!isAudio || mimeType == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val size = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                add(AudioDocument(DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)), name, mimeType, size))
            }
        }
    }
}
