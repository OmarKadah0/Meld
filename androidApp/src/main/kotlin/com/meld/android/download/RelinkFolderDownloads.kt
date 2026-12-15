package com.meld.android.download

import android.content.Context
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
import com.metrolist.shared.db.upsertHistorySong
import com.metrolist.shared.db.withDatabaseTransaction
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.GlobalYouTubeRepository
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** What a relink found: audio files in the folder, and how many of them became downloads again. */
data class FolderRelinkResult(
    val files: Int,
    val relinked: Int,
)

private val AUDIO_EXTENSIONS = setOf("opus", "ogg", "webm", "m4a", "mp3", "aac", "flac", "audio")

// The documents provider names a second file of the same name "Name (1).opus".
private val DUPLICATE_SUFFIX = Regex("""\s\(\d+\)$""")

/**
 * Omar Music: gives back the downloads whose files are in the custom download folder but whose records were
 * lost, as after restoring a backup made by another install (the official Meld app included). Files there are
 * named "Artist - Title" by the same rule this app and Meld write them with, so each file is matched to the
 * library song whose download name it carries. Files that match no song, and songs that already have a
 * download record, are left alone. Returns null when the custom folder is not set or not readable.
 */
internal suspend fun relinkFolderDownloads(
    context: Context,
    database: MusicDatabase,
): FolderRelinkResult? {
    val settings = Settings.shared
    if (settings.downloadLocation != AudioCacheManager.LOCATION_CUSTOM || settings.customDownloadPath.isBlank()) return null
    val tree = settings.customDownloadPath.toUri()
    val readable = context.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission }
    if (!readable) return null
    val files = audioDocuments(context, tree) ?: return null
    if (files.isEmpty()) return FolderRelinkResult(0, 0)

    val songsByName = HashMap<String, SongItem>()
    database.dao().allSongs().first().forEach { song ->
        val item = song.toSongItem()
        songsByName.putIfAbsent(downloadFileBaseName(item).lowercase(), item)
    }

    val now = System.currentTimeMillis()
    var relinked = 0
    for (file in files) {
        val baseName = file.name.substringBeforeLast('.').replace(DUPLICATE_SUFFIX, "")
        // A song the library does not have (no backup restored, or restored after its records were dropped) is
        // looked up on YouTube Music by the artist and title in the file name, and added to the library.
        val song = songsByName[baseName.lowercase()] ?: findOnYouTubeMusic(baseName)?.also { database.dao().upsertHistorySong(it) } ?: continue
        if (database.dao().cachedAudio(song.id)?.kind == KIND_DOWNLOAD) continue
        database.withDatabaseTransaction {
            database.dao().upsert(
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
            database.dao().updateDownloadedInfo(song.id, true, Clock.System.now().toLocalDateTime(TimeZone.UTC))
        }
        relinked++
    }
    return FolderRelinkResult(files.size, relinked)
}

/** The YouTube Music song a download named "Artist - Title" was made from, when the matcher accepts one. */
private suspend fun findOnYouTubeMusic(baseName: String): SongItem? {
    val separator = baseName.indexOf(" - ")
    val (artist, title) =
        if (separator > 0) baseName.substring(0, separator) to baseName.substring(separator + 3) else "" to baseName
    if (title.isBlank()) return null
    val songs =
        try {
            GlobalYouTubeRepository.instance
                .searchFiltered(baseName.replace(" - ", " "), SearchFilter.SONG)
                .items
                .filterIsInstance<SongItem>()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return null
        }
    // The file name is the exact download name of one of the results when the song is the same one.
    songs.firstOrNull { downloadFileBaseName(it).equals(baseName, ignoreCase = true) }?.let { return it }
    val query = MatchQuery(title = title, artists = listOfNotNull(artist.takeIf(String::isNotBlank)))
    val best = TrackMatcher.best(query, songs.map { it.toMatchCandidate() }) ?: return null
    return songs.firstOrNull { it.id == best.candidate.id }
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
