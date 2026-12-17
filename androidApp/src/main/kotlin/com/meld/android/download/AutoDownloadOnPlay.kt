package com.meld.android.download

import com.meld.network.DataSaver
import com.metrolist.android.playback.AndroidPlaybackPlayer
import com.metrolist.android.playback.SongDownloadManager
import com.metrolist.android.playback.observeAndroidScrobbles
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/** A song counts as listened to, and is kept, after this much uninterrupted playback. Skipped songs are not. */
private const val LISTENED_MS = 15_000L

/**
 * Omar Music: downloads every song the player plays for [LISTENED_MS], so what was listened to stays on the
 * device. Songs that are files on the device, or already downloaded, are left alone.
 */
internal fun startAutoDownloadOnPlay(
    player: AndroidPlaybackPlayer,
    scope: CoroutineScope,
    downloads: SongDownloadManager,
) {
    var timer: Job? = null
    var timedSongId: String? = null
    var queuedSongId: String? = null

    fun onState(
        song: SongItem?,
        playing: Boolean,
    ) {
        if (!playing || song == null || song.id != timedSongId) {
            timer?.cancel()
            timer = null
            timedSongId = null
        }
        if (!playing || song == null || song.isLocal || song.id == queuedSongId || timer != null) return
        if (!Settings.shared.meldAutoDownloadOnPlay || !DataSaver.autoDownloadAllowed()) return
        timedSongId = song.id
        timer =
            scope.launch {
                delay(LISTENED_MS)
                queuedSongId = song.id
                try {
                    downloads.download(song)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    // Playback must not suffer from a failed download; the song can be downloaded by hand.
                    Timber.w(error, "Auto download on play failed")
                }
            }
    }

    scope.launch { observeAndroidScrobbles(player) { song, playing, _ -> onState(song, playing) } }
}
