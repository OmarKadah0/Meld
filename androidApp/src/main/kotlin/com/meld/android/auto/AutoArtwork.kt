package com.meld.android.auto

import android.content.Context
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.annotation.DrawableRes
import androidx.core.net.toUri
import com.meld.spotify.library.SpotifyInAuto
import com.metrolist.android.R
import com.metrolist.android.playback.AutomotiveMediaIds
import com.metrolist.android.playback.mediaArtworkUri
import com.metrolist.android.playback.squareMediaArtworkUri
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.libraryCover
import java.io.File

/** Omar Music: what the car is given for [url]. Its grids show a cover whole, so a wide one is asked for as a square. */
internal fun autoArtworkUri(
    context: Context,
    url: String?,
) = mediaArtworkUri(context, url)?.let { squareMediaArtworkUri(context.packageName, it) }

private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

/** The cover of [song], or the picture of its video for one that was saved without a cover. */
internal fun autoCover(song: SongItem): String? =
    song.thumbnail?.takeIf { it.isNotBlank() }
        ?: song.id
            .takeIf { !song.isLocal && !it.startsWith("local") && VIDEO_ID.matches(it) }
            ?.let { "https://i.ytimg.com/vi/$it/mqdefault.jpg" }

/** The icon of a folder that has no cover of its own; without one the car shows a row of equal app icons. */
internal fun autoFolderIcon(
    context: Context,
    mediaId: String,
): String? = folderIcon(mediaId)?.let { "android.resource://${context.packageName}/$it" }

@DrawableRes
private fun folderIcon(mediaId: String): Int? =
    when (mediaId) {
        AutomotiveMediaIds.HOME -> R.drawable.ic_auto_home
        AutomotiveMediaIds.HISTORY -> R.drawable.ic_auto_history
        AutomotiveMediaIds.SONGS -> R.drawable.ic_auto_songs
        AutomotiveMediaIds.ALBUMS -> R.drawable.ic_auto_albums
        AutomotiveMediaIds.ARTISTS -> R.drawable.ic_auto_artists
        AutomotiveMediaIds.PLAYLISTS, AutomotiveMediaIds.YOUTUBE_PLAYLISTS -> R.drawable.ic_auto_playlists
        AutomotiveMediaIds.PODCASTS -> R.drawable.ic_auto_podcasts
        AutomotiveMediaIds.PINNED_PLAYLISTS -> R.drawable.ic_auto_pinned
        AutomotiveMediaIds.COLLECTIONS -> R.drawable.ic_auto_library
        SpotifyInAuto.ROOT -> R.drawable.ic_auto_spotify
        QuranInAuto.ROOT -> R.drawable.ic_auto_quran
        else -> null
    }

/** Whether the folders inside [mediaId] have covers, so they are shown as a grid of them and not as rows with small icons. */
internal fun autoFolderHasCovers(mediaId: String): Boolean =
    when (mediaId) {
        AutomotiveMediaIds.HOME,
        AutomotiveMediaIds.ALBUMS,
        AutomotiveMediaIds.ARTISTS,
        AutomotiveMediaIds.PLAYLISTS,
        AutomotiveMediaIds.YOUTUBE_PLAYLISTS,
        AutomotiveMediaIds.PINNED_PLAYLISTS,
        SpotifyInAuto.ROOT,
        QuranInAuto.ROOT,
        -> true

        else -> false
    }

// The car keeps the covers' addresses longer than this app keeps running, and asks for them again before it is
// connected, or after it was.
private val CAR_PACKAGES = setOf("com.google.android.projection.gearhead")

internal fun isCarPackage(packageName: String): Boolean = packageName in CAR_PACKAGES

private val ARTWORK_HOSTS = listOf("ytimg.com", "googleusercontent.com", "ggpht.com", "scdn.co", "spotifycdn.com")
private val ALBUM_ART = "content://${MediaStore.AUTHORITY}/external/audio/albumart/"

/**
 * Whether the cover [key] may be served though this run of the app did not hand it out: one of the app's own pictures,
 * or one at an address where the covers of songs are.
 */
internal fun isServableArtwork(
    context: Context,
    key: String,
): Boolean {
    if (libraryCover(key) != null || key.startsWith(ALBUM_ART) || pickedCover(context, key) != null) return true
    val uri = key.toUri()
    val host = uri.host.orEmpty()
    return uri.scheme == "https" && ARTWORK_HOSTS.any { host == it || host.endsWith(".$it") }
}

/** Opens a cover that is on the device: the album art of a file, or a picture the user picked. Null for any other. */
internal fun openDeviceArtwork(
    context: Context,
    url: String,
): ParcelFileDescriptor? =
    if (url.startsWith("content://${MediaStore.AUTHORITY}/")) {
        context.contentResolver.openFileDescriptor(url.toUri(), "r")
    } else {
        pickedCover(context, url)?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
    }

private fun pickedCover(
    context: Context,
    url: String,
): File? {
    val uri = url.toUri().takeIf { it.scheme == "file" } ?: return null
    val file = uri.path?.let { File(it).canonicalFile } ?: return null
    return file.takeIf { it.parentFile == File(context.filesDir, "meld-local-covers").canonicalFile }
}
