package com.meld.download

import com.meld.network.DataSaver
import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

// The stream resolver turns every request away for 5 to 60 seconds once YouTube limits or fails some of them.
private val OUTAGE_WAITS = listOf(6.seconds, 12.seconds, 24.seconds, 48.seconds, 65.seconds)
private val OFFLINE_WAIT = 10.minutes
private const val MAX_CAUSES = 16

/** Omar Music: downloads wait for Wi-Fi and the network is no longer one. The song goes back into the queue. */
class DownloadHeldForWifi : Exception("Downloads wait for an unmetered network")

/** Whether a download failed because YouTube or the network could not be reached, not because of its song. */
fun Throwable.isDownloadOutage(): Boolean =
    generateSequence(this) { it.cause }.take(MAX_CAUSES).any {
        it is SocketException || it is SocketTimeoutException || it is UnknownHostException ||
            it is HttpRequestTimeoutException || it is TimeoutCancellationException ||
            (it is StreamResolveException && it.reason == StreamResolveException.Reason.NETWORK)
    }

/**
 * Omar Music: lets the download of one song wait while YouTube cannot be reached. When YouTube limits one of the
 * songs downloaded at the same time, all of them are turned away for some seconds: asking again at once would use up
 * every attempt of every song waiting in the queue.
 */
class DownloadOutages {
    // Shared by all attempts at the song, so that a lasting outage is not waited for once per attempt.
    private val waits = OUTAGE_WAITS.iterator()

    suspend fun <T> waitOut(resolve: suspend () -> T): T {
        while (true) {
            if (!DataSaver.downloadsAllowed()) throw DownloadHeldForWifi()
            try {
                return resolve()
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (!e.isDownloadOutage() || !waits.hasNext()) throw e
            }
            // Not all at the same moment again.
            delay(waits.next() * Random.nextDouble(1.0, 1.5))
            withTimeoutOrNull(OFFLINE_WAIT) { PlaybackNetworkStateStore.state.first { it.connected } }
        }
    }
}
