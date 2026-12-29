package com.meld.youtube

import com.meld.spotify.match.SearchStep
import com.meld.spotify.match.findSong
import com.meld.spotify.match.searchYouTube
import com.meld.spotify.match.toMatchQuery
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isLive
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.playback.PlaybackFailureCategory
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.youtube.logging.YtLogger
import com.metrolist.shared.youtube.playback.PlaybackEventKind
import com.metrolist.shared.youtube.playback.PlaybackEventLog
import com.metrolist.shared.youtube.playback.PlaybackNetworkState
import com.metrolist.shared.youtube.playback.PlaybackResource
import com.metrolist.shared.youtube.playback.StreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private const val TAG = "PlayableSubstitutes"
private const val SUBSTITUTE = "Substitute"
private const val MAX_COPIES_TRIED = 3
private const val MAX_REMEMBERED = 200

// Android gives a song 30 seconds to resolve, and the refusal has already taken some of them.
private val SEARCH_LIMIT = 20.seconds
private val FOUND_TTL = 1.hours
private val NOT_FOUND_TTL = 5.minutes

private val SONG_REFUSALS = setOf("playability:UNPLAYABLE", "playability:VIDEO_UNAVAILABLE", "playability:ERROR")

/** The queue's song this audio plays for. A substitute stands for the song it replaces, unlike a music video. */
val PlaybackResource.canonicalMediaId: String
    get() = if (counterpartSource == SUBSTITUTE) videoId else musicVideoId ?: videoId

/**
 * Plays another copy of a song that YouTube refuses: blocked in this country, taken down or age-restricted.
 * The queue keeps the song it has. The audio is cached and reported under the copy's own id, which is the resource's
 * [PlaybackResource.musicVideoId].
 */
class PlayableSubstitutes(
    private val delegate: StreamResolver,
    private val search: suspend (SearchStep) -> List<SongItem> = ::searchYouTube,
) : StreamResolver by delegate {
    private class Outcome(
        val copy: SongItem?,
        val validUntil: TimeMark,
    )

    // Recovery, preloading and the renewal of a download must all get the same copy.
    private val outcomes = MutableStateFlow(emptyMap<String, Outcome>())

    override suspend fun resolve(
        videoId: String,
        hints: ContentHints,
        audioQuality: AudioQuality,
        sourceSong: SongItem?,
    ): PlaybackResource =
        withSubstitute(videoId, hints, sourceSong) { id, idHints, song -> delegate.resolve(id, idHints, audioQuality, song) }

    override suspend fun refresh(
        videoId: String,
        hints: ContentHints,
        audioQuality: AudioQuality,
        sourceSong: SongItem?,
    ): PlaybackResource =
        withSubstitute(videoId, hints, sourceSong) { id, idHints, song -> delegate.refresh(id, idHints, audioQuality, song) }

    override suspend fun resolveRemote(
        videoId: String,
        hints: ContentHints,
        audioQuality: AudioQuality,
        sourceSong: SongItem?,
        refresh: Boolean,
        excludedProfiles: Set<String>,
    ): PlaybackResource =
        withSubstitute(videoId, hints, sourceSong) { id, idHints, song ->
            delegate.resolveRemote(id, idHints, audioQuality, song, refresh, excludedProfiles)
        }

    override suspend fun reportPlaybackFailure(
        videoId: String,
        clientName: String?,
        responseCode: Int?,
        profileId: String?,
        hints: ContentHints,
        category: PlaybackFailureCategory,
    ) {
        val playedId = outcome(videoId)?.copy?.id?.takeUnless { hints.wantVideo } ?: videoId
        delegate.reportPlaybackFailure(playedId, clientName, responseCode, profileId, hints, category)
    }

    override suspend fun invalidateNetworkScope(state: PlaybackNetworkState) {
        // Another network may be another country.
        outcomes.update { known -> known.filterValues { it.copy != null } }
        delegate.invalidateNetworkScope(state)
    }

    private suspend fun withSubstitute(
        videoId: String,
        hints: ContentHints,
        sourceSong: SongItem?,
        resolve: suspend (String, ContentHints, SongItem?) -> PlaybackResource,
    ): PlaybackResource {
        // Every player asks for the audio alone once the video is refused, and that request is answered below.
        if (hints.wantVideo) return resolve(videoId, hints, sourceSong)

        suspend fun resolveCopy(copy: SongItem) = resolve(copy.id, hints.forSong(copy), copy).standingFor(videoId, copy)

        val known = outcome(videoId)
        known?.copy?.let { copy ->
            try {
                return resolveCopy(copy)
            } catch (e: StreamResolveException) {
                if (!e.refusesSong()) throw e
                outcomes.update { it - videoId }
            }
        }
        try {
            return resolve(videoId, hints, sourceSong)
        } catch (refusal: StreamResolveException) {
            val nothingFound = known != null && known.copy == null
            if (nothingFound || !refusal.refusesSong() || sourceSong?.canBeSubstituted() != true || !hints.allowSubstitute()) throw refusal
            return withTimeoutOrNull(SEARCH_LIMIT) { firstPlayableCopy(videoId, sourceSong, ::resolveCopy) } ?: throw refusal
        }
    }

    private suspend fun firstPlayableCopy(
        videoId: String,
        song: SongItem,
        resolveCopy: suspend (SongItem) -> PlaybackResource,
    ): PlaybackResource? {
        val searched = mutableMapOf<SearchStep, List<SongItem>>()
        val refused = mutableSetOf(videoId)
        try {
            while (refused.size <= MAX_COPIES_TRIED) {
                val copy =
                    findSong(song.toMatchQuery(), preferCertain = true) { step ->
                        searched.getOrPut(step) { search(step) }.filter { it.id !in refused && it.canStandIn() }
                    }?.first ?: break
                try {
                    val resource = resolveCopy(copy)
                    remember(videoId, copy)
                    PlaybackEventLog.info(
                        PlaybackEventKind.RESOLVE,
                        "YouTube refuses this song. Playing another copy of it.",
                        videoId = videoId,
                        details = mapOf("substituteVideoId" to copy.id),
                    )
                    return resource
                } catch (e: StreamResolveException) {
                    if (!e.refusesSong()) throw e
                    refused += copy.id
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The caller hears why its own song failed, and the next attempt searches again.
            YtLogger.w(TAG, "Search for another copy failed type=${e::class.simpleName}")
            return null
        }
        remember(videoId, null)
        return null
    }

    private fun outcome(videoId: String): Outcome? = outcomes.value[videoId]?.takeUnless { it.validUntil.hasPassedNow() }

    private fun remember(
        videoId: String,
        copy: SongItem?,
    ) {
        val outcome = Outcome(copy, TimeSource.Monotonic.markNow() + if (copy != null) FOUND_TTL else NOT_FOUND_TTL)
        outcomes.update { known ->
            val valid = known.filter { (id, other) -> id != videoId && !other.validUntil.hasPassedNow() }
            valid.entries.drop((valid.size - MAX_REMEMBERED + 1).coerceAtLeast(0)).associate { it.toPair() } + (videoId to outcome)
        }
    }
}

private fun PlaybackResource.standingFor(
    videoId: String,
    song: SongItem,
): PlaybackResource = copy(videoId = videoId, musicVideoId = song.id, counterpartSource = SUBSTITUTE)

private fun ContentHints.forSong(song: SongItem): ContentHints =
    copy(isExplicit = song.isExplicit, isKidsContent = null, isAgeRestricted = null, endpointParams = song.endpointParams)

/** A client chosen in the developer tools is being tested, so its failure has to show. */
private fun ContentHints.allowSubstitute(): Boolean = playbackClientOverrideId == null && isLive != true

/** Whether a search can tell which song this is. */
internal fun SongItem.canBeSubstituted(): Boolean =
    !isUploaded && !isLocal && !isPodcast && !isLive && title.isNotBlank() && artists.any { it.name.isNotBlank() }

private fun SongItem.canStandIn(): Boolean = !isPodcast && !isLive && !BlockedContent.isBlocked(this)

/**
 * Whether the failure is about this one song. When the clients disagree, one of them must have reached the song and
 * been refused: a demand to sign in and a failed request meet every copy alike.
 */
private fun StreamResolveException.refusesSong(): Boolean =
    when (reason) {
        StreamResolveException.Reason.UNAVAILABLE,
        StreamResolveException.Reason.AGE_RESTRICTED,
        StreamResolveException.Reason.EXPLICIT_UNSUPPORTED,
        -> true

        StreamResolveException.Reason.NO_PLAYABLE_STREAM -> diagnostics?.attempts.orEmpty().any { it.outcome in SONG_REFUSALS }

        else -> false
    }
