package com.meld.android.playback

import androidx.media3.common.Player
import com.metrolist.android.playback.AndroidPlaybackPlayer
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Omar Music: long recordings, such as a whole surah, a podcast or a mix, carry on where they were left. While one
 * plays its position is kept every few seconds; when it starts again from the beginning, it moves to that position.
 * A recording heard to its end is forgotten, and only the most recent [MAX_ITEMS] are kept.
 */
internal object ResumeLongItems {
    fun start(
        scope: CoroutineScope,
        player: AndroidPlaybackPlayer,
    ) {
        scope.launch {
            player.currentSong.collectLatest { song ->
                if (song == null || !Settings.shared.meldResumeLongItems) return@collectLatest
                // The new item is being prepared; a ready state from the one before must not count.
                delay(PREPARE_MS)
                withTimeoutOrNull(READY_WAIT_MS) { player.playbackStateFlow.first { it == Player.STATE_READY } }
                    ?: return@collectLatest
                val duration = song.duration?.times(1000)?.takeIf { it > 0 } ?: player.duration.value
                if (duration < LONG_MS) return@collectLatest
                val resumable = MARGIN_MS..(duration - MARGIN_MS)
                val saved = read()[song.id]
                if (saved != null && saved in resumable && player.getRealtimePositionMs() < START_WINDOW_MS) player.seekTo(saved)
                var last = -1L
                while (true) {
                    delay(SAVE_MS)
                    val position = player.getRealtimePositionMs()
                    if (position == last) continue
                    last = position
                    write(song.id, position.takeIf { it in resumable })
                }
            }
        }
    }

    private fun read(): LinkedHashMap<String, Long> {
        val positions = LinkedHashMap<String, Long>()
        Settings.shared.meldResumePositions.lineSequence().forEach { line ->
            val cut = line.lastIndexOf(SEPARATOR)
            if (cut > 0) line.substring(cut + 1).toLongOrNull()?.let { positions[line.substring(0, cut)] = it }
        }
        return positions
    }

    private fun write(
        id: String,
        position: Long?,
    ) {
        val positions = read()
        positions.remove(id)
        if (position != null) positions[id] = position
        Settings.shared.meldResumePositions =
            positions.entries.toList().takeLast(MAX_ITEMS).joinToString("\n") { "${it.key}$SEPARATOR${it.value}" }
    }

    private const val LONG_MS = 15 * 60_000L
    private const val MARGIN_MS = 30_000L
    private const val START_WINDOW_MS = 10_000L
    private const val PREPARE_MS = 400L
    private const val READY_WAIT_MS = 20_000L
    private const val SAVE_MS = 5_000L
    private const val MAX_ITEMS = 60
    private const val SEPARATOR = '\u001F'
}
