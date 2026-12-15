package com.meld.android.backup

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import java.io.File

/** Songs that are downloaded on this device, read from the attached copy of the current library. */
private const val LIVE_DOWNLOADS = "(SELECT songId FROM live.cached_audio WHERE kind = 'DOWNLOAD')"

/**
 * Omar Music: a backup carries the library, not the audio files. Restoring one replaced the download records
 * of this device with the backup's, and the next storage audit then deleted every downloaded file it no
 * longer knew. This copies the current download records, and the songs, artists, albums, formats and lyrics
 * they need, from [currentLibrary] (a consistent copy of the live database) into the [restored] database
 * before it is installed, so the downloads stay. The backup's own rows win wherever both have a song;
 * only the download record itself comes from this device, because only this device has the file.
 */
internal fun keepCurrentDownloads(
    restored: SQLiteConnection,
    currentLibrary: File,
) {
    restored.execSQL("ATTACH DATABASE '${currentLibrary.canonicalPath.replace("'", "''")}' AS live")
    try {
        restored.execSQL("BEGIN IMMEDIATE")
        try {
            restored.copyMissing("song", "id IN $LIVE_DOWNLOADS")
            restored.copyMissing("artist", "id IN (SELECT artistId FROM live.song_artist_map WHERE songId IN $LIVE_DOWNLOADS)")
            restored.copyMissing("album", "id IN (SELECT albumId FROM live.song_album_map WHERE songId IN $LIVE_DOWNLOADS)")
            restored.copyMissing("song_artist_map", "songId IN $LIVE_DOWNLOADS AND songId NOT IN (SELECT songId FROM main.song_artist_map)")
            restored.copyMissing("song_album_map", "songId IN $LIVE_DOWNLOADS AND songId NOT IN (SELECT songId FROM main.song_album_map)")
            restored.copyMissing("format", "id IN $LIVE_DOWNLOADS")
            restored.copyMissing("lyrics", "id IN $LIVE_DOWNLOADS")
            restored.copyRows("cached_audio", "kind = 'DOWNLOAD'", replace = true)
            restored.execSQL(
                """
                UPDATE main.song SET
                    isDownloaded = 1,
                    dateDownload = COALESCE((SELECT l.dateDownload FROM live.song l WHERE l.id = song.id), dateDownload)
                WHERE id IN $LIVE_DOWNLOADS
                """.trimIndent(),
            )
            restored.execSQL("COMMIT")
        } catch (error: Throwable) {
            restored.execSQL("ROLLBACK")
            throw error
        }
    } finally {
        restored.execSQL("DETACH DATABASE live")
    }
}

private fun SQLiteConnection.copyMissing(
    table: String,
    where: String,
) = copyRows(table, where, replace = false)

/** Copies the [where] rows of [table] from `live` into `main`, by the columns both versions of the table have. */
private fun SQLiteConnection.copyRows(
    table: String,
    where: String,
    replace: Boolean,
) {
    val columns = columns("main", table).intersect(columns("live", table).toSet())
    if (columns.isEmpty()) return
    val list = columns.joinToString(", ") { "`$it`" }
    val verb = if (replace) "INSERT OR REPLACE" else "INSERT OR IGNORE"
    execSQL("$verb INTO main.`$table` ($list) SELECT $list FROM live.`$table` WHERE $where")
}

private fun SQLiteConnection.columns(
    schema: String,
    table: String,
): List<String> =
    prepare("PRAGMA $schema.table_info(`$table`)").use { statement ->
        buildList {
            // table_info rows are cid, name, type, notnull, dflt_value, pk.
            while (statement.step()) add(statement.getText(1))
        }
    }
