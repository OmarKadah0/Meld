package com.meld.android.download

import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.KIND_DOWNLOAD
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.unknown_artist
import com.metrolist.shared.model.SongItem
import org.jetbrains.compose.resources.getString
import java.util.Locale
import kotlin.math.abs

/**
 * Omar Music: leaves out songs that are already downloaded under another id, so nothing is downloaded twice. The
 * same track is often reachable as several YouTube ids (the song, its music video, an upload), and files brought
 * over from another app carry an id of their own.
 *
 * Two songs are the same when their titles match once the noise in video titles is gone ("(Official Video)",
 * "[Lyrics]", "ft. …", Arabic spelling variants) and their artists match. A download whose artist is unknown counts
 * only when its length is within [SAME_LENGTH_S] of the new song's, so a bare "Intro" does not hide every other
 * "Intro". Duplicates inside one batch, such as an artist's song and its video, and of the songs already [queued]
 * are dropped the same way.
 */
internal suspend fun withoutDuplicateDownloads(
    database: MusicDatabase,
    songs: List<SongItem>,
    queued: List<SongItem> = emptyList(),
): List<SongItem> {
    if (songs.isEmpty()) return songs
    val unknown = getString(Res.string.unknown_artist)
    val dao = database.dao()
    val downloaded =
        dao.cachedAudioByLastAccessed(KIND_DOWNLOAD).map { record ->
            val artist = record.artist.takeUnless { it.isBlank() || it == unknown }
            Track(
                id = record.songId,
                titles = titleKeys(record.title, artist),
                artist = artist?.let(::artistKey),
                durationS = { dao.getSongById(record.songId)?.song?.duration?.toLong()?.takeIf { it > 0 } },
            )
        }

    fun trackOf(song: SongItem): Track {
        val artist = song.artists.firstOrNull()?.name?.takeUnless { it.isBlank() || it == unknown }
        return Track(
            id = song.id,
            titles = titleKeys(song.title, artist),
            artist = artist?.let(::artistKey),
            durationS = { song.duration?.takeIf { it > 0 } },
        )
    }
    val kept = queued.mapTo(ArrayList(), ::trackOf)
    return songs.filter { song ->
        val track = trackOf(song)
        val duplicate = (downloaded + kept).any { it.id != song.id && it.sameAs(track) }
        if (!duplicate) kept += track
        !duplicate
    }
}

/** One downloaded copy, as the duplicate finder shows it. */
internal data class DownloadCopy(
    val songId: String,
    val title: String,
    val artist: String?,
    val durationS: Long?,
    val fileSize: Long,
    val filePath: String,
    /** A file brought in from the folder without a match online; it has no song page of its own. */
    val isFileOnly: Boolean,
)

/**
 * Downloads that are the same track as another download, by the same rule [withoutDuplicateDownloads] uses, in
 * groups of two or more. Each group is sorted with the copy most worth keeping first: one matched to a song
 * online over a bare file, one with an artist, then the larger file.
 */
internal suspend fun findDuplicateDownloads(database: MusicDatabase): List<List<DownloadCopy>> {
    val unknown = getString(Res.string.unknown_artist)
    val dao = database.dao()
    val records = dao.cachedAudioByLastAccessed(KIND_DOWNLOAD)
    val copies =
        records.map { record ->
            val artist = record.artist.takeUnless { it.isBlank() || it == unknown }
            DownloadCopy(
                songId = record.songId,
                title = record.title,
                artist = artist,
                durationS = dao.getSongById(record.songId)?.song?.duration?.toLong()?.takeIf { it > 0 },
                fileSize = record.fileSize,
                filePath = record.filePath,
                isFileOnly = record.songId.startsWith(FILE_SONG_PREFIX),
            )
        }
    val tracks =
        copies.map { copy ->
            Track(copy.songId, titleKeys(copy.title, copy.artist), copy.artist?.let(::artistKey), { copy.durationS })
        }

    // Only copies sharing a title key can be the same track, so compare within those buckets.
    val parent = IntArray(copies.size) { it }

    fun root(index: Int): Int {
        var at = index
        while (parent[at] != at) {
            parent[at] = parent[parent[at]]
            at = parent[at]
        }
        return at
    }
    val buckets = HashMap<String, MutableList<Int>>()
    tracks.forEachIndexed { index, track -> track.titles.filter(String::isNotEmpty).forEach { buckets.getOrPut(it, ::ArrayList) += index } }
    for (bucket in buckets.values) {
        for (i in bucket.indices) {
            for (j in i + 1 until bucket.size) {
                val a = bucket[i]
                val b = bucket[j]
                if (root(a) != root(b) && tracks[a].sameAs(tracks[b])) parent[root(a)] = root(b)
            }
        }
    }
    return copies.indices
        .groupBy(::root)
        .values
        .filter { it.size > 1 }
        .map { group ->
            group
                .map(copies::get)
                .sortedWith(compareBy<DownloadCopy>({ it.isFileOnly }, { it.artist == null }, { -it.fileSize }))
        }.sortedBy { it.first().title.lowercase(Locale.ROOT) }
}

private class Track(
    val id: String,
    val titles: Set<String>,
    val artist: String?,
    val durationS: suspend () -> Long?,
) {
    suspend fun sameAs(other: Track): Boolean {
        if (titles.none { it.isNotEmpty() && it in other.titles }) return false
        if (artist != null && other.artist != null) return artist.contains(other.artist) || other.artist.contains(artist)
        val mine = durationS() ?: return false
        val theirs = other.durationS() ?: return false
        return abs(mine - theirs) <= SAME_LENGTH_S
    }
}

/** The title, and for a video titled "Artist - Title" also the part after the dash. */
private fun titleKeys(
    title: String,
    artist: String?,
): Set<String> {
    val keys = mutableSetOf(titleKey(title))
    val parts = title.split(" - ", " – ", " — ", limit = 2)
    if (parts.size == 2 && (artist == null || artistKey(parts[0]).let { it.isNotEmpty() && artistKey(artist).contains(it) })) {
        keys += titleKey(parts[1])
    }
    return keys
}

private fun titleKey(title: String): String =
    normalize(
        title
            .replace(NOISE_IN_BRACKETS, " ")
            .split(" | ", " ｜ ")
            .first()
            .replace(FEATURING, " "),
    )

private fun artistKey(artist: String): String = normalize(artist.split(",", "&", " x ", " X ", "،", " feat", " ft.").first())

private fun normalize(text: String): String {
    val builder = StringBuilder(text.length)
    for (char in text.lowercase(Locale.ROOT)) {
        when (char) {
            in '\u064B'..'\u0652', '\u0670', '\u0640' -> Unit // Arabic diacritics and tatweel
            'أ', 'إ', 'آ', 'ٱ' -> builder.append('ا')
            'ى', 'ئ' -> builder.append('ي')
            'ة' -> builder.append('ه')
            'ؤ' -> builder.append('و')
            else -> builder.append(if (char.isLetterOrDigit()) char else ' ')
        }
    }
    return builder.toString().split(' ').filter(String::isNotEmpty).joinToString(" ")
}

private val NOISE_IN_BRACKETS =
    Regex(
        "[(\\[{【][^)\\]}】]*" +
            "(official|video|audio|lyric|visuali[sz]er|clip|\\bhd\\b|4k|كليب|فيديو|حصري|اوديو|أوديو|كلمات)" +
            "[^)\\]}】]*[)\\]}】]",
        RegexOption.IGNORE_CASE,
    )

private val FEATURING = Regex("\\s(feat\\.?|ft\\.?|featuring)\\s.*$", RegexOption.IGNORE_CASE)

private const val SAME_LENGTH_S = 5L

// Songs made for folder files that matched nothing online; see RelinkFolderDownloads.
private const val FILE_SONG_PREFIX = "local_file_"
