package com.meld.android.download

import androidx.compose.runtime.snapshotFlow
import com.meld.download.ParallelDownloads
import com.meld.network.DataSaver
import com.metrolist.android.playback.DownloadQueueState
import com.metrolist.android.playback.SongDownloadManager
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Omar Music: downloads what is queued, as many songs at a time as the user chose, until nothing is left. Songs
 * queued and a limit changed meanwhile count at once.
 */
internal suspend fun SongDownloadManager.drainInParallel() =
    coroutineScope {
        val running = MutableStateFlow(0)
        val limit = snapshotFlow { ParallelDownloads.limit }
        while (DataSaver.downloadsAllowed()) {
            val (waiting, _) =
                combine(requests, running, limit) { queue, active, most ->
                    val waiting = queue.any { it.state == DownloadQueueState.QUEUED }
                    waiting to (if (waiting) active < most else active == 0)
                }.first { (_, decided) -> decided }
            // The network may have become one that downloads wait on.
            if (!waiting || !DataSaver.downloadsAllowed()) break
            running.update { it + 1 }
            launch {
                try {
                    processNext()
                } finally {
                    running.update { it - 1 }
                }
            }
        }
    }
