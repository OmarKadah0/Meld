package com.meld.youtube

import com.meld.spotify.match.findSong
import com.meld.spotify.match.toMatchQuery
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.ui.playback.PlaybackController
import com.metrolist.shared.youtube.logging.YtLogger
import kotlinx.coroutines.CancellationException

/**
 * Plays another copy of [item], a row YouTube greys out because it has no playable video for it. False when there is
 * none, or when the row does not say which song it was.
 */
suspend fun playAnotherCopy(
    item: YTItem,
    playback: PlaybackController,
): Boolean {
    val song = (item as? SongItem)?.takeIf { it.canBeSubstituted() } ?: return false
    val generation = playback.explicitPlaybackGeneration
    val copy =
        try {
            findSong(song.toMatchQuery(), preferCertain = true)?.first?.takeUnless { it.id == song.id || BlockedContent.isBlocked(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            YtLogger.w("UnavailableSongTap", "Search for another copy failed type=${e::class.simpleName}")
            null
        } ?: return false
    // The user may have started something else during the search.
    playback.playAtGeneration(generation, copy)
    return true
}
