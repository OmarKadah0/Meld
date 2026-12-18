package com.meld.android.playback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.android.playback.AndroidPlaybackPlayer
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.meld_ab_forever
import com.metrolist.shared.generated.resources.meld_ab_play
import com.metrolist.shared.generated.resources.meld_ab_repeat
import com.metrolist.shared.generated.resources.meld_ab_repeat_description
import com.metrolist.shared.generated.resources.meld_ab_round
import com.metrolist.shared.generated.resources.meld_ab_round_endless
import com.metrolist.shared.generated.resources.meld_ab_set_end
import com.metrolist.shared.generated.resources.meld_ab_set_start
import com.metrolist.shared.generated.resources.meld_ab_stop
import com.metrolist.shared.generated.resources.meld_ab_times
import com.metrolist.shared.utils.formatDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** A part of one item to play again and again: from [startMs] to [endMs], [times] times, or without end when 0. */
internal data class AbLoop(
    val songId: String,
    val startMs: Long,
    val endMs: Long,
    val times: Int,
    val done: Int = 0,
)

/**
 * Omar Music: A-B repeat, to learn a passage or memorize verses. The player goes back to the start of the part each
 * time it reaches its end; after the chosen number of rounds it plays on. Another item, or stopping, ends it.
 */
internal object AbRepeat {
    private val loopState = MutableStateFlow<AbLoop?>(null)
    val loop: StateFlow<AbLoop?> = loopState.asStateFlow()

    fun set(loop: AbLoop?) {
        loopState.value = loop
    }

    fun run(
        scope: CoroutineScope,
        player: AndroidPlaybackPlayer,
    ) {
        scope.launch {
            loopState.collectLatest { current ->
                current ?: return@collectLatest
                while (true) {
                    delay(CHECK_MS)
                    if (player.currentSong.value?.id != current.songId) {
                        loopState.compareAndSet(current, null)
                        return@collectLatest
                    }
                    if (player.getRealtimePositionMs() < current.endMs) continue
                    val done = current.done + 1
                    if (current.times > 0 && done >= current.times) {
                        loopState.compareAndSet(current, null)
                        return@collectLatest
                    }
                    player.seekTo(current.startMs)
                    loopState.compareAndSet(current, current.copy(done = done))
                    return@collectLatest
                }
            }
        }
    }

    const val CHECK_MS = 50L
}

private val TIMES = listOf(3, 5, 10, 20, 0)

/** Where the part starts and ends, how many rounds, and the round now playing. */
@Composable
internal fun AbRepeatDialog(
    songId: String?,
    position: () -> Long,
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val loop by AbRepeat.loop.collectAsState()
    val active = loop?.takeIf { it.songId == songId }
    var start by remember { mutableStateOf(active?.startMs) }
    var end by remember { mutableStateOf(active?.endMs) }
    var times by remember { mutableIntStateOf(active?.times ?: 5) }
    val ready = songId != null && start != null && end != null && end!! - start!! >= MIN_PART_MS
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.meld_ab_repeat)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(Res.string.meld_ab_repeat_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PointButton(stringResource(Res.string.meld_ab_set_start), start, Modifier.weight(1f)) { start = position() }
                    PointButton(stringResource(Res.string.meld_ab_set_end), end, Modifier.weight(1f)) { end = position() }
                }
                Text(stringResource(Res.string.meld_ab_times), style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(TIMES) { count ->
                        FilterChip(
                            selected = times == count,
                            onClick = { times = count },
                            label = { Text(if (count == 0) stringResource(Res.string.meld_ab_forever) else count.toString()) },
                        )
                    }
                }
                active?.let {
                    Text(
                        if (it.times > 0) {
                            stringResource(Res.string.meld_ab_round, it.done + 1, it.times)
                        } else {
                            stringResource(Res.string.meld_ab_round_endless, it.done + 1)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready,
                onClick = {
                    AbRepeat.set(AbLoop(songId!!, start!!, end!!, times))
                    onSeek(start!!)
                    onDismiss()
                },
            ) { Text(stringResource(Res.string.meld_ab_play)) }
        },
        dismissButton = {
            if (active != null) {
                TextButton(onClick = {
                    AbRepeat.set(null)
                    onDismiss()
                }) { Text(stringResource(Res.string.meld_ab_stop)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            }
        },
    )
}

@Composable
private fun PointButton(
    label: String,
    point: Long?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, modifier = modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            point?.let { Text(formatDuration(it), style = MaterialTheme.typography.titleMedium) }
        }
    }
}

private const val MIN_PART_MS = 1_000L
